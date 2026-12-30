# Hex RU: what this fork adds

Hex RU is a Russian-first fork of [Anomaly's Hex](https://github.com/anomalyco/hex)
(bundle id `ru.pecherskiy_v.hex`). The README's **Hex RU** sections list the
features in brief; this page keeps the details that upstream's guides do not
carry, since upstream folded `docs/features/` into its README and
[AGENTS.md](../AGENTS.md). Everything here is off by default or opt-in, and
upstream's own documentation applies to everything else.

- [Network server](network-server.md): a remote ASR engine behind Labs, with
  live streaming and an installed-local fallback.
- [Speech models: GigaAM-Dev and GigaAM-Dev 10K](#speech-models-gigaam-dev-and-gigaam-dev-10k)
- [Speech model: TinyASR](#speech-model-tinyasr)
- [Labs › Home Assistant commands (macOS)](#labs--home-assistant-commands-macos)
- [Labs › Live typing on macOS](#labs--live-typing-on-macos)
- [Android keyboard (Hex RU)](#android-keyboard-hex-ru)

## Network server

This fork's optional [Network server](network-server.md) engine transcribes
the completed clip on a server on your LAN (for example Fluid Speech Pro on a
home PC), then uses the same corrections, processing and output path; with a
streaming server, its live text shows while you speak. No model file is
downloaded: the server decides which languages and model names it accepts.
When the server is away, an installed local GGUF model can stand in. It is
documented in full in [network-server.md](network-server.md): settings
(`network_asr.url`, `network_asr.model`, `network_asr.api_key`,
`network_asr.timeout_ms`, `network_asr.fallback_model`), deadlines, the
WebSocket stream, the HTTP fallback and the local fallback (Labs, off by
default).

## Speech models: GigaAM-Dev and GigaAM-Dev 10K

  ├── ru: GigaAM-Dev and GigaAM-Dev 10K (alesha-pro's GigaAM v4 fine-tunes for
  │   developers' speech, IT terms in Latin script; Russian only, 255 MB, no
  │   hint; not timed or measured in Hex, and 10K experimental) follow without
  │   a badge; the pinned transcribe.cpp 0.6.0 loads their v4 Zapformer
  │   encoder, so both transcribe

The desktop catalog also lists them under Russian without a badge, after
GigaAM v3: GigaAM-Dev and GigaAM-Dev 10K, alesha-pro's fine-tunes of ai-sage's
GigaAM v4 E2E RNN-T for Russian developers' speech (IT terms kept in Latin
script; Russian only, 255 MB, no hint, not timed or measured in Hex, and 10K
experimental). Hex downloads the Q8_0 conversions from
[alesha-pro/GigaAM-Dev-GGUF](https://huggingface.co/alesha-pro/GigaAM-Dev-GGUF)
(`GigaAM-Dev-Q8_0.gguf`, `GigaAM-Dev-10K-Q8_0.gguf`). The pinned
transcribe.cpp 0.6.0 carries the v4 Zapformer conversion, so both transcribe;
`hex transcribe --model gigaam_dev file.wav` and
`hex transcribe --model gigaam_dev_10k file.wav` select them by id.

## Speech model: TinyASR

The desktop catalog also lists **TinyASR**, Telegram's small on-device
recognizer ([TelegramMessenger/TinyASR](https://huggingface.co/TelegramMessenger/TinyASR),
Apache-2.0): one 33 MB gzip-packed int4 Zipformer2 transducer with its
end-of-turn head for Russian, English and Ukrainian, run by the engine's own
Rust sources ([dkaraush/tinyasr](https://github.com/dkaraush/tinyasr),
Apache-2.0, kept unchanged at `crates/tinyasr`) on the CPU, with the Silero
VAD it needs (MIT) embedded in the app. Hex downloads the archive as
published and unpacks it in memory when the model loads.

It is the fork's smallest model that **writes while you talk**: its live
stream runs on the CPU with no GPU rule and no load probe, so Labs › Live
text, Live typing and `/streams` show its words while the shortcut is held
(the streaming pass first, corrected by the full-context re-decode at every
short pause), and release only ends the last sentence; a stream that fails,
stalls or hears nothing falls back to the whole clip, as every model does.
One language per run, taken from the setting: Auto is not offered (it never
detects a language), and a caller that hands it Auto runs Russian. With the
vocabulary boost on, its beam search biases toward the terms as context
phrases (as Parakeet's bias does, so Words on screen applies); every word
carries its own time, so meetings and `hex transcribe --model tinyasr
file.wav` give word timings. It uses up to four performance cores. Not timed
or measured in Hex: no speed figure and no error rate in the picker.
`hex model install tinyasr` downloads it; Delete removes the archive, its
receipt and any partial download, as for every model.

The Android keyboard lists **TinyASR** under Settings › Dictation › Model on
the phone too (Russian and English): the same archive from the same revision,
downloaded through the model list and checked against the same SHA-256,
unpacked in place on the phone; the same engine sources, built by cargo as a
static library for arm64 (`libhextiny.so`, from `crates/tinyasr` with its C
API; the build needs the `aarch64-linux-android` Rust target installed and
installs nothing itself); and the Silero VAD packaged in the APK from
`resources/tinyasr`. With **Ввод в реальном времени** (Live typing, on by
default, shown only while TinyASR is chosen) a keyboard dictation shows its
words in the focused field as the model hears them — the editor's composing
text, replaced by the final text in one commit when the recording ends — in
Russian or English, one language fixed, translation off, the voice translator
off, and only when no network server is asked first. Any key, cursor move or
selection ends the live text (the composing text is removed first, and the
final goes in as before); a cancel, a failure or the field going away never
leaves half-finished words behind. When the live session fails or leaves
speech outside its words, the recording is decoded whole through the file
API as before, and the HexSpeech log says which way the text came (numbers
only). Nothing was tried on a device or emulator; see the Android section.

## Labs › Home Assistant commands (macOS)

Settings keys: `labs.home_assistant_commands`, `home_assistant.url`
(`"http://ha.lan:8123"`), `home_assistant.short_phrase_words` (6) and
`home_assistant.device_id` (32 hexadecimal characters, empty), the last three
writable only on macOS.

```ts
└── Home Assistant commands no labs.home_assistant_commands + home_assistant.url
                                         ("http://ha.lan:8123") + home_assistant.short_phrase_words (6) +
                                         home_assistant.device_id (32 hexadecimal characters, empty) (macOS)
                                         a transcript that starts with the wake word "Алёша" (either spelling, with or
                                         without a comma after it) goes to Home Assistant's conversation API instead of
                                         being pasted, and its reply shows beside the HUD for about 3 s; without the
                                         wake word, a transcript of at most short-phrase-words words is offered only
                                         when it looks like a smart-home command (dictation/home_signals: it opens with a
                                         command verb such as "включи", "включить", "выключите"; names a smart-home thing
                                         such as "свет", "жалюзи", or "чайник"; says the climate such as "жарко",
                                         "потеплее", "проветри"; sets a number beside "градус" or "процент"; or names one
                                         of Home Assistant's areas or devices beside a verb or object — words matched by
                                         stem through Russian case endings, lowercase with ё as е and edge punctuation
                                         gone, and a place alone never counting) and pastes only when Home Assistant
                                         didn't recognise it, so a dictation is never lost; a phrase with none of those
                                         signals ("привет", "сейчас закину задание, соберём", "да, ставь"), or one longer
                                         than the limit, pastes at once with no Home Assistant call at all — the word
                                         limit is an upper bound, never the reason a phrase is sent. The area and device
                                         names the classifier matches are read through the template API beside a reply
                                         Home Assistant gives a command and cached for an hour, one attempt an hour
                                         success or failure; a failed read keeps the last good names (none before the
                                         first), leaving the classifier on its built-in words Executed commands land in History
                                         as Command entries, which Paste last dictation skips. The access token is read
                                         from the macOS keychain (generic password, service hex-home-assistant, account
                                         token; HEX_HA_TOKEN overrides, for tests) and never stored in settings.json;
                                         with no token only the wake word is taken, answering "Add a Home Assistant
                                         token", and an unreachable Home Assistant (1.5 s timeout) answers "Home
                                         Assistant isn't reachable" with the failure tone. A saved
                                         home_assistant.device_id rides in every request's body, so a command with no
                                         room in it acts in that device's area; empty, or anything that isn't 32
                                         hexadecimal characters (one process-log warning, the value never echoed),
                                         sends no device id. A wake word that says where the laptop is — "я в
                                         <комната>", "я на", "я сейчас в", "ноутбук в", or "переходим в" (case, ё/е,
                                         and trailing punctuation ignored) — never reaches the conversation agent: the
                                         room is resolved against Home Assistant's areas (listed through its
                                         template API), matching said whole, said first, or by the name's stem
                                         opening a word of it ("в ванной"→"ванная", "прихожей на первом этаже"→
                                         "прихожая"), preferring the longest, most exact match, and the device is
                                         moved there over the WebSocket API (REST has no endpoint for a device's
                                         area; 3 s timeout), answering "Теперь я в <area>" or "Не знаю комнату «…»"
                                         with the failure tone when nothing or two areas match. A short phrase
                                         without the wake word is never read as a room switch, and without a saved
                                         device id a switch answers "Set home_assistant.device_id first".
                                         `hex ha room` prints the device's current area and `hex ha room <name>`
                                         moves it the same way, in the CLI process
                                         // checks: the tests in dictation/home_signals.rs (a phrase table sorting
                                         // commands from ordinary dictations through verbs, things, climate words,
                                         // numbers with units, and known areas or devices beside a verb or object) and
                                         // dictation/home_command.rs (wake word stripping in
                                         // either spelling and any punctuation, word counting, room-phrase parsing
                                         // and area matching through case endings and extra words, answer parsing
                                         // including no_intent_match, and stub-server runs for recognised,
                                         // unrecognised, unreachable, and silent servers, for a saved, trimmed,
                                         // empty, and invalid device_id in the request bodies, and for the room
                                         // switch's template fetch and WebSocket move against a stub server);
                                         // scripts/ha-stub.py stands
                                         // in for a real Home Assistant on 127.0.0.1:18123; no request ran against a
                                         // real Home Assistant install, and the keychain read is untested on a real
                                         // keychain entry
```

The classifier lives in [dictation/home_signals.rs](../src/dictation/home_signals.rs)
and the run in [dictation/home_command.rs](../src/dictation/home_command.rs);
`scripts/ha-stub.py` stands in for a real Home Assistant on 127.0.0.1:18123 in
the tests. No request ran against a real Home Assistant install, and the
keychain read is untested on a real keychain entry.

## Labs › Live typing on macOS

Upstream's Labs › Live typing (`labs.live_typing`, off by default) shows a
dictation's words in the focused field as they are heard. Upstream documents
the Linux Wayland side; this fork adds macOS, where Hex types the words itself,
as key presses. It needs no keyboard of Hex's and works with any layout:

```ts
Capture becomes intentional (hold threshold, or the Toggle press)
  -> Notes the app in front and its focused field
  -> A password field, a remote desktop, Hex itself, or no permission to type -> the ordinary paste, one log line
  -> Each stable + tentative change -> Backspaces over the end that changed, then the new end
  │   (every event says no modifier is held, so a dictation key still down, ⌥, never deletes a whole word)
  │   Another app or field in front -> nothing is typed until the first one is back
  │   The person typed or clicked meanwhile -> goes on only if the field shows the words still sit before its cursor
  -> Escape, a short tap, silence, a lost microphone, a failed job -> the typed words are deleted
Release -> Process the final text
  ├── One line -> the typed words become it in place, clipboard untouched; YOLO's Return and
  │   Learn from corrections follow as they do after a paste
  └── Line breaks, or the words can't be found at the cursor any more -> the ordinary paste
Non-streaming model -> No words while speaking; the final text is still typed
```

The text joins the dictation before it and follows Labs › Smart spacing as a
paste does. When the person typed into the field during the dictation, the words
already there stay and the final text is pasted after them, so nothing said is
lost. Selected text is replaced by the first word, and a cancel doesn't bring it
back (the app's Undo does). The caller and the owner thread share one claim, so a
text being typed is never also pasted. The edits and their tests are in
[macos_live_typing/typist.rs](../src/macos_live_typing/typist.rs), the session in
[macos_live_typing/session.rs](../src/macos_live_typing/session.rs), and the
capture lifecycle in [macos_live_typing.rs](../src/macos_live_typing.rs).

## Hex's keyboard layouts on macOS

Hex.app carries two ordinary keyboard layouts, **Русская — HexRU** and
**Английская — HexRU** ("Russian — HexRU" and "English — HexRU" in English):
Strata Markdown's keys and its RU and EN icons, in
[app/keyboards/Hex.bundle](../app/keyboards/Hex.bundle). Being layouts rather
than an input method, macOS shows their icons in the menu bar, switches them with
Caps Lock (its own "Use the Caps Lock key to switch to and from …", which Hex
never changes), and counts the English one as a Latin layout. They are
independent of Live typing.

**Set up** on the Live typing card, or `hex labs setup-keyboards`, copies the
bundle into `~/Library/Keyboard Layouts`; the person then adds both under System
Settings › Keyboard › Input Sources, after logging out and in if macOS doesn't
list them yet. macOS lets no app turn on a third-party layout, so Hex doesn't
try. Nothing is installed unasked, and an identical copy is never replaced:
swapping the files of the selected layout makes macOS fall back to its own. The
test build's layouts have their own IDs (`anomaly.keyboardlayout.HexTest.*`).
Checks: [macos_live_typing/setup.rs](../src/macos_live_typing/setup.rs), and
[macos_live_typing/keylayouts.rs](../src/macos_live_typing/keylayouts.rs), which
compares every key with Strata Markdown's.

## Android keyboard (Hex RU)

The Android keyboard is documented in [android/README.md](../android/README.md);
this fork's own pages are [docs/hexru/reporting.md](hexru/reporting.md) (Home's
**Report a problem**) and the Hex RU sections of the [README](../README.md). The
notes below were kept from this fork's copy of upstream's former
`docs/features/README.md`, which upstream removed.

├── Labs › Keyboard › Hex key on the left (off, #2800) -> the strip's Hex key moves to its left end
│   (`StripView.placeHexKey`, `TypingPreferences.hexKeyLeft`); hold, tap and slide work as on the right.
│   During dictation, ✕ sits to the left of the recording well and ✓ follows the Hex key's position.
│   The idle row keeps its order. Checks: none automated; it was not compiled here (no
│   Android SDK) and nothing was tried on a device or emulator. The repo has no Android CI.

├── Labs > Keyboard > Test keyboard on Home (off, #2801) -> Keyboard's Test keyboard… field moves to
    Home, below the Dictate bar and its result, so tapping it brings up the Hex keyboard there with
    the current settings; the Keyboard page no longer shows it while the lab is on. Both places share
    one field's text for the session. Off, Home and Keyboard are exactly as before.
    Checks: none run; no Android SDK was available, so it is not compiled, and nothing was tried on
    a device or emulator.

├── Home > Report a problem («Сообщить о проблеме») -> Hex RU's own report page, in the place Home's
    Send feedback entry held. Nothing leaves the phone by itself: the entry once captured Home's
    window and POSTed a form to Anomaly's Bellhop inbox (`FeedbackSender`, kept but no longer called
    from anywhere, and the form page dropped from navigation). The page holds one promise line, Copy
    technical info (the clipboard, «Скопировано» on Android 12 and older), the whole block under it
    in monospace so the person sees exactly what they hand over, and Open GitHub, which copies the
    same text again and opens the fork's bilingual bug form
    (`https://github.com/pecherskiy-v/hex/issues/new?template=bug.yml`), the block carried in the
    form's `tech` field while the whole URL stays under 6,000 characters, and pasted by hand over
    that. The block (`reportInfo`, plain "key: value" lines in English whatever the phone's language)
    holds the build's own mark (Hex RU's version on the Hex base, build number, commit, build day),
    the phone's maker, model, Android and API, the shell when HarmonyOS, HyperOS or MIUI answers a
    system property, the system language and dark theme, whether Hex RU is enabled and the default
    keyboard, where recognition runs (the phone or the person's network server, its reachability
    asked live, never its address), Fluid Speech Pro's presence and size, the microphone
    permission, the keyboard's main choices (layout, theme, Hex key place, space hold, key sound,
    haptics), and the last crash: its handler (`Thread.setDefaultUncaughtExceptionHandler`, chained
    onto the one Android had, installed by `HexApp` for the settings and keyboard processes alike)
    keeps the moment, thread and trace in `files/last_crash.txt`, whose time and first 15 lines the
    block carries. Never in it: dictation text, the dictionary, the clipboard history, own hold
    symbols, server addresses and ports, tokens, account names, IMEI or serials. Checks:
    `ReportInfoTest` (Robolectric) holds the versions, the phone's maker and model, the absence of
    the server's address, port and scheme even with a server chosen in Settings, the crash block
    only while `last_crash.txt` exists, and the URL carrying `tech` only under the 6,000 characters;
    `./gradlew :app:testDebugUnitTest :app:assembleDebug` passed 585 tests on OpenJDK 21 with
    Android SDK 36 on 2026-11-30. Nothing was tried on a device or emulator; the repo has no
    Android CI.
