//! What happens to a dictation's text before it pastes: Global's steps and
//! the modes chosen by application or website.

use color_eyre::eyre::{Result, WrapErr, ensure};
use serde::{Deserialize, Serialize};

use super::{KeyboardModelChoice, TextReplacement};
use crate::dictation::vocabulary::{VocabularyEntry, serialize_saved};

#[derive(Clone, Debug, Deserialize, PartialEq, Serialize)]
#[serde(default)]
pub struct DictationProcessingSettings {
    pub default_mode: DictationMode,
    pub modes: Vec<DictationMode>,
    pub rewrite: RewriteSettings,
}

impl Default for DictationProcessingSettings {
    fn default() -> Self {
        Self {
            default_mode: DictationMode {
                name: "Global".into(),
                ..Default::default()
            },
            modes: Vec::new(),
            rewrite: RewriteSettings::default(),
        }
    }
}

#[derive(Clone, Copy, Debug, Default, Deserialize, Eq, PartialEq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum RewriteProvider {
    #[default]
    OpenCode,
    Local,
}

#[derive(Clone, Debug, Deserialize, PartialEq, Serialize)]
#[serde(default)]
pub struct RewriteSettings {
    pub provider: RewriteProvider,
    pub local_base_url: String,
    pub local_default_model: String,
    pub local_connect_timeout_ms: u64,
    pub local_keep_alive: String,
}

impl RewriteSettings {
    /// Validate the configured Ollama URL without performing DNS lookups.
    pub(crate) fn validate_base_url(base: &str) -> Result<url::Url> {
        let url = url::Url::parse(base.trim()).wrap_err("Invalid local rewrite base URL")?;
        ensure!(
            matches!(url.scheme(), "http" | "https")
                && url.has_host()
                && url.username().is_empty()
                && url.password().is_none()
                && url.query().is_none()
                && url.fragment().is_none(),
            "Local rewrite needs an HTTP or HTTPS base URL without credentials, query, or fragment"
        );
        let local = match url.host() {
            Some(url::Host::Ipv4(ip)) => crate::net::is_local_ip(ip.into()),
            Some(url::Host::Ipv6(ip)) => crate::net::is_local_ip(ip.into()),
            Some(url::Host::Domain(host)) => {
                let host = host.strip_suffix('.').unwrap_or(host);
                host == "localhost"
                    || host
                        .strip_suffix(".local")
                        .is_some_and(|name| !name.is_empty())
            }
            None => false,
        };
        ensure!(
            local,
            "Ollama must use a local network address (loopback, private IPv4, link-local, IPv6 ULA, localhost, or a .local hostname)"
        );
        Ok(url)
    }
}

impl Default for RewriteSettings {
    fn default() -> Self {
        Self {
            provider: RewriteProvider::OpenCode,
            local_base_url: "http://127.0.0.1:11434".into(),
            local_default_model: "ministral-3:3b".into(),
            local_connect_timeout_ms: 300,
            local_keep_alive: "30m".into(),
        }
    }
}

#[derive(Clone, Debug, Default, Deserialize, PartialEq, Serialize)]
#[serde(default)]
pub struct DictationMode {
    pub name: String,
    pub applications: Vec<String>,
    pub browser_hosts: Vec<String>,
    pub replacements: Vec<TextReplacement>,
    pub transformations: Vec<String>,
    pub post_processing: DictationPostProcessing,
    /// The speech model and language this mode selects while it matches the
    /// foreground app (Labs › Switch model with app). None means don't switch.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub speech: Option<KeyboardModelChoice>,
    /// Names heard and spelled here ahead of the shared vocabulary.
    #[serde(
        skip_serializing_if = "Vec::is_empty",
        serialize_with = "serialize_saved"
    )]
    pub vocabulary: Vec<VocabularyEntry>,
    /// Rewrite this mode's dictations into plain, neutral wording on this Mac
    /// (Labs › Neutral voice, macOS). Off for every existing mode.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub neutral_voice: bool,
    /// Restructure this mode's dictations into a short prompt for a coding
    /// agent on this Mac (Labs › Rewrite as a prompt, macOS). Off for every
    /// existing mode.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub prompt_rewrite: bool,
}

/// Persisted rewrite settings for one mode.
#[derive(Clone, Debug, Deserialize, Eq, PartialEq, Serialize)]
#[serde(default)]
pub struct DictationPostProcessing {
    pub enabled: bool,
    pub prompt: String,
    /// Optional OpenCode `provider/model` key. Never sent to Ollama: a mode
    /// that keeps one from before switching the provider rewrites with its
    /// [`Self::local_model`], else the provider's default.
    pub model: Option<String>,
    /// The Ollama model this mode rewrites with while the provider is Local
    /// (Labs › Local rewrite). None uses the provider's default model. A mode
    /// saved before the field loads with None.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub local_model: Option<String>,
    pub variant: Option<String>,
    pub deadline_seconds: u64,
    /// Dictations under this many words paste without the rewrite (Labs ›
    /// Paste short dictations fast). 0, every existing mode's
    /// value, always rewrites.
    #[serde(default, skip_serializing_if = "is_zero")]
    pub skip_under_words: u32,
}

fn is_zero(words: &u32) -> bool {
    *words == 0
}

impl Default for DictationPostProcessing {
    fn default() -> Self {
        Self {
            enabled: false,
            prompt: "Rewrite the transcript into clear, natural text while preserving the speaker's intended meaning.".into(),
            model: None,
            local_model: None,
            variant: None,
            deadline_seconds: 30,
            skip_under_words: 0,
        }
    }
}

impl DictationPostProcessing {
    /// The Ollama model this mode rewrites with: its own choice, else the
    /// Local provider's `default`.
    pub(crate) fn ollama_model<'a>(&'a self, default: &'a str) -> &'a str {
        self.local_model
            .as_deref()
            .map(str::trim)
            .filter(|model| !model.is_empty())
            .unwrap_or(default)
    }
}

#[cfg(test)]
mod tests {
    use super::{DictationMode, DictationPostProcessing};

    /// A mode saved before Labs › Neutral voice has no field, and loads with
    /// the stage off.
    #[test]
    fn a_mode_without_neutral_voice_loads_it_off() {
        let mode: DictationMode = serde_json::from_str(
            r#"{"name":"Chat","applications":["Slack"],"replacements":[],"transformations":[]}"#,
        )
        .unwrap();
        assert!(!mode.neutral_voice);
        assert!(!mode.prompt_rewrite);
    }

    #[test]
    fn a_mode_keeps_its_short_dictation_cutoff() {
        let mode: DictationMode = serde_json::from_str(
            r#"{"name":"Terminal","post_processing":{"enabled":true,"skip_under_words":30}}"#,
        )
        .unwrap();
        assert_eq!(mode.post_processing.skip_under_words, 30);
        let saved = serde_json::to_value(&mode).unwrap();
        assert_eq!(saved["post_processing"]["skip_under_words"], 30);
        let off = serde_json::to_value(DictationMode::default()).unwrap();
        assert!(off["post_processing"].get("skip_under_words").is_none());
    }

    #[test]
    fn a_mode_keeps_its_prompt_rewrite_choice() {
        let mode: DictationMode =
            serde_json::from_str(r#"{"name":"Terminal","prompt_rewrite":true}"#).unwrap();
        assert!(mode.prompt_rewrite);
        let saved = serde_json::to_value(&mode).unwrap();
        assert_eq!(saved["prompt_rewrite"], true);
        let off = serde_json::to_value(DictationMode::default()).unwrap();
        assert!(off.get("prompt_rewrite").is_none());
    }

    #[test]
    fn a_mode_keeps_its_neutral_voice_choice() {
        let mode: DictationMode =
            serde_json::from_str(r#"{"name":"Chat","neutral_voice":true}"#).unwrap();
        assert!(mode.neutral_voice);
        let saved = serde_json::to_value(&mode).unwrap();
        assert_eq!(saved["neutral_voice"], true);
    }

    /// A mode's OpenCode key and its Ollama model are saved apart: a mode
    /// saved before the Ollama field loads with no Ollama choice and falls
    /// back to the provider's default, and an unset choice writes no key.
    #[test]
    fn a_mode_keeps_its_opencode_and_ollama_models_apart() {
        let mode: DictationMode =
            serde_json::from_str(r#"{"name":"Chat","post_processing":{"model":"provider/model"}}"#)
                .unwrap();
        assert_eq!(
            mode.post_processing.model.as_deref(),
            Some("provider/model")
        );
        assert_eq!(mode.post_processing.local_model, None);
        assert_eq!(
            mode.post_processing.ollama_model("ministral-3:3b"),
            "ministral-3:3b"
        );
        let saved = serde_json::to_value(&mode).unwrap();
        assert!(saved["post_processing"].get("local_model").is_none());

        let mode: DictationMode = serde_json::from_str(
            r#"{"name":"Chat","post_processing":{"model":"provider/model","local_model":"namespace/qwen3:4b"}}"#,
        )
        .unwrap();
        assert_eq!(
            mode.post_processing.local_model.as_deref(),
            Some("namespace/qwen3:4b")
        );
        assert_eq!(
            mode.post_processing.ollama_model("ministral-3:3b"),
            "namespace/qwen3:4b"
        );
        let saved = serde_json::to_value(&mode).unwrap();
        assert_eq!(
            saved["post_processing"]["local_model"],
            "namespace/qwen3:4b"
        );
        assert_eq!(saved["post_processing"]["model"], "provider/model");

        let blank = DictationPostProcessing {
            local_model: Some("  ".into()),
            ..DictationPostProcessing::default()
        };
        assert_eq!(blank.ollama_model("ministral-3:3b"), "ministral-3:3b");
    }

    /// An off mode writes no key, so an existing settings file isn't
    /// rewritten with `"neutral_voice": false`.
    #[test]
    fn an_off_mode_serializes_without_neutral_voice() {
        let saved = serde_json::to_value(DictationMode::default()).unwrap();
        assert!(saved.get("neutral_voice").is_none());
    }
}
