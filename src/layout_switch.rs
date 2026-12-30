//! Labs › Quick layout switch (macOS): the pure model of the lab — picking
//! the next enabled keyboard input source, remembering one per application,
//! recognizing the recorded chord that asks for a switch, and deciding what
//! a Caps Lock press does against it. The macOS side (TIS selection, the
//! session tap, the frontmost app) lives in `layout_switch/macos.rs`;
//! nothing here touches an OS.
//!
//! A real layout is any enabled selectable keyboard source that is not
//! Hex's own input method ([`real_sources`]). Hex's two modes, "Hex —
//! Русский" and "Hex — Английский", are keyboards of their own: the chord
//! cycles them among themselves while one is selected and the real layouts
//! otherwise ([`next_keyboard`]), and the per-app memory may remember them
//! too — except the one a Live typing session selected, which is the
//! session's, not the app's ([`may_remember`]).
//!
//! The switch key is one recorded chord (`labs.layout_switch_chord`),
//! recorded with the same recorder as General's dictation shortcut, so a
//! modifier-only chord such as Right ⌘ switches when its last key is
//! released with no other key pressed in between, and a chord with a key
//! switches on that key's press. The field starts empty and Clear empties
//! it, and while it is empty nothing is intercepted at all, even with the
//! lab on. The chord's key may be Caps Lock (`kVK_CapsLock`), which never
//! arrives as a key press: the Caps Lock machinery in `caps_lock_dictation`
//! confirms the press and [`caps_lock_press`] decides, from the flags of
//! that Caps Lock event, whether it is the chord (switch, then reset the
//! lock so capitals never engage) or the system's alone (nothing at all, so
//! a utility like LangSwitch keeps plain Caps Lock). Labs › Caps Lock
//! dictation, while it is on, keeps every Caps Lock press for itself.

use std::collections::HashMap;

use crate::app_settings::RuntimeHotkey;

/// The input source to select after `current` among `enabled`, cycling: the
/// one after the current, the first once the current is the last, and the
/// first when the current source isn't in the list at all (it was disabled
/// or removed). `None` when there is nothing to switch to — not even a list
/// of one that holds the current source, which would select it again.
pub fn next_source(enabled: &[String], current: Option<&str>) -> Option<String> {
    let first = enabled.first()?;
    let next = current
        .and_then(|current| enabled.iter().position(|id| id == current))
        .and_then(|index| enabled.get(index + 1))
        .unwrap_or(first);
    (Some(next.as_str()) != current).then(|| next.clone())
}

/// The enabled sources that are real layouts: `enabled` in its order minus
/// every source `own` names, Hex's own input method. With two layouts and
/// Hex's modes enabled, this holds the two alone.
pub fn real_sources(enabled: &[String], own: impl Fn(&str) -> bool) -> Vec<String> {
    enabled.iter().filter(|id| !own(id)).cloned().collect()
}

/// The source the chord selects after `current`: among `hex`, Hex's own
/// modes, while one of them is selected; among `real`, the real layouts,
/// otherwise. `None` when there is nothing to switch to.
pub fn next_keyboard(
    current: Option<&str>,
    real: &[String],
    hex: &[String],
    own: impl Fn(&str) -> bool,
) -> Option<String> {
    if current.is_some_and(own) {
        next_source(hex, current)
    } else {
        next_source(real, current)
    }
}

/// Whether the per-app memory may remember `source` for an app leaving the
/// front: a Hex mode a Live typing session selected (`session_holds_hex`)
/// is the session's own selection, not the app's, so the app keeps the
/// entry it had; anything else is the person's choice and is remembered.
pub fn may_remember(source: &str, session_holds_hex: bool, own: impl Fn(&str) -> bool) -> bool {
    !(session_holds_hex && own(source))
}

/// What each application's input source was, keyed by bundle id: remembered
/// as an app leaves the front, restored as it comes back. Hex's own window
/// never appears (the frontmost read skips Hex's own process) and an app
/// without a bundle id keeps no entry. Only sources among the `switchable`
/// the caller lists — the real layouts, and Hex's modes when the person
/// picked one — are remembered and restored: what a dictation's session
/// selected never replaces what the app was using ([`may_remember`]).
#[derive(Default)]
pub struct AppMemory {
    apps: HashMap<String, String>,
}

impl AppMemory {
    pub fn new() -> Self {
        Self {
            apps: HashMap::new(),
        }
    }

    /// The app that just left the front keeps the input source it had, when
    /// that is one of `switchable`: any other source leaves what the app was
    /// remembered with.
    pub fn remember(&mut self, app: &str, source: &str, switchable: &[String]) {
        if switchable.iter().any(|id| id == source) {
            self.apps.insert(app.to_owned(), source.to_owned());
        }
    }

    /// The input source an app coming forward had, if it had one and it is
    /// still among `switchable`: an unknown app, or one whose source has
    /// been removed or disabled, changes nothing.
    pub fn restore(&self, app: &str, switchable: &[String]) -> Option<&str> {
        self.apps
            .get(app)
            .filter(|source| switchable.iter().any(|id| id == *source))
            .map(String::as_str)
    }
}

/// One modifier key of the keyboard, as the session tap names it by its
/// keyCode.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum ModifierKey {
    Function,
    LeftControl,
    RightControl,
    LeftShift,
    RightShift,
    LeftOption,
    RightOption,
    LeftCommand,
    RightCommand,
}

/// The modifier a session-tap keyCode names, if it is a modifier key.
pub fn modifier_key(code: u16) -> Option<ModifierKey> {
    match code {
        0x3A => Some(ModifierKey::LeftOption),
        0x3D => Some(ModifierKey::RightOption),
        0x37 => Some(ModifierKey::LeftCommand),
        0x36 => Some(ModifierKey::RightCommand),
        0x38 => Some(ModifierKey::LeftShift),
        0x3C => Some(ModifierKey::RightShift),
        0x3B => Some(ModifierKey::LeftControl),
        0x3E => Some(ModifierKey::RightControl),
        0x3F => Some(ModifierKey::Function),
        _ => None,
    }
}

/// Whether `key` is one of the keyless `chord`'s own modifier keys: a chord
/// naming a modifier on both or either side watches both of its keys.
pub fn own_key(chord: &RuntimeHotkey, key: ModifierKey) -> bool {
    use crate::app_settings::ModifierSide;
    let side_of = |left: ModifierKey, right: ModifierKey, side: Option<ModifierSide>| match side {
        None => false,
        Some(ModifierSide::Either | ModifierSide::Both) => true,
        Some(ModifierSide::Left) => key == left,
        Some(ModifierSide::Right) => key == right,
    };
    match key {
        ModifierKey::Function => chord.modifiers.function,
        ModifierKey::LeftControl | ModifierKey::RightControl => side_of(
            ModifierKey::LeftControl,
            ModifierKey::RightControl,
            chord.modifiers.control,
        ),
        ModifierKey::LeftShift | ModifierKey::RightShift => side_of(
            ModifierKey::LeftShift,
            ModifierKey::RightShift,
            chord.modifiers.shift,
        ),
        ModifierKey::LeftOption | ModifierKey::RightOption => side_of(
            ModifierKey::LeftOption,
            ModifierKey::RightOption,
            chord.modifiers.option,
        ),
        ModifierKey::LeftCommand | ModifierKey::RightCommand => side_of(
            ModifierKey::LeftCommand,
            ModifierKey::RightCommand,
            chord.modifiers.command,
        ),
    }
}

/// What a confirmed Caps Lock press does against the recorded chord.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub(crate) enum CapsLockPress {
    /// The press is the chord — Caps Lock with exactly the chord's modifiers
    /// held: switch the layout, then reset the Caps Lock state so capitals
    /// never engage.
    Switch,
    /// The press is the system's alone: nothing switches, nothing resets,
    /// nothing is swallowed, so another utility may keep plain Caps Lock.
    LeaveAlone,
}

/// Whether a Caps Lock press is the recorded chord `chord`, decided from
/// `flags`, the modifier flags of that Caps Lock event (Shift held, say).
/// The chord must name Caps Lock as its key, and exactly its modifiers must
/// be held: with any other modifier, or without one the chord asks for, the
/// press is left entirely alone. A chord whose key is not Caps Lock, or no
/// chord at all (the lab off, or its field empty), leaves every Caps Lock
/// press alone — Caps Lock machinery isn't even engaged for it.
pub(crate) fn caps_lock_press(chord: Option<RuntimeHotkey>, flags: u64) -> CapsLockPress {
    match chord {
        Some(chord)
            if chord.key_code == Some(crate::app_settings::CAPS_LOCK_KEY_CODE)
                && chord.exact_modifiers(flags) =>
        {
            CapsLockPress::Switch
        }
        _ => CapsLockPress::LeaveAlone,
    }
}

/// A watched keyless chord's tap: its keys going down alone arms the tap, any
/// other key or modifier pressed while it is held cancels it, and the first
/// of its keys to be released fires the switch. A tap never takes a key from
/// the app: every event still reaches it.
#[derive(Default)]
pub struct Tap {
    armed: bool,
}

impl Tap {
    pub const fn new() -> Self {
        Self { armed: false }
    }

    /// One modifier edge from the session tap: the key `key` changed, `down`
    /// says which way, and `flags` are the modifier flags now. Returns
    /// whether the switch fires.
    pub fn modifier_edge(
        &mut self,
        chord: &RuntimeHotkey,
        key: ModifierKey,
        down: bool,
        flags: u64,
    ) -> bool {
        if !own_key(chord, key) {
            // Another modifier joining the held chord ends the tap; one
            // leaving around it changes nothing.
            self.armed &= !down;
            return false;
        }
        if down {
            // Armed only when the whole chord went down and nothing else is
            // held: another modifier already down keeps it unarmed.
            self.armed = chord.exact_modifiers(flags);
            return false;
        }
        // One of the chord's keys released: fire when the tap was armed and
        // this ends the chord (a second chord key may still be down).
        let fire = self.armed && !chord.required_modifiers_down(flags);
        self.armed = false;
        fire
    }

    /// Any other key press while the chord is held: the tap ends without
    /// switching, so typing with the modifier held behaves as always.
    pub fn key_down(&mut self) {
        self.armed = false;
    }
}

#[cfg(target_os = "macos")]
mod macos;

#[cfg(target_os = "macos")]
pub(crate) use self::macos::*;

#[cfg(test)]
mod tests {
    use super::*;
    use crate::app_settings::{
        CAPS_LOCK_KEY_CODE, COMMAND_KEY_MASK, HotkeyBinding, HotkeyKey, HotkeyModifiers,
        LEFT_COMMAND_MASK, ModifierSide, OPTION_KEY_MASK, RIGHT_COMMAND_MASK, RIGHT_OPTION_MASK,
        SHIFT_KEY_MASK,
    };

    fn sources(ids: &[&str]) -> Vec<String> {
        ids.iter().map(|id| (*id).to_owned()).collect()
    }

    fn chord(modifiers: HotkeyModifiers) -> RuntimeHotkey {
        RuntimeHotkey {
            modifiers,
            key_code: None,
        }
    }

    /// The runtime chord a recorder saves for Caps Lock with `modifiers`.
    fn caps_chord(modifiers: HotkeyModifiers) -> RuntimeHotkey {
        HotkeyBinding {
            modifiers,
            key: Some(HotkeyKey {
                code: CAPS_LOCK_KEY_CODE,
                label: "Caps Lock".into(),
            }),
        }
        .runtime()
    }

    /// Right ⌘ alone: `COMMAND_KEY_MASK | RIGHT_COMMAND_MASK`.
    const RIGHT_COMMAND_FLAGS: u64 = COMMAND_KEY_MASK | RIGHT_COMMAND_MASK;
    /// Right ⌥ alone.
    const RIGHT_OPTION_FLAGS: u64 = OPTION_KEY_MASK | RIGHT_OPTION_MASK;
    /// Left ⌘ joining Right ⌘: both sides of Command down.
    const BOTH_COMMAND_FLAGS: u64 = COMMAND_KEY_MASK | LEFT_COMMAND_MASK | RIGHT_COMMAND_MASK;
    /// Shift (either side) held as a Caps Lock press goes down.
    const SHIFT_HELD_FLAGS: u64 = SHIFT_KEY_MASK;

    #[test]
    fn the_next_source_cycles_and_wraps_around() {
        let enabled = sources(&[
            "com.apple.keylayout.US",
            "com.apple.keylayout.Polish",
            "im.predictive",
        ]);
        assert_eq!(
            next_source(&enabled, Some("com.apple.keylayout.US")),
            Some("com.apple.keylayout.Polish".to_owned())
        );
        assert_eq!(
            next_source(&enabled, Some("im.predictive")),
            Some("com.apple.keylayout.US".to_owned()),
            "the last source wraps around to the first"
        );
    }

    #[test]
    fn the_next_source_starts_at_the_first_when_the_current_is_not_enabled() {
        let enabled = sources(&["com.apple.keylayout.US", "com.apple.keylayout.Polish"]);
        assert_eq!(
            next_source(&enabled, Some("com.apple.keylayout.German")),
            Some("com.apple.keylayout.US".to_owned()),
            "a current source outside the list reads as first"
        );
        assert_eq!(
            next_source(&enabled, None),
            Some("com.apple.keylayout.US".to_owned())
        );
    }

    #[test]
    fn the_next_source_is_none_without_two_to_choose_among_or_at_all() {
        let only = sources(&["com.apple.keylayout.US"]);
        assert_eq!(next_source(&only, Some("com.apple.keylayout.US")), None);
        assert_eq!(next_source(&[], None), None);
    }

    /// Hex's own keyboards, the test build's modes, which Live typing may
    /// select while a dictation types.
    const HEX_RU: &str = "anomaly.inputmethod.HexTest.ru";
    const HEX_EN: &str = "anomaly.inputmethod.HexTest.en";

    fn is_hex_input(id: &str) -> bool {
        id == HEX_RU || id == HEX_EN
    }

    #[test]
    fn the_chord_cycles_the_real_layouts_and_skips_hex_modes() {
        let enabled = sources(&[
            "com.apple.keylayout.Russian",
            "com.apple.keylayout.US",
            HEX_RU,
            HEX_EN,
        ]);
        let real = real_sources(&enabled, is_hex_input);
        let hex: Vec<String> = enabled
            .iter()
            .filter(|id| is_hex_input(id))
            .cloned()
            .collect();
        assert_eq!(
            real,
            sources(&["com.apple.keylayout.Russian", "com.apple.keylayout.US"]),
            "Hex's modes are apart from the real layouts"
        );
        assert_eq!(hex, sources(&[HEX_RU, HEX_EN]));
        // A real layout selected: the real layouts cycle among themselves.
        assert_eq!(
            next_keyboard(
                Some("com.apple.keylayout.Russian"),
                &real,
                &hex,
                is_hex_input
            ),
            Some("com.apple.keylayout.US".to_owned()),
            "the chord after the first real layout lands on the second, not on Hex"
        );
        assert_eq!(
            next_keyboard(Some("com.apple.keylayout.US"), &real, &hex, is_hex_input),
            Some("com.apple.keylayout.Russian".to_owned()),
            "and wraps around to the first"
        );
    }

    #[test]
    fn the_chord_cycles_hex_modes_while_one_is_selected() {
        let real = sources(&["com.apple.keylayout.Russian", "com.apple.keylayout.US"]);
        let hex = sources(&[HEX_RU, HEX_EN]);
        assert_eq!(
            next_keyboard(Some(HEX_RU), &real, &hex, is_hex_input),
            Some(HEX_EN.to_owned()),
            "Hex — Русский switches to Hex — Английский"
        );
        assert_eq!(
            next_keyboard(Some(HEX_EN), &real, &hex, is_hex_input),
            Some(HEX_RU.to_owned()),
            "and back"
        );
        // One mode enabled alone: nothing to switch to.
        let one = sources(&[HEX_RU]);
        assert_eq!(next_keyboard(Some(HEX_RU), &real, &one, is_hex_input), None);
        // A leftover mode from an earlier HexInput is still one of Hex's
        // keyboards, so the chord stays among Hex's modes.
        let hex_or_legacy = |id: &str| is_hex_input(id) || id.ends_with(".dictation");
        assert_eq!(
            next_keyboard(
                Some("anomaly.inputmethod.Hex.dictation"),
                &real,
                &one,
                hex_or_legacy
            ),
            Some(HEX_RU.to_owned()),
            "the first enabled Hex mode, never a real layout"
        );
    }

    #[test]
    fn only_hex_modes_enabled_leaves_nothing_to_switch_to() {
        let real = real_sources(&sources(&[HEX_RU]), is_hex_input);
        assert!(real.is_empty());
        assert_eq!(next_source(&real, Some(HEX_RU)), None);
        // A real layout selected with no real layout enabled: nothing
        // changes, as before; the chord never jumps to a Hex mode unasked.
        assert_eq!(
            next_keyboard(
                Some("com.apple.keylayout.US"),
                &real,
                &sources(&[HEX_RU, HEX_EN]),
                is_hex_input
            ),
            None
        );
    }

    #[test]
    fn a_hex_mode_a_session_selected_is_not_remembered_for_an_app() {
        assert!(
            may_remember("com.apple.keylayout.US", true, is_hex_input),
            "a real layout is the person's"
        );
        assert!(
            may_remember(HEX_RU, false, is_hex_input),
            "Hex picked by hand is remembered"
        );
        assert!(
            !may_remember(HEX_RU, true, is_hex_input),
            "Hex picked by a session is not"
        );
    }

    #[test]
    fn an_app_remembered_on_leaving_is_restored_on_entering() {
        let real = sources(&["com.apple.keylayout.US", "com.apple.keylayout.Polish"]);
        let mut memory = AppMemory::new();
        memory.remember("com.apple.Term", "com.apple.keylayout.Polish", &real);
        assert_eq!(
            memory.restore("com.apple.Term", &real),
            Some("com.apple.keylayout.Polish")
        );
        // The newest source for an app wins.
        memory.remember("com.apple.Term", "com.apple.keylayout.US", &real);
        assert_eq!(
            memory.restore("com.apple.Term", &real),
            Some("com.apple.keylayout.US")
        );
    }

    #[test]
    fn an_unknown_app_restores_nothing() {
        let real = sources(&["com.apple.keylayout.US"]);
        let memory = AppMemory::new();
        assert_eq!(memory.restore("com.apple.Term", &real), None);
    }

    #[test]
    fn a_removed_or_disabled_source_restores_nothing() {
        let real = sources(&["com.apple.keylayout.US"]);
        let mut memory = AppMemory::new();
        memory.remember("com.apple.Term", "com.apple.keylayout.Polish", &real);
        assert_eq!(memory.restore("com.apple.Term", &real), None);
    }

    #[test]
    fn a_session_s_hex_mode_is_neither_remembered_for_an_app_nor_restored_to_one() {
        let enabled = sources(&[
            "com.apple.keylayout.US",
            "com.apple.keylayout.Russian",
            HEX_RU,
        ]);
        let real = real_sources(&enabled, is_hex_input);
        let mut memory = AppMemory::new();
        memory.remember("com.apple.Term", "com.apple.keylayout.Russian", &real);
        // A dictation types in Terminal with a session's Hex mode selected,
        // and the person moves on: the caller skips the entry, so the app
        // keeps the layout it had.
        if may_remember(HEX_RU, true, is_hex_input) {
            memory.remember("com.apple.Term", HEX_RU, &enabled);
        }
        assert_eq!(
            memory.restore("com.apple.Term", &enabled),
            Some("com.apple.keylayout.Russian")
        );
        // An app seen only with the session's mode keeps no entry at all.
        if may_remember(HEX_RU, true, is_hex_input) {
            memory.remember("com.apple.Safari", HEX_RU, &enabled);
        }
        assert_eq!(memory.restore("com.apple.Safari", &enabled), None);
        // A Hex mode the person picked by hand is remembered and restored
        // like any layout.
        assert!(may_remember(HEX_RU, false, is_hex_input));
        memory.remember("com.apple.Notes", HEX_RU, &enabled);
        assert_eq!(memory.restore("com.apple.Notes", &enabled), Some(HEX_RU));
        assert_eq!(
            memory.restore("com.apple.Notes", &real),
            None,
            "but it is no real layout"
        );
    }

    #[test]
    fn a_lone_right_command_tap_switches_on_its_release() {
        let pressed = chord(HotkeyModifiers {
            command: Some(ModifierSide::Right),
            ..HotkeyModifiers::default()
        });
        let mut tap = Tap::default();
        assert!(!tap.modifier_edge(
            &pressed,
            ModifierKey::RightCommand,
            true,
            RIGHT_COMMAND_FLAGS
        ));
        assert!(
            tap.modifier_edge(&pressed, ModifierKey::RightCommand, false, 0),
            "the release of an alone tap switches"
        );
    }

    #[test]
    fn a_key_pressed_while_the_tap_is_held_cancels_it() {
        let pressed = chord(HotkeyModifiers {
            command: Some(ModifierSide::Right),
            ..HotkeyModifiers::default()
        });
        let mut tap = Tap::default();
        tap.modifier_edge(
            &pressed,
            ModifierKey::RightCommand,
            true,
            RIGHT_COMMAND_FLAGS,
        );
        tap.key_down();
        assert!(
            !tap.modifier_edge(&pressed, ModifierKey::RightCommand, false, 0),
            "a chord used with a key never switches"
        );
    }

    #[test]
    fn another_modifier_joining_the_tap_cancels_it() {
        let pressed = chord(HotkeyModifiers {
            command: Some(ModifierSide::Right),
            ..HotkeyModifiers::default()
        });
        let mut tap = Tap::default();
        tap.modifier_edge(
            &pressed,
            ModifierKey::RightCommand,
            true,
            RIGHT_COMMAND_FLAGS,
        );
        assert!(!tap.modifier_edge(&pressed, ModifierKey::LeftCommand, true, BOTH_COMMAND_FLAGS));
        assert!(
            !tap.modifier_edge(
                &pressed,
                ModifierKey::RightCommand,
                false,
                RIGHT_COMMAND_FLAGS
            ),
            "the tap ended when Left ⌘ joined, so its release switches nothing"
        );
    }

    #[test]
    fn a_tap_that_never_went_down_alone_never_switches() {
        let pressed = chord(HotkeyModifiers {
            option: Some(ModifierSide::Right),
            ..HotkeyModifiers::default()
        });
        let mut tap = Tap::default();
        // Right ⌥ pressed while Right ⌘ is already down.
        assert!(!tap.modifier_edge(
            &pressed,
            ModifierKey::RightOption,
            true,
            RIGHT_OPTION_FLAGS | RIGHT_COMMAND_FLAGS
        ));
        assert!(
            !tap.modifier_edge(
                &pressed,
                ModifierKey::RightOption,
                false,
                RIGHT_COMMAND_FLAGS
            ),
            "a modifier joined to another never switches"
        );
    }

    #[test]
    fn a_modifier_chord_tap_fires_when_its_first_key_is_released() {
        let modifiers = HotkeyModifiers {
            command: Some(ModifierSide::Right),
            option: Some(ModifierSide::Right),
            ..HotkeyModifiers::default()
        };
        let pressed = chord(modifiers);
        let both = RIGHT_COMMAND_FLAGS | RIGHT_OPTION_FLAGS;
        let mut tap = Tap::default();
        assert!(!tap.modifier_edge(
            &pressed,
            ModifierKey::RightCommand,
            true,
            RIGHT_COMMAND_FLAGS
        ));
        assert!(!tap.modifier_edge(&pressed, ModifierKey::RightOption, true, both));
        assert!(
            tap.modifier_edge(
                &pressed,
                ModifierKey::RightOption,
                false,
                RIGHT_COMMAND_FLAGS
            ),
            "releasing one key of the held chord ends the tap and switches"
        );
    }

    #[test]
    fn a_recorded_keyed_chord_matches_its_key_press() {
        let modifiers = HotkeyModifiers {
            option: Some(ModifierSide::Either),
            ..HotkeyModifiers::default()
        };
        let pressed = HotkeyBinding {
            modifiers,
            key: Some(HotkeyKey::named("space")),
        }
        .runtime();
        assert!(pressed.matches_key_press(
            pressed.key_code.unwrap(),
            crate::app_settings::OPTION_KEY_MASK
        ));
        assert!(!pressed.matches_key_press(pressed.key_code.unwrap(), 0));
    }

    #[test]
    fn the_lone_modifier_chord_watches_its_own_side_only() {
        let pressed = chord(HotkeyModifiers {
            command: Some(ModifierSide::Right),
            ..HotkeyModifiers::default()
        });
        assert!(own_key(&pressed, ModifierKey::RightCommand));
        assert!(!own_key(&pressed, ModifierKey::LeftCommand));
        assert!(!own_key(&pressed, ModifierKey::RightOption));

        let either = chord(HotkeyModifiers {
            command: Some(ModifierSide::Either),
            ..HotkeyModifiers::default()
        });
        assert!(own_key(&either, ModifierKey::LeftCommand));
        assert!(own_key(&either, ModifierKey::RightCommand));
        assert!(!own_key(&either, ModifierKey::RightShift));
    }

    #[test]
    fn shift_caps_lock_against_a_shift_caps_chord_switches() {
        let switch = caps_chord(HotkeyModifiers {
            shift: Some(ModifierSide::Either),
            ..HotkeyModifiers::default()
        });
        assert_eq!(
            caps_lock_press(Some(switch), SHIFT_HELD_FLAGS),
            CapsLockPress::Switch,
            "Caps Lock with the chord's Shift held is the chord: switch and reset"
        );
    }

    #[test]
    fn plain_caps_lock_against_a_shift_caps_chord_is_left_alone() {
        let switch = caps_chord(HotkeyModifiers {
            shift: Some(ModifierSide::Either),
            ..HotkeyModifiers::default()
        });
        assert_eq!(
            caps_lock_press(Some(switch), 0),
            CapsLockPress::LeaveAlone,
            "plain Caps Lock is the system's: no switch, no reset, nothing swallowed"
        );
        assert_eq!(
            caps_lock_press(
                Some(switch),
                SHIFT_HELD_FLAGS | crate::app_settings::OPTION_KEY_MASK
            ),
            CapsLockPress::LeaveAlone,
            "Caps Lock with more modifiers than the chord asks for is left alone too"
        );
    }

    #[test]
    fn a_caps_chord_with_no_modifier_takes_plain_caps_lock() {
        let switch = caps_chord(HotkeyModifiers::default());
        assert_eq!(caps_lock_press(Some(switch), 0), CapsLockPress::Switch);
        assert_eq!(
            caps_lock_press(Some(switch), SHIFT_HELD_FLAGS),
            CapsLockPress::LeaveAlone,
            "Shift held is more than a bare Caps Lock chord asks for"
        );
    }

    #[test]
    fn without_a_chord_every_caps_lock_press_is_left_alone() {
        assert_eq!(caps_lock_press(None, 0), CapsLockPress::LeaveAlone);
        assert_eq!(
            caps_lock_press(None, SHIFT_HELD_FLAGS),
            CapsLockPress::LeaveAlone,
            "the lab off or its field empty: Caps Lock machinery isn't engaged at all"
        );
    }

    #[test]
    fn a_chord_whose_key_is_not_caps_lock_leaves_caps_lock_alone() {
        let pressed = chord(HotkeyModifiers {
            command: Some(ModifierSide::Right),
            ..HotkeyModifiers::default()
        });
        assert_eq!(
            caps_lock_press(Some(pressed), RIGHT_COMMAND_FLAGS),
            CapsLockPress::LeaveAlone,
            "a Right ⌘ chord owns no Caps Lock press, whatever the flags"
        );
        assert_eq!(
            caps_lock_press(
                Some(
                    HotkeyBinding {
                        modifiers: HotkeyModifiers {
                            shift: Some(ModifierSide::Either),
                            ..HotkeyModifiers::default()
                        },
                        key: Some(HotkeyKey::named("space")),
                    }
                    .runtime()
                ),
                SHIFT_HELD_FLAGS
            ),
            CapsLockPress::LeaveAlone,
            "a keyed chord without Caps Lock leaves the press alone"
        );
    }

    #[test]
    fn modifier_key_codes_map_to_their_keys() {
        assert_eq!(modifier_key(0x36), Some(ModifierKey::RightCommand));
        assert_eq!(modifier_key(0x3D), Some(ModifierKey::RightOption));
        assert_eq!(modifier_key(0x37), Some(ModifierKey::LeftCommand));
        assert_eq!(modifier_key(0x3A), Some(ModifierKey::LeftOption));
        assert_eq!(modifier_key(0x31), None, "the space bar is no modifier");
    }
}
