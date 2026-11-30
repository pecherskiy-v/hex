//! Labs › Quick layout switch's card while on: the one recorded shortcut
//! that switches to the next keyboard layout, the Clear beside a saved one,
//! and whether each app remembers its own.

use rune::{El, col, row, text};
use rune_kit::{ControlSize, Switch};

use super::super::ShortcutTarget;
use super::super::Ui;
use super::super::controls::{DESCRIPTION, Paint, icon_button, note};
use super::super::general::keys_button;
use crate::app_settings::HotkeyBinding;
use crate::desktop::i18n::tr;

pub(super) fn body(ui: &Ui, p: Paint) -> El {
    let chord = ui.settings.labs.layout_switch_chord.clone();
    let mut body = col()
        .key("layout-switch")
        .gap(12.0)
        .child(
            col()
                .key("layout-switch-chord")
                .gap(8.0)
                .child(fact(p, "row", tr("Switch shortcut"), chord_control(ui, p)))
                .child(
                    text(tr(if chord.is_none() {
                        "Nothing switches until a shortcut is recorded"
                    } else {
                        "Any shortcut chord, with or without a key; Caps Lock may be its key"
                    }))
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
    // Caps Lock belongs to Caps Lock dictation while that lab is on, so a
    // chord on it switches nothing until it's turned off.
    if chord
        .as_ref()
        .is_some_and(HotkeyBinding::uses_caps_lock_key)
        && ui.settings.labs.caps_lock_dictation
    {
        body = body.child(note(
            "layout-switch-caps-lock-conflict",
            tr("Caps Lock dictation is on, so it takes Caps Lock. Record another shortcut, or turn that lab off"),
            p.muted(),
        ));
    }
    body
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

/// The shortcut's recorder, unbound until recorded, with the clear button a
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
