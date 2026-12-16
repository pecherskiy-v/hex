//! Network ASR settings beside General's speech model and language.

use rune::{El, TextEdit};
use rune_kit::TextInput;

use super::*;
use crate::rune_ui::controls::button;
use crate::transcription::models::{ModelRuntime, TranscriptionModelId};
use crate::transcription::network_asr::Settings;

pub(crate) struct Editor {
    url: TextEdit,
    model: TextEdit,
    api_key: TextEdit,
    timeout: TextEdit,
    fallback: Option<TranscriptionModelId>,
}

impl Editor {
    fn new(settings: &Settings) -> Self {
        let mut api_key = TextEdit::new(&settings.api_key);
        api_key.set_secure(true);
        Self {
            url: TextEdit::new(&settings.url),
            model: TextEdit::new(&settings.model),
            api_key,
            timeout: TextEdit::new(settings.timeout_ms.to_string()),
            fallback: settings.fallback_model,
        }
    }
}

fn draft(ui: &mut Ui) -> &mut Editor {
    ui.network_asr
        .get_or_insert_with(|| Editor::new(&ui.settings.network_asr))
}

pub(super) fn rows(ui: &Ui, p: Paint, layer: &mut Vec<El>) -> Vec<CardRow> {
    let initial = Editor::new(&ui.settings.network_asr);
    let editor = ui.network_asr.as_ref().unwrap_or(&initial);
    let fields = [
        ("network-url", tr("Server address"), &editor.url, 0),
        ("network-model", tr("Server model"), &editor.model, 1),
        ("network-key", tr("API key"), &editor.api_key, 2),
        (
            "network-timeout",
            tr("Server timeout (ms)"),
            &editor.timeout,
            3,
        ),
    ];
    let mut rows: Vec<CardRow> = fields
        .into_iter()
        .map(|(key, label, field, index)| {
            let input = TextInput::new(field)
                .placeholder(label)
                .width(Some(240.0))
                .on_edit(move |ui: &mut Ui| {
                    let editor = draft(ui);
                    match index {
                        0 => &mut editor.url,
                        1 => &mut editor.model,
                        2 => &mut editor.api_key,
                        _ => &mut editor.timeout,
                    }
                });
            let input = if index == 2 { input.secure() } else { input };
            icon_row(
                p,
                key,
                &WAVE,
                label,
                None,
                input.build(p.k).key(format!("{key}-input")),
            )
            .into()
        })
        .collect();
    let mut models: Vec<_> = transcription_models::all_models()
        .into_iter()
        .filter(|m| {
            m.available()
                && matches!(m.runtime, ModelRuntime::Gguf(_))
                && transcription_models::is_installed(m, m.default_language())
        })
        .map(|m| (m.id, m.name.to_string()))
        .collect();
    models.sort_by(|a, b| a.1.cmp(&b.1));
    // Preserve a saved choice whose file has since disappeared, so it is visible
    // and can be cleared; never silently replace it with another local model.
    if let Some(id) = editor.fallback
        && !models.iter().any(|m| m.0 == id)
    {
        models.push((
            id,
            format!(
                "{} ({})",
                transcription_models::definition(id).name,
                tr("Not installed")
            ),
        ));
    }
    let mut labels = vec![tr("None").to_string()];
    labels.extend(models.iter().map(|m| m.1.clone()));
    let selected = editor
        .fallback
        .and_then(|id| models.iter().position(|m| m.0 == id))
        .map_or(0, |i| i + 1);
    let control = quiet_select(
        ui,
        p,
        Menu::Pick("network-fallback"),
        "network-fallback-select".into(),
        tr("Local fallback model"),
        labels,
        selected,
        move |ui, i| draft(ui).fallback = i.checked_sub(1).map(|i| models[i].0),
        layer,
    );
    rows.push(
        icon_row(
            p,
            "network-fallback",
            &WAVE,
            tr("Local fallback model"),
            None,
            control,
        )
        .into(),
    );
    rows.push(
        icon_row(
            p,
            "network-save",
            &WAVE,
            tr("Network server"),
            None,
            button(
                p,
                "network-save-button",
                tr("Save"),
                ButtonKind::Secondary,
                save,
            ),
        )
        .into(),
    );
    rows
}

fn save(ui: &mut Ui, _: &mut Tx) {
    let editor = draft(ui);
    let Ok(timeout_ms) = editor.timeout.text.trim().parse() else {
        ui.error = Some(tr("Server timeout must be between 1 and 60000 ms").into());
        return;
    };
    let settings = Settings {
        url: editor.url.text.trim().trim_end_matches('/').into(),
        model: editor.model.text.trim().into(),
        api_key: editor.api_key.text.clone(),
        timeout_ms,
        fallback_model: editor.fallback,
    };
    if let Err(error) = settings.validate() {
        ui.error = Some(error.to_string());
        return;
    }
    if ui.update(|candidate| candidate.network_asr = settings) {
        ui.network_asr = None;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn network_server_fields_save_through_the_host_and_mask_the_key() {
        let mut ui = Ui::with(
            crate::app_settings::AppSettings::default(),
            crate::rune_ui::Service::Fixture(Vec::new()),
        );
        let (_, apply) = crate::rune_ui::SCENES
            .iter()
            .find(|(name, _)| *name == "network-server-settings")
            .unwrap();
        apply(&mut ui);
        let text =
            rune::text::TextSystem::new(rune_theme_opencode::FONTS, rune_theme_opencode::FAMILIES);
        let mut rt = crate::rune_ui::offscreen::runtime(
            ui,
            crate::rune_ui::view,
            (980.0, 1720.0),
            rune::Env {
                system_dark: false,
                scale: 2.0,
            },
            text,
        );
        rt.settle_all();
        rt.frame(0.0);
        let elements = rt.elements();
        assert!(
            elements
                .iter()
                .any(|e| e.text.as_deref() == Some("Server address"))
        );
        assert!(!elements.iter().any(|e| {
            e.text
                .as_deref()
                .is_some_and(|s| s.contains("fixture-api-key"))
        }));
        assert!(rt.find("network-save-button").is_some());
        draft(&mut rt.state).model = TextEdit::new("qwen3-asr");
        save(&mut rt.state, &mut Tx::default());
        assert_eq!(rt.state.saved, 1);
        assert_eq!(rt.state.settings.network_asr.model, "qwen3-asr");
        assert_eq!(rt.state.settings.network_asr.url, "http://127.0.0.1:18900");
        assert_eq!(rt.state.settings.network_asr.api_key, "fixture-api-key");
        assert!(rt.state.network_asr.is_none());
    }
}
