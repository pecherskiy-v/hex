use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{self, RecvTimeoutError};
use std::thread;
use std::time::{Duration, Instant};

use color_eyre::eyre::{Result, WrapErr, ensure, eyre};
use serde::Deserialize;

use crate::app_settings::RewriteSettings;

const CANCEL_POLL: Duration = Duration::from_millis(20);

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
    let url = chat_url(&settings.local_base_url)?;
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

fn chat_url(base: &str) -> Result<url::Url> {
    let mut url = url::Url::parse(base.trim()).wrap_err("Invalid local rewrite base URL")?;
    ensure!(
        matches!(url.scheme(), "http" | "https")
            && url.has_host()
            && url.username().is_empty()
            && url.password().is_none()
            && url.query().is_none()
            && url.fragment().is_none(),
        "Local rewrite needs an HTTP or HTTPS base URL without credentials, query, or fragment"
    );
    url.path_segments_mut()
        .map_err(|()| eyre!("Invalid local rewrite base URL"))?
        .pop_if_empty()
        .extend(["api", "chat"]);
    Ok(url)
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
    let agent = crate::net::direct_agent(connect_timeout, |config| {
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
