//! Scenes of the settings only this fork has, and the mouse shortcuts scene,
//! kept here so `scenes.rs` stays under the source cap.

use super::*;

pub(super) fn network_server_settings(ui: &mut Ui) {
    *ui = portal_fixture();
    ui.settings.labs.network_server = true;
    ui.settings.transcription = crate::transcription::models::TranscriptionSelection {
        model: TranscriptionModelId::NetworkServer,
        language: "ru".into(),
    };
    ui.settings.network_asr = crate::transcription::network_asr::Settings {
        url: "http://127.0.0.1:18900".into(),
        api_key: "fixture-api-key".into(),
        ..Default::default()
    };
}

pub(super) fn modes_ollama(ui: &mut Ui) {
    *ui = portal_fixture();
    modes::fixture(ui);
    ui.settings.labs.local_rewrite = true;
    ui.settings.labs.modes_editor = true;
    let processing = &mut ui.settings.dictation_processing;
    processing.rewrite.provider = crate::app_settings::RewriteProvider::Local;
    // Chat keeps the OpenCode key its fixture names; Ollama rewrites with
    // the default model for it, as the picker shows.
    processing.modes[0].post_processing.local_model = None;
    ui.local_rewrite = super::super::local_rewrite::LocalRewrite::fixture(
        &processing.rewrite.local_base_url,
        &["ministral-3:3b", "qwen3:4b"],
    );
    ui.pane = Pane::Modes;
}

pub(super) fn portal_mouse(ui: &mut Ui) {
    *ui = portal_fixture();
    ui.settings.dictation_hotkey = HotkeyBinding {
        modifiers: Default::default(),
        key: crate::app_settings::HotkeyKey::mouse(3),
    };
    if let Some(view) = &mut ui.view {
        view.listener.shortcuts =
            DesktopShortcuts::Portal(vec![crate::desktop::host::DesktopGrantedShortcut {
                name: "Dictation".into(),
                trigger: None,
                unconfirmed: false,
            }]);
    }
}
