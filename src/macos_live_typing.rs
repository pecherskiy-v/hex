//! Labs' Live typing on macOS: a dictation's provisional words sit in the
//! focused text field as marked text from Hex's own input method, underlined
//! and replaced on each update, and its final text is committed there
//! instead of pasted. The input method itself is `HexInput.app`, shipped in
//! Hex.app and installed into `~/Library/Input Methods`; [`session`] and
//! [`ipc`] hold its owner thread and socket, and this file is the capture
//! lifecycle the listener drives:
//!
//! * [`capture_started`] when a shortcut or control capture starts, which
//!   holds the demand that makes its stream publish partials;
//! * [`begin`] at the hold threshold (or the Toggle press), the same `due`
//!   rule the Linux listener applies, which starts the session and takes
//!   the keyboard;
//! * [`preedit`] from the audio owner as partial text lands;
//! * [`take_session`] when a finished capture's transcript is submitted
//!   (its job commits or cancels it), and [`cancel`] everywhere a capture
//!   ends without one.
//!
//! Nothing here waits on the capture thread: every entry is a channel send
//! or a lock held for an instant, and any failure is inert and silent apart
//! from one log line, leaving the ordinary paste.

mod ipc;
mod session;

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};

use crate::dictation::audio::DictationAudio;

pub(crate) use session::Session;

/// One capture's Live typing: the demand that publishes its partials, and
/// the input-method session once the capture is due.
struct CaptureTyping {
    session: Option<Session>,
    /// Keeps the dictation stream publishing its text without the HUD
    /// plate. Taken at the press, before the stream can open, so the engine
    /// never starts a stream that owes no partials.
    _demand: crate::dictation::live_text::TypingDemand,
}

/// The capture now recording, if Live typing is on for it. Guarded for the
/// listener, the audio owner's preedit gate, and the worker that takes the
/// session at submission.
static ACTIVE: Mutex<Option<CaptureTyping>> = Mutex::new(None);

/// The one owner thread, started by the first capture that may type. `None`
/// while the lab is off, so an ordinary Hex never pays for Live typing.
static OWNER: OnceLock<Arc<session::LiveTyping>> = OnceLock::new();

/// Whether the audio owner should forward partial text: a plain atomic so
/// its chunk path never locks while the lab is off or nothing records.
static WANTS_PARTIALS: AtomicBool = AtomicBool::new(false);

/// The Linux listener's rule, mirrored: a real capture types when the press
/// was a deliberate Toggle or the capture has crossed its hold threshold.
fn due(recording: bool, intentional: bool, toggle: bool) -> bool {
    recording && (toggle || intentional)
}

/// Whether this Hex can find its input method installed and enabled, for
/// the Labs card and `hex labs`. Never starts it.
pub(crate) fn input_method_enabled() -> bool {
    ipc::input_method_enabled()
}

/// A shortcut or control capture started: hold the demand that publishes
/// its partial text, so the stream opens owing them whether the session
/// begins at this press or at the hold threshold.
pub(crate) fn capture_started() {
    let mut active = lock();
    if !crate::labs::live_typing() {
        if active.is_some() {
            *active = None;
            WANTS_PARTIALS.store(false, Ordering::Release);
        }
        return;
    }
    if active.is_none() {
        *active = Some(CaptureTyping {
            session: None,
            _demand: crate::dictation::live_text::typing_demand(),
        });
        WANTS_PARTIALS.store(true, Ordering::Release);
    }
}

/// Starts Live typing at the hold threshold (or the Toggle press), before
/// the stream opens so the engine sees the demand. It does not wait for a
/// connection: an absent input method still commits its final text through
/// the fallback paste. Short taps and chords never get here, so they never
/// take the keyboard.
pub(crate) fn begin(dictation: &DictationAudio, toggle: bool, intentional: bool) {
    let mut active = lock();
    let Some(typing) = active.as_mut() else {
        return;
    };
    if typing.session.is_some()
        || !due(dictation.is_recording(), intentional, toggle)
        || !owner().is_accepting()
    {
        return;
    }
    let mut session = Session::new(owner(), dictation.capture_generation());
    session.start();
    typing.session = Some(session);
}

/// The newest partial text, from the audio owner as it lands. Never blocks:
/// a full queue or an inert owner drops the preedit, not the audio.
pub(crate) fn preedit(stable: &str, tentative: &str) {
    if !WANTS_PARTIALS.load(Ordering::Acquire) {
        return;
    }
    if let Some(typing) = lock().as_ref()
        && let Some(session) = &typing.session
    {
        session.preedit(stable, tentative);
    }
}

/// Whether the audio owner should forward partial text.
pub(crate) fn wants_partials() -> bool {
    WANTS_PARTIALS.load(Ordering::Acquire)
}

/// Ends the capture's Live typing without committing anything, and drops
/// the demand. Every ending that submits no transcript calls this; the
/// session guard clears the preedit.
pub(crate) fn cancel() {
    let mut active = lock();
    *active = None;
    WANTS_PARTIALS.store(false, Ordering::Release);
}

/// Takes the capture's session for the job its transcript belongs to: the
/// job commits the final text through it, or cancels it when it pastes.
pub(crate) fn take_session() -> Option<Session> {
    let mut active = lock();
    WANTS_PARTIALS.store(false, Ordering::Release);
    active.take().and_then(|typing| typing.session)
}

fn lock() -> std::sync::MutexGuard<'static, Option<CaptureTyping>> {
    ACTIVE.lock().unwrap_or_else(|error| error.into_inner())
}

/// The owner thread, started by the first session that may need it.
fn owner() -> Arc<session::LiveTyping> {
    OWNER.get_or_init(session::LiveTyping::start).clone()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_a_real_capture_that_was_deliberate_types() {
        assert!(due(true, true, false), "the hold threshold was crossed");
        assert!(due(true, false, true), "the Toggle press was deliberate");
        assert!(!due(true, false, false), "a short tap never types");
        assert!(!due(false, true, true), "nothing records");
    }
}
