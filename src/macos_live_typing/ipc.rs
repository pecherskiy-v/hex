//! Live typing's channel to the HexInput input method: a user-only Unix
//! socket in Hex's data folder plus the TIS calls that select HexInput while
//! a capture records and put the person's layout back around it. A
//! connection counts only after its peer proves it is HexInput — the
//! executable it runs and the code signature it carries both match — so
//! nothing else receives text or answers for it. Everything here runs on the
//! live-typing owner thread — with the Text Input Sources calls dispatched
//! onto the main thread macOS requires them on ([`on_main_thread`]) — and is
//! bounded: reads and writes carry deadlines, and a peer that breaks the
//! protocol drops the connection, so the next dictation pastes normally.

use std::ffi::c_void;
use std::io::{self, BufRead, BufReader, Write};
use std::os::unix::fs::PermissionsExt;
use std::os::unix::net::{UnixListener, UnixStream};
use std::path::{Path, PathBuf};
use std::ptr;
use std::sync::MutexGuard;
use std::sync::atomic::Ordering;
use std::time::Duration;

use serde::{Deserialize, Serialize};

/// HexInput's bundle identifier, which is also its TIS component ID and the
/// identity its code is signed with. macOS lists an input method under System
/// Settings › Keyboard › Input Sources only under an ID with an
/// `.inputmethod.` component: under the earlier `anomaly.hex.input` it
/// registered (TISRegisterInputSource returned noErr) yet never appeared in
/// any language. `app/HexInput/Info.plist` carries the same ID, and the test
/// `the_identities_match_the_plist_and_the_build_script` keeps them equal.
const BUNDLE_ID: &str = "anomaly.inputmethod.Hex";
/// The test build's bundle, installed beside the released one.
const TEST_BUNDLE_ID: &str = "anomaly.inputmethod.HexTest";
/// The one input mode inside each bundle: the component ID plus `.dictation`,
/// so it keeps the `.inputmethod.` component macOS lists it under. The input
/// source list is built from a bundle's modes, never from the component
/// itself, so these, not the bundle IDs, are what the person adds and what
/// Hex finds and selects.
const MODE_ID: &str = "anomaly.inputmethod.Hex.dictation";
const TEST_MODE_ID: &str = "anomaly.inputmethod.HexTest.dictation";

/// HexInput's input mode as a TIS input source ID: the shipping bundle's, or
/// the test build's.
pub(super) fn input_source_id() -> &'static str {
    if crate::app_paths::is_macos_test_build() {
        TEST_MODE_ID
    } else {
        MODE_ID
    }
}

/// Whether `id` names Hex's own input method: either build's component, one
/// of its modes (the component ID plus `.` and the mode), or the IDs it
/// shipped under before the rename. Such a source is enabled and selectable,
/// since Live typing selects it while a dictation types, yet it is no
/// layout to switch to, remember for an app, or restore — a real layout is
/// any enabled source this leaves alone.
pub(crate) fn is_hex_input(id: &str) -> bool {
    is_hex_input_identifier(id)
        || [BUNDLE_ID, TEST_BUNDLE_ID].iter().any(|bundle| {
            id.strip_prefix(bundle)
                .is_some_and(|rest| rest.starts_with('.'))
        })
}

/// The socket Hex listens on and HexInput connects to, both under the same
/// user-only application-support folder. `HEX_APPLICATION_SUPPORT_DIR`
/// redirects Hex alone, which then never meets HexInput: dictations paste.
pub(super) fn socket_path() -> io::Result<PathBuf> {
    Ok(crate::app_paths::support_dir()
        .map_err(io::Error::other)?
        .join("live-typing.sock"))
}

/// One protocol message Hex sends. Every field is bounded: `s` is a single
/// line within [`MAX_TEXT`](super::session::MAX_TEXT) bytes, so the
/// serialized line never exceeds [`MAX_LINE`].
#[derive(Serialize)]
pub(super) struct Message<'a> {
    pub(super) v: u8,
    pub(super) t: &'a str,
    pub(super) id: u64,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub(super) s: Option<&'a str>,
}

/// The one reply HexInput sends: whether its commit landed in a text field.
#[derive(Deserialize, Debug, PartialEq)]
pub(super) struct Ack {
    pub(super) v: u8,
    pub(super) t: String,
    pub(super) id: u64,
    pub(super) ok: bool,
}

/// The longest line the protocol carries: a full [`MAX_TEXT`] payload plus
/// JSON and id overhead. A longer line breaks the connection.
pub(super) const MAX_LINE: usize = 8_192;
/// How long one socket write may block before the peer counts as gone.
const WRITE_TIMEOUT: Duration = Duration::from_millis(250);
/// The protocol version this Hex speaks; a different one breaks the
/// connection rather than half-working.
const VERSION: u8 = 1;

/// Hex's side of the socket: one listening endpoint, one client at a time.
pub(super) struct Server {
    listener: UnixListener,
    path: PathBuf,
}

impl Server {
    /// Binds the live-typing socket, replacing any stale file a dead Hex
    /// left. Only this user can reach it: the folder is 0700 and the socket
    /// itself is 0600.
    pub(super) fn bind() -> io::Result<Self> {
        let path = socket_path()?;
        if let Some(parent) = path.parent() {
            crate::app_paths::create_private_dir(parent)?;
        }
        Self::bind_at(&path)
    }

    fn bind_at(path: &Path) -> io::Result<Self> {
        if path.metadata().is_ok() {
            let _ = std::fs::remove_file(path);
        }
        let listener = UnixListener::bind(path)?;
        let _ = std::fs::set_permissions(path, std::fs::Permissions::from_mode(0o600));
        Ok(Self {
            listener,
            path: path.to_path_buf(),
        })
    }

    /// Takes a waiting HexInput connection, if one queued. The peer proves
    /// it is HexInput before the connection counts; anything else closes
    /// with one log line and no reply. Never blocks: the owner thread polls
    /// this as it handles each command.
    pub(super) fn accept(&self) -> io::Result<Option<Connection>> {
        self.listener.set_nonblocking(true)?;
        match self.listener.accept() {
            Ok((stream, _)) => {
                if !peer_is_hex_input(&stream) {
                    return Ok(None);
                }
                stream.set_nonblocking(false)?;
                stream.set_write_timeout(Some(WRITE_TIMEOUT))?;
                Ok(Some(Connection {
                    reader: BufReader::with_capacity(MAX_LINE, stream),
                }))
            }
            Err(error) if error.kind() == io::ErrorKind::WouldBlock => Ok(None),
            Err(error) => Err(error),
        }
    }
}

impl Drop for Server {
    fn drop(&mut self) {
        // A stale socket file must not outlive its (dead) listener.
        let _ = std::fs::remove_file(&self.path);
    }
}

/// The executable path, inside its bundle, a genuine HexInput runs from.
const HEX_INPUT_EXECUTABLE: &str = "HexInput.app/Contents/MacOS/HexInput";
/// The bundle identifiers a genuine HexInput signs itself with: the shipping
/// bundle's and the test build's, then the IDs HexInput shipped under before
/// the `.inputmethod.` rename. A person may still have that HexInput
/// installed and running, so its connection is still HexInput's own, never a
/// stranger's; it is only accepted, never looked up or selected, since macOS
/// never listed it.
const HEX_INPUT_IDENTIFIERS: [&str; 4] = [
    BUNDLE_ID,
    TEST_BUNDLE_ID,
    "anomaly.hex.input",
    "anomaly.hex.test.input",
];

/// Whether `executable` is where HexInput runs from, inside its bundle.
fn is_hex_input_executable(executable: &Path) -> bool {
    executable.ends_with(HEX_INPUT_EXECUTABLE)
}

/// Whether `identifier` is an identity HexInput signs itself with.
fn is_hex_input_identifier(identifier: &str) -> bool {
    HEX_INPUT_IDENTIFIERS.contains(&identifier)
}

/// Whether the socket peer is HexInput, proven twice: it must run
/// HexInput's own executable, and the code running there must carry
/// HexInput's identity. A path alone is spoofable by any binary copied
/// there, and an identity alone matches any code signed with it, so a
/// peer that fails either closes without receiving text or counting.
///
/// The unit tests connect from the test process, which is never HexInput,
/// so test builds take any local peer.
#[cfg(not(test))]
fn peer_is_hex_input(stream: &UnixStream) -> bool {
    match verified_peer(stream) {
        Ok(()) => true,
        Err(reason) => {
            tracing::warn!(
                %reason,
                "the live typing socket refused a connection that is not HexInput; it was closed"
            );
            false
        }
    }
}

/// Test builds take any peer: the tests connect from the test process.
#[cfg(test)]
fn peer_is_hex_input(_stream: &UnixStream) -> bool {
    true
}

/// The checks behind [`peer_is_hex_input`]: the PID the socket names, the
/// executable that PID runs, and the identity its code is signed with.
#[cfg(not(test))]
fn verified_peer(stream: &UnixStream) -> Result<(), String> {
    let Some(pid) = peer_pid(stream) else {
        return Err("the kernel did not name the peer's process".into());
    };
    let executable = peer_executable(pid)
        .ok_or_else(|| format!("pid {pid} is gone, so its executable cannot be read"))?;
    if !is_hex_input_executable(&executable) {
        return Err(format!(
            "pid {pid} runs {}, which is not HexInput's executable",
            executable.display()
        ));
    }
    match signed_identifier(pid) {
        Some(identifier) if is_hex_input_identifier(&identifier) => Ok(()),
        Some(identifier) => Err(format!(
            "pid {pid} carries code signed as {identifier}, not HexInput"
        )),
        None => Err(format!("pid {pid} has no code identity Hex could check")),
    }
}

/// The PID at the other end of `stream`, from the socket's local peer-PID
/// option.
#[cfg(not(test))]
fn peer_pid(stream: &UnixStream) -> Option<i32> {
    use std::os::fd::AsRawFd;
    let mut pid = 0_i32;
    let mut length = std::mem::size_of::<libc::pid_t>() as libc::socklen_t;
    // SAFETY: getsockopt writes one pid into `pid`, sized `length`.
    let status = unsafe {
        libc::getsockopt(
            stream.as_raw_fd(),
            libc::SOL_LOCAL,
            libc::LOCAL_PEERPID,
            (&raw mut pid).cast(),
            &raw mut length,
        )
    };
    (status == 0 && pid > 0).then_some(pid)
}

/// The executable `pid` was started from (`proc_pidpath`).
#[cfg(not(test))]
fn peer_executable(pid: i32) -> Option<PathBuf> {
    use std::os::unix::ffi::OsStringExt;
    let mut buffer = vec![0_u8; libc::PROC_PIDPATHINFO_MAXSIZE as usize];
    // SAFETY: the buffer holds the size passed.
    let length =
        unsafe { libc::proc_pidpath(pid, buffer.as_mut_ptr().cast(), buffer.len() as u32) };
    let length = usize::try_from(length).ok().filter(|&length| length > 0)?;
    buffer.truncate(length);
    Some(PathBuf::from(std::ffi::OsString::from_vec(buffer)))
}

/// The identity `pid`'s running code is signed with, through the Security
/// framework: the guest code for the PID, its static code on disk, and that
/// code's signing information (`kSecCodeInfoIdentifier`, the bundle
/// identifier `codesign` gave the bundle).
#[cfg(not(test))]
fn signed_identifier(pid: i32) -> Option<String> {
    // SAFETY: each +1 CF result is wrapped in `Owned` and released; the
    // PID's value outlives the number; a failed call leaves its out-slot
    // null, which reads as None.
    unsafe {
        let pid_number = Owned(CFNumberCreate(
            ptr::null(),
            CF_NUMBER_SINT32,
            (&raw const pid).cast(),
        ));
        if pid_number.0.is_null() {
            return None;
        }
        let attributes = Owned(CFDictionaryCreateMutable(
            ptr::null(),
            1,
            (&raw const kCFTypeDictionaryKeyCallBacks).cast(),
            (&raw const kCFTypeDictionaryValueCallBacks).cast(),
        ));
        if attributes.0.is_null() {
            return None;
        }
        CFDictionarySetValue(attributes.0, kSecGuestAttributePid, pid_number.0);
        let mut code = ptr::null();
        if SecCodeCopyGuestWithAttributes(
            ptr::null(),
            attributes.0,
            K_SEC_CS_DEFAULT_FLAGS,
            &raw mut code,
        ) != 0
        {
            return None;
        }
        let code = Owned(code);
        let mut static_code = ptr::null();
        if SecCodeCopyStaticCode(code.0, K_SEC_CS_DEFAULT_FLAGS, &raw mut static_code) != 0 {
            return None;
        }
        let static_code = Owned(static_code);
        let mut information = ptr::null();
        if SecCodeCopySigningInformation(
            static_code.0,
            K_SEC_CS_SIGNING_INFORMATION,
            &raw mut information,
        ) != 0
        {
            return None;
        }
        let information = Owned(information);
        let identifier = CFDictionaryGetValue(information.0, kSecCodeInfoIdentifier);
        (!identifier.is_null()).then(|| {
            // SAFETY: the signing information owns the identifier CFString,
            // alive through the `information` above.
            (&*identifier.cast::<objc2_core_foundation::CFString>()).to_string()
        })
    }
}

/// `kSecCSDefaultFlags`.
#[cfg(not(test))]
const K_SEC_CS_DEFAULT_FLAGS: u32 = 0;
/// `kSecCSSigningInformation`: the signing information carries the code's
/// identity.
#[cfg(not(test))]
const K_SEC_CS_SIGNING_INFORMATION: u32 = 1;
/// `kCFNumberSInt32Type`.
#[cfg(not(test))]
const CF_NUMBER_SINT32: isize = 3;

/// `CFDictionaryKeyCallBacks`/`CFDictionaryValueCallBacks`, passed by
/// address only: the same shape, never read.
#[cfg(not(test))]
#[repr(C)]
struct DictionaryCallbacks {
    version: isize,
    retain: Ref,
    release: Ref,
    copy_description: Ref,
    equal: Ref,
    hash: Ref,
}

// The Security framework, to read the code identity a connected PID runs
// (rustdoc does not document extern blocks, so this is a plain comment).
#[cfg(not(test))]
#[link(name = "Security", kind = "framework")]
unsafe extern "C" {
    static kSecGuestAttributePid: Ref;
    static kSecCodeInfoIdentifier: Ref;
    fn SecCodeCopyGuestWithAttributes(
        host: Ref,
        attributes: Ref,
        flags: u32,
        guest: *mut Ref,
    ) -> i32;
    fn SecCodeCopyStaticCode(code: Ref, flags: u32, static_code: *mut Ref) -> i32;
    fn SecCodeCopySigningInformation(code: Ref, flags: u32, information: *mut Ref) -> i32;
}

#[cfg(not(test))]
#[link(name = "CoreFoundation", kind = "framework")]
unsafe extern "C" {
    static kCFTypeDictionaryKeyCallBacks: DictionaryCallbacks;
    static kCFTypeDictionaryValueCallBacks: DictionaryCallbacks;
    fn CFDictionaryCreateMutable(
        allocator: Ref,
        capacity: isize,
        key_callbacks: Ref,
        value_callbacks: Ref,
    ) -> Ref;
    fn CFDictionarySetValue(dictionary: Ref, key: Ref, value: Ref);
    fn CFDictionaryGetValue(dictionary: Ref, key: Ref) -> Ref;
    fn CFNumberCreate(allocator: Ref, the_type: isize, value_ptr: *const c_void) -> Ref;
}

/// HexInput's connection: newline-delimited JSON with bounded lines.
pub(super) struct Connection {
    reader: BufReader<UnixStream>,
}

impl Connection {
    /// Sends one message. A blocked or failed write ends the connection so
    /// the caller falls back to pasting.
    pub(super) fn send(&mut self, message: &Message) -> io::Result<()> {
        let mut line = serde_json::to_string(message).map_err(io::Error::other)?;
        if line.len() > MAX_LINE || line.contains('\n') {
            return Err(io::Error::new(
                io::ErrorKind::InvalidData,
                "a message exceeded the protocol's line limit",
            ));
        }
        line.push('\n');
        let stream = self.reader.get_mut();
        stream
            .write_all(line.as_bytes())
            .and_then(|()| stream.flush())
    }

    /// Reads HexInput's ack for `id`, discarding anything stale that queued
    /// first. `Ok(false)` means no honest ack arrived within `within`; the
    /// caller then falls back to pasting.
    pub(super) fn expect_ack(&mut self, id: u64, within: Duration) -> io::Result<bool> {
        let deadline = std::time::Instant::now() + within;
        loop {
            let now = std::time::Instant::now();
            if now >= deadline {
                return Ok(false);
            }
            self.reader
                .get_mut()
                .set_read_timeout(Some(deadline - now))?;
            let mut line = String::new();
            let read = self.reader.read_line(&mut line);
            self.reader.get_mut().set_read_timeout(None).ok();
            match read {
                Ok(0) => {
                    return Err(io::Error::new(
                        io::ErrorKind::UnexpectedEof,
                        "HexInput closed its connection",
                    ));
                }
                Ok(_) => match serde_json::from_str::<Ack>(line.trim_end()) {
                    Ok(ack) if ack.v == VERSION && ack.t == "ack" && ack.id == id => {
                        return Ok(ack.ok);
                    }
                    Ok(_) => continue,
                    Err(_) => {
                        return Err(io::Error::new(
                            io::ErrorKind::InvalidData,
                            "HexInput spoke outside the protocol",
                        ));
                    }
                },
                Err(error)
                    if error.kind() == io::ErrorKind::WouldBlock
                        || error.kind() == io::ErrorKind::TimedOut =>
                {
                    return Ok(false);
                }
                Err(error) => return Err(error),
            }
        }
    }
}

type Ref = *const c_void;

#[link(name = "Carbon", kind = "framework")]
unsafe extern "C" {
    fn TISCopyCurrentKeyboardInputSource() -> Ref;
    fn TISCopyCurrentKeyboardLayoutInputSource() -> Ref;
    fn TISCreateInputSourceList(properties: Ref, include_all_installed: u8) -> Ref;
    fn TISGetInputSourceProperty(source: Ref, key: Ref) -> Ref;
    fn TISSelectInputSource(source: Ref) -> i32;
    fn IsSecureEventInputEnabled() -> u8;
    static kTISPropertyInputSourceID: Ref;
    static kTISPropertyInputSourceIsSelectCapable: Ref;
}

#[link(name = "CoreFoundation", kind = "framework")]
unsafe extern "C" {
    fn CFRelease(value: Ref);
    fn CFRetain(value: Ref) -> Ref;
    fn CFBooleanGetValue(value: Ref) -> u8;
    fn CFArrayGetCount(array: Ref) -> isize;
    fn CFArrayGetValueAtIndex(array: Ref, index: isize) -> Ref;
}

// libdispatch, to reach the main queue (rustdoc does not document extern
// blocks, so this is a plain comment).
#[link(name = "System", kind = "dylib")]
unsafe extern "C" {
    // `dispatch_get_main_queue()`: the header macro spells the main queue
    // object's address, so only the address is taken here, never the value.
    static _dispatch_main_q: Ref;
    fn dispatch_sync_f(queue: Ref, context: *mut c_void, work: unsafe extern "C" fn(*mut c_void));
}

/// The main queue of this process, `dispatch_get_main_queue()`.
fn main_queue() -> Ref {
    // The extern static names the queue object's storage; only the address
    // is read.
    std::ptr::addr_of!(_dispatch_main_q).cast::<c_void>()
}

/// One TIS job for the main queue: the closure and, once it has run, its
/// answer.
struct Job<F, T> {
    closure: Option<F>,
    result: Option<T>,
}

/// The `dispatch_sync_f` work function: runs the closure and stores its
/// answer for the waiting caller.
unsafe extern "C" fn run_job<F: FnOnce() -> T + Send, T: Send>(raw: *mut c_void) {
    // SAFETY: `raw` is the job the caller blocked in dispatch_sync_f owns,
    // alive until that call returns, and libdispatch's hand-off orders this
    // access before the caller's.
    let job = unsafe { &mut *raw.cast::<Job<F, T>>() };
    if let Some(closure) = job.closure.take() {
        job.result = Some(closure());
    }
}

/// Runs `closure` on the AppKit main thread and returns its answer. The Text
/// Input Sources and secure-input APIs here assert they run on the main
/// thread and abort the process anywhere else — `TISCreateInputSourceList`
/// crashed through `islGetInputSourceListWithAdditions` exactly this way —
/// so the owner thread never touches them directly: it blocks in
/// `dispatch_sync_f` while the app's main queue runs the call, and the
/// answer is ready when this returns. A caller already on the main thread
/// (the Labs card, `hex labs`) runs inline instead, which dispatching onto
/// the caller's own queue would never do.
///
/// The layout lock is taken inside the closure, never across the wait: the
/// main thread itself takes the lock for its own layout reads, so a lock
/// held across the hop could deadlock the queue this waits on.
unsafe fn on_main_thread<T: Send, F: FnOnce() -> T + Send>(closure: F) -> T {
    // SAFETY: `pthread_main_np` reads a per-process flag.
    if unsafe { libc::pthread_main_np() } == 1 {
        return closure();
    }
    let mut job = Box::new(Job {
        closure: Some(closure),
        result: None,
    });
    let raw = (&raw mut *job).cast::<c_void>();
    // SAFETY: the synchronous dispatch keeps `job` alive on the caller's
    // side, and `run_job` fills its result before returning.
    unsafe { dispatch_sync_f(main_queue(), raw, run_job::<F, T>) };
    job.result.take().expect("the main queue ran the closure")
}

/// Owns a +1 CF value.
struct Owned(Ref);

impl Drop for Owned {
    fn drop(&mut self) {
        if !self.0.is_null() {
            // SAFETY: only create/copy results are wrapped in Owned.
            unsafe { CFRelease(self.0) };
        }
    }
}

unsafe fn string_property(source: Ref, key: Ref) -> Option<String> {
    // SAFETY: the live TIS source owns a CFString for this property.
    let value = unsafe { TISGetInputSourceProperty(source, key) };
    (!value.is_null())
        .then(|| unsafe { &*value.cast::<objc2_core_foundation::CFString>() }.to_string())
}

/// Whether HexInput is installed and enabled, for the Labs card and
/// `hex labs`. Read under the layout lock; never selects or starts it.
pub(super) fn input_method_enabled() -> bool {
    InputSource::find().is_some()
}

/// Whether a password field or the login window holds the keyboard, so an
/// input method could never show text. Dictations paste normally then.
pub(super) fn secure_input_active() -> bool {
    // SAFETY: reads a global HIToolbox flag on the main thread.
    unsafe { on_main_thread(|| IsSecureEventInputEnabled() != 0) }
}

/// The one TIS lock every layout lookup takes. Live typing holds it on the
/// main thread, inside its hop there, so its reads still serialize with the
/// background layout readers of a headless CLI process.
fn layout_access() -> MutexGuard<'static, ()> {
    crate::keyboard::layout_access()
}

/// HexInput's input source, when it is installed and enabled. The caller
/// selects it; the return keeps the source alive to restore later.
pub(super) struct InputSource(Ref);

// SAFETY: a TISInputSourceRef is an immutable CoreFoundation object, safe to
// move between threads and to share behind a reference; the owner thread
// holds it while every TIS call on it goes back through [`on_main_thread`].
unsafe impl Send for InputSource {}
unsafe impl Sync for InputSource {}

impl InputSource {
    /// Finds enabled, selectable HexInput by its input mode's ID
    /// ([`input_source_id`]), never by the bundle's component ID, which the
    /// input source list never shows. `None` until the person adds Hex under
    /// System Settings › Keyboard › Input Sources, or when TIS itself fails.
    pub(super) fn find() -> Option<Self> {
        // SAFETY: TIS calls run on the main thread under the shared layout
        // lock; the array retains its source objects and is released here.
        unsafe {
            on_main_thread(|| {
                let _access = layout_access();
                let wanted = input_source_id();
                let sources = Owned(TISCreateInputSourceList(ptr::null(), 0));
                if sources.0.is_null() {
                    return None;
                }
                for index in 0..CFArrayGetCount(sources.0) {
                    let source = CFArrayGetValueAtIndex(sources.0, index);
                    if source.is_null() {
                        continue;
                    }
                    let capable =
                        TISGetInputSourceProperty(source, kTISPropertyInputSourceIsSelectCapable);
                    if capable.is_null() || CFBooleanGetValue(capable) == 0 {
                        continue;
                    }
                    if string_property(source, kTISPropertyInputSourceID).as_deref() == Some(wanted)
                    {
                        CFRetain(source);
                        return Some(Self(source));
                    }
                }
                None
            })
        }
    }

    /// Selects HexInput for a session, which holds it until [`Hold::restore`].
    /// What that end puts back is decided now, from the selection being
    /// displaced: the real layout selected, or the last one used when
    /// HexInput is selected already. The hold is set before the switch, so
    /// the pump's bounce never takes it back. `None` when macOS refuses.
    pub(super) fn select(&self) -> Option<Hold> {
        // SAFETY: TIS calls run on the main thread under the shared layout
        // lock; the real layouts are read there too.
        unsafe {
            on_main_thread(|| {
                let _access = layout_access();
                let mut plan = super::plan();
                with_selection(|current, keyboard_layout, real| {
                    plan.begin(current, keyboard_layout, real);
                });
                if TISSelectInputSource(self.0) != 0 {
                    plan.released();
                    return None;
                }
                Some(Hold)
            })
        }
    }
}

/// The selection as TIS reports it, read on the main thread under the layout
/// lock.
struct Selection {
    /// The input source selected now.
    current: Option<String>,
    /// The keyboard layout under it: the real layout an input method types
    /// with, so the one in use before HexInput.
    keyboard_layout: Option<String>,
}

/// Reads the selection; the caller holds the layout lock on the main thread.
fn selection() -> Selection {
    // SAFETY: each copy is +1 and released here by `Owned`.
    unsafe {
        let current = Owned(TISCopyCurrentKeyboardInputSource());
        let keyboard_layout = Owned(TISCopyCurrentKeyboardLayoutInputSource());
        let id = |source: &Owned| {
            (!source.0.is_null())
                .then(|| string_property(source.0, kTISPropertyInputSourceID))
                .flatten()
        };
        Selection {
            current: id(&current),
            keyboard_layout: id(&keyboard_layout),
        }
    }
}

/// Hands `decide` the selection and the enabled real layouts, on the main
/// thread under the layout lock. The real layouts come along only while
/// HexInput is selected — the one case a decision needs them — so an
/// ordinary layout change costs no list of sources.
fn with_selection(decide: impl FnOnce(Option<&str>, Option<&str>, &[String])) {
    let selection = selection();
    let real = if selection.current.as_deref().is_some_and(is_hex_input) {
        // The hop guarantees the main thread; the marker only states it.
        objc2::MainThreadMarker::new()
            .map(crate::layout_switch::real_ids)
            .unwrap_or_default()
    } else {
        Vec::new()
    };
    decide(
        selection.current.as_deref(),
        selection.keyboard_layout.as_deref(),
        &real,
    );
}

/// Selects the enabled keyboard source `id`
/// ([`crate::keyboard_input_sources::select`]), here on the main thread the
/// caller is on.
fn select_layout(id: &str) -> bool {
    objc2::MainThreadMarker::new().is_some_and(|mtm| crate::keyboard_input_sources::select(mtm, id))
}

/// The pump's read on the main thread: a real layout becomes the last one
/// used, and HexInput selected outside a session gives way to the fallback
/// ([`Plan::selected`]). A bounce that could not select its layout asks the
/// pump to read again.
pub(super) fn bounce() {
    // SAFETY: TIS calls run on the main thread under the shared layout lock;
    // the pump calls this on the main thread, so the hop runs inline.
    unsafe {
        on_main_thread(|| {
            let _access = layout_access();
            let mut plan = super::plan();
            with_selection(|current, keyboard_layout, real| {
                if let Some(layout) = plan.selected(current, keyboard_layout, real)
                    && !select_layout(&layout)
                {
                    super::RECHECK.store(true, Ordering::Release);
                }
            });
        })
    }
}

/// A session's hold on HexInput, taken by [`InputSource::select`] and ended
/// by [`Hold::restore`], which puts the real layout back.
pub(super) struct Hold;

impl Hold {
    /// Ends the hold: with HexInput still selected, the session's layout goes
    /// back — the one from before the dictation, or wherever the Quick
    /// layout switch chord moved it — never over a source the person chose
    /// meanwhile. The hold ends only after that, so the pump, which the
    /// restore's own change wakes, never fights it.
    pub(super) fn restore(&self) {
        // SAFETY: TIS calls run on the main thread under the shared layout
        // lock; the real layouts are read there too.
        let recheck = unsafe {
            on_main_thread(|| {
                let _access = layout_access();
                let mut plan = super::plan();
                let mut recheck = false;
                with_selection(|current, keyboard_layout, real| {
                    if let Some(layout) = plan.restoring(current, keyboard_layout, real)
                        && !select_layout(&layout)
                    {
                        // The layout is gone: the pump's next read bounces
                        // whatever HexInput left selected.
                        recheck = true;
                    }
                });
                plan.released();
                recheck
            })
        };
        if recheck {
            super::RECHECK.store(true, Ordering::Release);
            // No change announces a restore that selected nothing.
            crate::macos_rune::wake_pump();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn test_path(name: &str) -> PathBuf {
        std::env::temp_dir().join(format!("hex-live-typing-ipc-{name}-{}", std::process::id()))
    }

    fn message(text: Option<&str>) -> Message<'_> {
        Message {
            v: VERSION,
            t: "preedit",
            id: 4,
            s: text,
        }
    }

    #[test]
    fn a_message_serializes_to_one_bounded_line() {
        let line = serde_json::to_string(&message(Some("so the plan"))).unwrap();
        assert!(!line.contains('\n'));
        assert!(line.len() < MAX_LINE);
    }

    #[test]
    fn an_ack_round_trips() {
        let ack: Ack = serde_json::from_str(r#"{"v":1,"t":"ack","id":9,"ok":true}"#).unwrap();
        assert_eq!(
            ack,
            Ack {
                v: 1,
                t: "ack".into(),
                id: 9,
                ok: true,
            }
        );
    }

    #[test]
    fn the_socket_lives_in_the_support_dir() {
        let path = socket_path().unwrap();
        assert!(path.ends_with("live-typing.sock"));
    }

    #[test]
    fn a_client_that_never_acks_times_out_without_error() {
        let path = test_path("silent");
        let server = Server::bind_at(&path).unwrap();
        let _client = UnixStream::connect(&path).unwrap();
        let mut hex = server.accept().unwrap().unwrap();
        hex.send(&message(Some("hello"))).unwrap();
        assert!(!hex.expect_ack(4, Duration::from_millis(50)).unwrap());
    }

    #[test]
    fn a_stale_ack_is_skipped_and_a_matching_one_wins() {
        let path = test_path("stale");
        let server = Server::bind_at(&path).unwrap();
        let mut client = UnixStream::connect(&path).unwrap();
        let mut hex = server.accept().unwrap().unwrap();
        hex.send(&message(None)).unwrap();
        client
            .write_all(b"{\"v\":1,\"t\":\"ack\",\"id\":3,\"ok\":false}\n")
            .unwrap();
        client
            .write_all(b"{\"v\":1,\"t\":\"ack\",\"id\":4,\"ok\":true}\n")
            .unwrap();
        assert!(hex.expect_ack(4, Duration::from_secs(5)).unwrap());
    }

    #[test]
    fn only_hex_inputs_own_executable_and_identity_verify() {
        assert!(is_hex_input_executable(Path::new(
            "/Applications/Hex.app/Contents/PlugIns/HexInput.app/Contents/MacOS/HexInput",
        )));
        assert!(is_hex_input_executable(Path::new(
            "HexInput.app/Contents/MacOS/HexInput",
        )));
        assert!(!is_hex_input_executable(Path::new(
            "/Applications/Hex.app/Contents/MacOS/HexInput",
        )));
        assert!(!is_hex_input_executable(Path::new(
            "/usr/local/bin/HexInput"
        )));
        // Both bundles sign as their component ID, and an earlier HexInput is
        // still Hex's own; the mode IDs and look-alikes are not identities.
        assert!(is_hex_input_identifier(BUNDLE_ID));
        assert!(is_hex_input_identifier(TEST_BUNDLE_ID));
        assert!(is_hex_input_identifier("anomaly.hex.input"));
        assert!(is_hex_input_identifier("anomaly.hex.test.input"));
        assert!(!is_hex_input_identifier(MODE_ID));
        assert!(!is_hex_input_identifier("anomaly.hex"));
        assert!(!is_hex_input_identifier("anomaly.inputmethod.Hex.evil"));
    }

    /// The identities the code carries are the ones the bundle, its localized
    /// names, and its build script name, and every one of them keeps the
    /// `.inputmethod.` component macOS lists an input method under.
    #[test]
    fn the_identities_match_the_plist_and_the_build_script() {
        const PLIST: &str = include_str!("../../app/HexInput/Info.plist");
        const SCRIPT: &str = include_str!("../../scripts/build-hex-input.sh");
        const SWIFT: &str = include_str!("../../app/HexInput/main.swift");
        const NAMES: [&str; 2] = [
            include_str!("../../app/HexInput/en.lproj/InfoPlist.strings"),
            include_str!("../../app/HexInput/ru.lproj/InfoPlist.strings"),
        ];

        /// The `<string>` that follows the first `<key>{key}</key>`.
        fn plist_string<'a>(key: &str, text: &'a str) -> &'a str {
            text.split_once(&format!("<key>{key}</key>"))
                .and_then(|(_, rest)| rest.split_once("<string>"))
                .and_then(|(_, rest)| rest.split_once("</string>"))
                .map(|(value, _)| value)
                .unwrap_or_else(|| panic!("no <string> follows <key>{key}</key>"))
        }

        /// The first `<string>` in `text`.
        fn first_string(text: &str) -> &str {
            text.split_once("<string>")
                .and_then(|(_, rest)| rest.split_once("</string>"))
                .map(|(value, _)| value)
                .expect("a <string>")
        }

        for id in [
            BUNDLE_ID,
            TEST_BUNDLE_ID,
            MODE_ID,
            TEST_MODE_ID,
            input_source_id(),
        ] {
            assert!(
                id.contains(".inputmethod."),
                "{id} lacks the .inputmethod. component macOS lists an input method under"
            );
        }
        assert_eq!(MODE_ID, format!("{BUNDLE_ID}.dictation"));
        assert_eq!(TEST_MODE_ID, format!("{TEST_BUNDLE_ID}.dictation"));
        assert_eq!(
            input_source_id(),
            if crate::app_paths::is_macos_test_build() {
                TEST_MODE_ID
            } else {
                MODE_ID
            }
        );

        // The shipping plist: the component, the mode, and the connection.
        assert_eq!(plist_string("CFBundleIdentifier", PLIST), BUNDLE_ID);
        assert_eq!(plist_string("tsInputSourceID", PLIST), BUNDLE_ID);
        assert_eq!(plist_string("TISIntendedLanguage", PLIST), "ru");
        assert_eq!(
            plist_string("InputMethodConnectionName", PLIST),
            format!("{BUNDLE_ID}_Connection")
        );
        let (_, mode) = PLIST
            .split_once(&format!("<key>{MODE_ID}</key>"))
            .expect("the mode's entry in tsInputModeListKey");
        let (mode, visible) = mode
            .split_once("<key>tsVisibleInputModeOrderedArrayKey</key>")
            .expect("the mode ends before the visible-mode list");
        assert_eq!(plist_string("TISInputSourceID", mode), MODE_ID);
        assert_eq!(plist_string("TISIntendedLanguage", mode), "ru");
        for script in ["Cyrl", "Latn"] {
            assert!(
                mode.contains(&format!("<string>{script}</string>")),
                "the mode does not type {script}"
            );
        }
        assert_eq!(
            first_string(visible),
            MODE_ID,
            "the mode is the visible one"
        );

        // Both languages name the component, the mode, and the bundle "Hex".
        for (language, names) in ["en", "ru"].into_iter().zip(NAMES) {
            for key in [BUNDLE_ID, MODE_ID, "CFBundleName", "CFBundleDisplayName"] {
                assert!(
                    names.contains(&format!("\"{key}\" = \"Hex\";")),
                    "{language}.lproj does not name {key} Hex"
                );
            }
        }

        // The test build: the script renames the shipping component once and
        // derives the mode and the connection from it, and HexInput picks its
        // socket folder by the same ID.
        assert!(SCRIPT.contains(&format!("bundle_id={TEST_BUNDLE_ID}")));
        assert!(SCRIPT.contains("mode_id=\"$bundle_id.dictation\""));
        assert!(SCRIPT.contains("connection=\"${bundle_id}_Connection\""));
        assert!(SWIFT.contains(&format!("\"{TEST_BUNDLE_ID}\"")));
    }

    /// `source` minus its comments, so a comment may name what the code
    /// must not call. Covers `//` (and `///`) lines and nested `/* */`
    /// blocks; a `//` inside a string literal stays.
    fn swift_code(source: &str) -> String {
        let mut code = String::with_capacity(source.len());
        let mut chars = source.chars().peekable();
        while let Some(c) = chars.next() {
            match c {
                '"' => {
                    code.push(c);
                    while let Some(d) = chars.next() {
                        code.push(d);
                        if d == '\\' {
                            if let Some(escaped) = chars.next() {
                                code.push(escaped);
                            }
                        } else if d == '"' {
                            break;
                        }
                    }
                }
                '/' if chars.peek() == Some(&'/') => {
                    for d in chars.by_ref() {
                        if d == '\n' {
                            code.push('\n');
                            break;
                        }
                    }
                }
                '/' if chars.peek() == Some(&'*') => {
                    chars.next();
                    let mut depth = 1;
                    while depth > 0 {
                        match chars.next() {
                            Some('/') if chars.peek() == Some(&'*') => {
                                chars.next();
                                depth += 1;
                            }
                            Some('*') if chars.peek() == Some(&'/') => {
                                chars.next();
                                depth -= 1;
                            }
                            Some('\n') => code.push('\n'),
                            Some(_) => {}
                            None => break,
                        }
                    }
                }
                _ => code.push(c),
            }
        }
        code
    }

    /// HexInput reads its socket with Darwin.read, which returns whatever
    /// has arrived: FileHandle.read(upToCount:) blocks on a socket until
    /// the whole count has arrived or EOF, so Hex's short lines would never
    /// reach the controller and the commit would get no ack.
    #[test]
    fn hex_input_reads_socket_lines_as_they_arrive() {
        const SWIFT: &str = include_str!("../../app/HexInput/main.swift");
        let code = swift_code(SWIFT);
        assert!(
            !code.contains("read(upToCount:"),
            "main.swift calls FileHandle.read(upToCount:), which waits on a socket for the whole count or EOF"
        );
        assert!(
            code.contains("Darwin.read("),
            "main.swift no longer reads the socket with Darwin.read"
        );
    }

    #[test]
    fn a_client_off_the_protocol_drops_the_connection() {
        let path = test_path("protocol");
        let server = Server::bind_at(&path).unwrap();
        let mut client = UnixStream::connect(&path).unwrap();
        let mut hex = server.accept().unwrap().unwrap();
        hex.send(&message(None)).unwrap();
        client.write_all(b"what\n").unwrap();
        assert!(hex.expect_ack(4, Duration::from_secs(5)).is_err());
    }
}
