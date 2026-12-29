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
//! HexInput is selected only while a session runs, and [`Plan`] decides what
//! surrounds that: a session's end restores the real layout from before the
//! dictation (the last one used when HexInput was selected already), the
//! Quick layout switch chord moves that layout meanwhile, and the pump's
//! [`reconcile`] puts the last real layout back the moment HexInput turns
//! up selected anywhere else (the menu bar, the globe key, macOS restoring
//! it per window, at launch).
//!
//! Nothing here waits on the capture thread: every entry is a channel send
//! or a lock held for an instant, and any failure is inert and silent apart
//! from one log line, leaving the ordinary paste.

mod ipc;
mod session;

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, MutexGuard, OnceLock};

use objc2::MainThreadMarker;

use crate::dictation::audio::DictationAudio;
use crate::layout_switch::next_source;

pub(crate) use ipc::is_hex_input;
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

/// What happens to the person's layout around HexInput, decided purely from
/// what TIS reports: the last real layout they used, and while a session
/// holds HexInput, what its end puts back. [`ipc`] applies each answer on
/// the main thread under the layout lock, taking this only for the instant
/// of the decision, never across a hop to the main thread.
#[derive(Debug, Default, Eq, PartialEq)]
struct Plan {
    /// The last real layout selected outside a session, as the pump read it.
    last_real: Option<String>,
    /// A session holds HexInput: set before it is selected and cleared only
    /// after the restore, so the pump's bounce never fights the session's
    /// own selection.
    holding: bool,
    /// The real layout the session's end restores: the one from before the
    /// dictation, or where the Quick layout switch chord moved it meanwhile.
    target: Option<String>,
    /// Whether the pump read the selection yet. The first read runs without
    /// a change too: at launch, macOS may have HexInput selected already.
    observed: bool,
}

impl Plan {
    /// The real layout to put back when nothing from before is known: the
    /// last one used, else the keyboard layout macOS keeps under the input
    /// method, else the first enabled one. `None` when no real layout is
    /// enabled, and then nothing is ever selected.
    fn fallback(&self, keyboard_layout: Option<&str>, real: &[String]) -> Option<String> {
        for known in [self.last_real.as_deref(), keyboard_layout]
            .into_iter()
            .flatten()
        {
            if real.iter().any(|id| id == known) {
                return Some(known.to_owned());
            }
        }
        real.first().cloned()
    }

    /// A session begins with `current` selected: its end restores that
    /// layout, or the fallback when HexInput is selected already. Holds
    /// from now, before anything is selected.
    fn begin(&mut self, current: Option<&str>, keyboard_layout: Option<&str>, real: &[String]) {
        self.target = match current {
            Some(current) if !is_hex_input(current) => Some(current.to_owned()),
            _ => self.fallback(keyboard_layout, real),
        };
        self.holding = true;
    }

    /// What the session's end puts back with `current` selected: its target
    /// while HexInput is still selected; nothing when the person chose
    /// another source meanwhile.
    fn restoring(
        &self,
        current: Option<&str>,
        keyboard_layout: Option<&str>,
        real: &[String],
    ) -> Option<String> {
        if !current.is_some_and(is_hex_input) {
            return None;
        }
        self.target
            .clone()
            .or_else(|| self.fallback(keyboard_layout, real))
    }

    /// The hold ended: nothing restores until the next session.
    fn released(&mut self) {
        self.holding = false;
        self.target = None;
    }

    /// The pump read `current`: a real layout becomes the last one used;
    /// HexInput gives way to the fallback outside a session and stays in
    /// one. The layout to select now, if any.
    fn selected(
        &mut self,
        current: Option<&str>,
        keyboard_layout: Option<&str>,
        real: &[String],
    ) -> Option<String> {
        match current {
            Some(current) if is_hex_input(current) => {
                self.observed = true;
                (!self.holding)
                    .then(|| self.fallback(keyboard_layout, real))
                    .flatten()
            }
            Some(current) => {
                self.observed = true;
                self.last_real = Some(current.to_owned());
                None
            }
            // TIS itself failed: the launch read is still owed.
            None => None,
        }
    }

    /// The Quick layout switch chord: the next real layout after `current`
    /// to select now; while a session holds HexInput, nothing is selected
    /// and the chord moves what its end restores instead (two presses bring
    /// it back), so the live text goes on.
    fn switched(&mut self, current: Option<&str>, real: &[String]) -> Option<String> {
        if self.holding {
            // With one real layout there is no next one to move to.
            if let Some(next) = next_source(real, self.target.as_deref()) {
                self.target = Some(next);
            }
            return None;
        }
        next_source(real, current)
    }
}

static PLAN: Mutex<Plan> = Mutex::new(Plan {
    last_real: None,
    holding: false,
    target: None,
    observed: false,
});

/// Set when a restore could not select its layout: the pump's next turn
/// reads the selection again, and bounces whatever HexInput left behind.
static RECHECK: AtomicBool = AtomicBool::new(false);

fn plan() -> MutexGuard<'static, Plan> {
    PLAN.lock().unwrap_or_else(|error| error.into_inner())
}

/// The pump's read of the selection, on the main thread: after every change
/// (`changed`) and once at launch. HexInput selected outside a session —
/// from the menu bar, the globe key, macOS restoring it per window — gives
/// way at once to the last real layout; nothing happens while the lab is off
/// or no real layout is enabled. Nothing polls: the pump reads only when a
/// change was announced, at launch, or after a restore that did not land.
pub(crate) fn reconcile(_mtm: MainThreadMarker, changed: bool) {
    if !crate::labs::live_typing() {
        return;
    }
    let recheck = RECHECK.swap(false, Ordering::AcqRel);
    if !(changed || recheck || !plan().observed) {
        return;
    }
    ipc::bounce();
}

/// What the Quick layout switch chord selects now: the next real layout
/// after `current`, or `None` while a session holds HexInput — the live text
/// goes on, and the chord moved the layout the session's end restores.
pub(crate) fn switched(current: Option<&str>, real: &[String]) -> Option<String> {
    plan().switched(current, real)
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

    const HEX: &str = "anomaly.inputmethod.Hex.dictation";
    const HEX_TEST: &str = "anomaly.inputmethod.HexTest.dictation";
    const RUSSIAN: &str = "com.apple.keylayout.Russian";
    const US: &str = "com.apple.keylayout.US";
    const POLISH: &str = "com.apple.keylayout.Polish";

    fn real(ids: &[&str]) -> Vec<String> {
        ids.iter().map(|id| (*id).to_owned()).collect()
    }

    #[test]
    fn both_builds_modes_and_components_are_hex_input_and_no_layout_is() {
        for id in [
            "anomaly.inputmethod.Hex",
            HEX,
            "anomaly.inputmethod.HexTest",
            HEX_TEST,
        ] {
            assert!(is_hex_input(id), "{id} is Hex's input method");
        }
        for id in [RUSSIAN, US, "anomaly.hex", "anomaly.inputmethod.Hexagon"] {
            assert!(!is_hex_input(id), "{id} is not Hex's input method");
        }
    }

    #[test]
    fn a_session_over_a_real_layout_restores_that_layout() {
        let real = real(&[RUSSIAN, US]);
        let mut plan = Plan::default();
        plan.begin(Some(RUSSIAN), Some(US), &real);
        assert!(plan.holding, "the hold is set as the session begins");
        assert_eq!(plan.restoring(Some(HEX), None, &real), Some(RUSSIAN.into()));
    }

    #[test]
    fn a_session_over_hex_input_restores_the_last_real_layout_used() {
        let real = real(&[RUSSIAN, US]);
        let mut plan = Plan {
            last_real: Some(US.into()),
            ..Plan::default()
        };
        plan.begin(Some(HEX), Some(RUSSIAN), &real);
        assert_eq!(plan.target.as_deref(), Some(US), "the last one used wins");
    }

    #[test]
    fn a_session_over_hex_input_without_a_known_layout_restores_the_keyboard_layout_under_it() {
        let real = real(&[RUSSIAN, US]);
        let mut plan = Plan::default();
        plan.begin(Some(HEX_TEST), Some(US), &real);
        assert_eq!(
            plan.target.as_deref(),
            Some(US),
            "the layout macOS keeps under the input method is the one in use"
        );
    }

    #[test]
    fn a_disabled_last_layout_falls_through_to_the_keyboard_layout_and_then_the_first() {
        let real = real(&[RUSSIAN, US]);
        let mut plan = Plan {
            last_real: Some(POLISH.into()),
            ..Plan::default()
        };
        plan.begin(Some(HEX), Some(US), &real);
        assert_eq!(
            plan.target.as_deref(),
            Some(US),
            "a disabled layout is skipped"
        );

        plan.begin(Some(HEX), Some(POLISH), &real);
        assert_eq!(
            plan.target.as_deref(),
            Some(RUSSIAN),
            "with nothing known, the first enabled real layout"
        );
    }

    #[test]
    fn a_session_without_any_real_layout_restores_nothing() {
        let mut plan = Plan::default();
        plan.begin(Some(HEX), Some(RUSSIAN), &[]);
        assert_eq!(plan.target, None);
        assert_eq!(plan.restoring(Some(HEX), Some(RUSSIAN), &[]), None);
        assert!(plan.holding, "the hold is set regardless");
    }

    #[test]
    fn a_person_who_chose_another_source_meanwhile_keeps_it() {
        let real = real(&[RUSSIAN, US]);
        let mut plan = Plan::default();
        plan.begin(Some(RUSSIAN), None, &real);
        assert_eq!(
            plan.restoring(Some(US), None, &real),
            None,
            "HexInput is no longer selected: nothing is put back"
        );
        assert_eq!(plan.restoring(None, None, &real), None);
    }

    #[test]
    fn a_release_ends_the_hold_and_its_target() {
        let real = real(&[RUSSIAN, US]);
        let mut plan = Plan::default();
        plan.begin(Some(RUSSIAN), None, &real);
        plan.released();
        assert!(!plan.holding);
        assert_eq!(plan.target, None);
    }

    #[test]
    fn hex_input_selected_outside_a_session_bounces_to_the_last_real_layout() {
        let real = real(&[RUSSIAN, US]);
        let mut plan = Plan {
            last_real: Some(US.into()),
            ..Plan::default()
        };
        assert_eq!(
            plan.selected(Some(HEX), Some(RUSSIAN), &real),
            Some(US.into()),
            "outside a session, HexInput gives way at once"
        );
        assert!(plan.observed, "the first read happened");
        assert_eq!(plan.last_real.as_deref(), Some(US), "unchanged by HexInput");
    }

    #[test]
    fn hex_input_selected_outside_a_session_without_a_last_layout_bounces_by_the_fallback() {
        let real = real(&[RUSSIAN, US]);
        let mut plan = Plan::default();
        assert_eq!(
            plan.selected(Some(HEX), Some(US), &real),
            Some(US.into()),
            "the keyboard layout under it"
        );
        let mut plan = Plan::default();
        assert_eq!(
            plan.selected(Some(HEX), None, &real),
            Some(RUSSIAN.into()),
            "else the first enabled real layout"
        );
    }

    #[test]
    fn hex_input_selected_inside_a_session_stays() {
        let real = real(&[RUSSIAN, US]);
        let mut plan = Plan {
            last_real: Some(US.into()),
            ..Plan::default()
        };
        plan.begin(Some(HEX), None, &real);
        assert_eq!(
            plan.selected(Some(HEX), None, &real),
            None,
            "no bounce during a session: the live text goes on"
        );
        assert_eq!(plan.last_real.as_deref(), Some(US));
    }

    #[test]
    fn hex_input_selected_with_no_real_layout_does_nothing() {
        let mut plan = Plan::default();
        assert_eq!(plan.selected(Some(HEX), Some(RUSSIAN), &[]), None);
        assert_eq!(plan.selected(Some(HEX), None, &[]), None);
    }

    #[test]
    fn a_real_layout_selected_becomes_the_last_one_used_and_selects_nothing() {
        let real = real(&[RUSSIAN, US]);
        let mut plan = Plan::default();
        assert_eq!(plan.selected(Some(RUSSIAN), None, &real), None);
        assert_eq!(plan.last_real.as_deref(), Some(RUSSIAN));
        assert_eq!(plan.selected(Some(US), None, &real), None);
        assert_eq!(plan.last_real.as_deref(), Some(US));
        assert_eq!(
            plan.selected(None, None, &real),
            None,
            "TIS failing changes nothing"
        );
        assert_eq!(plan.last_real.as_deref(), Some(US));
        let mut unread = Plan::default();
        assert_eq!(unread.selected(None, None, &real), None);
        assert!(
            !unread.observed,
            "a failed read is no launch read: the next turn reads again"
        );
    }

    #[test]
    fn the_chord_outside_a_session_selects_the_next_real_layout() {
        let real = real(&[RUSSIAN, US]);
        let mut plan = Plan::default();
        assert_eq!(plan.switched(Some(RUSSIAN), &real), Some(US.into()));
        assert_eq!(plan.switched(Some(US), &real), Some(RUSSIAN.into()));
        assert_eq!(plan.switched(Some(HEX), &real), Some(RUSSIAN.into()));
        assert_eq!(plan.switched(Some(RUSSIAN), &[RUSSIAN.into()]), None);
    }

    #[test]
    fn the_chord_during_a_session_moves_the_restore_layout_and_selects_nothing() {
        let real = real(&[RUSSIAN, US]);
        let mut plan = Plan::default();
        plan.begin(Some(RUSSIAN), None, &real);
        assert_eq!(
            plan.switched(Some(HEX), &real),
            None,
            "once: HexInput stays selected, the live text goes on"
        );
        assert_eq!(
            plan.target.as_deref(),
            Some(US),
            "and US is what the end restores"
        );
        assert!(plan.holding);
        assert_eq!(plan.switched(Some(HEX), &real), None, "twice");
        assert_eq!(plan.target.as_deref(), Some(RUSSIAN), "back to the first");
        assert_eq!(plan.restoring(Some(HEX), None, &real), Some(RUSSIAN.into()));
    }

    #[test]
    fn the_chord_during_a_session_with_one_real_layout_moves_nothing() {
        let one = real(&[RUSSIAN]);
        let mut plan = Plan::default();
        plan.begin(Some(RUSSIAN), None, &one);
        assert_eq!(plan.switched(Some(HEX), &one), None);
        assert_eq!(plan.target.as_deref(), Some(RUSSIAN));
    }
}
