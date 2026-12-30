//! The settings only this fork has: the network server, quick layout switch,
//! Home Assistant commands, and the local rewrite provider.

use super::{Key, Kind, key, local_rewrite, optional};
use crate::app_settings::HotkeySlot;

pub(in crate::control::settings) const HEXRU_KEYS: &[Key] = &[
    key(
        "labs.network_server",
        Kind::Bool,
        "Labs: use a network ASR server",
    ),
    key(
        "network_asr.url",
        Kind::Text,
        "Network ASR base URL, such as http://192.168.1.74:8000",
    ),
    key(
        "network_asr.model",
        Kind::Text,
        "Server model name; empty uses whisper-1",
    ),
    key(
        "network_asr.api_key",
        Kind::Text,
        "Optional bearer key; reads are masked; empty clears it",
    ),
    key(
        "network_asr.timeout_ms",
        Kind::Integer {
            min: 1,
            max: 60_000,
        },
        "Connect and response-header timeout in milliseconds; default 1000",
    ),
    optional(
        "network_asr.fallback_model",
        Kind::Text,
        "Installed local GGUF model ID used after a network failure; none disables fallback",
    ),
    key(
        "labs.quick_layout_switch",
        Kind::Bool,
        "Labs: the chord recorded into labs.layout_switch_chord switches at once to the next enabled keyboard input source, cycling around, and each app remembers the input source it had (macOS)",
    ),
    optional(
        "labs.layout_switch_chord",
        Kind::Shortcut(HotkeySlot::LayoutSwitch),
        "Labs: the one recorded chord that switches the keyboard input source while labs.quick_layout_switch is on; Caps Lock may be its key, matched with its modifiers. None (the default, and Clear) switches nothing, even with the lab on (macOS)",
    ),
    key(
        "labs.layout_switch_remember_per_app",
        Kind::Bool,
        "Labs: each application keeps the keyboard input source it had and gets it back as it comes forward, while labs.quick_layout_switch is on",
    ),
    key(
        "labs.home_assistant_commands",
        Kind::Bool,
        "Labs: a dictation that starts with the wake word \"Алёша\", or a short one of at most \
         home_assistant.short_phrase_words words that sounds like a smart-home command (a command \
         verb such as \"включи\", a thing such as \"свет\", the climate, or a number of degrees or \
         percent), goes to Home Assistant instead of pasting; anything else pastes as normal; the \
         reply shows beside the HUD (macOS)",
    ),
    key(
        "home_assistant.url",
        Kind::Text,
        "Labs: where Home Assistant is, as http://host:port; \"http://ha.lan:8123\" by default (macOS)",
    ),
    key(
        "home_assistant.short_phrase_words",
        Kind::Integer {
            min: *crate::app_settings::SHORT_PHRASE_WORDS.start() as u64,
            max: *crate::app_settings::SHORT_PHRASE_WORDS.end() as u64,
        },
        "Labs: the most words a dictation may have and still be offered to Home Assistant when it \
         sounds like a command; 6 by default (macOS)",
    ),
    key(
        "home_assistant.device_id",
        Kind::Text,
        "Labs: the Home Assistant device id (32 hexadecimal characters) whose area answers \
         a command with no room in it; empty sends none (macOS)",
    ),
    local_rewrite::PROVIDER,
    local_rewrite::BASE_URL,
    local_rewrite::DEFAULT_MODEL,
    local_rewrite::CONNECT_TIMEOUT,
    local_rewrite::KEEP_ALIVE,
    local_rewrite::LAB,
];
