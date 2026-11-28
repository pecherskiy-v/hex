//! Synchronous WebSocket transport on one bounded I/O worker, never on capture.
use std::net::{TcpStream, ToSocketAddrs};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{self, Receiver, SyncSender, TryRecvError};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use serde::Deserialize;
use transcribe_cpp::CancelToken;
use tungstenite::client::IntoClientRequest;
use tungstenite::stream::MaybeTlsStream;
use tungstenite::{Message, WebSocket};

use super::{Settings, validate_url};
use crate::transcription::engine::Partial;
use crate::transcription::engine::streaming::StreamFeed;

const POLL: Duration = Duration::from_millis(10);
const OPEN_TIMEOUT: Duration = Duration::from_millis(1500);
const WRITE_TIMEOUT: Duration = Duration::from_millis(100);
const FRAME_SAMPLES: usize = 3200;
const QUEUE_FRAMES: usize = 64;
const MAX_MESSAGE: usize = 1024 * 1024;

enum Outgoing {
    Audio(Vec<u8>),
    End,
}

#[derive(Default)]
struct Snapshot {
    partial: Partial,
    error: Option<String>,
}

pub(super) struct NetworkStream {
    outgoing: SyncSender<Outgoing>,
    completion: Receiver<Result<String, String>>,
    snapshot: Arc<Mutex<Snapshot>>,
    stop: Arc<AtomicBool>,
    cancel: CancelToken,
    timeout: Duration,
    ended: bool,
}

impl NetworkStream {
    pub(super) fn open(
        settings: &Settings,
        language: &str,
        prompt: &str,
        cancel: &CancelToken,
    ) -> Result<Self, String> {
        validate_url(&settings.url).map_err(|_| "Invalid network server address")?;
        if settings.url.is_empty() {
            return Err("No network server address configured".into());
        }
        let (outgoing, commands) = mpsc::sync_channel(QUEUE_FRAMES);
        let (ready, opened) = mpsc::sync_channel(1);
        let (done, completion) = mpsc::sync_channel(1);
        let snapshot = Arc::new(Mutex::new(Snapshot::default()));
        let stop = Arc::new(AtomicBool::new(false));
        let stream = Self {
            outgoing,
            completion,
            snapshot: snapshot.clone(),
            stop: stop.clone(),
            cancel: cancel.clone(),
            timeout: Duration::from_millis(settings.timeout_ms.clamp(1, 60_000)),
            ended: false,
        };
        let settings = settings.clone();
        let language = language.to_owned();
        let prompt = prompt.to_owned();
        let worker_cancel = cancel.clone();
        let deadline = Instant::now() + stream.timeout.min(OPEN_TIMEOUT);
        std::thread::Builder::new()
            .name("network-asr-stream".into())
            .spawn(move || {
                let result = connect(
                    &settings,
                    &language,
                    &prompt,
                    &stop,
                    &worker_cancel,
                    deadline,
                )
                .and_then(|mut socket| {
                    if stopped(&stop, &worker_cancel) || ready.send(Ok(())).is_err() {
                        return Err("Network stream abandoned".into());
                    }
                    pump(&mut socket, commands, &snapshot, &stop, &worker_cancel)
                });
                if let Err(error) = &result {
                    snapshot.lock().unwrap_or_else(|e| e.into_inner()).error = Some(error.clone());
                    let _ = ready.try_send(Err(error.clone()));
                }
                let _ = done.send(result);
            })
            .map_err(|_| "Could not start network stream worker")?;
        loop {
            stream.check()?;
            match opened.recv_timeout(POLL.min(deadline.saturating_duration_since(Instant::now())))
            {
                Ok(result) => {
                    result?;
                    return Ok(stream);
                }
                Err(mpsc::RecvTimeoutError::Disconnected) => {
                    return Err("Network stream could not open".into());
                }
                Err(_) if Instant::now() >= deadline => {
                    return Err("Network stream ready timeout".into());
                }
                Err(_) => {}
            }
        }
    }

    fn check(&self) -> Result<(), String> {
        if stopped(&self.stop, &self.cancel) {
            return Err("Network stream abandoned".into());
        }
        match &self
            .snapshot
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .error
        {
            Some(error) => Err(error.clone()),
            None => Ok(()),
        }
    }
}

impl StreamFeed for NetworkStream {
    fn feed(&mut self, samples: &[f32]) -> Result<(), String> {
        self.check()?;
        if self.ended {
            return Err("Network stream already ended".into());
        }
        for chunk in samples.chunks(FRAME_SAMPLES) {
            let pcm = chunk
                .iter()
                .flat_map(|sample| {
                    ((sample.clamp(-1.0, 1.0) * i16::MAX as f32).round() as i16).to_le_bytes()
                })
                .collect();
            self.outgoing
                .try_send(Outgoing::Audio(pcm))
                .map_err(|_| "Network stream audio queue unavailable")?;
        }
        Ok(())
    }

    fn finalize(&mut self) -> Result<String, String> {
        self.check()?;
        if self.ended {
            return Err("Network stream already ended".into());
        }
        self.ended = true;
        // FIFO ordering puts end after every admitted audio frame. A full queue
        // fails rather than losing audio or blocking the engine.
        self.outgoing
            .try_send(Outgoing::End)
            .map_err(|_| "Network stream end queue unavailable")?;
        let deadline = Instant::now() + self.timeout;
        loop {
            self.check()?;
            match self
                .completion
                .recv_timeout(POLL.min(deadline.saturating_duration_since(Instant::now())))
            {
                Ok(result) => return result,
                Err(mpsc::RecvTimeoutError::Disconnected) => {
                    return Err("Network stream closed without final text".into());
                }
                Err(_) if Instant::now() >= deadline => {
                    self.stop.store(true, Ordering::Release);
                    return Err("Network stream final timeout".into());
                }
                Err(_) => {}
            }
        }
    }

    fn partial(&self) -> Partial {
        self.snapshot
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .partial
            .clone()
    }
}

impl Drop for NetworkStream {
    fn drop(&mut self) {
        // The worker closes the socket; never join a blocked network/DNS call.
        self.stop.store(true, Ordering::Release);
    }
}

fn stopped(stop: &AtomicBool, cancel: &CancelToken) -> bool {
    stop.load(Ordering::Acquire) || cancel.is_cancelled()
}

type Socket = WebSocket<MaybeTlsStream<TcpStream>>;

#[derive(Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
enum Incoming {
    Ready {
        sample_rate: u32,
        partial_interval_ms: u64,
    },
    Partial {
        text: String,
    },
    Final {
        text: String,
    },
}

fn decode(message: &str) -> Result<Incoming, String> {
    serde_json::from_str(message).map_err(|_| "Invalid network stream message".into())
}

fn tcp(socket: &mut Socket) -> Result<&mut TcpStream, String> {
    match socket.get_mut() {
        MaybeTlsStream::Plain(tcp) => Ok(tcp),
        MaybeTlsStream::NativeTls(tls) => Ok(tls.get_mut()),
        _ => Err("Unsupported network stream TLS transport".into()),
    }
}

fn connect(
    settings: &Settings,
    language: &str,
    prompt: &str,
    stop: &AtomicBool,
    cancel: &CancelToken,
    deadline: Instant,
) -> Result<Socket, String> {
    let mut url = url::Url::parse(&settings.url).map_err(|_| "Invalid network server address")?;
    let scheme = if url.scheme() == "https" { "wss" } else { "ws" };
    url.set_scheme(scheme)
        .map_err(|_| "Invalid network server scheme")?;
    url.set_path(&format!("{}/v1/stream", url.path().trim_end_matches('/')));
    url.query_pairs_mut()
        .append_pair(
            "model",
            if settings.model.trim().is_empty() {
                "whisper-1"
            } else {
                &settings.model
            },
        )
        .append_pair("language", language)
        .append_pair("prompt", prompt);
    let addresses = (
        url.host_str().ok_or("Missing network server host")?,
        url.port_or_known_default()
            .ok_or("Missing network server port")?,
    )
        .to_socket_addrs()
        .map_err(|_| "Network stream DNS failed")?;
    let mut connection = None;
    for address in addresses {
        if stopped(stop, cancel) || Instant::now() >= deadline {
            return Err("Network stream connection timeout".into());
        }
        if let Ok(socket) =
            TcpStream::connect_timeout(&address, deadline.saturating_duration_since(Instant::now()))
        {
            connection = Some(socket);
            break;
        }
    }
    let socket = connection.ok_or("Network stream connection failed")?;
    let remaining = deadline
        .saturating_duration_since(Instant::now())
        .max(Duration::from_millis(1));
    socket
        .set_read_timeout(Some(remaining))
        .map_err(|_| "Network stream socket setup failed")?;
    socket
        .set_write_timeout(Some(remaining))
        .map_err(|_| "Network stream socket setup failed")?;
    let mut request = url
        .as_str()
        .into_client_request()
        .map_err(|_| "Invalid network stream request")?;
    if !settings.api_key.is_empty() {
        request.headers_mut().insert(
            "Authorization",
            format!("Bearer {}", settings.api_key)
                .parse()
                .map_err(|_| "Invalid network stream authorization")?,
        );
    }
    let config = tungstenite::protocol::WebSocketConfig::default()
        .max_message_size(Some(MAX_MESSAGE))
        .max_frame_size(Some(MAX_MESSAGE));
    // Use platform TLS and trusted roots, as net's ureq transport does. No
    // redirect following: a bearer credential must stay on the configured host.
    let (mut socket, _) = tungstenite::client_tls_with_config(request, socket, Some(config), None)
        .map_err(|_| "Network stream handshake failed")?;
    tcp(&mut socket)?
        .set_read_timeout(Some(POLL))
        .map_err(|_| "Network stream socket setup failed")?;
    tcp(&mut socket)?
        .set_write_timeout(Some(WRITE_TIMEOUT))
        .map_err(|_| "Network stream socket setup failed")?;
    loop {
        if stopped(stop, cancel) || Instant::now() >= deadline {
            return Err("Network stream ready timeout".into());
        }
        match socket.read() {
            Ok(Message::Text(text)) => match decode(&text)? {
                Incoming::Ready {
                    sample_rate: 16000,
                    partial_interval_ms,
                } if partial_interval_ms > 0 => return Ok(socket),
                _ => return Err("Unsupported network stream ready message".into()),
            },
            Ok(Message::Ping(_)) => socket.flush().map_err(ws_error)?,
            Ok(Message::Pong(_)) => {}
            Ok(_) => return Err("Network stream closed before ready".into()),
            Err(error) if idle(&error) => {}
            Err(error) => return Err(ws_error(error)),
        }
    }
}

fn pump(
    socket: &mut Socket,
    commands: Receiver<Outgoing>,
    snapshot: &Mutex<Snapshot>,
    stop: &AtomicBool,
    cancel: &CancelToken,
) -> Result<String, String> {
    let mut ended = false;
    loop {
        if stopped(stop, cancel) {
            return Err("Network stream abandoned".into());
        }
        // Limit each write batch so incoming partials are read under load too.
        for _ in 0..8 {
            match commands.try_recv() {
                Ok(Outgoing::Audio(pcm)) => {
                    socket.send(Message::Binary(pcm.into())).map_err(ws_error)?
                }
                Ok(Outgoing::End) => {
                    socket
                        .send(Message::Text(r#"{"type":"end"}"#.into()))
                        .map_err(ws_error)?;
                    ended = true;
                    break;
                }
                Err(TryRecvError::Empty) => break,
                Err(TryRecvError::Disconnected) => return Err("Network stream abandoned".into()),
            }
        }
        match socket.read() {
            Ok(Message::Text(text)) => match decode(&text)? {
                Incoming::Partial { text } => {
                    snapshot.lock().unwrap_or_else(|e| e.into_inner()).partial = Partial {
                        stable: String::new(),
                        tentative: text,
                    }
                }
                Incoming::Final { text } if ended && !text.trim().is_empty() => {
                    return Ok(text.trim().to_owned());
                }
                _ => return Err("Unexpected network stream message".into()),
            },
            Ok(Message::Ping(_)) => socket.flush().map_err(ws_error)?,
            Ok(Message::Pong(_)) => {}
            Ok(_) => return Err("Network stream closed without final text".into()),
            Err(error) if idle(&error) => {}
            Err(error) => return Err(ws_error(error)),
        }
    }
}

fn idle(error: &tungstenite::Error) -> bool {
    matches!(error, tungstenite::Error::Io(e)
        if matches!(e.kind(), std::io::ErrorKind::WouldBlock | std::io::ErrorKind::TimedOut))
}

// Never format websocket errors: HTTP errors may contain URLs, headers and
// response bodies; protocol errors may include private server text.
fn ws_error(error: tungstenite::Error) -> String {
    match error {
        tungstenite::Error::Io(_) => "Network stream connection failed",
        tungstenite::Error::Capacity(_) => "Network stream message too large",
        tungstenite::Error::Tls(_) => "Network stream TLS failed",
        _ => "Network stream protocol failed",
    }
    .into()
}

#[cfg(test)]
#[path = "stream_tests.rs"]
mod tests;
