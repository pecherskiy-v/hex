//! Ollama settings and the per-window catalog shared by all dictation modes.

use std::sync::mpsc::{self, Receiver, TryRecvError};
use std::time::{Duration, Instant};

use rune::{El, TextEdit, row, text};
use rune_kit::TextInput;

use super::controls::{ButtonKind, Choice, Paint, note, select, setting_row};
use super::lists::row_button;
use super::models::{self, Target};
use super::{Menu, Ui, settings::toggle_menu};
use crate::app_settings::{AppSettings, RewriteProvider, RewriteSettings};
use crate::desktop::i18n::tr;
use crate::dictation::processor::load_ollama_models;

/// How soon a failed catalog is asked for again while the pane shows it, so
/// a server that starts later appears without a refresh.
const RETRY_AFTER: Duration = Duration::from_secs(3);

#[derive(Default)]
pub(super) struct LocalRewrite {
    address: Option<(String, TextEdit)>,
    address_error: Option<String>,
    requested: Option<String>,
    pending: Option<Receiver<Option<Vec<String>>>>,
    catalog: Catalog,
    /// When the last request failed, to ask again; None until one does.
    failed_at: Option<Instant>,
}

#[derive(Default)]
enum Catalog {
    #[default]
    Loading,
    Ready(Vec<String>),
    Failed,
}

impl LocalRewrite {
    pub(super) fn poll(&mut self, base: Option<&str>) -> bool {
        let mut changed = false;
        if let Some(pending) = &self.pending {
            let result = match pending.try_recv() {
                Ok(result) => result,
                Err(TryRecvError::Disconnected) => None,
                Err(TryRecvError::Empty) => return false,
            };
            self.pending = None;
            self.catalog = result.map_or(Catalog::Failed, Catalog::Ready);
            self.failed_at = matches!(self.catalog, Catalog::Failed).then(Instant::now);
            changed = true;
        }
        // A new address loads, shown as loading. A failed catalog is asked
        // for again every few seconds while a pane shows it; the failure
        // stays on screen until a list arrives.
        let retry =
            self.pending.is_none() && self.failed_at.is_some_and(|at| at.elapsed() >= RETRY_AFTER);
        if let Some(base) = base
            && (self.requested.as_deref() != Some(base) || retry)
        {
            let address = base.to_owned();
            let (send, receive) = mpsc::channel();
            let _ = std::thread::Builder::new()
                .name("ollama-model-list".into())
                .spawn(move || {
                    let _ = send.send(load_ollama_models(&address).ok());
                });
            self.requested = Some(base.to_owned());
            self.pending = Some(receive);
            self.failed_at = None;
            if !retry {
                self.catalog = Catalog::Loading;
                changed = true;
            }
        }
        changed
    }

    fn catalog_at(&self, base: &str) -> &Catalog {
        if self.requested.as_deref() == Some(base) {
            &self.catalog
        } else {
            &Catalog::Loading
        }
    }

    pub(super) fn fixture(base: &str, models: &[&str]) -> Self {
        Self {
            requested: Some(base.into()),
            catalog: Catalog::Ready(models.iter().map(|name| (*name).into()).collect()),
            ..Self::default()
        }
    }
}

pub(super) fn lab_enabled(settings: &AppSettings) -> bool {
    crate::labs::Feature::LocalRewrite.enabled_under(settings, crate::policy::Policy::current())
}

/// Whether modes rewrite through Ollama now: the saved provider is Local
/// and the lab is on. With the lab off, a Local selection still rewrites
/// through OpenCode, as before the lab existed.
pub(super) fn uses_ollama(settings: &AppSettings) -> bool {
    settings.dictation_processing.rewrite.provider == RewriteProvider::Local
        && lab_enabled(settings)
}

fn provider_name(provider: RewriteProvider) -> &'static str {
    match provider {
        RewriteProvider::OpenCode => "OpenCode",
        RewriteProvider::Local => "Ollama",
    }
}

pub(super) fn settings_rows(ui: &Ui, p: Paint, layer: &mut Vec<El>) -> Vec<El> {
    let settings = &ui.settings.dictation_processing.rewrite;
    let lab = lab_enabled(&ui.settings);
    let local = settings.provider == RewriteProvider::Local;
    if !lab && !local {
        return Vec::new();
    }
    // Keep Labs opt-in explicit, as with the other experimental settings.
    // An existing CLI selection can still be switched back to OpenCode.
    let choices = [RewriteProvider::OpenCode, RewriteProvider::Local]
        .into_iter()
        .filter(|provider| lab || *provider == RewriteProvider::OpenCode)
        .map(|provider| Choice {
            label: provider_name(provider).into(),
            detail: None,
            selected: settings.provider == provider,
            choose: Box::new(move |ui| {
                ui.open = None;
                models::close(ui);
                ui.update(|settings| settings.dictation_processing.rewrite.provider = provider);
            }),
        })
        .collect();
    let menu = Menu::Pick("rewrite-provider");
    let label = tr("Rewrite provider");
    let field = select(
        p,
        "rewrite-provider",
        label,
        provider_name(settings.provider),
        ui.open == Some(menu),
        choices,
        move |ui| toggle_menu(ui, menu),
        layer,
    );
    let mut rows = vec![setting_row(p, "rewrite-provider-row", label, None, field)];
    if !local {
        return rows;
    }
    if !lab {
        // The provider row stays so an earlier CLI selection can be seen and
        // switched back; until the lab is on, every mode rewrites through
        // OpenCode.
        rows.push(note(
            "ollama-lab-disabled",
            tr("Local rewrite is off in Labs: rewrites use OpenCode until you turn it on"),
            p.warning(),
        ));
        return rows;
    }

    let base = &settings.local_base_url;
    let initial = TextEdit::new(base);
    let editor = ui
        .local_rewrite
        .address
        .as_ref()
        .filter(|(saved, _)| saved == base)
        .map_or(&initial, |(_, draft)| draft);
    let label = tr("Server address");
    let input = TextInput::new(editor)
        .label(label)
        .width(Some(160.0))
        .on_edit(|ui: &mut Ui| {
            ui.local_rewrite.address_error = None;
            let base = &ui.settings.dictation_processing.rewrite.local_base_url;
            let draft = &mut ui.local_rewrite.address;
            if draft.as_ref().is_none_or(|(saved, _)| saved != base) {
                *draft = Some((base.clone(), TextEdit::new(base)));
            }
            &mut draft.as_mut().expect("address editor initialized").1
        })
        .on_submit(|ui: &mut Ui, _| refresh(ui))
        .build(p.k)
        .key("ollama-address-input");
    let action = if editor.text.trim() != base {
        tr("Save and refresh")
    } else {
        tr("Refresh")
    };
    let refresh = row_button(
        p,
        "ollama-refresh",
        action,
        ButtonKind::Secondary,
        |ui, _| {
            refresh(ui);
        },
    );
    let address = row().gap(8.0).center_y().child(input).child(refresh);
    rows.push(setting_row(p, "ollama-address", label, None, address));
    if let Some(error) = &ui.local_rewrite.address_error {
        rows.push(note("ollama-address-error", error, p.danger()));
    }
    rows.push(model_row(ui, p, None, layer));
    let status = match ui.local_rewrite.catalog_at(base) {
        Catalog::Loading => Some((tr("Loading Ollama models…"), p.muted())),
        Catalog::Failed => Some((
            tr("Could not load Ollama models. Check the server address and refresh."),
            p.danger(),
        )),
        Catalog::Ready(models) if models.is_empty() => {
            Some((tr("No models installed in Ollama"), p.muted()))
        }
        Catalog::Ready(_) => None,
    };
    if let Some((message, tone)) = status {
        rows.push(note("ollama-model-list-status", message, tone));
    }
    rows
}

fn refresh(ui: &mut Ui) {
    let base = &ui.settings.dictation_processing.rewrite.local_base_url;
    let address = ui
        .local_rewrite
        .address
        .as_ref()
        .filter(|(saved, _)| saved == base)
        .map_or(base.as_str(), |(_, draft)| draft.text.trim());
    if let Err(error) = RewriteSettings::validate_base_url(address) {
        ui.local_rewrite.address_error = Some(error.to_string());
        return;
    }
    let address = address.to_owned();
    if address != *base
        && !ui.update(|settings| settings.dictation_processing.rewrite.local_base_url = address)
    {
        ui.local_rewrite.address_error = ui.error.clone();
        return;
    }
    ui.local_rewrite.address = None;
    ui.local_rewrite.address_error = None;
    let base = &ui.settings.dictation_processing.rewrite.local_base_url;
    if ui.local_rewrite.pending.is_none() {
        ui.local_rewrite.requested = None;
    }
    if ui.live() {
        ui.local_rewrite.poll(Some(base));
    }
}

#[cfg(test)]
#[test]
fn local_rewrite_address_editor_reports_invalid_urls() {
    let mut ui = super::portal_fixture();
    let saved = ui
        .settings
        .dictation_processing
        .rewrite
        .local_base_url
        .clone();
    ui.local_rewrite.address = Some((saved.clone(), TextEdit::new("https://example.com")));
    refresh(&mut ui);
    assert_eq!(
        ui.settings.dictation_processing.rewrite.local_base_url,
        saved
    );
    assert!(
        ui.local_rewrite
            .address_error
            .as_deref()
            .is_some_and(|error| error.contains("local network address"))
    );

    ui.local_rewrite.address = Some((saved, TextEdit::new("http://ollama.local")));
    refresh(&mut ui);
    assert_eq!(
        ui.settings.dictation_processing.rewrite.local_base_url,
        "http://ollama.local"
    );
    assert!(ui.local_rewrite.address_error.is_none());
}

/// Waits for the catalog request in flight to answer.
#[cfg(test)]
fn settle_catalog(local: &mut LocalRewrite, base: &str) {
    let started = Instant::now();
    while local.pending.is_some() {
        assert!(
            started.elapsed() < Duration::from_secs(5),
            "no catalog reply"
        );
        std::thread::sleep(Duration::from_millis(10));
        local.poll(Some(base));
    }
}

/// A failed catalog is asked for again a few seconds later while a pane shows
/// it; the failure stays on screen until a list arrives, and a list that
/// arrived is left alone.
#[test]
fn a_failed_ollama_catalog_is_asked_for_again() {
    let (url, server) = crate::desktop::opencode_service::tests::serve(vec![
        ("GET /api/tags".into(), 503, r#"{"models":[]}"#.into()),
        (
            "GET /api/tags".into(),
            200,
            r#"{"models":[{"name":"qwen3:4b"}]}"#.into(),
        ),
    ]);
    let mut local = LocalRewrite::default();
    assert!(local.poll(Some(&url)));
    assert!(matches!(local.catalog_at(&url), Catalog::Loading));
    settle_catalog(&mut local, &url);
    assert!(matches!(local.catalog_at(&url), Catalog::Failed));
    assert!(local.failed_at.is_some());

    // Not before the interval has passed.
    assert!(!local.poll(Some(&url)));
    assert!(local.pending.is_none());
    assert!(matches!(local.catalog_at(&url), Catalog::Failed));

    // Once it has, the failure stays on screen while Ollama is asked again.
    local.failed_at = Some(Instant::now() - RETRY_AFTER);
    assert!(!local.poll(Some(&url)));
    assert!(local.pending.is_some());
    assert!(local.failed_at.is_none());
    assert!(matches!(local.catalog_at(&url), Catalog::Failed));
    settle_catalog(&mut local, &url);
    assert!(matches!(
        local.catalog_at(&url),
        Catalog::Ready(models) if models.as_slice() == ["qwen3:4b"]
    ));
    assert_eq!(server.join().unwrap().len(), 2);

    // A catalog that arrived is not asked for again.
    assert!(!local.poll(Some(&url)));
    assert!(local.pending.is_none());
    assert!(matches!(local.catalog_at(&url), Catalog::Ready(_)));

    // Away from the pane, nothing is asked.
    local.catalog = Catalog::Failed;
    local.failed_at = Some(Instant::now() - RETRY_AFTER);
    assert!(!local.poll(None));
    assert!(local.pending.is_none());
}

/// The Ollama model picker: the provider's default model (`mode` None), or
/// one mode's own choice over it. Picks only installed models, or Default.
pub(super) fn model_row(ui: &Ui, p: Paint, mode: Option<Target>, layer: &mut Vec<El>) -> El {
    let settings = &ui.settings.dictation_processing.rewrite;
    let (key, label, current) = if let Some(target) = mode {
        (
            "ollama-mode-model",
            tr("Model"),
            models::local_model(&ui.settings, target),
        )
    } else {
        (
            "ollama-default-model",
            tr("Default model"),
            Some(settings.local_default_model.as_str()),
        )
    };
    let installed = match ui.local_rewrite.catalog_at(&settings.local_base_url) {
        Catalog::Ready(models) => models.as_slice(),
        _ => &[],
    };
    let default = tr("Default");
    let choices: Vec<_> = mode
        .iter()
        .map(|_| None)
        .chain(installed.iter().map(|name| Some(name.as_str())))
        .map(|model| {
            let name = model.map(str::to_owned);
            Choice {
                label: model.unwrap_or(default).into(),
                detail: model
                    .is_none()
                    .then(|| settings.local_default_model.clone()),
                selected: current == model,
                choose: Box::new(move |ui| {
                    ui.open = None;
                    ui.update(|settings| {
                        if let Some(target) = mode {
                            models::set_local_model(settings, target, name.clone());
                        } else if let Some(name) = &name {
                            settings
                                .dictation_processing
                                .rewrite
                                .local_default_model
                                .clone_from(name);
                        }
                    });
                }),
            }
        })
        .collect();
    let current = current.unwrap_or(default);
    let menu = Menu::Pick(key);
    let field = if choices.is_empty() {
        text(current.to_owned())
            .font(p.k.ty.ui_medium)
            .color(p.text())
            .truncate()
    } else {
        select(
            p,
            key,
            label,
            current,
            ui.open == Some(menu),
            choices,
            move |ui| toggle_menu(ui, menu),
            layer,
        )
    };
    setting_row(p, format!("{key}-row").as_str(), label, None, field)
}
