# Network Server (fork, Labs)

`network-server` is off by default on macOS, Linux and Windows. Enable it in
Settings › Labs › Models, then configure it in General below Speech model and
Language. Save the fields and choose **Network server** in the speech-model
picker. No model file is downloaded; the server decides which languages and
model names it accepts. The speech language is Hex's selected transcription
language, not the interface language.

```ts
Start dictation                               // dictate.network-server
├── Cached GET /v1/models has streams:true, or discovery failed with an installed
│   streaming catalog fallback -> WS(S) <base URL>/v1/stream
│   ├── model, language (including Auto), prompt query; optional Bearer header
│   ├── Wait for ready (16 kHz) -> bounded PCM16LE mono binary audio frames
│   ├── Latest partial -> Labs › Live text; never pasted before release
│   ├── Release -> end -> final text -> normal processing and paste
│   ├── Open fails -> installed streaming local fallback, loaded lazily
│   └── Feed/final/drop/timeout failure -> complete-clip HTTP path below
└── No streams capability, no usable stream, or stream failure
    -> same complete mono f32 16 kHz clip -> WAV PCM16 -> POST
    <base URL>/v1/audio/transcriptions (multipart/form-data)
    ├── file=audio.wav, model (empty means whisper-1), response_format=json
    ├── language omitted for Auto; prompt = vocabulary terms, at most 800 characters
    ├── Optional Authorization: Bearer; redirects disabled
    ├── Nonempty JSON {text: ...} or text/plain -> Vocabulary "Misheard as"
    │   corrections (unless boost is Off) -> normal processing and paste
    └── Connection/timeout/HTTP/nonempty-text validation failure -> warn with reason
        ├── Selected installed local GGUF -> same clip, normal local transcription
        └── Missing/unavailable fallback, or its inference fails -> normal Hex error path
```

The server receives the recording and the active vocabulary (including mode
terms and, when enabled, Words on screen). Configure a server you intend to
receive those. The optional key is saved with runtime settings in Application
Support; `hex settings get/list` and Debug output mask it, and the UI uses a
password field. Keys, server response bodies and full URLs are never included
in the engine's failure logs. A base URL cannot contain credentials or a query.

WebSocket responses go directly to normal streaming processing. A local
fallback uses the selected model's vocabulary rules.

CLI keys (all persisted under `network_asr`):

```sh
hex labs on network-server
hex settings set network_asr.url http://192.168.1.74:8000
hex settings set network_asr.model whisper-1
hex settings set network_asr.api_key "" # optional; empty clears
hex settings set network_asr.timeout_ms 1000
hex settings set network_asr.fallback_model gigaam_v3 # must already be installed
hex model use network_server --language ru
```

`network_asr.fallback_model=none` disables fallback. Any installed, available
catalog or imported GGUF is accepted; Apple Speech and Network server are
refused. A local model that cannot accept the selected language uses its own
default (GigaAM v3 uses Russian even when the network selection is Auto).

The configurable timeout defaults to 1000 ms for both connection establishment
and waiting for response headers after upload. The whole HTTP exchange has a
deadline of that timeout plus one second per started five seconds of audio
(at least one extra second). This gives larger uploads/body reads more time
while a silent server still fails quickly; servers needing more than one second
before headers require a higher timeout. There is no retry before fallback.
JSON/plain responses are capped at 1 MiB. The existing engine job deadline
still bounds the combined network and local work.

Fallback loads lazily through Hex's existing `WarmTranscriber`/`WarmLocal`
cache, never downloads, and reuses the last loaded local model across nearby
failures. The engine's 30-second idle tick drops the fallback after 60 seconds
without fallback use (therefore within roughly 60–90 seconds while idle).
Changing the fallback drops the old one before loading another; changing the
main engine also drops the cache. A service-only client's cache is released
on its next call after expiry or when the client is dropped.

Native timestamps remain unavailable. The static catalog leaves `streams == false`;
the loaded engine advertises streaming after `GET /v1/models` returns
`"streams": true`, or when discovery fails and the selected fallback is an
installed streaming-capable catalog model. The worker checks on load, settings
changes, and at most once per 30 seconds on refresh; reading stream options never
performs I/O.
A transient failed refresh retains a previously advertised capability, so a
subsequent failed WebSocket open can try an installed local streaming fallback.
A response with `streams:false` or without the flag disables streaming even with
a streaming fallback installed. Initial discovery failure still tries the network
stream before opening the eligible local fallback. WebSocket connect/ready share
a deadline capped at 1500 ms (or the shorter `network_asr.timeout_ms`); final waits
keep `network_asr.timeout_ms`. The engine's existing stream-finish deadline and
cancellation still apply.
The bounded audio queue fails instead of blocking or dropping audio. Long pauses
use the same PauseCap policy as other streams. A local fallback preserves its
native stream policy, and cannot stream unless its device/model supports it.
The HTTP API is OpenAI-compatible for qwen-asr-serve, speaches and gigastt; these real servers
have not been exercised here.

Checks: `transcription::network_asr::tests` uses only loopback `TcpListener`
peers: multipart/WAV, auth/Auto, Unicode prompt bound, JSON/plain parsing,
connection refusal, header timeout, 500, redirect, malformed/empty response,
and local fallback selection. `network_asr/stream_tests.rs` adds in-process
tungstenite peers for authenticated/encoded requests, PCM, latest partials, final
text, mid-stream disconnect, cancellation, bounded feeding, PauseCap, capped
handshake/ready waits, and the separate final timeout.
`network_asr/capabilities.rs` checks capability opt-in, false/missing flags,
initial discovery failure, installed streaming fallback eligibility and cache
transitions.
Native microphone-to-paste and real local model
fallback require a deliberate live test; unit tests substitute local inference.
Linux UI goldens must be regenerated on Linux; macOS cannot run those checks.

For a manual server fixture:

```sh
python3 scripts/network-asr-stub.py --port 18900 --text "Проверка Hex"
# Configure http://127.0.0.1:18900. For failure paths:
python3 scripts/network-asr-stub.py --delay 2
python3 scripts/network-asr-stub.py --status 500

# HTTP models + whole clips + WebSocket streaming, fake partials every 600 ms:
uv run --with websockets python scripts/network-asr-stub-stream.py --port 18900
# Or: python3 scripts/network-asr-stub-stream.py (when websockets is installed)
# --final-delay 2 exercises final timeout; --key sets optional bearer auth.
```

This fork's updater is disabled in `updater::Updater::start`, irrespective of
build flags or update-channel settings: no official checks, downloads or
installation. Updating the fork is a manual operation.
