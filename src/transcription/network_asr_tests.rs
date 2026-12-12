use super::*;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::thread;

/// A real loopback HTTP peer, consuming the complete upload before replying.
fn server(
    status: u16,
    content_type: &str,
    body: &str,
    delay: Duration,
) -> (String, thread::JoinHandle<Vec<u8>>) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let url = format!("http://{}", listener.local_addr().unwrap());
    let content_type = content_type.to_string();
    let body = body.to_string();
    let worker = thread::spawn(move || {
        let (mut socket, _) = listener.accept().unwrap();
        socket
            .set_read_timeout(Some(Duration::from_secs(3)))
            .unwrap();
        let mut upload = Vec::new();
        let mut chunk = [0; 4096];
        loop {
            let count = socket.read(&mut chunk).unwrap();
            assert!(count > 0);
            upload.extend_from_slice(&chunk[..count]);
            if let Some(end) = upload.windows(4).position(|w| w == b"\r\n\r\n") {
                let headers = String::from_utf8_lossy(&upload[..end]);
                let length: usize = headers
                    .lines()
                    .find_map(|line| {
                        let (key, value) = line.split_once(':')?;
                        key.eq_ignore_ascii_case("content-length")
                            .then(|| value.trim().parse().unwrap())
                    })
                    .unwrap();
                if upload.len() >= end + 4 + length {
                    break;
                }
            }
        }
        thread::sleep(delay);
        let _ = write!(
            socket,
            "HTTP/1.1 {status} Stub\r\nContent-Type: {content_type}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
            body.len()
        );
        upload
    });
    (url, worker)
}

#[test]
fn multipart_contains_pcm16_mono_wav_and_all_fields() {
    let settings = Settings {
        model: "qwen3-asr".into(),
        ..Default::default()
    };
    let samples = [-2.0, -0.5, 0.0, 0.5, 2.0, f32::NAN];
    let body = multipart(&settings, &samples, "ru", "Hex, Валера", "boundary").unwrap();
    let text = String::from_utf8_lossy(&body);
    for (name, value) in [
        ("model", "qwen3-asr"),
        ("language", "ru"),
        ("prompt", "Hex, Валера"),
        ("response_format", "json"),
    ] {
        assert!(text.contains(&format!("name=\"{name}\"\r\n\r\n{value}\r\n")));
    }
    assert!(text.contains("filename=\"audio.wav\"\r\nContent-Type: audio/wav"));
    assert!(body.ends_with(b"\r\n--boundary--\r\n"));
    let start = body.windows(4).position(|w| w == b"RIFF").unwrap();
    let end = body.len() - b"\r\n--boundary--\r\n".len();
    let mut wav = hound::WavReader::new(std::io::Cursor::new(&body[start..end])).unwrap();
    assert_eq!(wav.spec().channels, 1);
    assert_eq!(wav.spec().sample_rate, 16_000);
    assert_eq!(wav.spec().bits_per_sample, 16);
    assert_eq!(
        wav.samples::<i16>().map(Result::unwrap).collect::<Vec<_>>(),
        [-32767, -16384, 0, 16384, 32767, 0]
    );
    let auto = multipart(
        &Settings {
            model: "".into(),
            ..Default::default()
        },
        &[],
        "auto",
        "",
        "b",
    )
    .unwrap();
    let auto = String::from_utf8_lossy(&auto);
    assert!(!auto.contains("name=\"language\""));
    assert!(!auto.contains("name=\"prompt\""));
    assert!(auto.contains("whisper-1"));
}

#[test]
fn parses_json_and_plain_text_rejecting_empty_or_broken_responses() {
    assert_eq!(
        parse_response(br#"{"text":" hello "}"#, false).unwrap(),
        "hello"
    );
    assert_eq!(
        parse_response("Привет\n".as_bytes(), true).unwrap(),
        "Привет"
    );
    for body in ["", "{}", "{broken", r#"{"text":null}"#, r#"{"text":" \n"}"#] {
        assert!(parse_response(body.as_bytes(), false).is_err());
    }
    assert!(parse_response(b" \r\n", true).is_err());
    assert!(parse_response(&[0xff], true).is_err());
}

#[test]
fn plain_http_and_auto_work_without_language_or_auth() {
    let (url, worker) = server(200, "text/plain; charset=utf-8", "Привет\n", Duration::ZERO);
    assert_eq!(
        request(
            &Settings {
                url,
                ..Default::default()
            },
            &[0.0; 160],
            "auto",
            ""
        )
        .unwrap(),
        "Привет"
    );
    let upload = worker.join().unwrap();
    let text = String::from_utf8_lossy(&upload);
    assert!(!text.contains("name=\"language\""));
    assert!(!text.to_lowercase().contains("authorization:"));
}

#[test]
fn network_model_has_no_artifact_streaming_or_native_timestamps() {
    let model = models::definition(TranscriptionModelId::NetworkServer);
    assert!(matches!(model.runtime, ModelRuntime::NetworkServer));
    assert!(models::model_path(&model).is_err());
    assert_eq!(model.download_bytes(), None);
    assert!(!model.streams);
    assert!(model.supports_language("auto"));
    assert!(model.supports_language("ru"));
    assert_eq!(
        "network_server".parse::<TranscriptionModelId>().unwrap(),
        model.id
    );
    let selection = TranscriptionSelection {
        model: model.id,
        language: "auto".into(),
    };
    let network = NetworkAsr {
        selection: selection.clone(),
        fallback: Fallback::default(),
        last_fallback: None,
        capabilities: Default::default(),
    };
    #[cfg(target_os = "macos")]
    let model = {
        let transcriber = super::super::Transcriber::NetworkServer(Box::new(network));
        assert_eq!(
            transcriber.timestamps(),
            super::super::transcript::TimestampLevel::None
        );
        super::super::WarmTranscriber::serving(transcriber)
    };
    #[cfg(not(target_os = "macos"))]
    let model = super::super::local_transcriber::LocalTranscriber::Network(Box::new(network));
    let engine = super::super::engine::TranscriptionEngine::start(model).unwrap();
    assert!(!engine.streams());
    assert!(engine.begin().is_none());
    assert!(engine.holds(&selection));
}

#[test]
fn request_sends_auth_only_when_configured_and_keeps_the_normal_text() {
    for key in ["", "test-secret"] {
        let (url, worker) = server(
            200,
            "application/json",
            r#"{"text":"hello"}"#,
            Duration::ZERO,
        );
        let settings = Settings {
            url,
            api_key: key.into(),
            ..Default::default()
        };
        let result = transcribe_or_fallback(
            &settings,
            &[0.1; 160],
            "ru",
            "Hex",
            |_| {},
            |_, _| panic!("success needs no fallback"),
            |_, _| panic!("success needs no fallback"),
        );
        assert_eq!(result.unwrap().text, "hello");
        let upload = worker.join().unwrap();
        let upload = String::from_utf8_lossy(&upload);
        assert!(upload.starts_with("POST /v1/audio/transcriptions HTTP/1.1\r\n"));
        let lower = upload.to_lowercase();
        assert_eq!(lower.contains("authorization:"), !key.is_empty());
        if !key.is_empty() {
            assert!(lower.contains("authorization: bearer test-secret"));
        }
    }
}

#[test]
fn whole_clip_server_answers_follow_the_sounds_like_boost() {
    use crate::dictation::vocabulary::{self, VocabularyBoost, VocabularyEntry};

    let entries = [
        VocabularyEntry {
            term: "GitHub".into(),
            sounds_like: vec!["jethub".into()],
        },
        VocabularyEntry {
            term: "Redis".into(),
            sounds_like: vec!["редис".into()],
        },
    ];
    let text = "push to jethub, редис";
    for (boost, expected) in [
        (VocabularyBoost::Normal, "push to GitHub, Redis"),
        (VocabularyBoost::Off, text),
    ] {
        let (url, worker) = server(200, "text/plain", text, Duration::ZERO);
        let settings = Settings {
            url,
            ..Default::default()
        };
        let result = transcribe_or_fallback(
            &settings,
            &[0.1; 160],
            "auto",
            "",
            |transcript| {
                if let Some(corrections) = vocabulary::corrections_for_boost(boost, &entries) {
                    vocabulary::correct(transcript, &corrections);
                }
            },
            |_, _| panic!("success needs no fallback"),
            |_, _| panic!("success needs no fallback"),
        );
        assert_eq!(result.unwrap().text, expected);
        worker.join().unwrap();
    }
}

fn assert_fallback(settings: &Settings) {
    let samples = [0.2; 320];
    let mut called = false;
    let result = transcribe_or_fallback(
        settings,
        &samples,
        "ru",
        "",
        |_| panic!("local fallback handles its own corrections"),
        |model, language| {
            assert_eq!(model.id, TranscriptionModelId::GigaAmV3);
            assert_eq!(language, "ru");
            true
        },
        |selection, clip| {
            called = true;
            assert_eq!(selection.model, TranscriptionModelId::GigaAmV3);
            assert_eq!(clip, samples); // The complete original clip is retained.
            Ok(Transcript {
                text: "локальный результат".into(),
                ..Default::default()
            })
        },
    );
    assert_eq!(result.unwrap().text, "локальный результат");
    assert!(called);
}

#[test]
fn unavailable_server_uses_the_selected_local_model() {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let url = format!("http://{}", listener.local_addr().unwrap());
    drop(listener);
    assert_fallback(&Settings {
        url,
        fallback_model: Some(TranscriptionModelId::GigaAmV3),
        ..Default::default()
    });
}

#[test]
fn timeouts_http_errors_redirects_and_invalid_text_use_local_fallback() {
    for (status, body, delay) in [
        (500, "server error", Duration::ZERO),
        (302, r#"{"text":"redirect"}"#, Duration::ZERO),
        (200, r#"{"text":""}"#, Duration::ZERO),
        (200, "broken JSON", Duration::ZERO),
        (200, r#"{"text":"too late"}"#, Duration::from_millis(250)),
    ] {
        let (url, worker) = server(status, "application/json", body, delay);
        assert_fallback(&Settings {
            url,
            timeout_ms: 80,
            fallback_model: Some(TranscriptionModelId::GigaAmV3),
            ..Default::default()
        });
        worker.join().unwrap();
    }
}

#[test]
fn missing_uninstalled_and_recursive_fallbacks_fail_normally() {
    assert!(fallback_selection(&Settings::default(), "ru", |_, _| true).is_err());
    let mut settings = Settings {
        fallback_model: Some(TranscriptionModelId::GigaAmV3),
        ..Default::default()
    };
    assert!(fallback_selection(&settings, "ru", |_, _| false).is_err());
    assert_eq!(
        fallback_selection(&settings, "auto", |_, _| true)
            .unwrap()
            .language,
        "ru"
    );
    settings.fallback_model = Some(TranscriptionModelId::NetworkServer);
    assert!(fallback_selection(&settings, "ru", |_, _| true).is_err());
    settings.fallback_model = Some(TranscriptionModelId::AppleSpeech);
    assert!(fallback_selection(&settings, "ru", |_, _| true).is_err());
    assert!(
        transcribe_or_fallback(
            &Settings::default(),
            &[0.1],
            "ru",
            "",
            |_| panic!("no server answer to correct"),
            |_, _| false,
            |_, _| panic!("no fallback configured")
        )
        .is_err()
    );
}

#[test]
fn vocabulary_prompt_is_bounded_in_unicode_characters_and_debug_masks_key() {
    let entries = (0..200)
        .map(|i| crate::dictation::vocabulary::VocabularyEntry {
            term: format!("термин{i}"),
            sounds_like: vec![],
        })
        .collect::<Vec<_>>();
    let text = prompt(&entries);
    assert!(text.chars().count() <= 800);
    assert!(text.starts_with("термин0, термин1"));
    assert_eq!(
        models::definition(TranscriptionModelId::NetworkServer).vocabulary_terms_read(&entries),
        text.split(", ").count()
    );
    let settings = Settings {
        api_key: "never-print-this".into(),
        ..Default::default()
    };
    assert!(!format!("{settings:?}").contains("never-print-this"));
    assert!(format!("{settings:?}").contains("***"));
    assert!(validate_url("http://user:password@host:8000").is_err());
    assert!(validate_url("http://host:8000?key=secret").is_err());
    assert!(validate_url("file:///tmp/asr").is_err());
    assert!(validate_url("http://192.168.1.74:8000").is_ok());
}
