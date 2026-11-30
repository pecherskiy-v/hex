//! Labs › Quick layout switch's card while on: which key switches to the
//! next keyboard layout, whether each app remembers its own, and the chord
//! to record while the key is one.

use rune::{El, col, row, text};
use rune_kit::{ControlSize, Switch};

use super::super::ShortcutTarget;
use super::super::Ui;
use super::super::controls::{DESCRIPTION, Paint, icon_button, note};
use super::super::general::keys_button;
use crate::app_settings::LayoutSwitchKey;
use crate::desktop::i18n::tr;

pub(super) fn body(ui: &Ui, p: Paint, layer: &mut Vec<El>) -> El {
    let key = ui.settings.labs.layout_switch_key;
    let mut body = col()
        .key("layout-switch")
        .gap(12.0)
        .child(
            col()
                .key("layout-switch-key")
                .gap(8.0)
                .child(fact(p, "row", tr("Switch key"), key_choice(ui, p, layer)))
                .child(
                    text(tr(key.hint()))
                        .key("hint")
                        .font(DESCRIPTION)
                        .color(p.muted()),
                ),
        )
        .child(fact(
            p,
            "layout-switch-remember",
            tr("Remember layout per app"),
            remember_switch(ui, p),
        ));
    // The chord to record, only while the key is one.
    if key == LayoutSwitchKey::Chord {
        body = body.child(fact(
            p,
            "layout-switch-chord",
            tr("Chord"),
            chord_control(ui, p),
        ));
    }
    // Caps Lock belongs to Caps Lock dictation while that lab is on, so the
    // choice does nothing until it's turned off.
    if key == LayoutSwitchKey::CapsLock && ui.settings.labs.caps_lock_dictation {
        body = body.child(note(
            "layout-switch-caps-lock-conflict",
            tr("Caps Lock dictation is on, so it takes Caps Lock. Choose another key, or turn that lab off"),
            p.muted(),
        ));
    }
    body
}

/// The four keys that can switch layouts, in a menu: their labels don't fit
/// a segmented control on a half-width card in every language.
fn key_choice(ui: &Ui, p: Paint, layer: &mut Vec<El>) -> El {
    let labels: Vec<String> = LayoutSwitchKey::ALL
        .iter()
        .map(|key| tr(key.name()).to_owned())
        .collect();
    let selected = LayoutSwitchKey::ALL
        .iter()
        .position(|key| *key == ui.settings.labs.layout_switch_key)
        .unwrap_or(0);
    super::super::general::quiet_select(
        ui,
        p,
        super::super::Menu::Pick("layout-switch-key"),
        "layout-switch-key-choice".to_owned(),
        tr("Switch key"),
        labels,
        selected,
        |ui, index| {
            let key = LayoutSwitchKey::ALL[index];
            ui.update(|settings| settings.labs.layout_switch_key = key);
        },
        layer,
    )
}

/// Whether each app remembers the input source it had: on until turned off.
fn remember_switch(ui: &Ui, p: Paint) -> El {
    let on = ui.settings.labs.layout_switch_remember_per_app;
    Switch::new(on)
        .control_size(ControlSize::Mini)
        .label(tr("Remember layout per app"))
        .hide_label()
        .on_toggle(|ui: &mut Ui| {
            ui.update(|settings| {
                settings.labs.layout_switch_remember_per_app =
                    !settings.labs.layout_switch_remember_per_app;
            });
        })
        .build(p.k)
        .key("switch")
}

/// The chord's recorder, unbound until recorded, with the clear button a
/// saved chord gets.
fn chord_control(ui: &Ui, p: Paint) -> El {
    let mut control = row().key("control").gap(8.0).center_y().child(keys_button(
        ui,
        p,
        ShortcutTarget::LayoutSwitch,
    ));
    if ui.settings.labs.layout_switch_chord.is_some() {
        control = control.child(icon_button(
            p,
            "clear-layout-switch-chord",
            &rune_theme_opencode::icons::TRASH,
            tr("Clear shortcut"),
            |ui: &mut Ui| {
                ui.update(|settings| settings.labs.layout_switch_chord = None);
            },
        ));
    }
    control
}

/// One labeled row: the label grows, the control sits at its end.
fn fact(p: Paint, key: &str, label: &str, value: El) -> El {
    row()
        .key(key)
        .gap(8.0)
        .center_y()
        .flex_wrap()
        .child(
            text(label)
                .key("label")
                .font(DESCRIPTION)
                .color(p.muted())
                .grow(1.0),
        )
        .child(value)
}
