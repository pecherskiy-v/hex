//! Labs › Live typing's card on macOS also offers Hex's two keyboard
//! layouts, "Russian — HexRU" and "English — HexRU"
//! (crate::macos_live_typing::setup): the Set up button that installs them,
//! what is left to do in System Settings, and where macOS's own Caps Lock
//! switching is turned on, which Hex never changes. Live typing works
//! without them.

use rune::{El, col, row, text};

use super::super::Ui;
use super::super::controls::{ButtonKind, DESCRIPTION, Paint, note};
use super::super::lists::row_button;
use super::super::platform::PlatformRequest;
use crate::desktop::i18n::{tr, tr_fill};
use crate::macos_live_typing::{Report, SetupState};

pub(super) fn body(ui: &Ui, p: Paint) -> El {
    let mut body = col().key("live-typing-setup").gap(8.0);
    match &ui.platform.live_typing_setup {
        SetupState::Running => body = body.child(hint(p, tr("Setting up…"))),
        SetupState::Done(Ok(report)) => {
            body = body.child(hint(p, &report_line(report)));
            if !(report.listed && report.russian && report.english) {
                body = body.child(setup_button(p));
            }
        }
        SetupState::Done(Err(reason)) => {
            body = body
                .child(hint(
                    p,
                    &tr_fill("Couldn't set up Hex's keyboards: {}", reason),
                ))
                .child(setup_button(p));
        }
        SetupState::Idle => body = body.child(setup_button(p)),
    }
    // The standard macOS checkbox, named as macOS names it; Hex only says
    // where it is.
    body = body.child(note(
        "live-typing-caps-lock",
        tr("Caps Lock switches between them once “Use the Caps Lock key to switch to and from …” is on under System Settings › Keyboard › Input Sources › Edit…"),
        p.muted(),
    ));
    body
}

/// The Set up action, run only when the person clicks it.
fn setup_button(p: Paint) -> El {
    row().key("set-up-row").child(row_button(
        p,
        "live-typing-set-up",
        tr("Set up Russian — HexRU and English — HexRU"),
        ButtonKind::Secondary,
        |ui: &mut Ui, _| ui.ask(PlatformRequest::InstallKeyboards),
    ))
}

/// One line of description text on the card.
fn hint(p: Paint, copy: &str) -> El {
    row().key("status").child(
        text(copy)
            .key("copy")
            .font(DESCRIPTION)
            .color(p.muted())
            .wrap()
            .grow(1.0),
    )
}

/// What a finished Set up found: which layouts are on, and what is left to
/// do, if anything.
pub(super) fn report_line(report: &Report) -> String {
    let on = match (report.russian, report.english) {
        (true, true) => tr("Both Russian — HexRU and English — HexRU are on"),
        (true, false) => tr("Only Russian — HexRU is on"),
        (false, true) => tr("Only English — HexRU is on"),
        (false, false) => tr("Neither is on yet"),
    };
    let next = if !report.listed {
        tr(
            "macOS doesn't list them yet: log out and in, then add them under System Settings › Keyboard › Input Sources",
        )
    } else if !(report.russian && report.english) {
        tr("Add the missing one under System Settings › Keyboard › Input Sources")
    } else {
        return on.to_owned();
    };
    format!("{on} · {next}")
}
