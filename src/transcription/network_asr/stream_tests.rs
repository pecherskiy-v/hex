use super::*;
use std::net::TcpListener;
use std::thread::{self, JoinHandle};

/// `tungstenite`'s handshake callback returns its refusal as a by-value
/// `Response`, whose size the lint would rather see boxed.
#[allow(clippy::result_large_err)]
fn server(serve: impl FnOnce(WebSocket<TcpStream>) + Send + 'static) -> (Settings, JoinHandle<()>) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let settings = Settings {
        url: format!("http://{}", listener.local_addr().unwrap()),
        model: "model with spaces/модель".into(),
        api_key: "private-key".into(),
        timeout_ms: 500,
        ..Default::default()
    };
    let peer = thread::spawn(move || {
        let (tcp, _) = listener.accept().unwrap();
        tcp.set_read_timeout(Some(Duration::from_secs(3))).unwrap();
        tcp.set_write_timeout(Some(Duration::from_secs(3))).unwrap();
        let mut socket = tungstenite::accept_hdr(
            tcp,
            |request: &tungstenite::handshake::server::Request, response| {
                assert_eq!(request.headers()["authorization"], "Bearer private-key");
                let url = url::Url::parse(&format!("http://localhost{}", request.uri())).unwrap();
                assert_eq!(url.path(), "/v1/stream");
                let query: std::collections::HashMap<_, _> =
                    url.query_pairs().into_owned().collect();
                assert_eq!(query["model"], "model with spaces/модель");
                assert_eq!(query["language"], "ru");
                assert_eq!(query["prompt"], "слово & другое?");
                Ok(response)
            },
        )
        .unwrap();
        socket
            .send(Message::Text(
                r#"{"type":"ready","sample_rate":16000,"partial_interval_ms":600}"#.into(),
            ))
            .unwrap();
        serve(socket);
    });
    (settings, peer)
}

fn open(settings: &Settings) -> NetworkStream {
    NetworkStream::open(settings, "ru", "слово & другое?", &CancelToken::new()).unwrap()
}

fn until_end(socket: &mut WebSocket<TcpStream>) -> Vec<u8> {
    let mut pcm = Vec::new();
    loop {
        match socket.read().unwrap() {
            Message::Binary(bytes) => pcm.extend_from_slice(&bytes),
            Message::Text(text) => {
                assert_eq!(text.as_str(), r#"{"type":"end"}"#);
                return pcm;
            }
            other => panic!("unexpected fixture message: {other:?}"),
        }
    }
}

#[test]
fn network_asr_stream_partials_reach_partial_and_final_text() {
    let (settings, peer) = server(|mut socket| {
        let Message::Binary(bytes) = socket.read().unwrap() else {
            panic!("expected PCM")
        };
        assert_eq!(bytes.as_ref(), &[1, 128, 0, 0, 255, 127]);
        for text in ["old", "latest"] {
            socket
                .send(Message::Text(
                    serde_json::json!({"type":"partial","text":text})
                        .to_string()
                        .into(),
                ))
                .unwrap();
        }
        assert!(until_end(&mut socket).is_empty());
        socket
            .send(Message::Text(r#"{"type":"final","text":"Готово."}"#.into()))
            .unwrap();
        socket.close(None).unwrap();
    });
    let mut stream = open(&settings);
    stream.feed(&[-1.0, 0.0, 1.0]).unwrap();
    let deadline = Instant::now() + Duration::from_secs(2);
    while stream.partial().tentative != "latest" {
        assert!(Instant::now() < deadline);
        thread::sleep(Duration::from_millis(2));
    }
    assert_eq!(
        stream.partial(),
        Partial {
            stable: String::new(),
            tentative: "latest".into()
        }
    );
    assert_eq!(stream.finalize().unwrap(), "Готово.");
    peer.join().unwrap();
}

#[test]
fn network_asr_stream_server_drop_mid_stream_is_error() {
    let (settings, peer) = server(|mut socket| {
        assert!(matches!(socket.read().unwrap(), Message::Binary(_)));
        // TCP drop without final, including the case where a partial existed.
        socket
            .send(Message::Text(
                r#"{"type":"partial","text":"private transcript"}"#.into(),
            ))
            .unwrap();
    });
    let mut stream = open(&settings);
    stream.feed(&[0.5; 320]).unwrap();
    peer.join().unwrap();
    let error = stream.finalize().unwrap_err();
    assert!(!error.contains("private"));
    assert!(!error.contains(&settings.url));
}

#[test]
fn network_asr_stream_finalize_timeout_is_error() {
    let (settings, peer) = server(|mut socket| {
        until_end(&mut socket);
        thread::sleep(Duration::from_millis(800));
    });
    let mut stream = open(&settings);
    stream.feed(&[0.1; 320]).unwrap();
    let started = Instant::now();
    assert!(stream.finalize().unwrap_err().contains("timeout"));
    assert!(started.elapsed() < Duration::from_millis(750));
    peer.join().unwrap();
}

#[test]
fn network_asr_stream_open_caps_handshake_and_ready_waits() {
    for handshake in [false, true] {
        for timeout_ms in [100, 5000] {
            let listener = TcpListener::bind("127.0.0.1:0").unwrap();
            let settings = Settings {
                url: format!("http://{}", listener.local_addr().unwrap()),
                timeout_ms,
                ..Default::default()
            };
            let (release, wait) = mpsc::channel();
            let peer = thread::spawn(move || {
                let (tcp, _) = listener.accept().unwrap();
                tcp.set_read_timeout(Some(Duration::from_secs(3))).unwrap();
                if handshake {
                    let _socket = tungstenite::accept(tcp).unwrap();
                    let _ = wait.recv();
                } else {
                    let _ = wait.recv();
                }
            });
            let started = Instant::now();
            let result = NetworkStream::open(&settings, "auto", "", &CancelToken::new());
            let elapsed = started.elapsed();
            let _ = release.send(());
            peer.join().unwrap();
            assert!(result.is_err());
            let expected = Duration::from_millis(timeout_ms).min(OPEN_TIMEOUT);
            assert!(elapsed >= expected.saturating_sub(POLL), "{elapsed:?}");
            assert!(
                elapsed < expected + Duration::from_millis(750),
                "{elapsed:?}"
            );
        }
    }
}

#[test]
fn network_asr_stream_final_wait_keeps_settings_timeout() {
    let (mut settings, peer) = server(|mut socket| {
        until_end(&mut socket);
        thread::sleep(OPEN_TIMEOUT + Duration::from_millis(200));
        socket
            .send(Message::Text(r#"{"type":"final","text":"done"}"#.into()))
            .unwrap();
    });
    settings.timeout_ms = 3000;
    let mut stream = open(&settings);
    assert_eq!(stream.finalize().unwrap(), "done");
    peer.join().unwrap();
}

#[test]
fn network_asr_stream_pause_cap_preserves_speech_and_cuts_long_pause() {
    let (settings, peer) = server(|mut socket| {
        let pcm = until_end(&mut socket);
        assert!(pcm.len() < 2 * 16_000 * 5);
        assert!(pcm.len() >= 2 * 16_000 * 3);
        assert!(pcm.as_chunks::<2>().0.iter().any(|s| *s != [0, 0]));
        socket
            .send(Message::Text(
                r#"{"type":"final","text":"Before. After."}"#.into(),
            ))
            .unwrap();
    });
    let mut stream = open(&settings);
    let mut capped = crate::transcription::engine::streaming::PauseCap::new(&mut stream, 0);
    let tone: Vec<f32> = (0..8000).map(|i| (i as f32 * 0.12).sin() * 0.3).collect();
    for chunk in tone.chunks(320) {
        capped.feed(chunk).unwrap();
    }
    // Feed at a bounded pace to exercise the transport, rather than its queue cap.
    for _ in 0..250 {
        capped.feed(&[0.0; 320]).unwrap();
        thread::sleep(Duration::from_millis(1));
    }
    for chunk in tone.chunks(320) {
        capped.feed(chunk).unwrap();
    }
    assert_eq!(capped.finalize().unwrap(), "Before. After.");
    peer.join().unwrap();
}

#[test]
fn network_asr_stream_cancellation_closes_without_waiting_for_final() {
    let (settings, peer) = server(|mut socket| {
        assert!(socket.read().is_err());
    });
    let cancel = CancelToken::new();
    let mut stream = NetworkStream::open(&settings, "ru", "слово & другое?", &cancel).unwrap();
    cancel.cancel();
    assert!(stream.feed(&[0.1]).is_err());
    assert!(stream.finalize().is_err());
    drop(stream);
    peer.join().unwrap();
}

#[test]
fn network_asr_stream_feed_queue_is_bounded_and_nonblocking() {
    let (outgoing, _commands) = mpsc::sync_channel(QUEUE_FRAMES);
    let (_done, completion) = mpsc::sync_channel(1);
    let mut stream = NetworkStream {
        outgoing,
        completion,
        snapshot: Arc::new(Mutex::new(Snapshot::default())),
        stop: Arc::new(AtomicBool::new(false)),
        cancel: CancelToken::new(),
        timeout: Duration::from_millis(50),
        ended: false,
    };
    let started = Instant::now();
    assert!(
        stream
            .feed(&vec![0.1; FRAME_SAMPLES * (QUEUE_FRAMES + 1)])
            .is_err()
    );
    assert!(started.elapsed() < Duration::from_millis(200));
}
