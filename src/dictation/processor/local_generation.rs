use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{self, RecvTimeoutError};
use std::thread;
use std::time::{Duration, Instant};

use color_eyre::eyre::{Result, WrapErr, ensure, eyre};
use serde::Deserialize;

use super::{Generated, Model, ProcessingObservation, Profile, generate_cancellable, observed};
use crate::app_settings::{RewriteProvider, RewriteSettings};

const CANCEL_POLL: Duration = Duration::from_millis(20);

/// One mode's Ollama rewrite: the provider's saved settings and the model
/// this mode asks for, which never comes from an OpenCode `provider/model`
/// key saved for the other provider.
#[derive(Clone)]
pub(super) struct LocalRewrite {
    settings: Arc<RewriteSettings>,
    model: String,
}

impl LocalRewrite {
    /// The model as the observation names it.
    fn model(&self) -> Model {
        Model {
            provider: "local".into(),
            id: self.model.clone(),
            variant: None,
        }
    }
}

impl Profile {
    pub(super) fn with_local_rewrite(
        mut self,
        mode: &crate::app_settings::DictationMode,
        settings: &Arc<RewriteSettings>,
    ) -> Self {
        if settings.provider == RewriteProvider::Local {
            let model = mode
                .post_processing
                .ollama_model(settings.local_default_model.trim())
                .to_owned();
            self.local_rewrite = Some(LocalRewrite {
                settings: Arc::clone(settings),
                model,
            });
        }
        self
    }
}

/// Runs one generation and reports it as a processing observation. The text is
/// `None` whenever the caller must fall back, with the reason recorded in the
/// observation. Ollama answers only while the Local rewrite lab is on; with
/// it off, the mode rewrites through OpenCode as every mode did before.
pub(super) fn generate_observed(
    prompt: &str,
    profile: &Profile,
    cancelled: &AtomicBool,
    local_enabled: bool,
) -> (Option<String>, ProcessingObservation) {
    let started = Instant::now();
    let local = profile.local_rewrite.as_ref().filter(|_| local_enabled);
    if profile.local_rewrite.is_some() && local.is_none() {
        tracing::info!(
            profile = profile.name,
            "the Local rewrite lab is off; rewriting through OpenCode"
        );
    }
    // The model the observation names when nothing answers: the one Ollama
    // was asked for, else the OpenCode one.
    let requested = local
        .map(LocalRewrite::model)
        .or_else(|| profile.model.clone());
    let result = match local {
        Some(local) => generate(
            prompt,
            &local.model,
            &local.settings,
            profile.deadline,
            cancelled,
        )
        .map(|text| Generated {
            text,
            model: Some(local.model()),
        }),
        None => generate_cancellable(prompt, profile.model.as_ref(), profile.deadline, cancelled),
    };
    observed(result, requested.as_ref(), &profile.name, started.elapsed())
}

pub(super) fn generate(
    prompt: &str,
    model: &str,
    settings: &RewriteSettings,
    deadline: Duration,
    cancelled: &AtomicBool,
) -> Result<String> {
    let started = Instant::now();
    check_remaining(started, deadline, cancelled)?;
    ensure!(!model.is_empty(), "Local rewrite needs an Ollama model");
    let url = api_url(&settings.local_base_url, "chat")?;
    // Ollama's native chat route honors keep_alive. The OpenAI-compatible
    // route does not expose it.
    let body = serde_json::json!({
        "model": model,
        "messages": [{ "role": "user", "content": prompt }],
        "options": { "temperature": 0 },
        "stream": false,
        "keep_alive": settings.local_keep_alive,
    })
    .to_string();
    let connect_timeout = Duration::from_millis(settings.local_connect_timeout_ms.max(1));
    check_remaining(started, deadline, cancelled)?;

    // ureq blocks in I/O. Wait in short slices so cancellation can release
    // the dictation stage while the request runs under its original deadline.
    let (send, receive) = mpsc::channel();
    thread::Builder::new()
        .name("local-rewrite".into())
        .spawn(move || {
            let remaining = deadline.saturating_sub(started.elapsed());
            let result = if remaining.is_zero() {
                Err(eyre!("Local rewrite exceeded its deadline"))
            } else {
                post(&url, &body, connect_timeout, remaining)
            };
            let _ = send.send(result);
        })
        .wrap_err("Could not start local rewrite")?;
    loop {
        let remaining = check_remaining(started, deadline, cancelled)?;
        match receive.recv_timeout(remaining.min(CANCEL_POLL)) {
            Ok(result) => {
                check_remaining(started, deadline, cancelled)?;
                return result;
            }
            Err(RecvTimeoutError::Timeout) => {}
            Err(RecvTimeoutError::Disconnected) => return Err(eyre!("Local rewrite stopped")),
        }
    }
}

fn check_remaining(
    started: Instant,
    deadline: Duration,
    cancelled: &AtomicBool,
) -> Result<Duration> {
    ensure!(
        !cancelled.load(Ordering::Acquire),
        "Local rewrite was cancelled"
    );
    let remaining = deadline.saturating_sub(started.elapsed());
    ensure!(!remaining.is_zero(), "Local rewrite exceeded its deadline");
    Ok(remaining)
}

fn api_url(base: &str, endpoint: &str) -> Result<url::Url> {
    let mut url = RewriteSettings::validate_base_url(base)?;
    url.path_segments_mut()
        .map_err(|()| eyre!("Invalid local rewrite base URL"))?
        .pop_if_empty()
        .extend(["api", endpoint]);
    Ok(url)
}

pub(super) const MODEL_LIST_TIMEOUT: Duration = Duration::from_millis(1500);

/// Lists installed models on the configured Ollama server. Call off the UI thread.
pub(crate) fn load_ollama_models(base: &str) -> Result<Vec<String>> {
    let url = api_url(base, "tags")?;
    let agent = crate::net::local_network_agent(MODEL_LIST_TIMEOUT, |config| {
        config
            .timeout_global(Some(MODEL_LIST_TIMEOUT))
            .http_status_as_error(false)
    });
    let mut response = agent.get(url.as_str()).call().map_err(|error| {
        eyre!(
            "Ollama model list request failed: {}",
            crate::net::reason(&error)
        )
    })?;
    let status = response.status();
    ensure!(
        status.is_success(),
        "Ollama model list returned HTTP {status}"
    );
    let body = response.body_mut().read_to_vec()?;
    let reply: TagsResponse =
        serde_json::from_slice(&body).wrap_err("Ollama returned an invalid model list")?;
    let mut models: Vec<_> = reply.models.into_iter().map(|tag| tag.name).collect();
    models.retain(|name| !name.trim().is_empty());
    models.sort_unstable();
    models.dedup();
    Ok(models)
}

#[derive(Deserialize)]
struct TagsResponse {
    models: Vec<ModelTag>,
}

#[derive(Deserialize)]
struct ModelTag {
    name: String,
}

#[derive(Deserialize)]
struct ChatResponse {
    message: ChatMessage,
}

#[derive(Deserialize)]
struct ChatMessage {
    content: String,
}

fn post(
    url: &url::Url,
    body: &str,
    connect_timeout: Duration,
    deadline: Duration,
) -> Result<String> {
    let agent = crate::net::local_network_agent(connect_timeout, |config| {
        config
            .timeout_global(Some(deadline))
            .http_status_as_error(false)
    });
    let mut response = agent
        .post(url.as_str())
        .header("Content-Type", "application/json")
        .send(body.as_bytes())
        .map_err(|error| {
            eyre!(
                "Local rewrite request failed: {}",
                crate::net::reason(&error)
            )
        })?;
    let status = response.status();
    ensure!(status.is_success(), "Local rewrite returned HTTP {status}");
    let body = response.body_mut().read_to_vec().map_err(|error| {
        eyre!(
            "Could not read local rewrite response: {}",
            crate::net::reason(&error)
        )
    })?;
    let reply: ChatResponse = serde_json::from_slice(&body)
        .map_err(|_| eyre!("Local rewrite returned invalid JSON or an invalid reply"))?;
    ensure!(
        !reply.message.content.trim().is_empty(),
        "Local rewrite returned empty text"
    );
    Ok(reply.message.content)
}

#[cfg(test)]
mod tests;
