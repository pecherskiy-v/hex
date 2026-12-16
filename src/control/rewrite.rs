//! CLI and MCP access to saved rewrite settings and the Ollama catalog.

use std::fmt;

use clap::Subcommand;
use color_eyre::eyre::{Result, eyre};
use serde::Serialize;

use crate::app_settings::{AppSettings, RewriteProvider};
use crate::dictation::processor::load_ollama_models;

use super::ControlCommand;
use super::cli::{self, Output};

const PROVIDER: &str = "dictation_processing.rewrite.provider";
pub(super) const BASE_URL: &str = "dictation_processing.rewrite.local_base_url";
const DEFAULT_MODEL: &str = "dictation_processing.rewrite.local_default_model";

#[derive(Subcommand, Debug)]
pub enum Command {
    /// Show which rewrite provider is configured and whether Ollama answers.
    Status {
        /// Print JSON.
        #[arg(long)]
        json: bool,
    },
    /// List models installed on the configured Ollama server.
    Models {
        /// Query this Ollama base URL for this invocation.
        #[arg(long, value_name = "URL")]
        url: Option<String>,
        /// Print JSON.
        #[arg(long)]
        json: bool,
    },
    /// Select opencode or local in the running Hex.
    Use {
        provider: String,
        /// Save this Ollama URL along with the provider.
        #[arg(long, value_name = "URL")]
        url: Option<String>,
        #[command(flatten)]
        output: Output,
    },
    /// Set the default Ollama model or a mode's rewrite model in the running Hex.
    Model {
        name: String,
        #[arg(long, value_name = "NAME")]
        mode: Option<String>,
        #[command(flatten)]
        output: Output,
    },
}

pub(super) fn run(command: Command) -> u8 {
    match command {
        Command::Use {
            provider,
            url,
            output,
        } => cli::send(set_provider(provider, url), output),
        Command::Model { name, mode, output } => match set_model(name, mode) {
            Ok(command) => cli::send(command, output),
            Err(error) => cli::print(error.into(), output),
        },
        Command::Status { json } => cli::report(status().and_then(|value| show(value, json))),
        Command::Models { url, json } => {
            cli::report(models(url).and_then(|value| show(value, json)))
        }
    }
}

fn show(value: impl Serialize + fmt::Display, json: bool) -> Result<()> {
    print!("{}", render(value, json)?);
    Ok(())
}

fn render(value: impl Serialize + fmt::Display, json: bool) -> Result<String> {
    Ok(if json {
        format!("{}\n", serde_json::to_string(&value)?)
    } else {
        value.to_string()
    })
}

fn read_settings() -> Result<AppSettings> {
    AppSettings::read_from(&crate::app_settings::path()?).map(|(settings, _)| settings)
}

#[derive(Serialize)]
pub(crate) struct Status {
    provider: RewriteProvider,
    local_base_url: String,
    local_default_model: String,
    lab_enabled: bool,
    ollama_available: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    ollama_error: Option<String>,
}

impl fmt::Display for Status {
    fn fmt(&self, out: &mut fmt::Formatter<'_>) -> fmt::Result {
        let provider = match self.provider {
            RewriteProvider::OpenCode => "opencode",
            RewriteProvider::Local => "local",
        };
        let lab = if self.lab_enabled { "on" } else { "off" };
        writeln!(out, "Provider: {provider}")?;
        writeln!(out, "Ollama URL: {}", self.local_base_url)?;
        writeln!(out, "Default Ollama model: {}", self.local_default_model)?;
        writeln!(out, "Local rewrite lab: {lab}")?;
        match &self.ollama_error {
            Some(error) => writeln!(out, "Ollama: unavailable ({error})"),
            None => writeln!(out, "Ollama: available"),
        }
    }
}

pub(crate) fn status() -> Result<Status> {
    Ok(status_for(read_settings()?))
}

const OLLAMA_UNAVAILABLE: &str = "Ollama is unavailable";

pub(crate) fn mcp_status() -> Result<Status> {
    let mut status = status()?;
    status.ollama_error = status.ollama_error.map(|_| OLLAMA_UNAVAILABLE.into());
    Ok(status)
}

pub(crate) fn mcp_models() -> Result<Models> {
    models(None).map_err(|_| eyre!(OLLAMA_UNAVAILABLE))
}

fn status_for(settings: AppSettings) -> Status {
    let lab_enabled = crate::labs::Feature::LocalRewrite.on(&settings);
    let rewrite = settings.dictation_processing.rewrite;
    let ollama_error = load_ollama_models(&rewrite.local_base_url)
        .err()
        .map(|error| error.to_string());
    Status {
        provider: rewrite.provider,
        local_base_url: rewrite.local_base_url,
        local_default_model: rewrite.local_default_model,
        lab_enabled,
        ollama_available: ollama_error.is_none(),
        ollama_error,
    }
}

#[derive(Serialize)]
pub(crate) struct Models {
    base_url: String,
    models: Vec<String>,
}

impl fmt::Display for Models {
    fn fmt(&self, out: &mut fmt::Formatter<'_>) -> fmt::Result {
        for model in &self.models {
            writeln!(out, "{model}")?;
        }
        Ok(())
    }
}

pub(crate) fn models(url: Option<String>) -> Result<Models> {
    let base_url = match url {
        Some(url) => url,
        None => read_settings()?.dictation_processing.rewrite.local_base_url,
    };
    let models = load_ollama_models(&base_url)?;
    Ok(Models { base_url, models })
}

pub(crate) fn set_provider(provider: String, base_url: Option<String>) -> ControlCommand {
    match base_url {
        Some(base_url) => ControlCommand::SettingsApply {
            values: [
                (PROVIDER.into(), provider.into()),
                (BASE_URL.into(), base_url.into()),
            ]
            .into_iter()
            .collect(),
        },
        None => ControlCommand::SettingsSet {
            key: PROVIDER.into(),
            value: provider,
        },
    }
}

pub(crate) fn set_model(
    model: String,
    mode: Option<String>,
) -> std::result::Result<ControlCommand, super::ControlError> {
    let model = model.trim();
    if model.is_empty() {
        return Err(super::ControlError::new(
            "invalid-value",
            "A rewrite model name is required",
        ));
    }
    Ok(match mode {
        Some(mode) => ControlCommand::RewriteSetModeModel {
            mode,
            model: model.into(),
        },
        None => ControlCommand::SettingsSet {
            key: DEFAULT_MODEL.into(),
            value: model.into(),
        },
    })
}

pub(crate) fn write(command: ControlCommand) -> Result<super::ControlReply> {
    match cli::request(command) {
        super::ControlReply::Error { code, message } => Err(eyre!("{message} ({code})")),
        reply => Ok(reply),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use clap::Parser;
    use serde_json::json;

    use crate::app_settings::DictationMode;
    use crate::control::settings::{apply, apply_all, set_rewrite_mode_model};
    use crate::desktop::opencode_service::tests::serve;

    #[test]
    fn rewrite_cli_parses_reads_and_settings_changes() {
        let parse = |arguments: &[&str]| crate::Cli::try_parse_from(arguments).unwrap().command;
        use crate::{Command as Top, control::cli::ControlCli::Rewrite};
        assert!(matches!(
            parse(&["hex", "rewrite", "models", "--url", "http://localhost:3000", "--json"]),
            Some(Top::Control(Rewrite { command: Command::Models { url: Some(url), json: true } }))
                if url == "http://localhost:3000"
        ));
        assert!(matches!(
            parse(&["hex", "rewrite", "status"]),
            Some(Top::Control(Rewrite {
                command: Command::Status { json: false }
            }))
        ));
        assert!(matches!(
            parse(&["hex", "rewrite", "model", "qwen3:4b", "--mode", "Work Notes"]),
            Some(Top::Control(Rewrite { command: Command::Model { name, mode: Some(mode), .. } }))
                if name == "qwen3:4b" && mode == "Work Notes"
        ));
        assert!(matches!(
            parse(&["hex", "rewrite", "use", "local"]),
            Some(Top::Control(Rewrite { command: Command::Use { provider, url: None, .. } }))
                if provider == "local"
        ));
    }

    #[test]
    fn rewrite_reads_render_the_catalog_and_report_availability() {
        let catalog = r#"{"models":[{"name":"qwen3:4b"},{"name":"ministral-3:3b"}]}"#;
        let (url, server) = serve(vec![
            ("GET /api/tags".into(), 200, catalog.into()),
            ("GET /api/tags".into(), 200, r#"{"models":[]}"#.into()),
            ("GET /api/tags".into(), 503, r#"{"models":[]}"#.into()),
        ]);
        let models = models(Some(url.clone())).unwrap();
        assert_eq!(
            render(&models, false).unwrap(),
            "ministral-3:3b\nqwen3:4b\n"
        );
        assert_eq!(
            serde_json::from_str::<serde_json::Value>(&render(&models, true).unwrap()).unwrap(),
            json!({"base_url": url, "models": ["ministral-3:3b", "qwen3:4b"]})
        );
        let mut settings = AppSettings::default();
        settings.dictation_processing.rewrite.local_base_url = url.clone();
        let status = status_for(settings.clone());
        assert!(status.ollama_available);
        assert_eq!(
            serde_json::to_value(&status).unwrap(),
            json!({
                "provider": "opencode",
                "local_base_url": url,
                "local_default_model": settings.dictation_processing.rewrite.local_default_model,
                "lab_enabled": false,
                "ollama_available": true
            })
        );
        let unavailable = status_for(settings);
        assert!(!unavailable.ollama_available);
        assert!(
            render(unavailable, false)
                .unwrap()
                .contains("Ollama: unavailable")
        );
        server.join().unwrap();
    }

    #[test]
    fn rewrite_writes_use_validated_settings_changes() {
        let rules = crate::rune_ui::shortcut_rules();
        let mut before = AppSettings::default();
        let ControlCommand::SettingsApply { values } =
            set_provider("local".into(), Some("http://localhost:3000/ollama".into()))
        else {
            panic!("provider and URL must be applied together");
        };
        for url in ["file:///tmp/ollama", "http://example.com"] {
            assert_eq!(
                apply(&before, BASE_URL, url, &rules).unwrap_err().code,
                "invalid-value"
            );
            let mut invalid = values.clone();
            invalid.insert(BASE_URL.into(), json!(url));
            assert_eq!(
                apply_all(&before, &invalid, &rules).unwrap_err().code,
                "invalid-value"
            );
        }
        let mut invalid = values.clone();
        invalid.insert(PROVIDER.into(), json!("unknown"));
        assert_eq!(
            apply_all(&before, &invalid, &rules).unwrap_err().code,
            "invalid-value"
        );
        before = apply_all(&before, &values, &rules).unwrap().settings;
        assert_eq!(
            before.dictation_processing.rewrite.provider,
            RewriteProvider::Local
        );
        assert_eq!(
            before.dictation_processing.rewrite.local_base_url,
            "http://localhost:3000/ollama"
        );
        assert!(!before.labs.local_rewrite);

        let ControlCommand::SettingsSet { key, value } =
            set_model("qwen3:4b".into(), None).unwrap()
        else {
            panic!("default model must use settings set");
        };
        before = apply(&before, &key, &value, &rules).unwrap().settings;
        assert_eq!(
            before.dictation_processing.rewrite.local_default_model,
            "qwen3:4b"
        );
        before.dictation_processing.modes.push(DictationMode {
            name: "Work Notes".into(),
            ..Default::default()
        });
        before.dictation_processing.modes[0].post_processing.model =
            Some("anthropic/claude-haiku-4-5".into());
        let ControlCommand::RewriteSetModeModel { mode, model } =
            set_model("ministral-3:3b".into(), Some("work notes".into())).unwrap()
        else {
            panic!("named mode must be resolved by the host");
        };
        let change = set_rewrite_mode_model(&before, &mode, &model, &rules).unwrap();
        // The provider is Local, so the mode's Ollama model is the one set;
        // the OpenCode key saved there stays for OpenCode.
        let mut expected = before.clone();
        expected.dictation_processing.modes[0]
            .post_processing
            .local_model = Some(model.clone());
        assert_eq!(change.settings, expected);
        assert!(
            !set_rewrite_mode_model(&expected, &mode, &model, &rules)
                .unwrap()
                .changed(&expected)
        );
        assert_eq!(
            set_rewrite_mode_model(&before, "missing", &model, &rules)
                .unwrap_err()
                .code,
            "unknown-mode"
        );
        let global = set_rewrite_mode_model(&before, "Global", &model, &rules)
            .unwrap()
            .settings;
        assert_eq!(
            global
                .dictation_processing
                .default_mode
                .post_processing
                .local_model,
            Some(model)
        );
        assert_eq!(
            global.dictation_processing.modes,
            before.dictation_processing.modes
        );
        let mut opencode = before.clone();
        opencode.dictation_processing.rewrite.provider = RewriteProvider::OpenCode;
        let opencode =
            set_rewrite_mode_model(&opencode, &mode, "opencode/gemini-3.1-flash-lite", &rules)
                .unwrap()
                .settings;
        let processing = &opencode.dictation_processing.modes[0].post_processing;
        assert_eq!(
            processing.model.as_deref(),
            Some("opencode/gemini-3.1-flash-lite")
        );
        assert_eq!(processing.local_model, None);
    }
}
