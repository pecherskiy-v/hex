//! Rewrite controls for the selected dictation mode.

use rune::{El, col, text};
use rune_kit::{Switch, TextArea, TextInput};

use super::{Selection, mode, neutral_voice, prompt_rewrite, short_rewrite, update_mode};
use crate::app_settings::DictationMode;
use crate::desktop::i18n::tr;
use crate::desktop::opencode_catalog::OpenCodeFeature;
use crate::rune_ui::controls::{METRICS, Paint, managed_row, section, setting_row};
use crate::rune_ui::models::{self, Target};
use crate::rune_ui::{Ui, local_rewrite, platform_settings};

pub(super) fn processing(
    ui: &Ui,
    p: Paint,
    selection: Selection,
    current: &DictationMode,
    layer: &mut Vec<El>,
) -> El {
    if platform_settings::opencode_managed() {
        let row = managed_row(p, "processing-enabled", None, tr("Rewrite with OpenCode"));
        let mut rows = vec![row];
        rows.extend(neutral_voice::row(ui, p));
        rows.extend(prompt_rewrite::row(ui, p));
        return section(p, "processing", tr("Processing"), rows);
    }
    let enabled = current.post_processing.enabled;
    // Ollama rewrites only while its lab is on; a saved Local selection with
    // the lab off rewrites through OpenCode, so its rows are OpenCode's.
    let ollama = local_rewrite::uses_ollama(&ui.settings);
    // Ollama needs no catalog; OpenCode's must have loaded.
    let can_toggle = enabled || ollama || ui.models.available();
    let rewrite_label = if ollama {
        tr("Rewrite with Ollama")
    } else {
        tr("Rewrite with OpenCode")
    };
    let toggle = Switch::new(enabled)
        .disabled(!can_toggle)
        .on_toggle(|ui: &mut Ui| {
            let Some(current) = mode(&ui.settings, ui.modes.selected) else {
                return;
            };
            let enabled = !current.post_processing.enabled;
            update_mode(ui, |mode| mode.post_processing.enabled = enabled);
        })
        .build(p.k)
        .key("processing-toggle")
        .label(rewrite_label);
    let reason = if ollama {
        None
    } else if can_toggle {
        Some(tr("Sends the transcript to your OpenCode model"))
    } else {
        models::unavailable_reason(ui, OpenCodeFeature::Transformation)
    };
    let mut rows = local_rewrite::settings_rows(ui, p, layer);
    rows.push(setting_row(
        p,
        "processing-enabled",
        rewrite_label,
        reason,
        toggle,
    ));
    // Labs › Neutral voice and Rewrite as a prompt replace the rewrite for
    // this mode, so their rows sit beside the rewrite toggle, not inside it.
    rows.extend(neutral_voice::row(ui, p));
    rows.extend(prompt_rewrite::row(ui, p));
    if enabled {
        rows.extend(models::rows(ui, p, Target::Mode(selection), layer));
        rows.extend(short_rewrite::row(ui, p));
        rows.push(setting_row(
            p,
            "deadline",
            tr("Deadline"),
            Some(tr("Seconds")),
            TextInput::new(&ui.modes.editor.deadline)
                .label(tr("Deadline"))
                .placeholder("30")
                .width(Some(96.0))
                .on_edit(|ui: &mut Ui| &mut ui.modes.editor.deadline)
                .build(p.k)
                .key("deadline-field"),
        ));
        rows.push(
            col()
                .key("instructions")
                .px(METRICS.row_px)
                .py(8.0)
                .gap(METRICS.label_gap)
                .child(
                    text(tr("Instructions"))
                        .key("title")
                        .font(p.k.ty.ui)
                        .color(p.text()),
                )
                .child(
                    TextArea::new(&ui.modes.editor.prompt)
                        .placeholder(if ollama {
                            tr("Describe how Ollama should rewrite your dictation…")
                        } else {
                            tr("Describe how OpenCode should rewrite your dictation…")
                        })
                        .rows(4)
                        .width(None)
                        .return_inserts_newline(true)
                        .on_edit(|ui: &mut Ui| &mut ui.modes.editor.prompt)
                        .build(p.k)
                        .key("prompt"),
                ),
        );
    }
    if !ollama && let Some(notice) = models::unavailable(ui, p, OpenCodeFeature::Transformation) {
        rows.push(notice);
    }
    section(p, "processing", tr("Processing"), rows)
}
