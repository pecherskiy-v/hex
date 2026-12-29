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
- [Labs › Quick layout switch (macOS)](#labs--quick-layout-switch-macos)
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

## Labs › Quick layout switch (macOS)

Quick layout switch (`quick-layout-switch`, macOS): while on, the one
recorded shortcut switches to the next enabled keyboard input source at
once, replacing a utility like LangSwitch, and each app remembers the source
it had. There is no list of keys to choose from: the card holds a single
Switch shortcut field, the same recorder as General's dictation shortcut row
(modifier-only chords with sides such as Right ⌘, F-keys, modifier+letter),
with a Clear button beside it, stored in `labs.layout_switch_chord`. The
default is the lab off and the field empty, and while the field is empty
nothing is intercepted even with the lab on — no tap work, no Caps Lock
machinery, no intercept. The retired `labs.layout_switch_key` choice is
gone; a saved file that still carries it loads its chord and ignores the
choice. Caps Lock may be the chord's key (key code 57), recorded alone or
with modifiers; no other shortcut accepts it.

```ts
Labs › Quick layout switch on                     // labs.quick_layout_switch
├── no shortcut recorded (the default, and Clear) -> nothing is intercepted, even with the lab on: no tap work, no Caps Lock machinery
├── the recorded chord pressed -> the next enabled, select-capable input source is selected (TISSelectInputSource), cycling from the current one, with no polling delay
├── Hex's own input method (HexInput, enabled for Labs › Live typing) -> never a layout to switch to, remember, or restore: the chord cycles the other (real) layouts alone, and an app seen with Hex selected keeps the layout it had
├── the chord during a Live typing session -> HexInput stays selected and the live text goes on; the chord moves the layout that session restores to the next real one (two presses bring it back)
├── one source enabled (or none, or the current one alone) -> nothing changes
├── the chord's key is Caps Lock -> a press whose flags match the chord's modifiers switches and then resets Caps Lock's state off; a press that doesn't match (plain Caps Lock against a Shift+Caps Lock chord) is left completely alone: no reset, no swallowing, so a utility like LangSwitch keeps working
├── the chord names no Caps Lock -> no Caps Lock machinery runs at all; the chord works through the key tap
├── Labs › Caps Lock dictation on too -> it takes every Caps Lock press; this lab's Caps Lock chord waits until it's turned off (the card says so)
├── the chord is modifier-only -> its modifiers alone switch on the first release; any key, or any modifier the chord doesn't watch, pressed in between cancels the tap
├── the chord has a key -> the key press switches, its modifiers exactly the chord's
├── Remember layout per app on (default; labs.layout_switch_remember_per_app) -> an app leaving the front keeps its source, the app arriving gets its own back, if that source is still enabled
├── an app never seen before, or one whose source is gone or disabled -> no change; Hex's own window is never an app
└── lab off -> no chord is watched, no frontmost application is observed, nothing changes
```

A real layout is any enabled selectable keyboard source that is not
HexInput, which Labs › Live typing selects while a dictation types: the
chord and the per-app memory work on the real layouts alone, so with
Russian, English and Hex enabled the chord never lands on **Hex**, and a
session's own selection is never remembered for an app. During a session
the chord selects nothing — that would end the live text — and instead
moves the layout the session restores when it ends.

Switching runs through TIS on the main thread: the session tap
([suppression.rs](../src/suppression.rs)) reports key presses and modifier
edges, and the Caps Lock machinery
([caps_lock_dictation.rs](../src/caps_lock_dictation.rs), reused, not
duplicated: the HID press plus its AlphaShift edge confirm a press, with the
edge's flags carried along) hands a confirmed Caps Lock press to the pure
`caps_lock_press` decision, which says Switch — switch, then the IOKit
worker resets Caps Lock's state off — or LeaveAlone, which touches nothing;
each path asks [layout_switch/macos.rs](../src/layout_switch/macos.rs),
which queues a request and wakes the pump
([macos_rune/wake.rs](../src/macos_rune/wake.rs)) so the switch runs at
once, where [keyboard_input_sources/macos.rs](../src/keyboard_input_sources/macos.rs)
selects the next source from the enabled, select-capable ones it already
lists. The tap rules, the Caps Lock decision, and the per-app memory (keyed
by bundle id, in memory only) are the pure, unit-tested model in
[layout_switch.rs](../src/layout_switch.rs); the runtime thread
([macos_rune/runtime.rs](../src/macos_rune/runtime.rs)) reports each
frontmost application while remembering is on
([dictation/context.rs](../src/dictation/context.rs) skips Hex itself),
and the listener reconciles the Caps Lock intercept on each pass
([recognition.rs](../src/recognition.rs)): Caps Lock dictation takes the
key while it's on, and the lab borrows it otherwise, only while its recorded
chord names Caps Lock. The switch, the chord, and the remembering have
`hex settings` keys (`labs.quick_layout_switch`, `labs.layout_switch_chord`,
`labs.layout_switch_remember_per_app`), each refused off macOS. Checks:
`the_next_source_cycles_and_wraps_around`,
`the_next_source_starts_at_the_first_when_the_current_is_not_enabled`,
`the_next_source_is_none_without_two_to_choose_among_or_at_all`,
`an_app_remembered_on_leaving_is_restored_on_entering`,
`an_unknown_app_restores_nothing`,
`a_removed_or_disabled_source_restores_nothing`,
`a_lone_right_command_tap_switches_on_its_release`,
`a_key_pressed_while_the_tap_is_held_cancels_it`,
`another_modifier_joining_the_tap_cancels_it`,
`a_tap_that_never_went_down_alone_never_switches`,
`a_modifier_chord_tap_fires_when_its_first_key_is_released`,
`a_recorded_keyed_chord_matches_its_key_press`,
`the_lone_modifier_chord_watches_its_own_side_only`,
`shift_caps_lock_against_a_shift_caps_chord_switches`,
`plain_caps_lock_against_a_shift_caps_chord_is_left_alone`,
`a_caps_chord_with_no_modifier_takes_plain_caps_lock`,
`without_a_chord_every_caps_lock_press_is_left_alone`,
`a_chord_whose_key_is_not_caps_lock_leaves_caps_lock_alone`,
`modifier_key_codes_map_to_their_keys`,
`the_chord_cycles_the_real_layouts_and_skips_hex_input`,
`only_hex_input_enabled_leaves_nothing_to_switch_to`, and
`hex_input_is_neither_remembered_for_an_app_nor_restored_to_one` in
[layout_switch.rs](../src/layout_switch.rs) (pure, so they run on every
OS),
`the_quick_layout_switch_lab_is_a_macos_shortcuts_lab_off_by_default` in
[labs.rs](../src/labs.rs), and
`a_saved_file_with_the_retired_layout_key_choice_loads_its_chord` in
[app_settings/labs.rs](../src/app_settings/labs.rs). Not yet observed: a
real Mac switching sources with the lab on, the Caps Lock light with a Caps
Lock chord recorded and dictation off, or another app joining while a chord
is held; the `mac-labs` and `mac-labs-link`
goldens still need regenerating on Linux with the new card.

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

Upstream's Labs › Live typing (`labs.live_typing`, off by default) commits the
final text through the focused field's input method instead of pasting. Upstream
documents the Linux Wayland side; this fork adds the same on macOS through
Hex's own InputMethodKit input method, so the card's note and `hex labs` say
when **HexInput** is missing.

On macOS the same lab works through Hex's own InputMethodKit input method
instead of the Wayland protocol, so the field sees ordinary marked text:

```ts
Labs › Live typing on (labs.live_typing, off by default)  // labs.live-typing
HexInput.app in ~/Library/Input Methods, "Hex" added from the Russian list in Input Sources (no logout)
Capture becomes intentional (hold threshold, or the Toggle press)
  -> Takes a dictation::live_text::TypingDemand, then Begin over Hex's Unix socket
  -> Remembers the real layout selected (or the last one used when Hex is selected already),
     holds Hex from before the switch until after the restore, and switches back at the end
  -> Each stable + tentative change -> The newest marked text (setMarkedText, underlined,
  │   older ones coalesce), cursor after the words
  -> Escape, a short tap, silence, a lost microphone, a failed job, or the listener quitting
  │   -> Cancel: clear the marked text, switch back, commit nothing
Release -> Process the final text -> Finish
  ├── One line within 4000 bytes, the field still focused -> insertText, clipboard untouched
  ├── HexInput missing or not selected, secure input (a password field), the switch failed,
  │   or no ack in time -> the ordinary paste, one log line
  └── CPU engine or non-streaming model -> No words while speaking; the final text still inserts
Session end (commit, cancel, failure, shutdown) with Hex still selected -> the real layout from before goes back
  -> with another source selected meanwhile (the person's choice, the globe key, macOS restoring a window's own): that source stays
Hex selected outside any session (menu bar, globe key, macOS restoring it per window, at launch)
  -> Hex selects the last real layout at once (else the keyboard layout under Hex, else the first enabled one;
     nothing with no real layout enabled), only while Live typing is on
```

The input method is `HexInput.app`, bundled in Hex.app's
`Contents/Library/Input Methods` and copied to `~/Library/Input Methods`;
**Hex** is then added at once from the Russian list under System Settings ›
Keyboard › Input Sources, with no logout. Its bundle ID is
`anomaly.inputmethod.Hex` and its one input mode — the TIS input source Hex
looks up and selects — is `anomaly.inputmethod.Hex.dictation` (the test
build's: `anomaly.inputmethod.HexTest` and `.dictation`); macOS lists an input
method only under an ID with an `.inputmethod.` component, so the earlier
`anomaly.hex.input` registered (TISRegisterInputSource returned noErr) yet
never appeared in any language. `ru.lproj` and `en.lproj` `InfoPlist.strings`
name the component and the mode "Hex", which is what every list shows. An
earlier HexInput is still accepted on the socket as Hex's own, never looked
up or selected. Without the input method the lab is inert
and every dictation pastes as before. The commit claim is the same shared
atomic state as Linux's, so a Finish that has already claimed a commit is
never pasted over even if its ack is late. A newer capture's Begin takes over
from an older job, which then pastes. Checks:
`provisional_words_become_one_preedit_line`,
`a_preedit_stops_at_a_character_boundary`,
`only_one_line_text_within_the_limit_commits_through_the_input_method`,
`the_owner_wins_the_commit_before_queueing_it`,
`a_waiting_caller_wins_abandonment_before_the_owner_claims`,
`a_started_session_cancels_when_dropped`,
`a_session_that_never_started_sends_nothing`,
`finishing_a_session_never_sends_cancel`,
`only_the_newest_preedit_waits_and_it_wakes_once`,
`a_full_control_queue_stops_new_sessions_but_not_old_ones`, and
`a_stopped_owner_still_finishes_and_cancels_a_session_that_began` in
[macos_live_typing/session.rs](../src/macos_live_typing/session.rs);
`only_hex_inputs_own_executable_and_identity_verify` and
`the_identities_match_the_plist_and_the_build_script` (the Rust IDs equal the
plist's, the localized names', and the build script's, and all carry
`.inputmethod.`) in [macos_live_typing/ipc.rs](../src/macos_live_typing/ipc.rs);
and the pure `Plan` behind what surrounds HexInput's selection —
`both_builds_modes_and_components_are_hex_input_and_no_layout_is`,
`a_session_over_a_real_layout_restores_that_layout`,
`a_session_over_hex_input_restores_the_last_real_layout_used`,
`a_session_over_hex_input_without_a_known_layout_restores_the_keyboard_layout_under_it`,
`a_disabled_last_layout_falls_through_to_the_keyboard_layout_and_then_the_first`,
`a_session_without_any_real_layout_restores_nothing`,
`a_person_who_chose_another_source_meanwhile_keeps_it`,
`hex_input_selected_outside_a_session_bounces_to_the_last_real_layout`,
`hex_input_selected_outside_a_session_without_a_last_layout_bounces_by_the_fallback`,
`hex_input_selected_inside_a_session_stays`,
`hex_input_selected_with_no_real_layout_does_nothing`,
`a_real_layout_selected_becomes_the_last_one_used_and_selects_nothing`,
`the_chord_outside_a_session_selects_the_next_real_layout`,
`the_chord_during_a_session_moves_the_restore_layout_and_selects_nothing`, and
`the_chord_during_a_session_with_one_real_layout_moves_nothing` in
[macos_live_typing.rs](../src/macos_live_typing.rs);
`live_typing_says_when_the_input_method_is_missing` in
[rune_ui/tests/panes.rs](../src/rune_ui/tests/panes.rs). **Not verified
end to end**: no run against a real `IMKServer` or a focused field.

- Live typing on macOS: the same lab through an InputMethodKit input method
  instead of the Wayland protocol. Hex.app bundles `HexInput.app` under
  `Contents/Library/Input Methods`; copying it to `~/Library/Input Methods`
  and adding **Hex** from the Russian list under System Settings › Keyboard ›
  Input Sources (no logout: the input method shows up in that list as soon as
  it is copied) makes
  `macos_live_typing::input_method_enabled()` true, which is what the card
  gates on: missing, the card stays listed, disabled while off, with a line
  under its description saying how to add it and that dictations paste
  normally until then, and `hex labs` prints the same note (never refusing
  the toggle). The `HexInput` process connects back to a Unix socket in Hex's
  support folder (0600, one line of JSON per message) and keeps to itself
  otherwise. A hotkey dictation that becomes intentional (the hold threshold,
  or at once in Toggle) takes the same `TypingDemand`, remembers the real
  layout selected — the last one used when Hex is selected already — holds
  Hex from before the switch until after the restore, selects Hex, and
  streams the newest partial as marked text (`setMarkedText`, underlined,
  cursor at the end); Finish replaces it with the processed text in one
  `insertText`, restores that layout, and touches no clipboard. **Hex**
  never stays selected outside a dictation: picked from the menu bar, by the
  globe key, restored by macOS per window, or left over at launch, Hex puts
  the last real layout back at once (the pump's read of each change, no
  polling), and the Quick layout switch chord during a session moves what it
  restores instead of deselecting Hex. Cancel, a short tap, a
  chord, or a failed job only clears the marked text. It falls back to
  today's paste when the input method is not installed or selected (one log
  line), a secure-input field has the keyboard (passwords), the switch to
  Hex fails, or a commit is not acked in time — and never both types and
  pastes the same text: the owner claims the commit before sending it, so
  an ack that is merely late still counts as inserted. Checks in
  [macos_live_typing/session.rs](../src/macos_live_typing/session.rs) and
  [macos_live_typing/ipc.rs](../src/macos_live_typing/ipc.rs) mirror the
  Linux ones, plus `live_typing_says_when_the_input_method_is_missing` in
  [rune_ui/tests/panes.rs](../src/rune_ui/tests/panes.rs). **Not verified
  end to end**: only unit tests and the build; no run against a real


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
