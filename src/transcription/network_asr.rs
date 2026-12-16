//! OpenAI-compatible ASR with optional live streams. Never logs credentials or text.

mod capabilities;
mod stream;

use std::sync::{LazyLock, RwLock};
use std::time::{Duration, Instant};

use color_eyre::eyre::{Result, bail, eyre};
use serde::{Deserialize, Serialize};

use super::models::{self, ModelRuntime, TranscriptionModelId, TranscriptionSelection};
use super::transcript::Transcript;

#[cfg(target_os = "macos")]
type Fallback = super::WarmTranscriber;
#[cfg(not(target_os = "macos"))]
type Fallback = super::local_transcriber::WarmLocal;

#[derive(Clone, Deserialize, PartialEq, Serialize)]
#[serde(default)]
pub struct Settings {
    pub url: String,
    pub model: String,
    pub api_key: String,
    pub timeout_ms: u64,
    pub fallback_model: Option<TranscriptionModelId>,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            url: String::new(),
            model: "whisper-1".into(),
            api_key: String::new(),
            timeout_ms: 1000,
            fallback_model: None,
        }
    }
}

impl Settings {
    pub(crate) fn validate(&self) -> Result<()> {
        validate_url(&self.url)?;
        if !(1..=60_000).contains(&self.timeout_ms) {
            bail!("Timeout must be between 1 and 60000 ms");
        }
        if !self.api_key.is_empty()
            && ureq::http::HeaderValue::from_str(&format!("Bearer {}", self.api_key)).is_err()
        {
            bail!("The API key contains invalid header characters");
        }
        if self.fallback_model.is_some() {
            fallback_selection(self, "auto", models::is_installed)?;
        }
        Ok(())
    }
}

impl std::fmt::Debug for Settings {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("NetworkAsrSettings")
            .field("model", &self.model)
            .field("api_key", &if self.api_key.is_empty() { "" } else { "***" })
            .field("timeout_ms", &self.timeout_ms)
            .field("fallback_model", &self.fallback_model)
            .finish_non_exhaustive()
    }
}

static SETTINGS: LazyLock<RwLock<Settings>> = LazyLock::new(Default::default);
const CACHE_IDLE: Duration = Duration::from_secs(60);
const MAX_RESPONSE: u64 = 1024 * 1024;

pub fn apply(settings: &Settings) {
    *SETTINGS.write().unwrap_or_else(|e| e.into_inner()) = settings.clone();
}

pub struct NetworkAsr {
    pub(crate) selection: TranscriptionSelection,
    fallback: Fallback,
    last_fallback: Option<Instant>,
    capabilities: capabilities::Capabilities,
}

impl NetworkAsr {
    pub(crate) fn load(selection: &TranscriptionSelection) -> Result<Self> {
        models::validate(selection)?;
        Ok(Self {
            selection: selection.clone(),
            fallback: Fallback::default(),
            last_fallback: None,
            capabilities: capabilities::Capabilities::load(),
        })
    }

    pub(crate) fn refresh(&mut self) {
        self.capabilities.refresh();
        if self
            .last_fallback
            .is_some_and(|used| used.elapsed() >= CACHE_IDLE)
        {
            self.fallback = Fallback::default();
            self.last_fallback = None;
        }
    }

    pub(crate) fn stream_options(&self) -> Option<&transcribe_cpp::StreamOptions> {
        self.capabilities.options()
    }

    pub(crate) fn with_live<R>(
        &mut self,
        cancel: &transcribe_cpp::CancelToken,
        drive: impl FnOnce(
            &mut dyn super::engine::streaming::StreamFeed,
            super::engine::streaming::LiveOptions,
        ) -> R,
    ) -> transcribe_cpp::Result<R> {
        use super::engine::streaming::LiveOptions;
        let fail = |message: &str| transcribe_cpp::Error::NotImplemented(message.into());
        if !crate::labs::network_server() || self.stream_options().is_none() {
            return Err(fail("Network server streaming is unavailable"));
        }
        let settings = SETTINGS.read().unwrap_or_else(|e| e.into_inner()).clone();
        let entries = crate::dictation::vocabulary::transcription_entries();
        match stream::NetworkStream::open(
            &settings,
            &self.selection.language,
            &prompt(&entries),
            cancel,
        ) {
            Ok(mut stream) => return Ok(drive(&mut stream, LiveOptions::network())),
            Err(_) if cancel.is_cancelled() => return Err(fail("Network stream abandoned")),
            Err(_) => {
                tracing::warn!("Network stream unavailable; trying the installed local fallback")
            }
        }
        let selection =
            fallback_selection(&settings, &self.selection.language, models::is_installed)
                .map_err(|_| fail("No installed local streaming fallback"))?;
        if self
            .fallback
            .active()
            .is_some_and(|m| !m.matches_selection(&selection))
        {
            self.fallback = Fallback::default();
        }
        self.last_fallback = Some(Instant::now());
        let model = self
            .fallback
            .activate(&selection)
            .map_err(|_| fail("Could not load the local streaming fallback"))?;
        #[cfg(target_os = "macos")]
        let model = {
            let _ = model;
            &mut self.fallback
        };
        model.refresh_stream();
        let options = model
            .stream_options()
            .cloned()
            .ok_or_else(|| fail("The local fallback cannot stream on its device"))?;
        let result = model.with_live(&options, cancel, drive);
        self.last_fallback = Some(Instant::now());
        result
    }

    pub(crate) fn transcribe(&mut self, samples: &[f32]) -> Result<Transcript> {
        if !crate::labs::network_server() {
            bail!("Turn on Labs › Network server to use this speech engine");
        }
        self.refresh();
        let settings = SETTINGS.read().unwrap_or_else(|e| e.into_inner()).clone();
        let entries = crate::dictation::vocabulary::transcription_entries();
        let prompt = prompt(&entries);
        let language = self.selection.language.clone();
        transcribe_or_fallback(
            &settings,
            samples,
            &language,
            &prompt,
            crate::dictation::vocabulary::correct_sounds_like,
            models::is_installed,
            |selection, samples| {
                // Release a changed fallback before loading its replacement, avoiding
                // two large GGUF allocations at once.
                if self
                    .fallback
                    .active()
                    .is_some_and(|m| !m.matches_selection(selection))
                {
                    self.fallback = Fallback::default();
                }
                self.last_fallback = Some(Instant::now());
                let model = self.fallback.activate(selection)?;
                // Use the existing warm-model cache, padding and native GGUF path.
                #[cfg(target_os = "macos")]
                let text = model.transcribe(samples.to_vec())?;
                #[cfg(not(target_os = "macos"))]
                let text = model.transcribe_clip(samples.to_vec())?;
                // A slow local run still gets a full warm-cache interval afterwards.
                self.last_fallback = Some(Instant::now());
                Ok(Transcript {
                    text,
                    ..Default::default()
                })
            },
        )
    }
}

pub(crate) fn fallback_selection(
    settings: &Settings,
    language: &str,
    installed: impl FnOnce(&models::ModelDefinition, &str) -> bool,
) -> Result<TranscriptionSelection> {
    let id = settings
        .fallback_model
        .ok_or_else(|| eyre!("No local fallback model selected"))?;
    let model = models::definition(id);
    if !matches!(model.runtime, ModelRuntime::Gguf(_)) || !model.available() {
        bail!("The fallback must be an available local GGUF model");
    }
    let language = model.language_for(language).to_string();
    if !installed(&model, &language) {
        bail!("The local fallback model is not installed");
    }
    Ok(TranscriptionSelection {
        model: id,
        language,
    })
}

fn transcribe_or_fallback(
    settings: &Settings,
    samples: &[f32],
    language: &str,
    prompt: &str,
    correct: impl FnOnce(&mut transcribe_cpp::Transcript),
    installed: impl FnOnce(&models::ModelDefinition, &str) -> bool,
    fallback: impl FnOnce(&TranscriptionSelection, &[f32]) -> Result<Transcript>,
) -> Result<Transcript> {
    match request(settings, samples, language, prompt) {
        Ok(text) => {
            let mut transcript = transcribe_cpp::Transcript {
                text,
                ..Default::default()
            };
            let started = Instant::now();
            correct(&mut transcript);
            tracing::debug!(
                elapsed_us = started.elapsed().as_micros(),
                "applied sounds-like corrections to network ASR text"
            );
            Ok(Transcript {
                text: transcript.text,
                ..Default::default()
            })
        }
        Err(error) => {
            tracing::warn!(reason = %error, "network ASR failed; trying the local fallback");
            let selection = fallback_selection(settings, language, installed)
                .map_err(|fallback| eyre!("Network server: {error}; {fallback}"))?;
            fallback(&selection, samples)
        }
    }
}

pub(crate) fn validate_url(url: &str) -> Result<()> {
    if url.is_empty() {
        return Ok(()); // Configuration may be saved before the address is filled in.
    }
    let uri: ureq::http::Uri = url.parse().map_err(|_| eyre!("Invalid server URL"))?;
    if !matches!(uri.scheme_str(), Some("http" | "https"))
        || uri.host().is_none()
        || uri.authority().is_some_and(|a| a.as_str().contains('@'))
        || uri.query().is_some()
        || url.contains('#')
    {
        bail!("Use an http(s) server URL without credentials, query or fragment");
    }
    Ok(())
}

fn request(settings: &Settings, samples: &[f32], language: &str, prompt: &str) -> Result<String> {
    validate_url(&settings.url)?;
    if settings.url.is_empty() {
        bail!("No network server address configured");
    }
    let url = format!(
        "{}/v1/audio/transcriptions",
        settings.url.trim_end_matches('/')
    );
    let first = Duration::from_millis(settings.timeout_ms.clamp(1, 60_000));
    // One second per started five seconds of audio bounds uploads and body reads
    // without giving a dead server a long grace period before response headers.
    let total = first + Duration::from_secs((samples.len() as u64).div_ceil(80_000).max(1));
    let mut nonce = [0u8; 16];
    getrandom::fill(&mut nonce).map_err(|_| eyre!("Could not create multipart boundary"))?;
    let boundary = format!("hex-{:032x}", u128::from_le_bytes(nonce));
    let body = multipart(settings, samples, language, prompt, &boundary)?;
    let agent = crate::net::agent(&url, |c| {
        c.timeout_connect(Some(first))
            .timeout_recv_response(Some(first))
            .timeout_global(Some(total))
            .max_redirects(0)
    });
    let mut req = agent.post(&url).header(
        "Content-Type",
        format!("multipart/form-data; boundary={boundary}"),
    );
    if !settings.api_key.is_empty() {
        req = req.header("Authorization", format!("Bearer {}", settings.api_key));
    }
    let mut response = req.send(body).map_err(request_error)?;
    if !response.status().is_success() {
        bail!("HTTP {}", response.status().as_u16());
    }
    let plain = response
        .headers()
        .get("content-type")
        .and_then(|v| v.to_str().ok())
        .is_some_and(|v| {
            v.split(';')
                .next()
                .is_some_and(|t| t.trim().eq_ignore_ascii_case("text/plain"))
        });
    let bytes = response
        .body_mut()
        .with_config()
        .limit(MAX_RESPONSE)
        .read_to_vec()
        .map_err(request_error)?;
    parse_response(&bytes, plain)
}

fn request_error(error: ureq::Error) -> color_eyre::Report {
    // Never include the URL, server body, Authorization, or ureq's debug dump.
    match error {
        ureq::Error::StatusCode(code) => eyre!("HTTP {code}"),
        ureq::Error::Timeout(_) => eyre!("Network server timed out"),
        ureq::Error::HostNotFound => eyre!("Network server hostname could not be resolved"),
        ureq::Error::Io(error) => eyre!("Network server I/O error ({:?})", error.kind()),
        ureq::Error::ConnectionFailed => eyre!("Network server connection failed"),
        ureq::Error::NativeTls(_) | ureq::Error::Tls(_) => eyre!("Network server TLS failed"),
        _ => eyre!("Network server request failed"),
    }
}

fn parse_response(bytes: &[u8], plain: bool) -> Result<String> {
    #[derive(Deserialize)]
    struct Response {
        text: String,
    }
    let text = if plain {
        std::str::from_utf8(bytes)
            .map_err(|_| eyre!("Invalid text response"))?
            .to_string()
    } else {
        serde_json::from_slice::<Response>(bytes)
            .map_err(|_| eyre!("Invalid JSON transcription response"))?
            .text
    };
    let text = text.trim();
    if text.is_empty() {
        bail!("Network server returned empty text");
    }
    Ok(text.to_string())
}

fn prompt(entries: &[crate::dictation::vocabulary::VocabularyEntry]) -> String {
    prompt_with_count(entries).0
}

pub(crate) fn vocabulary_terms_read(
    entries: &[crate::dictation::vocabulary::VocabularyEntry],
) -> usize {
    prompt_with_count(entries).1
}

fn prompt_with_count(entries: &[crate::dictation::vocabulary::VocabularyEntry]) -> (String, usize) {
    let mut result = String::new();
    let mut count = 0;
    for entry in entries {
        let term = entry.term.trim();
        if term.is_empty() {
            continue;
        }
        let extra = usize::from(!result.is_empty()) * 2;
        if result.chars().count() + extra + term.chars().count() > 800 {
            break;
        }
        if !result.is_empty() {
            result.push_str(", ");
        }
        result.push_str(term);
        count += 1;
    }
    (result, count)
}

fn multipart(
    settings: &Settings,
    samples: &[f32],
    language: &str,
    prompt: &str,
    boundary: &str,
) -> Result<Vec<u8>> {
    let mut body = Vec::new();
    let mut field = |name: &str, value: &str| {
        body.extend_from_slice(
            format!(
                "--{boundary}\r\nContent-Disposition: form-data; name=\"{name}\"\r\n\r\n{value}\r\n"
            )
            .as_bytes(),
        );
    };
    field(
        "model",
        if settings.model.trim().is_empty() {
            "whisper-1"
        } else {
            &settings.model
        },
    );
    if language != models::AUTO_LANGUAGE {
        field("language", language);
    }
    if !prompt.is_empty() {
        field("prompt", prompt);
    }
    field("response_format", "json");
    body.extend_from_slice(format!("--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\nContent-Type: audio/wav\r\n\r\n").as_bytes());
    let mut wav = std::io::Cursor::new(Vec::new());
    {
        let mut writer = hound::WavWriter::new(
            &mut wav,
            hound::WavSpec {
                channels: 1,
                sample_rate: 16_000,
                bits_per_sample: 16,
                sample_format: hound::SampleFormat::Int,
            },
        )?;
        for &sample in samples {
            let sample = if sample.is_finite() {
                sample.clamp(-1.0, 1.0)
            } else {
                0.0
            };
            writer.write_sample((sample * 32767.0).round() as i16)?;
        }
        writer.finalize()?;
    }
    body.extend(wav.into_inner());
    body.extend_from_slice(format!("\r\n--{boundary}--\r\n").as_bytes());
    Ok(body)
}

#[cfg(test)]
#[path = "network_asr_tests.rs"]
mod tests;
