//! Live typing's channel to the HexInput input method: a user-only Unix
//! socket in Hex's data folder plus the TIS calls that surround a session.
//! A connection counts only after its peer proves it is HexInput — the
//! executable it runs and the code signature it carries both match — so
//! nothing else receives text or answers for it. Everything here runs on the
//! live-typing owner thread — with the Text Input Sources calls dispatched
//! onto the main thread macOS requires them on ([`tis::on_main`]) — and is
//! bounded: reads and writes carry deadlines, and a peer that breaks the
//! protocol drops the connection, so the next dictation pastes normally.

#[cfg(not(test))]
use std::ffi::c_void;
use std::io::{self, BufRead, BufReader, Write};
use std::os::unix::fs::PermissionsExt;
use std::os::unix::net::{UnixListener, UnixStream};
use std::path::{Path, PathBuf};
#[cfg(not(test))]
use std::ptr;
use std::time::Duration;

use serde::{Deserialize, Serialize};

#[cfg(not(test))]
use super::tis::Owned;
use super::tis::{self, Source};

/// HexInput's bundle identifier, which is also its TIS component ID and the
/// identity its code is signed with. macOS lists an input method under System
/// Settings › Keyboard › Input Sources only under an ID with an
/// `.inputmethod.` component: under the earlier `anomaly.hex.input` it
/// registered (TISRegisterInputSource returned noErr) yet never appeared in
/// any language. `app/HexInput/Info.plist` carries the same ID, and the test
/// `the_identities_match_the_plist_and_the_build_script` keeps them equal.
pub(super) const BUNDLE_ID: &str = "anomaly.inputmethod.Hex";
/// The test build's bundle, installed beside the released one.
const TEST_BUNDLE_ID: &str = "anomaly.inputmethod.HexTest";
/// The two input modes inside each bundle, the component ID plus `.ru` and
/// `.en`, so each keeps the `.inputmethod.` component macOS lists it under.
/// The input source list is built from a bundle's modes, never from the
/// component itself, so these, not the bundle IDs, are what the person adds
/// and what Hex finds and selects: Russian before English.
const RU_MODE_ID: &str = "anomaly.inputmethod.Hex.ru";
const EN_MODE_ID: &str = "anomaly.inputmethod.Hex.en";
const TEST_RU_MODE_ID: &str = "anomaly.inputmethod.HexTest.ru";
const TEST_EN_MODE_ID: &str = "anomaly.inputmethod.HexTest.en";

/// This build's two input modes as TIS input source IDs, Russian first.
pub(crate) fn mode_ids() -> [&'static str; 2] {
    if crate::app_paths::is_macos_test_build() {
        [TEST_RU_MODE_ID, TEST_EN_MODE_ID]
    } else {
        [RU_MODE_ID, EN_MODE_ID]
    }
}

/// Whether `id` names Hex's own input method: either build's component, one
/// of its modes (the component ID plus `.` and the mode: `.ru`, `.en`, the
/// retired `.dictation`), its private keyboard layouts (`.keylayout.`), or
/// the IDs it shipped under before the rename. A mode is one of the person's
/// keyboards, a legitimate thing to have selected; a real layout is any
/// enabled source this leaves alone.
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

/// A CoreFoundation object reference, opaque here.
#[cfg(not(test))]
type Ref = *const c_void;

/// Selects the enabled keyboard source `id`
/// ([`crate::keyboard_input_sources::select`]), here on the main thread the
/// caller is on.
fn select_layout(id: &str) -> bool {
    objc2::MainThreadMarker::new().is_some_and(|mtm| crate::keyboard_input_sources::select(mtm, id))
}

/// Hex's enabled input modes, as TIS lists them, in the order Hex prefers
/// them: Russian before English. The caller holds the lock on the main
/// thread.
fn enabled_modes() -> Vec<Source> {
    let wanted = mode_ids();
    let mut modes: Vec<Source> = tis::sources(false)
        .into_iter()
        .filter(|source| source.select_capable() && wanted.contains(&source.id.as_str()))
        .collect();
    modes.sort_by_key(|source| wanted.iter().position(|id| *id == source.id));
    modes
}

/// Why a session could not take a Hex mode.
#[derive(Debug, Eq, PartialEq)]
pub(super) enum NoMode {
    /// The person has none of Hex's modes enabled yet.
    NotEnabled,
    /// macOS refused to select the mode.
    Refused,
}

/// Starts a session on whatever is selected, on the main thread under the
/// layout lock. A Hex mode selected already is kept as it is: nothing is
/// selected and its end restores nothing — the session just talks to
/// HexInput. A real layout selected is displaced by the Hex mode of its
/// language (the first enabled one for a language Hex has no mode for), and
/// the hold's end puts the layout back ([`super::Plan`]). `Err` when no
/// mode is enabled or macOS refuses the switch.
pub(super) fn begin_session() -> Result<Hold, NoMode> {
    tis::on_main(|| {
        let mut plan = super::plan();
        let current = tis::current();
        if current
            .as_ref()
            .is_some_and(|source| is_hex_input(&source.id))
        {
            // Already one of Hex's keyboards: the person's own choice, kept.
            plan.begin(None);
            return Ok(Hold);
        }
        let modes = enabled_modes();
        let Some(mode) = current
            .as_ref()
            .and_then(|source| {
                super::Plan::same_language_mode(&source.languages(), &modes, |mode: &Source| {
                    mode.languages()
                })
            })
            .or_else(|| modes.first())
        else {
            return Err(NoMode::NotEnabled);
        };
        plan.begin(current.as_ref().map(|source| source.id.as_str()));
        if mode.select() {
            Ok(Hold)
        } else {
            plan.released();
            Err(NoMode::Refused)
        }
    })
}

/// A session's hold on a Hex mode, taken by [`begin_session`] and ended by
/// [`Hold::restore`], which puts the real layout back.
pub(super) struct Hold;

impl Hold {
    /// Ends the hold: with a Hex mode still selected and a real layout from
    /// before the dictation to put back, that layout goes back — never over
    /// a source the person chose meanwhile, and nothing at all when the
    /// session began on a Hex mode. The hold ends only after that, so the
    /// pump, which the restore's own change wakes, never fights it.
    pub(super) fn restore(&self) {
        tis::on_main(|| {
            let mut plan = super::plan();
            let current = tis::current();
            if let Some(layout) = plan.restoring(current.as_ref().map(|source| source.id.as_str()))
            {
                select_layout(&layout);
            }
            plan.released();
        });
    }
}

/// Whether at least one of Hex's modes is enabled, for the Labs card and
/// `hex labs`. Read under the layout lock on the main thread; never selects
/// or starts anything.
pub(super) fn any_mode_enabled() -> bool {
    tis::on_main(|| !enabled_modes().is_empty())
}

/// Whether a password field or the login window holds the keyboard, so an
/// input method could never show text. Dictations paste normally then.
pub(super) fn secure_input_active() -> bool {
    tis::secure_input_active()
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
            "/Applications/Hex.app/Contents/HexInput",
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
        assert!(!is_hex_input_identifier(RU_MODE_ID));
        assert!(!is_hex_input_identifier("anomaly.hex"));
        assert!(!is_hex_input_identifier("anomaly.inputmethod.Hex.evil"));
    }

    #[test]
    fn both_builds_modes_components_and_private_layouts_are_hex_input_and_no_layout_is() {
        let test_layout = format!("{TEST_BUNDLE_ID}.keylayout.en");
        for id in [
            BUNDLE_ID,
            RU_MODE_ID,
            EN_MODE_ID,
            TEST_BUNDLE_ID,
            TEST_RU_MODE_ID,
            TEST_EN_MODE_ID,
            "anomaly.inputmethod.Hex.dictation",
            "anomaly.inputmethod.Hex.keylayout.ru",
            test_layout.as_str(),
        ] {
            assert!(is_hex_input(id), "{id} is Hex's input method");
        }
        for id in [
            "com.apple.keylayout.Russian",
            "com.apple.keylayout.ABC",
            "org.sil.ukelele.keyboardlayout.stratamarkdownlayout050.russian—stratamarkdown",
            "anomaly.hex",
            "anomaly.inputmethod.Hexagon",
            "anomaly.inputmethod.Hexagon.ru",
        ] {
            assert!(!is_hex_input(id), "{id} is not Hex's input method");
        }
        assert_eq!(mode_ids(), [RU_MODE_ID, EN_MODE_ID]);
    }

    /// The `<string>` that follows the first `<key>{key}</key>` in `text`.
    fn plist_string<'a>(key: &str, text: &'a str) -> &'a str {
        text.split_once(&format!("<key>{key}</key>"))
            .and_then(|(_, rest)| rest.split_once("<string>"))
            .and_then(|(_, rest)| rest.split_once("</string>"))
            .map(|(value, _)| value)
            .unwrap_or_else(|| panic!("no <string> follows <key>{key}</key>"))
    }

    /// Whether the `<true/>` (or `<false/>`) that follows `<key>{key}</key>`
    /// in `text` is true; panics when another element follows.
    fn plist_bool(key: &str, text: &str) -> bool {
        let after = text
            .split_once(&format!("<key>{key}</key>"))
            .map(|(_, rest)| rest.trim_start())
            .unwrap_or_else(|| panic!("no <key>{key}</key>"));
        if after.starts_with("<true/>") {
            true
        } else if after.starts_with("<false/>") {
            false
        } else {
            panic!("neither <true/> nor <false/> follows <key>{key}</key>")
        }
    }

    /// The `<dict>` that follows `<key>{key}</key>` in `text`, up to its
    /// closing tag.
    fn plist_dict<'a>(key: &str, text: &'a str) -> &'a str {
        text.split_once(&format!("<key>{key}</key>"))
            .and_then(|(_, rest)| rest.split_once("<dict>"))
            .and_then(|(_, rest)| rest.split_once("</dict>"))
            .map(|(within, _)| within)
            .unwrap_or_else(|| panic!("no <dict> follows <key>{key}</key>"))
    }

    /// The identities the code carries are the ones the bundle, its localized
    /// names, and its build script name, and every one of them keeps the
    /// `.inputmethod.` component macOS lists an input method under.
    #[test]
    fn the_identities_match_the_plist_and_the_build_script() {
        const PLIST: &str = include_str!("../../app/HexInput/Info.plist");
        const SCRIPT: &str = include_str!("../../scripts/build-hex-input.sh");
        const SWIFT: &str = include_str!("../../app/HexInput/main.swift");
        const NAMES: [(&str, &str); 2] = [
            (
                "en",
                include_str!("../../app/HexInput/en.lproj/InfoPlist.strings"),
            ),
            (
                "ru",
                include_str!("../../app/HexInput/ru.lproj/InfoPlist.strings"),
            ),
        ];
        fn bundled(name: &str) -> String {
            std::fs::read_to_string(format!(
                "{}/app/HexInput/layouts/{name}",
                env!("CARGO_MANIFEST_DIR")
            ))
            .unwrap_or_else(|error| panic!("app/HexInput/layouts/{name}: {error}"))
        }

        for id in [
            BUNDLE_ID,
            TEST_BUNDLE_ID,
            RU_MODE_ID,
            EN_MODE_ID,
            TEST_RU_MODE_ID,
            TEST_EN_MODE_ID,
        ] {
            assert!(
                id.contains(".inputmethod."),
                "{id} lacks the .inputmethod. component macOS lists an input method under"
            );
        }
        assert_eq!(RU_MODE_ID, format!("{BUNDLE_ID}.ru"));
        assert_eq!(EN_MODE_ID, format!("{BUNDLE_ID}.en"));
        assert_eq!(TEST_RU_MODE_ID, format!("{TEST_BUNDLE_ID}.ru"));
        assert_eq!(TEST_EN_MODE_ID, format!("{TEST_BUNDLE_ID}.en"));

        // The shipping plist: the component and the connection, with what
        // lets macOS's own Caps Lock switching apply — on the component and
        // on both modes.
        assert_eq!(plist_string("CFBundleIdentifier", PLIST), BUNDLE_ID);
        assert_eq!(plist_string("tsInputSourceID", PLIST), BUNDLE_ID);
        assert_eq!(plist_string("TISIntendedLanguage", PLIST), "ru");
        assert_eq!(
            plist_string("InputMethodConnectionName", PLIST),
            format!("{BUNDLE_ID}_Connection")
        );
        assert!(plist_bool("TICapsLockLanguageSwitchCapable", PLIST));
        for (mode, language, script, repertoire, icon) in [
            (RU_MODE_ID, "ru", "smCyrillic", "Cyrl", "HexRussian.icns"),
            (EN_MODE_ID, "en", "smRoman", "Latn", "HexEnglish.icns"),
        ] {
            let dict = PLIST
                .split_once(&format!("<key>{mode}</key>"))
                .and_then(|(_, rest)| rest.split_once("</dict>"))
                .map(|(dict, _)| dict)
                .unwrap_or_else(|| panic!("the mode {mode} in tsInputModeListKey"));
            assert_eq!(plist_string("TISInputSourceID", dict), mode);
            assert_eq!(plist_string("TISIntendedLanguage", dict), language);
            assert_eq!(plist_string("tsInputModeScriptKey", dict), script);
            assert_eq!(
                plist_string("tsInputModeCharacterRepertoireKey", dict),
                repertoire
            );
            assert_eq!(plist_string("tsInputModeMenuIconFileKey", dict), icon);
            assert_eq!(plist_string("tsInputModePaletteIconFileKey", dict), icon);
            assert_eq!(
                plist_string("tsInputModeAlternateMenuIconFileKey", dict),
                icon
            );
            assert!(plist_bool("TICapsLockLanguageSwitchCapable", dict));
            assert!(plist_bool("tsInputModeIsVisibleKey", dict));
            assert!(!plist_bool("tsInputModeDefaultStateKey", dict));
            assert!(plist_bool("tsInputModePrimaryInScriptKey", dict));
            assert!(
                dict.contains(&format!("<string>{repertoire}</string>")),
                "the {language} mode does not type {repertoire}"
            );
        }
        // The icons are colour images, never templates.
        assert!(
            !PLIST.contains("TISIconIsTemplate"),
            "the icons must stay in colour"
        );
        let visible = PLIST
            .split_once("<key>tsVisibleInputModeOrderedArrayKey</key>")
            .and_then(|(_, rest)| rest.split_once("</array>"))
            .map(|(array, _)| array)
            .expect("the visible-mode list");
        let visible: Vec<&str> = visible
            .split("<string>")
            .skip(1)
            .filter_map(|rest| rest.split_once("</string>").map(|(id, _)| id))
            .collect();
        assert_eq!(
            visible,
            [RU_MODE_ID, EN_MODE_ID],
            "both modes are visible, Russian first"
        );

        // The private layouts the modes type with: declared, invisible, and
        // named after the files main.swift asks the client for.
        for (name, language, layout_id) in [
            ("HexRussian", "ru", format!("{BUNDLE_ID}.keylayout.ru")),
            ("HexEnglish", "en", format!("{BUNDLE_ID}.keylayout.en")),
        ] {
            let dict = plist_dict(&format!("KLInfo_{name}"), PLIST);
            assert_eq!(plist_string("TISInputSourceID", dict), layout_id);
            assert_eq!(plist_string("TISIntendedLanguage", dict), language);
            assert!(plist_bool("TSMInvisibleKey", dict));
            assert!(
                bundled(&format!("{name}.keylayout")).contains(&format!("name=\"{name}\"")),
                "{name}.keylayout does not name its keyboard {name}"
            );
            assert!(
                std::path::Path::new(&format!(
                    "{}/app/HexInput/layouts/{name}.icns",
                    env!("CARGO_MANIFEST_DIR")
                ))
                .is_file(),
                "{name}.icns is missing"
            );
        }

        // Both languages name the component and the bundle "Hex", and each
        // mode as macOS lists it under its language.
        for (language, names) in NAMES {
            for key in [BUNDLE_ID, "CFBundleName", "CFBundleDisplayName"] {
                assert!(
                    names.contains(&format!("\"{key}\" = \"Hex\";")),
                    "{language}.lproj does not name {key} Hex"
                );
            }
            let (russian, english) = if language == "ru" {
                ("Hex — Русский", "Hex — Английский")
            } else {
                ("Hex — Russian", "Hex — English")
            };
            assert!(
                names.contains(&format!("\"{RU_MODE_ID}\" = \"{russian}\";")),
                "{language}.lproj does not name the Russian mode"
            );
            assert!(
                names.contains(&format!("\"{EN_MODE_ID}\" = \"{english}\";")),
                "{language}.lproj does not name the English mode"
            );
        }

        // The test build: the script renames the shipping component once and
        // derives the modes, the layouts, and the connection from it, and
        // HexInput picks its socket folder by the same ID.
        assert!(SCRIPT.contains(&format!("bundle_id={TEST_BUNDLE_ID}")));
        assert!(SCRIPT.contains("mode_ru=\"$bundle_id.ru\""));
        assert!(SCRIPT.contains("mode_en=\"$bundle_id.en\""));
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

    /// Keys are an ordinary layout's: every event passes through, and each
    /// mode hands the client the bundle's own layout, falling back to an
    /// installed one only when the bundle lacks it.
    #[test]
    fn hex_input_passes_keys_through_and_overrides_with_its_own_layouts() {
        const SWIFT: &str = include_str!("../../app/HexInput/main.swift");
        let code = swift_code(SWIFT);
        assert!(
            code.contains(
                "override func handle(_ event: NSEvent!, client sender: Any!) -> Bool {\n        false\n    }"
            ),
            "handle(_:client:) must return false so every key reaches the field"
        );
        assert!(code.contains("overrideKeyboard(withKeyboardNamed: name)"));
        assert!(
            code.contains("kTextServiceInputModePropertyTag"),
            "the mode change is watched"
        );
        assert!(
            code.contains("override func activateServer(")
                && code.contains("overrideKeyboard(forMode:"),
            "the override is asked for on activation and on every mode change"
        );
        assert!(code.contains(
            "static let russian = HexKeyboard(layout: \"HexRussian\", fallback: \"com.apple.keylayout.Russian\")"
        ));
        assert!(code.contains(
            "static let english = HexKeyboard(layout: \"HexEnglish\", fallback: \"com.apple.keylayout.ABC\")"
        ));
        assert!(
            code.contains("HexLayouts.carries(keyboard.layout)"),
            "the bundle is checked before the client is asked"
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
