//! Live typing's channel to the HexInput input method: a user-only Unix
//! socket in Hex's data folder plus the TIS calls that select HexInput while
//! a capture records. Everything here runs on the live-typing owner thread
//! and is bounded: reads and writes carry deadlines, and a peer that breaks
//! the protocol drops the connection, so the next dictation pastes normally.

use std::ffi::c_void;
use std::io::{self, BufRead, BufReader, Write};
use std::os::unix::fs::PermissionsExt;
use std::os::unix::net::{UnixListener, UnixStream};
use std::path::{Path, PathBuf};
use std::ptr;
use std::sync::MutexGuard;
use std::time::Duration;

use serde::{Deserialize, Serialize};

/// The input method's TIS input source ID: the shipping bundle's, or the
/// test build's.
pub(super) fn input_source_id() -> &'static str {
    if crate::app_paths::is_macos_test_build() {
        "anomaly.hex.test.input"
    } else {
        "anomaly.hex.input"
    }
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

    /// Takes a waiting HexInput connection, if one queued. Never blocks: the
    /// owner thread polls this as it handles each command.
    pub(super) fn accept(&self) -> io::Result<Option<Connection>> {
        self.listener.set_nonblocking(true)?;
        match self.listener.accept() {
            Ok((stream, _)) => {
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
    // SAFETY: reads a global HIToolbox flag.
    unsafe { IsSecureEventInputEnabled() != 0 }
}

/// The one TIS lock every layout lookup takes, so the owner thread never
/// races the main thread's own TIS calls.
fn layout_access() -> MutexGuard<'static, ()> {
    crate::keyboard::layout_access()
}

/// HexInput's input source, when it is installed and enabled. The caller
/// selects it; the return keeps the source alive to restore later.
pub(super) struct InputSource(Ref);

impl InputSource {
    /// Finds enabled, selectable HexInput. `None` until the person adds it
    /// in System Settings, or when TIS itself fails.
    pub(super) fn find() -> Option<Self> {
        // SAFETY: TIS calls under the shared layout lock; the array retains
        // its source objects and is released here.
        unsafe {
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
                if string_property(source, kTISPropertyInputSourceID).as_deref() == Some(wanted) {
                    CFRetain(source);
                    return Some(Self(source));
                }
            }
            None
        }
    }

    /// Selects HexInput, returning what was selected before so it can be
    /// restored. `None` when macOS refuses the switch.
    pub(super) fn select(&self) -> Option<Selected> {
        // SAFETY: TIS calls under the shared layout lock; both refs are +1.
        unsafe {
            let _access = layout_access();
            let previous = TISCopyCurrentKeyboardInputSource();
            if previous.is_null() || TISSelectInputSource(self.0) != 0 {
                if !previous.is_null() {
                    CFRelease(previous);
                }
                return None;
            }
            Some(Selected(previous))
        }
    }
}

/// The input source selected before HexInput, restored when the capture
/// ends. It stays retained until then, so it outlives any TIS cache.
pub(super) struct Selected(Ref);

impl Selected {
    /// Puts this source back, but only when HexInput is still selected: a
    /// person who switched keyboards mid-dictation keeps their choice.
    pub(super) fn restore(&self) {
        // SAFETY: TIS calls under the shared layout lock; the copy is +1.
        unsafe {
            let _access = layout_access();
            let current = Owned(TISCopyCurrentKeyboardInputSource());
            if current.0.is_null() {
                return;
            }
            let still_hex_input = string_property(current.0, kTISPropertyInputSourceID)
                .as_deref()
                .is_some_and(|id| id == input_source_id());
            if still_hex_input {
                let _ = TISSelectInputSource(self.0);
            }
        }
    }
}

impl Drop for Selected {
    fn drop(&mut self) {
        if !self.0.is_null() {
            // SAFETY: the +1 reference taken by `select`.
            unsafe { CFRelease(self.0) };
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
