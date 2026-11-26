//! Worker-owned capability cache. Accessing stream_options never performs I/O.
use super::*;

#[derive(Default)]
pub(super) struct Capabilities {
    settings: Option<Settings>,
    checked: Option<Instant>,
    advertised: bool,
    options: Option<transcribe_cpp::StreamOptions>,
}

impl Capabilities {
    pub(super) fn load() -> Self {
        let mut cache = Self::default();
        cache.refresh();
        cache
    }

    pub(super) fn options(&self) -> Option<&transcribe_cpp::StreamOptions> {
        self.options.as_ref()
    }

    pub(super) fn refresh(&mut self) {
        let settings = SETTINGS.read().unwrap_or_else(|e| e.into_inner()).clone();
        if self.settings.as_ref() == Some(&settings)
            && self
                .checked
                .is_some_and(|t| t.elapsed() < Duration::from_secs(30))
        {
            return;
        }
        let streams = probe(&settings);
        self.apply_probe(&settings, streams, models::is_installed);
    }

    fn apply_probe(
        &mut self,
        settings: &Settings,
        streams: Result<bool>,
        installed: impl FnOnce(&models::ModelDefinition, &str) -> bool,
    ) {
        if self.settings.as_ref() != Some(settings) {
            self.advertised = false;
        }
        let streams = match streams {
            Ok(streams) => {
                self.advertised = streams;
                streams
            }
            // Retain advertised streams across outages; before discovery works,
            // admit an installed streaming fallback instead. Cache the file check
            // here so reading stream options never performs I/O.
            Err(_) => {
                self.advertised
                    || fallback_selection(settings, "auto", installed)
                        .is_ok_and(|selection| models::definition(selection.model).streams)
            }
        };
        self.options = streams.then(Default::default);
        self.checked = Some(Instant::now());
        self.settings = Some(settings.clone());
    }
}

fn probe(settings: &Settings) -> Result<bool> {
    validate_url(&settings.url)?;
    if settings.url.is_empty() {
        return Ok(false);
    }
    let url = format!("{}/v1/models", settings.url.trim_end_matches('/'));
    let timeout = Duration::from_millis(settings.timeout_ms.clamp(1, 60_000));
    let agent = crate::net::agent(&url, |c| {
        c.timeout_connect(Some(timeout))
            .timeout_global(Some(timeout))
            .max_redirects(0)
    });
    let mut request = agent.get(&url);
    if !settings.api_key.is_empty() {
        request = request.header("Authorization", format!("Bearer {}", settings.api_key));
    }
    let mut response = request.call().map_err(request_error)?;
    if !response.status().is_success() {
        bail!("Network capabilities request failed");
    }
    let bytes = response
        .body_mut()
        .with_config()
        .limit(MAX_RESPONSE)
        .read_to_vec()
        .map_err(request_error)?;
    #[derive(Deserialize)]
    struct Models {
        #[serde(default)]
        streams: bool,
    }
    serde_json::from_slice::<Models>(&bytes)
        .map(|models| models.streams)
        .map_err(|_| eyre!("Invalid network capabilities response"))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::{Read, Write};
    use std::net::TcpListener;

    #[test]
    fn network_asr_server_without_streams_has_no_stream_options() {
        for (body, supported) in [
            (r#"{"data":[]}"#, false),
            (r#"{"streams":false}"#, false),
            (r#"{"streams":true}"#, true),
        ] {
            let listener = TcpListener::bind("127.0.0.1:0").unwrap();
            let settings = Settings {
                url: format!("http://{}", listener.local_addr().unwrap()),
                fallback_model: Some(TranscriptionModelId::ParakeetUnifiedEnglish),
                ..Default::default()
            };
            let peer = std::thread::spawn(move || {
                let (mut socket, _) = listener.accept().unwrap();
                socket
                    .set_read_timeout(Some(Duration::from_secs(2)))
                    .unwrap();
                let mut request = [0; 4096];
                let n = socket.read(&mut request).unwrap();
                assert!(String::from_utf8_lossy(&request[..n]).starts_with("GET /v1/models "));
                write!(
                    socket,
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
                    body.len()
                )
                .unwrap();
            });
            let mut cache = Capabilities::default();
            cache.apply_probe(&settings, probe(&settings), |_, _| true);
            assert_eq!(cache.options().is_some(), supported);
            peer.join().unwrap();
        }
    }

    #[test]
    fn network_asr_unknown_server_streams_only_with_installed_streaming_fallback() {
        use TranscriptionModelId::*;
        for (fallback_model, installed, supported) in [
            (Some(ParakeetUnifiedEnglish), true, true),
            (Some(Nemotron35Asr), true, true),
            (Some(ParakeetUnifiedEnglish), false, false),
            (Some(GigaAmV3), true, false),
            (Some(NetworkServer), true, false),
            (Some(AppleSpeech), true, false),
            (None, true, false),
        ] {
            let settings = Settings {
                fallback_model,
                ..Default::default()
            };
            let mut cache = Capabilities::default();
            cache.apply_probe(&settings, Err(eyre!("server unreachable")), |_, _| {
                installed
            });
            assert_eq!(
                cache.options().is_some(),
                supported,
                "{fallback_model:?}, installed={installed}"
            );
            // A later outage must not retain options admitted only by a fallback
            // that has since been removed.
            cache.apply_probe(&settings, Err(eyre!("server still unreachable")), |_, _| {
                false
            });
            assert!(cache.options().is_none());
        }
    }

    #[test]
    fn network_asr_capability_cache_tracks_outages_and_settings_changes() {
        let mut settings = Settings {
            fallback_model: Some(TranscriptionModelId::ParakeetUnifiedEnglish),
            ..Default::default()
        };
        let mut cache = Capabilities::default();
        cache.apply_probe(&settings, Ok(false), |_, _| panic!("explicit false wins"));
        assert!(cache.options().is_none());
        cache.apply_probe(&settings, Err(eyre!("offline")), |_, _| true);
        assert!(cache.options().is_some());
        cache.apply_probe(&settings, Ok(true), |_, _| false);
        cache.apply_probe(&settings, Err(eyre!("offline")), |_, _| false);
        assert!(cache.options().is_some());
        settings.url = "http://another-server".into();
        cache.apply_probe(&settings, Err(eyre!("unknown server")), |_, _| false);
        assert!(cache.options().is_none());
    }
}
