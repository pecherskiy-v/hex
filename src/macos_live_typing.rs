//! Labs' Live typing on macOS: a dictation's provisional words sit in the
//! focused text field as marked text from Hex's own input method, underlined
//! and replaced on each update, and its final text is committed there
//! instead of pasted. The input method itself is `HexInput.app`, shipped in
//! Hex.app and installed into `~/Library/Input Methods` as two of the
//! person's keyboards, "Hex — Русский" and "Hex — Английский" ([`setup`]
//! does that when asked); [`session`] and [`ipc`] hold its owner thread and
//! socket, [`tis`] the Text Input Sources calls, and this file is the
//! capture lifecycle the listener drives:
//!
//! * [`capture_started`] when a shortcut or control capture starts, which
//!   holds the demand that makes its stream publish partials;
//! * [`begin`] at the hold threshold (or the Toggle press), the same `due`
//!   rule the Linux listener applies, which starts the session;
//! * [`preedit`] from the audio owner as partial text lands;
//! * [`take_session`] when a finished capture's transcript is submitted
//!   (its job commits or cancels it), and [`cancel`] everywhere a capture
//!   ends without one.
//!
//! Around a session, [`Plan`] decides what happens to the selection: with
//! one of Hex's modes selected the session selects nothing and restores
//! nothing, it just talks to HexInput — a Hex mode is one of the person's
//! keyboards, wherever it was picked; with a real layout selected and Hex's
//! modes enabled, the session selects the mode of that layout's language and
//! the end puts the layout back. The Quick layout switch chord
//! ([`crate::layout_switch`]) cycles Hex's modes when one is selected and
//! the real layouts otherwise.
//!
//! Nothing here waits on the capture thread: every entry is a channel send
//! or a lock held for an instant, and any failure is inert and silent apart
//! from one log line, leaving the ordinary paste.

mod ipc;
mod keylayouts;
mod session;
mod setup;
mod tis;

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, MutexGuard, OnceLock};

use crate::dictation::audio::DictationAudio;

pub(crate) use ipc::{is_hex_input, mode_ids};
pub(crate) use session::Session;
pub(crate) use setup::{
    Outcome, Report, State as SetupState, refresh_installed, setup, setup_async,
    state as setup_state,
};

/// The one owner thread, started by the first capture that may type. `None`
/// while the lab is off, so an ordinary Hex never pays for Live typing.
static OWNER: OnceLock<Arc<session::LiveTyping>> = OnceLock::new();

/// One capture's Live typing: the demand that publishes its partials, and
/// the input-method session once the capture is due.
struct CaptureTyping {
    session: Option<Session>,
    /// Keeps the dictation stream publishing its text without the HUD
    /// plate. Taken at the press, before the stream can open, so the engine
    /// never starts a stream that owes no partials.
    _demand: crate::dictation::live_text::TypingDemand,
}

/// Whether this Hex can find at least one of its input method's modes
/// enabled, for the Labs card and `hex labs`. Never starts anything.
pub(crate) fn input_method_enabled() -> bool {
    ipc::any_mode_enabled()
}

/// Whether a session holds one of Hex's modes now, so the per-app layout
/// memory leaves the app's entry alone rather than remember the session's
/// own selection.
pub(crate) fn holding_hex_mode() -> bool {
    plan().holding
}

/// What happens to the person's selection around a session, decided purely
/// from what TIS reports. [`ipc`] applies each answer on the main thread
/// under the layout lock, taking this only for the instant of the decision,
/// never across a hop to the main thread.
#[derive(Debug, Default, Eq, PartialEq)]
struct Plan {
    /// A session holds a Hex mode: set before it is selected and cleared only
    /// after the restore, so the chord and the per-app memory know the
    /// selection is the session's.
    holding: bool,
    /// The real layout the session's end restores: the one from before the
    /// dictation, or `None` when a Hex mode was selected already — the
    /// person's own keyboard, which the end puts nothing over.
    target: Option<String>,
}

impl Plan {
    /// A session begins with `current` selected: over a real layout, its end
    /// restores that layout; over a Hex mode, nothing is ever put back. Holds
    /// from now, before anything is selected.
    fn begin(&mut self, current: Option<&str>) {
        self.target = current.filter(|id| !is_hex_input(id)).map(str::to_owned);
        self.holding = true;
    }

    /// Among `modes`, the first whose primary language (the first TIS lists
    /// for it) is `current`'s: the Hex mode of the same language as the
    /// layout in use. `None` when none shares it, and the caller takes the
    /// first mode instead.
    fn same_language_mode<'a, T>(
        current: &[String],
        modes: &'a [T],
        languages: impl Fn(&T) -> Vec<String>,
    ) -> Option<&'a T> {
        let primary = current.first()?;
        modes
            .iter()
            .find(|mode| languages(mode).first() == Some(primary))
    }

    /// What the session's end puts back with `current` selected: the layout
    /// from before while a Hex mode is still selected; nothing when the
    /// person chose another source meanwhile, and nothing for a session that
    /// began on a Hex mode.
    fn restoring(&self, current: Option<&str>) -> Option<String> {
        if !self.holding || !current.is_some_and(is_hex_input) {
            return None;
        }
        self.target.clone()
    }

    /// The hold ended: nothing restores until the next session.
    fn released(&mut self) {
        self.holding = false;
        self.target = None;
    }
}

static PLAN: Mutex<Plan> = Mutex::new(Plan {
    holding: false,
    target: None,
});

fn plan() -> MutexGuard<'static, Plan> {
    PLAN.lock().unwrap_or_else(|error| error.into_inner())
}

/// The capture now recording, if Live typing is on for it. Guarded for the
/// listener, the audio owner's preedit gate, and the worker that takes the
/// session at submission.
static ACTIVE: Mutex<Option<CaptureTyping>> = Mutex::new(None);

/// Whether the audio owner should forward partial text: a plain atomic so
/// its chunk path never locks while the lab is off or nothing records.
static WANTS_PARTIALS: AtomicBool = AtomicBool::new(false);

/// The Linux listener's rule, mirrored: a real capture types when the press
/// was a deliberate Toggle or the capture has crossed its hold threshold.
fn due(recording: bool, intentional: bool, toggle: bool) -> bool {
    recording && (toggle || intentional)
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

    const HEX_RU: &str = "anomaly.inputmethod.Hex.ru";
    const HEX_EN: &str = "anomaly.inputmethod.Hex.en";
    const HEX_TEST: &str = "anomaly.inputmethod.HexTest.en";
    const HEX_OLD: &str = "anomaly.inputmethod.Hex.dictation";
    const RUSSIAN: &str = "com.apple.keylayout.Russian";
    const STRATA: &str =
        "org.sil.ukelele.keyboardlayout.stratamarkdownlayout050.russian—stratamarkdown";
    const US: &str = "com.apple.keylayout.US";

    fn langs(ids: &[&str]) -> Vec<String> {
        ids.iter().map(|id| (*id).to_owned()).collect()
    }

    /// The modes a session may pick, each with the languages TIS lists for it.
    fn modes() -> Vec<(&'static str, Vec<String>)> {
        vec![
            (HEX_RU, langs(&["ru", "bg"])),
            (HEX_EN, langs(&["en", "de"])),
        ]
    }

    #[test]
    fn a_session_over_a_hex_mode_selects_and_restores_nothing() {
        for selected in [HEX_RU, HEX_EN, HEX_TEST, HEX_OLD] {
            let mut plan = Plan::default();
            plan.begin(Some(selected));
            assert!(plan.holding, "the hold is set as the session begins");
            assert_eq!(plan.target, None, "{selected} is the person's own keyboard");
            // Whatever the person does meanwhile, the end puts nothing back.
            assert_eq!(plan.restoring(Some(selected)), None);
            assert_eq!(
                plan.restoring(Some(HEX_EN)),
                None,
                "a Caps Lock press to the other mode"
            );
            assert_eq!(
                plan.restoring(Some(RUSSIAN)),
                None,
                "a real layout chosen meanwhile"
            );
            assert_eq!(plan.restoring(None), None, "TIS failing");
        }
    }

    #[test]
    fn a_session_over_a_real_layout_restores_that_layout() {
        for selected in [RUSSIAN, US, STRATA] {
            let mut plan = Plan::default();
            plan.begin(Some(selected));
            assert!(plan.holding, "the hold is set as the session begins");
            assert_eq!(plan.restoring(Some(HEX_RU)), Some(selected.into()));
            assert_eq!(plan.restoring(Some(HEX_EN)), Some(selected.into()));
        }
    }

    #[test]
    fn a_session_with_nothing_selected_yet_restores_nothing() {
        let mut plan = Plan::default();
        plan.begin(None);
        assert!(plan.holding);
        assert_eq!(plan.target, None);
        assert_eq!(plan.restoring(Some(HEX_RU)), None);
    }

    #[test]
    fn a_person_who_chose_another_source_meanwhile_keeps_it() {
        let mut plan = Plan::default();
        plan.begin(Some(RUSSIAN));
        assert_eq!(
            plan.restoring(Some(US)),
            None,
            "a real layout is no longer displaced: nothing is put back"
        );
        assert_eq!(plan.restoring(None), None);
    }

    #[test]
    fn a_release_ends_the_hold_and_its_target() {
        let mut plan = Plan::default();
        plan.begin(Some(RUSSIAN));
        plan.released();
        assert!(!plan.holding);
        assert_eq!(plan.target, None);
        assert_eq!(
            plan.restoring(Some(HEX_RU)),
            None,
            "nothing restores after the end"
        );
    }

    #[test]
    fn a_real_layout_selects_the_hex_mode_of_its_language() {
        let modes = modes();
        let languages = |mode: &(&'static str, Vec<String>)| mode.1.clone();
        assert_eq!(
            Plan::same_language_mode(&langs(&["ru", "bg"]), &modes, languages).map(|mode| mode.0),
            Some(HEX_RU),
            "the Russian layout's mode, by its primary language"
        );
        assert_eq!(
            Plan::same_language_mode(&langs(&["ru"]), &modes, languages).map(|mode| mode.0),
            Some(HEX_RU),
            "Strata's Russian, which TIS lists as ru first"
        );
        assert_eq!(
            Plan::same_language_mode(&langs(&["en", "de", "fr"]), &modes, languages)
                .map(|mode| mode.0),
            Some(HEX_EN),
            "ABC or British: the English mode"
        );
        assert_eq!(
            Plan::same_language_mode(&langs(&["pl"]), &modes, languages).map(|mode| mode.0),
            None,
            "no mode for Polish: the caller falls back to the first"
        );
        assert_eq!(
            Plan::same_language_mode(&[], &modes, languages).map(|mode| mode.0),
            None
        );
        assert_eq!(
            Plan::same_language_mode(&langs(&["bg", "ru"]), &modes, languages).map(|mode| mode.0),
            None,
            "only the primary language counts"
        );
    }
}
