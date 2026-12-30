//! The macOS side of Labs › Quick layout switch: the session tap's keys and
//! modifier edges, the confirmed Caps Lock press the Caps Lock machinery
//! hands over, the frontmost application the runtime thread observes, and
//! the TIS reads and selection, which run on the main thread's pump
//! (`pump`) the moment any of them asks ([`crate::macos_rune::wake_pump`]),
//! so a switch has no polling delay. The chord cycles the real layouts
//! ([`super::real_sources`]) while one is selected, and Hex's own modes
//! while one of them is; the per-app memory may hold both,
//! never the mode a Live typing session selected.

use std::collections::VecDeque;
use std::sync::{LazyLock, Mutex, MutexGuard};

use objc2::MainThreadMarker;

use super::{AppMemory, ModifierKey, Tap, may_remember, next_keyboard, real_sources};

/// What the tap, the Caps Lock machinery, and the runtime thread ask the
/// main thread's pump to do.
enum Request {
    /// Switch to the next enabled input source.
    Switch,
    /// The frontmost application changed to this bundle id; `None` is Hex's
    /// own window or a moment with no application in front.
    Frontmost(Option<String>),
}

static REQUESTS: Mutex<VecDeque<Request>> = Mutex::new(VecDeque::new());
/// The watched keyless chord's tap, driven by the session tap's thread.
static TAP: Mutex<Tap> = Mutex::new(Tap::new());
/// What each application's input source was, updated by the pump.
static MEMORY: LazyLock<Mutex<AppMemory>> = LazyLock::new(|| Mutex::new(AppMemory::new()));
/// The application the pump last saw in front.
static LAST_APP: Mutex<Option<String>> = Mutex::new(None);

fn requests() -> MutexGuard<'static, VecDeque<Request>> {
    REQUESTS.lock().unwrap_or_else(|error| error.into_inner())
}

fn tap() -> MutexGuard<'static, Tap> {
    TAP.lock().unwrap_or_else(|error| error.into_inner())
}

fn request(request: Request) {
    requests().push_back(request);
    // The pump idles between events; this runs it on the main thread now.
    crate::macos_rune::wake_pump();
}

/// A confirmed Caps Lock press the Caps Lock machinery (`caps_lock_dictation`)
/// matched to the recorded chord: switch. The machinery also resets the
/// software lock so Caps Lock never engages; it only hands a press over
/// while the chord names Caps Lock and Caps Lock dictation is off, since
/// that lab keeps every Caps Lock press for itself while it is on.
pub(crate) fn caps_lock_pressed() {
    request(Request::Switch);
}

/// One key event from the session tap: a recorded chord with a key switches
/// on its press, and any key pressed while a recorded modifier chord is held
/// ends that chord's tap. Caps Lock never arrives here as a key press; the
/// Caps Lock machinery owns it.
pub(crate) fn key_event(code: u16, down: bool, repeat: bool, flags: u64) {
    let Some(chord) = crate::labs::layout_switch_chord() else {
        return;
    };
    if crate::app_settings::shortcuts_suspended() {
        // A shortcut being recorded or Pause Hex keeps the key the app's.
        tap().key_down();
        return;
    }
    if !down {
        return;
    }
    if chord.key_code.is_some() && !repeat && chord.matches_key_press(code, flags) {
        request(Request::Switch);
    }
    if chord.key_code.is_none() {
        tap().key_down();
    }
}

/// One modifier edge from the session tap: the changed key's keyCode and the
/// flags now. A recorded chord of modifiers alone switches on its release,
/// tapped alone.
pub(crate) fn flags_changed(code: u16, flags: u64) {
    let Some(chord) = crate::labs::layout_switch_chord() else {
        return;
    };
    if chord.key_code.is_some() {
        // A chord with a key (Caps Lock included) switches on the key, never
        // on a modifier's release.
        return;
    }
    let Some(changed) = super::modifier_key(code) else {
        return;
    };
    if crate::app_settings::shortcuts_suspended() {
        tap().key_down();
        return;
    }
    if tap().modifier_edge(&chord, changed, modifier_down(flags, changed), flags) {
        request(Request::Switch);
    }
}

/// Whether the modifier key `key` is down in `flags`: its own side bit when
/// the event carries one, else the modifier's device-independent bit.
fn modifier_down(flags: u64, key: ModifierKey) -> bool {
    use crate::app_settings::{
        COMMAND_KEY_MASK, CONTROL_KEY_MASK, FUNCTION_KEY_MASK, LEFT_COMMAND_MASK,
        LEFT_CONTROL_MASK, LEFT_OPTION_MASK, LEFT_SHIFT_MASK, OPTION_KEY_MASK, RIGHT_COMMAND_MASK,
        RIGHT_CONTROL_MASK, RIGHT_OPTION_MASK, RIGHT_SHIFT_MASK, SHIFT_KEY_MASK,
    };
    let (left, right, general, right_key) = match key {
        ModifierKey::Function => (0, 0, FUNCTION_KEY_MASK, false),
        ModifierKey::LeftControl | ModifierKey::RightControl => (
            LEFT_CONTROL_MASK,
            RIGHT_CONTROL_MASK,
            CONTROL_KEY_MASK,
            key == ModifierKey::RightControl,
        ),
        ModifierKey::LeftShift | ModifierKey::RightShift => (
            LEFT_SHIFT_MASK,
            RIGHT_SHIFT_MASK,
            SHIFT_KEY_MASK,
            key == ModifierKey::RightShift,
        ),
        ModifierKey::LeftOption | ModifierKey::RightOption => (
            LEFT_OPTION_MASK,
            RIGHT_OPTION_MASK,
            OPTION_KEY_MASK,
            key == ModifierKey::RightOption,
        ),
        ModifierKey::LeftCommand | ModifierKey::RightCommand => (
            LEFT_COMMAND_MASK,
            RIGHT_COMMAND_MASK,
            COMMAND_KEY_MASK,
            key == ModifierKey::RightCommand,
        ),
    };
    if flags & (left | right) != 0 {
        return flags & if right_key { right } else { left } != 0;
    }
    flags & general != 0
}

/// The frontmost application changed (None: Hex's own window, or none), as
/// the runtime thread observed; the pump does the remembering and restoring,
/// where TIS runs. Nothing is sent while the per-app memory is off, so no
/// observation reaches the pump then.
pub(crate) fn frontmost_changed(app: Option<String>) {
    if !crate::labs::layout_switch_remember_per_app() {
        return;
    }
    if *LAST_APP.lock().unwrap_or_else(|error| error.into_inner()) != app {
        request(Request::Frontmost(app));
    }
}

/// One pump turn on the main thread, the only place TIS is read and
/// selected: pending switches run at once, and a frontmost change first
/// remembers the input source of the app that left, then restores the
/// arriving app's own if it had one that is still enabled.
pub(crate) fn pump(mtm: MainThreadMarker) {
    for request in requests().drain(..) {
        match request {
            Request::Switch => switch_next(mtm),
            Request::Frontmost(app) => frontmost(mtm, app),
        }
    }
}

fn switch_next(mtm: MainThreadMarker) {
    if crate::labs::layout_switch_chord().is_none() {
        // The lab turned off or its chord was cleared between the request
        // and the pump's turn.
        return;
    }
    let enabled = crate::keyboard_input_sources::enabled(mtm);
    let real = real_sources_ordered(&enabled);
    let hex = hex_ordered(&enabled);
    let current = crate::keyboard_input_sources::current(mtm);
    if let Some(next) = next_keyboard(
        current.as_deref(),
        &real,
        &hex,
        crate::macos_live_typing::is_hex_input,
    ) {
        crate::keyboard_input_sources::select(mtm, &next);
    }
}

fn frontmost(mtm: MainThreadMarker, app: Option<String>) {
    let current = crate::keyboard_input_sources::current(mtm);
    let enabled = crate::keyboard_input_sources::enabled(mtm);
    let real = real_sources_ordered(&enabled);
    let hex = hex_ordered(&enabled);
    let mut switchable = real.clone();
    switchable.extend(hex.iter().cloned());
    let holds_hex = crate::macos_live_typing::holding_hex_mode();
    {
        let mut last = LAST_APP.lock().unwrap_or_else(|error| error.into_inner());
        if let (Some(left), Some(source)) = (last.as_deref(), current.as_deref())
            && may_remember(source, holds_hex, crate::macos_live_typing::is_hex_input)
        {
            MEMORY
                .lock()
                .unwrap_or_else(|error| error.into_inner())
                .remember(left, source, &switchable);
        }
        *last = app.clone();
    }
    let Some(app) = app else {
        return;
    };
    if let Some(source) = MEMORY
        .lock()
        .unwrap_or_else(|error| error.into_inner())
        .restore(&app, &switchable)
    {
        crate::keyboard_input_sources::select(mtm, source);
    }
}

/// The ids of the enabled, select-capable keyboard input sources that are
/// real layouts, in the list's order: Hex's own modes are left out.
fn real_sources_ordered(
    enabled: &[crate::transcription::keyboard_model_switching::InputSource],
) -> Vec<String> {
    let ids = enabled
        .iter()
        .map(|source| source.id.clone())
        .collect::<Vec<_>>();
    real_sources(&ids, crate::macos_live_typing::is_hex_input)
}

/// The ids of Hex's enabled, select-capable modes, Russian before English
/// whatever language the list is shown in.
fn hex_ordered(
    enabled: &[crate::transcription::keyboard_model_switching::InputSource],
) -> Vec<String> {
    let wanted = crate::macos_live_typing::mode_ids();
    let mut hex: Vec<String> = enabled
        .iter()
        .map(|source| source.id.clone())
        .filter(|id| crate::macos_live_typing::is_hex_input(id))
        .collect();
    hex.sort_by_key(|id| {
        wanted
            .iter()
            .position(|mode| mode == id)
            .unwrap_or(usize::MAX)
    });
    hex
}
