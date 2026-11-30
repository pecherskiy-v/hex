//! Labs › Quick layout switch (macOS): the pure model of the lab — picking
//! the next enabled keyboard input source, remembering one per application,
//! and recognizing the key that asks for a switch. The macOS side (TIS
//! selection, the session tap, the frontmost app) lives in
//! `layout_switch/macos.rs`; nothing here touches an OS.
//!
//! The key (`labs.layout_switch_key`) is Caps Lock (handled by the Caps Lock
//! machinery in `caps_lock_dictation`, which resets the software lock so
//! Caps Lock never engages), Right ⌘ or Right ⌥ tapped alone, or a recorded
//! chord: a chord with a key switches on its key press, and a chord of only
//! modifiers switches when the last of them is released with no other key
//! pressed in between. Labs › Caps Lock dictation keeps Caps Lock for itself
//! while it is on, so the layout key then ignores Caps Lock.

use std::collections::HashMap;

use crate::app_settings::{HotkeyBinding, RuntimeHotkey};

/// The key that asks for the next input source (`labs.layout_switch_key`),
/// as the runtime reads it.
#[derive(Clone, Debug, Eq, PartialEq)]
pub enum SwitchKey {
    /// A Caps Lock press, confirmed the way Caps Lock dictation confirms one.
    CapsLock,
    /// Right Command pressed and released with no other key between.
    RightCommand,
    /// Right Option pressed and released with no other key between.
    RightOption,
    /// The recorded chord in `labs.layout_switch_chord`; `None` (nothing
    /// recorded) never switches.
    Chord(Option<HotkeyBinding>),
}

impl SwitchKey {
    /// The keyless chord this key watches — Right ⌘, Right ⌥, or a recorded
    /// chord of modifiers only — whose release, tapped alone, switches.
    /// `None` for Caps Lock and for a chord with a key, which switches on
    /// the key press itself ([`Self::press_chord`]).
    pub fn tap_chord(&self) -> Option<RuntimeHotkey> {
        match self {
            Self::CapsLock => None,
            Self::RightCommand => Some(RuntimeHotkey {
                modifiers: right_modifier(Modifier::Command),
                key_code: None,
            }),
            Self::RightOption => Some(RuntimeHotkey {
                modifiers: right_modifier(Modifier::Option),
                key_code: None,
            }),
            Self::Chord(Some(binding)) if binding.key.is_none() => Some(binding.runtime()),
            Self::Chord(None | Some(_)) => None,
        }
    }

    /// The chord with a key this key watches, which switches on the key
    /// press. `None` for every other choice.
    pub fn press_chord(&self) -> Option<RuntimeHotkey> {
        match self {
            Self::Chord(Some(binding)) if binding.key.is_some() => Some(binding.runtime()),
            _ => None,
        }
    }
}

/// One modifier a chord may name, for building the lone Right ⌘/Right ⌥
/// choices as the chords they are.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
enum Modifier {
    Command,
    Option,
}

fn right_modifier(modifier: Modifier) -> crate::app_settings::HotkeyModifiers {
    let side = Some(crate::app_settings::ModifierSide::Right);
    let mut modifiers = crate::app_settings::HotkeyModifiers::default();
    match modifier {
        Modifier::Command => modifiers.command = side,
        Modifier::Option => modifiers.option = side,
    }
    modifiers
}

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

/// What each application's input source was, keyed by bundle id: remembered
/// as an app leaves the front, restored as it comes back. Hex's own window
/// never appears (the frontmost read skips Hex's own process) and an app
/// without a bundle id keeps no entry.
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

    /// The app that just left the front keeps the input source it had.
    pub fn remember(&mut self, app: &str, source: &str) {
        self.apps.insert(app.to_owned(), source.to_owned());
    }

    /// The input source an app coming forward had, if it had one and it is
    /// still among `enabled`: an unknown app, or one whose source has been
    /// removed or disabled, changes nothing.
    pub fn restore(&self, app: &str, enabled: &[String]) -> Option<&str> {
        self.apps
            .get(app)
            .filter(|source| enabled.iter().any(|id| id == *source))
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
    use crate::app_settings::{HotkeyBinding, HotkeyKey, HotkeyModifiers, ModifierSide};

    fn sources(ids: &[&str]) -> Vec<String> {
        ids.iter().map(|id| (*id).to_owned()).collect()
    }

    fn chord(modifiers: HotkeyModifiers) -> RuntimeHotkey {
        RuntimeHotkey {
            modifiers,
            key_code: None,
        }
    }

    /// Right ⌘ alone: `COMMAND_KEY_MASK | RIGHT_COMMAND_MASK`.
    const RIGHT_COMMAND_FLAGS: u64 =
        crate::app_settings::COMMAND_KEY_MASK | crate::app_settings::RIGHT_COMMAND_MASK;
    /// Right ⌥ alone.
    const RIGHT_OPTION_FLAGS: u64 =
        crate::app_settings::OPTION_KEY_MASK | crate::app_settings::RIGHT_OPTION_MASK;
    /// Left ⌘ joining Right ⌘: both sides of Command down.
    const BOTH_COMMAND_FLAGS: u64 = crate::app_settings::COMMAND_KEY_MASK
        | crate::app_settings::LEFT_COMMAND_MASK
        | crate::app_settings::RIGHT_COMMAND_MASK;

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

    #[test]
    fn an_app_remembered_on_leaving_is_restored_on_entering() {
        let enabled = sources(&["com.apple.keylayout.US", "com.apple.keylayout.Polish"]);
        let mut memory = AppMemory::new();
        memory.remember("com.apple.Term", "com.apple.keylayout.Polish");
        assert_eq!(
            memory.restore("com.apple.Term", &enabled),
            Some("com.apple.keylayout.Polish")
        );
        // The newest source for an app wins.
        memory.remember("com.apple.Term", "com.apple.keylayout.US");
        assert_eq!(
            memory.restore("com.apple.Term", &enabled),
            Some("com.apple.keylayout.US")
        );
    }

    #[test]
    fn an_unknown_app_restores_nothing() {
        let enabled = sources(&["com.apple.keylayout.US"]);
        let memory = AppMemory::new();
        assert_eq!(memory.restore("com.apple.Term", &enabled), None);
    }

    #[test]
    fn a_removed_or_disabled_source_restores_nothing() {
        let enabled = sources(&["com.apple.keylayout.US"]);
        let mut memory = AppMemory::new();
        memory.remember("com.apple.Term", "com.apple.keylayout.Polish");
        assert_eq!(memory.restore("com.apple.Term", &enabled), None);
    }

    #[test]
    fn a_lone_right_command_tap_switches_on_its_release() {
        let switch = SwitchKey::RightCommand;
        let pressed = switch.tap_chord().expect("Right ⌘ is a keyless chord");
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
        let pressed = SwitchKey::RightCommand.tap_chord().unwrap();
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
        let pressed = SwitchKey::RightCommand.tap_chord().unwrap();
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
        let pressed = SwitchKey::RightOption.tap_chord().unwrap();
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
        let binding = HotkeyBinding {
            modifiers,
            key: Some(HotkeyKey::named("space")),
        };
        let switch = SwitchKey::Chord(Some(binding));
        let pressed = switch.press_chord().expect("a keyed chord presses");
        assert_eq!(switch.tap_chord(), None, "a keyed chord is not a tap");
        assert!(pressed.matches_key_press(
            pressed.key_code.unwrap(),
            crate::app_settings::OPTION_KEY_MASK
        ));
        assert!(!pressed.matches_key_press(pressed.key_code.unwrap(), 0));
    }

    #[test]
    fn the_choice_without_a_chord_never_switches() {
        let switch = SwitchKey::Chord(None);
        assert_eq!(switch.tap_chord(), None);
        assert_eq!(switch.press_chord(), None);
        assert_eq!(SwitchKey::CapsLock.tap_chord(), None);
    }

    #[test]
    fn the_lone_modifier_choices_watch_their_own_side_only() {
        let pressed = SwitchKey::RightCommand.tap_chord().unwrap();
        assert!(own_key(&pressed, ModifierKey::RightCommand));
        assert!(!own_key(&pressed, ModifierKey::LeftCommand));
        assert!(!own_key(&pressed, ModifierKey::RightOption));

        let modifiers = HotkeyModifiers {
            command: Some(ModifierSide::Either),
            ..HotkeyModifiers::default()
        };
        let either = chord(modifiers);
        assert!(own_key(&either, ModifierKey::LeftCommand));
        assert!(own_key(&either, ModifierKey::RightCommand));
        assert!(!own_key(&either, ModifierKey::RightShift));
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
