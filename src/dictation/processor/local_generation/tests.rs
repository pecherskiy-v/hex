use std::io::{BufRead, BufReader, Read, Write};
use std::net::TcpListener;

use super::*;
use crate::app_settings::{DictationProcessingSettings, RewriteProvider};
use crate::desktop::opencode_service::tests::{Received, serve};
use crate::dictation::context::ContextSnapshot;
use crate::dictation::processor::{DictationLabs, Profiles, Source};

const DEADLINE: Duration = Duration::from_secs(5);

fn settings(url: String) -> RewriteSettings {
    RewriteSettings {
        provider: RewriteProvider::Local,
        local_base_url: url,
        ..Default::default()
    }
}

fn stub(status: u16, body: &str) -> (RewriteSettings, Received) {
    let (url, server) = serve(vec![("POST /api/chat".into(), status, body.into())]);
    (settings(url), server)
}

#[test]
fn ollama_base_url_accepts_local_addresses_and_names() {
    for base in [
        "http://127.255.0.1:11434",
        "http://[::1]",
        "http://localhost",
        "https://Ollama.LOCAL.:11434/ollama",
        "http://10.0.0.1",
        "http://172.16.0.1",
        "http://172.31.255.254",
        "http://192.168.0.1",
        "http://169.254.1.1",
        "http://[fe80::1]",
        "http://[febf::1]",
        "http://[fc00::1]",
        "http://[fdff::1]",
        "http://[::ffff:192.168.1.2]",
    ] {
        assert!(RewriteSettings::validate_base_url(base).is_ok(), "{base}");
    }
}

#[test]
fn ollama_base_url_rejects_public_addresses_and_other_names() {
    for base in [
        "http://8.8.8.8",
        "http://0.0.0.0",
        "http://100.64.0.1",
        "http://172.15.255.254",
        "http://172.32.0.1",
        "http://[::]",
        "http://[2001:4860::1]",
        "http://[fec0::1]",
        "http://[::ffff:8.8.8.8]",
        "https://example.com",
        "http://ollama",
        "http://ollama.lan",
        "http://ollama.local.example.com",
        "http://local",
        "http://.local",
    ] {
        let error = RewriteSettings::validate_base_url(base).unwrap_err();
        assert!(
            error.to_string().contains("local network address"),
            "{base}"
        );
    }
    for base in [
        "ftp://localhost",
        "http://user:pass@localhost",
        "http://localhost?query=value",
        "http://localhost/#fragment",
    ] {
        assert!(RewriteSettings::validate_base_url(base).is_err(), "{base}");
    }
}

#[test]
fn ollama_requests_recheck_unvalidated_settings() {
    let settings = settings("http://example.com".into());
    let catalog_error = load_ollama_models(&settings.local_base_url).unwrap_err();
    let rewrite_error = generate(
        "dictation",
        "model",
        &settings,
        DEADLINE,
        &AtomicBool::new(false),
    )
    .unwrap_err();
    for error in [catalog_error, rewrite_error] {
        assert!(
            error.to_string().contains("local network address"),
            "{error}"
        );
    }
}

#[test]
fn ollama_tags_lists_installed_models() {
    let response = r#"{"models":[
        {"name":"qwen3:4b","model":"qwen3:4b","size":1000},
        {"name":"ministral-3:3b","details":{"family":"ministral"}},
        {"name":"qwen3:4b"}
    ]}"#;
    let (base, server) = serve(vec![("GET /ollama/api/tags".into(), 200, response.into())]);
    let base = format!("{base}ollama/");
    assert_eq!(
        load_ollama_models(&base).unwrap(),
        ["ministral-3:3b", "qwen3:4b"]
    );
    let requests = server.join().unwrap();
    assert_eq!(requests.len(), 1);
    assert!(requests[0].1.is_empty());
}

#[test]
fn ollama_tags_distinguishes_empty_catalog_from_errors() {
    for (status, body, expected) in [
        (200, r#"{"models":[]}"#, None),
        (200, r#"{"models":null}"#, Some("invalid model list")),
        (503, r#"{"models":[]}"#, Some("HTTP 503")),
    ] {
        let (base, server) = serve(vec![("GET /api/tags".into(), status, body.into())]);
        let result = load_ollama_models(&base);
        server.join().unwrap();
        if let Some(expected) = expected {
            let error = result.unwrap_err();
            assert!(error.to_string().contains(expected), "{error}");
        } else {
            assert!(result.unwrap().is_empty());
        }
    }
}

#[test]
fn ollama_tags_refused_connection_fails_quickly() {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let base = format!("http://{}", listener.local_addr().unwrap());
    drop(listener);
    let started = Instant::now();
    assert!(load_ollama_models(&base).is_err());
    assert!(started.elapsed() < MODEL_LIST_TIMEOUT);
}

#[test]
fn ollama_tags_times_out_when_the_server_does_not_reply() {
    let (settings, server, release) = stalled_server("GET /api/tags ", || {});
    let started = Instant::now();
    let result = load_ollama_models(&settings.local_base_url);
    let elapsed = started.elapsed();
    drop(release);
    server.join().unwrap();
    assert!(result.is_err());
    assert!(
        elapsed < MODEL_LIST_TIMEOUT + Duration::from_secs(1),
        "{elapsed:?}"
    );
}

fn profiles(rewrite: RewriteSettings, model: Option<&str>) -> Profiles {
    let mut settings = DictationProcessingSettings {
        rewrite,
        ..Default::default()
    };
    settings.default_mode.post_processing.enabled = true;
    settings.default_mode.post_processing.local_model = model.map(str::to_owned);
    Profiles::from_settings(&settings)
}

#[test]
fn local_mode_sends_the_full_rewrite_prompt_and_selected_model() {
    let (settings, server) = stub(200, r#"{"message":{"content":"Rewritten."}}"#);
    let profiles = profiles(settings, Some("namespace/ministral-3:3b"));
    let context = ContextSnapshot::default();
    let processed = profiles.process_cancellable_inner(
        "some dictated text",
        "en",
        &context,
        &AtomicBool::new(false),
        Source::TypedText,
        None,
        false,
        DictationLabs {
            local_rewrite: true,
            ..Default::default()
        },
    );
    assert_eq!(processed.text, "Rewritten.");
    assert_eq!(
        processed.observation.unwrap().model.as_deref(),
        Some("local/namespace/ministral-3:3b")
    );
    let requests = server.join().unwrap();
    let request: serde_json::Value = serde_json::from_slice(&requests[0].1).unwrap();
    let prompt = super::super::prompt(
        profiles.select(&context),
        "some dictated text",
        &context,
        &crate::dictation::vocabulary::entries(),
        Source::TypedText,
    );
    assert_eq!(
        request,
        serde_json::json!({
            "model": "namespace/ministral-3:3b",
            "messages": [{ "role": "user", "content": prompt }],
            "options": { "temperature": 0 },
            "stream": false,
            "keep_alive": "30m",
        })
    );
}

#[test]
fn voice_prompt_uses_ollama_even_when_the_mode_rewrite_is_off() {
    let (rewrite, server) = stub(200, r#"{"message":{"content":"We will ship on Friday."}}"#);
    let profiles = Profiles::from_settings(&DictationProcessingSettings {
        rewrite,
        ..Default::default()
    });
    let processed = profiles.process_cancellable_inner(
        "we ship friday. rewrite this make it formal",
        "en",
        &ContextSnapshot::default(),
        &AtomicBool::new(false),
        Source::Dictation,
        Some("rewrite this"),
        false,
        DictationLabs {
            local_rewrite: true,
            ..Default::default()
        },
    );
    assert_eq!(processed.text, "We will ship on Friday.");
    let requests = server.join().unwrap();
    assert_eq!(requests.len(), 1);
    let request: serde_json::Value = serde_json::from_slice(&requests[0].1).unwrap();
    assert_eq!(request["model"], "ministral-3:3b");
    let prompt = request["messages"][0]["content"].as_str().unwrap();
    assert!(prompt.contains("Spoken instruction:\n<instruction>\nmake it formal"));
    assert!(prompt.contains("Dictated text:\n<text>\nwe ship friday."));
}

#[test]
fn local_mode_defaults_the_model_and_preserves_input_on_a_bad_reply() {
    let (settings, server) = stub(200, r#"{"message":{"content":"  "}}"#);
    let profiles = profiles(settings, Some(" "));
    let processed = profiles.process_cancellable_inner(
        "keep this text",
        "en",
        &ContextSnapshot::default(),
        &AtomicBool::new(false),
        Source::TypedText,
        None,
        false,
        DictationLabs {
            local_rewrite: true,
            ..Default::default()
        },
    );
    assert_eq!(processed.text, "keep this text");
    let observation = processed.observation.unwrap();
    assert_eq!(observation.model.as_deref(), Some("local/ministral-3:3b"));
    assert!(observation.fallback.unwrap().contains("empty text"));
    let requests = server.join().unwrap();
    let request: serde_json::Value = serde_json::from_slice(&requests[0].1).unwrap();
    assert_eq!(request["model"], "ministral-3:3b");
}

#[test]
fn shortcut_picked_mode_uses_the_local_provider() {
    let (rewrite, server) = stub(200, r#"{"message":{"content":"Rewritten."}}"#);
    let profiles = Profiles::from_settings(&DictationProcessingSettings {
        modes: vec![crate::app_settings::DictationMode {
            name: "Notes".into(),
            post_processing: crate::app_settings::DictationPostProcessing {
                enabled: true,
                local_model: Some("notes-model".into()),
                ..Default::default()
            },
            ..Default::default()
        }],
        rewrite,
        ..Default::default()
    });
    let context = ContextSnapshot {
        mode: Some("Notes".into()),
        ..Default::default()
    };
    let processed = profiles.process_cancellable_inner(
        "some dictated text",
        "en",
        &context,
        &AtomicBool::new(false),
        Source::Dictation,
        None,
        false,
        DictationLabs {
            local_rewrite: true,
            ..Default::default()
        },
    );
    assert_eq!(processed.text, "Rewritten.");
    let requests = server.join().unwrap();
    assert_eq!(requests.len(), 1);
    let request: serde_json::Value = serde_json::from_slice(&requests[0].1).unwrap();
    assert_eq!(request["model"], "notes-model");
}

#[test]
fn refused_connection_fails_well_before_the_rewrite_deadline() {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let settings = settings(format!("http://{}", listener.local_addr().unwrap()));
    drop(listener);
    let started = Instant::now();
    let error = generate(
        "test",
        "model",
        &settings,
        DEADLINE,
        &AtomicBool::new(false),
    )
    .unwrap_err();
    assert!(error.to_string().contains("connection failed"), "{error}");
    assert!(started.elapsed() < Duration::from_millis(500));
}

#[test]
fn stalled_tls_handshake_obeys_the_connect_timeout() {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let mut settings = settings(format!("https://{}", listener.local_addr().unwrap()));
    settings.local_connect_timeout_ms = 80;
    let (release, wait) = mpsc::channel::<()>();
    let server = thread::spawn(move || {
        let (_stream, _) = listener.accept().unwrap();
        let _ = wait.recv_timeout(DEADLINE);
    });
    let started = Instant::now();
    let error = generate(
        "test",
        "model",
        &settings,
        DEADLINE,
        &AtomicBool::new(false),
    )
    .unwrap_err();
    assert!(error.to_string().contains("timed out"), "{error}");
    assert!(started.elapsed() < Duration::from_millis(500));
    drop(release);
    server.join().unwrap();
}

#[test]
fn http_errors_and_bad_json_fail() {
    for (status, body, expected) in [
        (503, r#"{"message":{"content":"ignore me"}}"#, "HTTP 503"),
        (200, "not json", "invalid JSON"),
    ] {
        let (settings, server) = stub(status, body);
        let error = generate(
            "test",
            "model",
            &settings,
            DEADLINE,
            &AtomicBool::new(false),
        )
        .unwrap_err();
        assert!(error.to_string().contains(expected), "{error}");
        assert_eq!(server.join().unwrap().len(), 1);
    }
}

#[test]
fn redirect_does_not_send_the_prompt_to_another_endpoint() {
    let target = TcpListener::bind("127.0.0.1:0").unwrap();
    target.set_nonblocking(true).unwrap();
    let redirected = target.local_addr().unwrap();
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let settings = settings(format!("http://{}", listener.local_addr().unwrap()));
    let server = thread::spawn(move || {
        let (mut stream, _) = listener.accept().unwrap();
        stream.set_read_timeout(Some(DEADLINE)).unwrap();
        let mut reader = BufReader::new(&mut stream);
        let mut line = String::new();
        let mut length = 0;
        loop {
            assert_ne!(reader.read_line(&mut line).unwrap(), 0);
            if line == "\r\n" {
                break;
            }
            if let Some((name, value)) = line.split_once(':')
                && name.eq_ignore_ascii_case("content-length")
            {
                length = value.trim().parse().unwrap();
            }
            line.clear();
        }
        reader.read_exact(&mut vec![0; length]).unwrap();
        write!(
            stream,
            "HTTP/1.1 307 Temporary Redirect\r\nLocation: http://{redirected}/api/chat\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        )
        .unwrap();
    });
    let error = generate(
        "test",
        "model",
        &settings,
        DEADLINE,
        &AtomicBool::new(false),
    )
    .unwrap_err();
    assert!(error.to_string().contains("HTTP 307"), "{error}");
    server.join().unwrap();
    assert_eq!(
        target.accept().unwrap_err().kind(),
        std::io::ErrorKind::WouldBlock
    );
}

fn stalled_server(
    request: &'static str,
    on_request: impl FnOnce() + Send + 'static,
) -> (RewriteSettings, thread::JoinHandle<()>, mpsc::Sender<()>) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let settings = settings(format!("http://{}", listener.local_addr().unwrap()));
    let (release, wait) = mpsc::channel();
    let server = thread::spawn(move || {
        let (stream, _) = listener.accept().unwrap();
        let mut start = String::new();
        BufReader::new(&stream).read_line(&mut start).unwrap();
        assert!(start.starts_with(request));
        on_request();
        let _ = wait.recv_timeout(DEADLINE);
    });
    (settings, server, release)
}

#[test]
fn stalled_reply_obeys_the_rewrite_deadline() {
    let (settings, server, release) = stalled_server("POST /api/chat ", || {});
    let started = Instant::now();
    let error = generate(
        "test",
        "model",
        &settings,
        Duration::from_millis(150),
        &AtomicBool::new(false),
    )
    .unwrap_err();
    assert!(
        error.to_string().contains("timed out") || error.to_string().contains("deadline"),
        "{error}"
    );
    assert!(started.elapsed() < Duration::from_millis(500));
    drop(release);
    server.join().unwrap();
}

#[test]
fn cancellation_releases_a_stalled_rewrite() {
    let cancelled = std::sync::Arc::new(AtomicBool::new(false));
    let flag = cancelled.clone();
    let (settings, server, release) = stalled_server("POST /api/chat ", move || {
        flag.store(true, Ordering::Release)
    });
    let started = Instant::now();
    let error = generate("test", "model", &settings, DEADLINE, &cancelled).unwrap_err();
    assert!(error.to_string().contains("cancelled"), "{error}");
    assert!(started.elapsed() < Duration::from_millis(500));
    drop(release);
    server.join().unwrap();
}

#[test]
fn existing_settings_still_select_the_same_opencode_model() {
    let settings: DictationProcessingSettings = serde_json::from_str(
        r#"{"default_mode":{"post_processing":{"model":"provider/model","variant":"high"}}}"#,
    )
    .unwrap();
    assert_eq!(settings.rewrite.provider, RewriteProvider::OpenCode);
    assert_eq!(settings.rewrite.local_base_url, "http://127.0.0.1:11434");
    let profiles = Profiles::from_settings(&settings);
    let profile = profiles.select(&ContextSnapshot::default());
    assert!(profile.local_rewrite.is_none());
    let model = profile.model.as_ref().unwrap();
    assert_eq!(
        (&*model.provider, &*model.id, model.variant.as_deref()),
        ("provider", "model", Some("high"))
    );
    let (_, observation) =
        super::super::generate_observed("test", profile, &AtomicBool::new(true), true);
    assert!(observation.fallback.unwrap().starts_with("OpenCode"));
}

/// A mode that kept its OpenCode key when the provider switched to Ollama
/// asks Ollama for the default model, never for `provider/model`, and keeps
/// the key for OpenCode.
#[test]
fn an_opencode_model_key_never_reaches_ollama() {
    let (settings, server) = stub(200, r#"{"message":{"content":"Rewritten."}}"#);
    let mut processing = DictationProcessingSettings {
        rewrite: settings,
        ..Default::default()
    };
    processing.default_mode.post_processing.enabled = true;
    processing.default_mode.post_processing.model = Some("anthropic/claude-haiku-4-5".into());
    let profiles = Profiles::from_settings(&processing);
    let profile = profiles.select(&ContextSnapshot::default());
    assert_eq!(
        profile
            .local_rewrite
            .as_ref()
            .map(|local| local.model.as_str()),
        Some("ministral-3:3b")
    );
    assert_eq!(
        profile.model.as_ref().map(|model| model.id.as_str()),
        Some("claude-haiku-4-5")
    );
    let processed = profiles.process_cancellable_inner(
        "some dictated text",
        "en",
        &ContextSnapshot::default(),
        &AtomicBool::new(false),
        Source::TypedText,
        None,
        false,
        DictationLabs {
            local_rewrite: true,
            ..Default::default()
        },
    );
    assert_eq!(processed.text, "Rewritten.");
    assert_eq!(
        processed.observation.unwrap().model.as_deref(),
        Some("local/ministral-3:3b")
    );
    let requests = server.join().unwrap();
    let request: serde_json::Value = serde_json::from_slice(&requests[0].1).unwrap();
    assert_eq!(request["model"], "ministral-3:3b");
    assert_eq!(
        processing.default_mode.post_processing.model.as_deref(),
        Some("anthropic/claude-haiku-4-5")
    );
}

/// With Labs › Local rewrite off, a Local selection rewrites through OpenCode
/// with the mode's OpenCode model, as before the lab: Ollama is never asked.
#[test]
fn local_selection_with_the_lab_off_rewrites_through_opencode_without_connecting() {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    listener.set_nonblocking(true).unwrap();
    let mut processing = DictationProcessingSettings {
        rewrite: settings(format!("http://{}", listener.local_addr().unwrap())),
        ..Default::default()
    };
    processing.default_mode.post_processing.enabled = true;
    processing.default_mode.post_processing.model = Some("anthropic/claude-haiku-4-5".into());
    processing.default_mode.post_processing.local_model = Some("qwen3:4b".into());
    let profiles = Profiles::from_settings(&processing);
    let profile = profiles.select(&ContextSnapshot::default());
    assert!(profile.local_rewrite.is_some());
    assert_eq!(
        profile.model.as_ref().map(|model| model.id.as_str()),
        Some("claude-haiku-4-5")
    );
    let (_, observation) =
        super::super::generate_observed("test", profile, &AtomicBool::new(true), false);
    assert!(
        observation.fallback.unwrap().starts_with("OpenCode"),
        "the OpenCode path must run with the lab off"
    );
    assert_eq!(
        listener.accept().unwrap_err().kind(),
        std::io::ErrorKind::WouldBlock
    );
}
