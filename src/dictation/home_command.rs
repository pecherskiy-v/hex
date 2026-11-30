//! Labs › Home Assistant commands (macOS): a finished transcript that starts
//! with the wake word "Алёша", or a short one that looks like a command, is
//! offered to Home Assistant's conversation API before any mode processing
//! or paste (`crate::parakeet`'s inference worker, where the stop phrase is
//! stripped).
//!
//! - A wake-word dictation is always sent and never pasted, whatever Home
//!   Assistant answers; its reply shows beside the HUD.
//! - A wake word that says where the laptop is — "я в <room>", "я на <room>",
//!   "я сейчас в <room>", "ноутбук в <room>", or "переходим в <room>" — never
//!   reaches the conversation API: the room is resolved against Home
//!   Assistant's areas (listed through its template API) and the saved
//!   device is moved there over its WebSocket API (REST has no endpoint for
//!   a device's area), answering "Теперь я в <area>" beside the HUD, or
//!   "Не знаю комнату «…»" with the failure tone when nothing (or two areas
//!   equally well) matches. `hex ha room` reads and moves the same room.
//! - A dictation of at most `home_assistant.short_phrase_words` words (6 by
//!   default) goes to Home Assistant only when it looks like a command
//!   (`crate::dictation::home_signals`): it opens with a command verb
//!   ("включи свет"), names a smart-home thing ("чайник", "жалюзи"), says
//!   the climate ("жарко", "потеплее"), sets a number of «градус» or
//!   «процент» ("22 градуса"), or names one of Home Assistant's areas or
//!   devices beside a verb or object ("на кухне поставь чай"). It pastes as
//!   normal when Home Assistant doesn't take it, so no dictation is ever
//!   lost to the lab; a short phrase alone is never read as a room switch,
//!   only the wake word is.
//! - Anything else pastes at once, with no Home Assistant call at all, so
//!   "привет" or "сейчас закину задание, соберём" stay ordinary dictations:
//!   the word limit is only an upper bound, not the reason a phrase is
//!   sent. The area and device names the classifier matches beside a verb
//!   or object are read through the template API beside a reply Home
//!   Assistant gives a command and cached for an hour; a read that fails
//!   keeps the last good names, and the classifier works on its built-in
//!   words until one succeeds.
//! - Home Assistant that can't be reached, times out (1.5 s per call, 3 s
//!   for the WebSocket move), or answers an HTTP error leaves a short
//!   dictation pasting as normal; a wake-word one says so beside the HUD and
//!   plays the failure tone.
//!
//! The access token never lives in `settings.json`: it comes from the macOS
//! keychain's generic password `hex-home-assistant` (account `token`), with
//! `HEX_HA_TOKEN` overriding it for tests. Without a token the lab behaves
//! as off for short phrases, and a wake word says to add one. A saved
//! `home_assistant.device_id` (32 hexadecimal characters) rides in every
//! request, so Home Assistant resolves a command with no room in it to that
//! device's area; anything else is sent without one. Moving rooms needs it
//! too: the WebSocket move names the device, so without one a room switch
//! says to set it.

use std::io::Read;
use std::time::Duration;

use serde_json::json;

use super::home_signals;
use crate::app_settings::HomeAssistantSettings;

/// The words that hand the rest of a dictation to Home Assistant, in the two
/// spellings a speech model writes the name with: е and ё.
const WAKE_WORDS: [&str; 2] = ["алёша", "алеша"];

/// Punctuation a wake word may carry straight after it ("Алёша,").
const WAKE_PUNCTUATION: &str = ",.!?;:—–-";

/// How long Home Assistant has, connection to reply body, before the
/// command reads as unreachable.
const TIMEOUT: Duration = Duration::from_millis(1_500);

/// How long the WebSocket room move has, connection to its result, before
/// it reads as failed.
const MOVE_TIMEOUT: Duration = Duration::from_secs(3);

/// The template that renders Home Assistant's areas as `id|name`, one a
/// line, through POST /api/template.
const AREAS_TEMPLATE: &str = "{% for a in areas() %}{{a}}|{{area_name(a)}}\n{% endfor %}";

/// How long Home Assistant's reply shows beside the HUD.
pub(crate) const REPLY_VISIBLE: Duration = Duration::from_secs(3);

/// The language the conversation request names, as the wake word is Russian.
const LANGUAGE: &str = "ru";

/// The conversation agent Home Assistant's own voice assistant uses, so a
/// command behaves as it does in HA's own UI.
const AGENT_ID: &str = "conversation.home_assistant";

/// The keychain item the token is read from: generic password service
/// `hex-home-assistant`, account `token`.
const KEYCHAIN_SERVICE: &str = "hex-home-assistant";
const KEYCHAIN_ACCOUNT: &str = "token";

/// The environment variable that overrides the keychain token (tests).
const TOKEN_ENV: &str = "HEX_HA_TOKEN";

/// What the worker does with a finished transcript: the command it handed
/// to Home Assistant (never pasted, shown and kept as a command), or None to
/// paste as normal.
#[derive(Debug, Eq, PartialEq)]
pub(crate) enum Decision {
    /// Home Assistant took the command (or the wake word demands no paste):
    /// show its notice beside the HUD, keep it in History as a command, and
    /// never paste.
    Handled(Box<Executed>),
    /// Not a command, or one Home Assistant didn't take: paste as normal.
    Paste,
}

/// A command the worker handed to Home Assistant, for History and the log.
#[derive(Debug, Eq, PartialEq)]
pub(crate) struct Executed {
    /// The text sent, after the wake word was stripped.
    pub command: String,
    /// The line shown beside the HUD.
    pub notice: String,
    /// Whether the command did not run: the notice explains why, and the
    /// failure tone plays.
    pub failed: bool,
}

/// Which part of a transcript, if any, goes to Home Assistant.
#[derive(Debug, Eq, PartialEq)]
pub(crate) enum Intent {
    /// The wake word started it: send `command`, and never paste whatever
    /// Home Assistant answers.
    Wake { command: String },
    /// A short phrase that looks like a command: send `text`, and paste
    /// again when Home Assistant doesn't take it.
    Try { text: String },
    /// Neither: no Home Assistant call.
    None,
}

/// The rest of `text` after a leading wake word and any punctuation or
/// whitespace that follows it, when `text` starts with the wake word
/// (case-insensitive, in both its е and ё spellings). Something must separate
/// the wake word from the rest — a space, a comma, or both — so a word that
/// merely starts like the name never wakes. The wake word alone leaves
/// `Some("")`.
pub(crate) fn strip_wake_word(text: &str) -> Option<&str> {
    let text = text.trim_start();
    let lowered = text.to_lowercase();
    if lowered.len() != text.len() {
        // A character whose lowercase form changes length never starts the
        // wake word.
        return None;
    }
    let wake = WAKE_WORDS.iter().find(|wake| lowered.starts_with(**wake))?;
    let after = &text[wake.len()..];
    if !(after.is_empty()
        || after.starts_with(|c: char| WAKE_PUNCTUATION.contains(c) || c.is_whitespace()))
    {
        return None;
    }
    Some(
        after
            .trim_start_matches(|c: char| WAKE_PUNCTUATION.contains(c) || c.is_whitespace())
            .trim(),
    )
}

/// How many whitespace-separated words `text` has.
pub(crate) fn count_words(text: &str) -> usize {
    text.split_whitespace().count()
}

/// Which part of a short transcript goes to Home Assistant, with `names`
/// naming Home Assistant's areas and devices for the classifier: the wake
/// word decides first, then whether the phrase looks like a command at all
/// (`crate::dictation::home_signals`). The word count is only an upper
/// bound — a longer phrase is never a command, and a shorter one goes only
/// when it looks like one.
pub(crate) fn classify(transcript: &str, short_phrase_words: u16, names: &[String]) -> Intent {
    let trimmed = transcript.trim();
    if trimmed.is_empty() {
        return Intent::None;
    }
    if let Some(command) = strip_wake_word(trimmed) {
        // The wake word alone has nothing to send; it pastes as the word it
        // is, as the lab were off.
        return if command.is_empty() {
            Intent::None
        } else {
            Intent::Wake {
                command: command.to_owned(),
            }
        };
    }
    if count_words(trimmed) <= usize::from(short_phrase_words)
        && home_signals::looks_like_home_command_with(trimmed, names)
    {
        return Intent::Try {
            text: trimmed.to_owned(),
        };
    }
    Intent::None
}

/// The wordings a wake-word command names a room with, in their normalized
/// spelling (lowercase, ё as е): what follows one of them is the room.
const ROOM_PHRASES: [&str; 5] = ["я сейчас в", "я в", "я на", "ноутбук в", "переходим в"];

/// The room a wake-word command names, when it says where the laptop is:
/// the words after one of [`ROOM_PHRASES`], normalized (case, ё/е, and
/// edge punctuation ignored). None when the command is anything else: the
/// phrase must end at a word boundary, so "я включу" is not "я в" plus a
/// room, and something must follow it.
pub(crate) fn parse_room_phrase(command: &str) -> Option<String> {
    let normalized = home_signals::normalize(command);
    let room = ROOM_PHRASES
        .iter()
        .find_map(|phrase| normalized.strip_prefix(phrase))?;
    let room = room.strip_prefix(' ')?;
    let room = room.trim_end();
    (!room.is_empty()).then(|| room.to_owned())
}

/// One of Home Assistant's areas: its id, as `config/device_registry/update`
/// takes it, and its name, as a person says it.
#[derive(Clone, Debug, Eq, PartialEq)]
struct Area {
    id: String,
    name: String,
}

/// The areas a template reply lists, one `id|name` a line; lines that don't
/// name both are skipped.
fn parse_areas(body: &str) -> Vec<Area> {
    body.lines()
        .filter_map(|line| {
            let (id, name) = line.split_once('|')?;
            let (id, name) = (id.trim(), name.trim());
            (!id.is_empty() && !name.is_empty()).then(|| Area {
                id: id.to_owned(),
                name: name.to_owned(),
            })
        })
        .collect()
}

/// How long the classifier's area and device names stay fresh before a
/// reply Home Assistant gives a command refreshes them — once an hour,
/// whether the read succeeded or failed, so a broken Home Assistant is
/// never asked twice per command.
const NAMES_TTL: Duration = Duration::from_secs(60 * 60);

/// The names the classifier matches beside a verb or object: when they
/// were last read, and what they were.
struct Names {
    attempted_at: Option<std::time::Instant>,
    names: Vec<String>,
}

static NAMES: std::sync::Mutex<Names> = std::sync::Mutex::new(Names {
    attempted_at: None,
    names: Vec::new(),
});

/// The cached names, without reading Home Assistant: the last successful
/// read's, and empty before the first one.
fn cached_names() -> Vec<String> {
    NAMES
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
        .names
        .clone()
}

/// Refresh the cached names when older than [`NAMES_TTL`]. Called only
/// where Home Assistant has just answered a command, so an ordinary short
/// dictation makes no Home Assistant call at all; a failed read keeps the
/// last good names — none before the first success — and still waits out
/// the interval.
fn refresh_names(url: &str, token: &str) {
    {
        let mut cache = NAMES
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        if cache
            .attempted_at
            .is_some_and(|at| at.elapsed() < NAMES_TTL)
        {
            return;
        }
        cache.attempted_at = Some(std::time::Instant::now());
    }
    match read_names(url, token) {
        Ok(names) => {
            NAMES
                .lock()
                .unwrap_or_else(|poisoned| poisoned.into_inner())
                .names = names;
        }
        Err(reason) => {
            tracing::debug!(%reason, "Home Assistant's area names could not be read")
        }
    }
}

/// The template that renders the name of every device in every area, one a
/// line, through POST /api/template.
const DEVICE_NAMES_TEMPLATE: &str = "{% for a in areas() %}{% for d in area_devices(a) %}{{device_name(d)}}\n{% endfor %}{% endfor %}";

/// Home Assistant's area and device names for the classifier: the areas'
/// names from the template the room switch reads, plus every device's name
/// in every area. A device read that fails — an older Home Assistant
/// without those template functions — is logged and skipped, so the areas
/// still serve the classifier. The error is a person-readable reason,
/// never the token.
fn read_names(url: &str, token: &str) -> Result<Vec<String>, String> {
    let mut names: Vec<String> = areas(url, token)?
        .into_iter()
        .map(|area| area.name)
        .collect();
    let body = json!({ "template": DEVICE_NAMES_TEMPLATE }).to_string();
    match render_template(url, &body, token) {
        Ok(devices) => names.extend(parse_names(&devices)),
        Err(reason) => {
            tracing::debug!(%reason, "Home Assistant's device names could not be read")
        }
    }
    Ok(names)
}

/// The names a template reply lists, one a line, skipping blank ones.
fn parse_names(body: &str) -> Vec<String> {
    body.lines()
        .map(str::trim)
        .filter(|line| !line.is_empty())
        .map(str::to_owned)
        .collect()
}

/// What matching a spoken room against Home Assistant's areas came to.
#[derive(Debug, Eq, PartialEq)]
enum Resolution {
    /// The one area the phrase names.
    Match(Area),
    /// No area sounds like the phrase.
    None,
    /// More than one area matches the phrase equally well.
    Ambiguous,
}

/// How well the normalized phrase `room` names the normalized area `name`:
/// said whole beats said first, which beats a name's stem opening one of
/// the phrase's words. The count is how specific the match is, so the
/// longest wins within a rank; None names nothing.
fn area_score(room: &str, name: &str) -> Option<(u8, usize)> {
    if name.is_empty() {
        return None;
    }
    if room == name {
        return Some((3, name.chars().count()));
    }
    if room
        .strip_prefix(name)
        .is_some_and(|rest| rest.is_empty() || rest.starts_with(' '))
    {
        return Some((2, name.chars().count()));
    }
    stems(name)
        .into_iter()
        .flatten()
        .filter(|stem| {
            room.split_whitespace()
                .any(|word| word.starts_with(stem.as_str()))
        })
        .map(|stem| (1, stem.chars().count()))
        .max_by_key(|(_, length)| *length)
}

/// The stems an area's name matches by: itself less its last one or two
/// characters, each only while at least four characters remain, so the case
/// ending Russian inflects a room's name with still names it — "в ванной"
/// names "ванная" (stem "ванн"), "в кухне" names "кухня" ("кухн").
fn stems(name: &str) -> [Option<String>; 2] {
    let characters: Vec<char> = name.chars().collect();
    let stem = |drop: usize| {
        (characters.len() >= drop + 4)
            .then(|| characters[..characters.len() - drop].iter().collect())
    };
    [stem(1), stem(2)]
}

/// Which of `areas` the spoken `room` names, preferring the longest, most
/// exact match. Two areas matching equally well — or none at all — name no
/// room, so the caller can say it doesn't know it.
fn resolve_room(room: &str, areas: &[Area]) -> Resolution {
    let room = home_signals::normalize(room);
    if room.is_empty() {
        return Resolution::None;
    }
    let mut best: Option<((u8, usize), usize)> = None;
    let mut ambiguous = false;
    for (index, area) in areas.iter().enumerate() {
        let Some(score) = area_score(&room, &home_signals::normalize(&area.name)) else {
            continue;
        };
        best = match best {
            None => Some((score, index)),
            Some((seen, _)) if score > seen => {
                ambiguous = false;
                Some((score, index))
            }
            Some((seen, _)) if score == seen => {
                ambiguous = true;
                Some((score, index))
            }
            Some(seen) => Some(seen),
        };
    }
    match best {
        Some((_, index)) if !ambiguous => Resolution::Match(areas[index].clone()),
        Some(_) => Resolution::Ambiguous,
        None => Resolution::None,
    }
}

/// Home Assistant's answer, parsed from its reply JSON: `response_type`
/// `action_done` or `query_answer` took the command, `error` carries
/// `response.data.code`, and the reply's own words sit at
/// `response.speech.plain.speech`.
#[derive(Clone, Debug, Eq, PartialEq)]
pub(crate) enum Answer {
    Recognised {
        speech: Option<String>,
    },
    Error {
        code: Option<String>,
        speech: Option<String>,
    },
    /// An unknown response type or a body Hex can't read: nothing was taken.
    Unrecognised,
}

impl Answer {
    /// Whether Home Assistant took the command.
    pub(crate) fn recognised(&self) -> bool {
        matches!(self, Self::Recognised { .. })
    }

    /// The line to show beside the HUD for this answer.
    pub(crate) fn notice(&self) -> String {
        match self {
            Self::Recognised { speech } => speech.clone().unwrap_or_else(|| "Done".into()),
            Self::Error { code, speech } => {
                if let Some(speech) = speech {
                    return speech.clone();
                }
                match code.as_deref() {
                    Some("no_intent_match") => "Home Assistant didn't understand".into(),
                    Some("no_valid_targets") => "Home Assistant found no such device".into(),
                    Some("failed_to_handle") => "Home Assistant couldn't do that".into(),
                    Some(code) => format!("Home Assistant: {code}"),
                    None => "Home Assistant refused the command".into(),
                }
            }
            Self::Unrecognised => "Home Assistant didn't answer".into(),
        }
    }
}

/// Reads Home Assistant's conversation reply JSON into an [`Answer`].
pub(crate) fn parse_answer(body: &str) -> Answer {
    let Ok(root) = serde_json::from_str::<serde_json::Value>(body) else {
        return Answer::Unrecognised;
    };
    let Some(response) = root.get("response") else {
        return Answer::Unrecognised;
    };
    let speech = || {
        response
            .pointer("/speech/plain/speech")
            .and_then(|speech| speech.as_str())
            .map(str::to_owned)
    };
    match response.get("response_type").and_then(|kind| kind.as_str()) {
        Some("action_done") | Some("query_answer") => Answer::Recognised { speech: speech() },
        Some("error") => Answer::Error {
            code: response
                .pointer("/data/code")
                .and_then(|code| code.as_str())
                .map(str::to_owned),
            speech: speech(),
        },
        _ => Answer::Unrecognised,
    }
}

/// The access token: `HEX_HA_TOKEN` when it names one, else the macOS
/// keychain's, read once per process.
pub(crate) fn token() -> Option<String> {
    if let Ok(token) = std::env::var(TOKEN_ENV) {
        let token = token.trim().to_owned();
        return (!token.is_empty()).then_some(token);
    }
    KEYCHAIN_TOKEN.get_or_init(keychain_token).clone()
}

static KEYCHAIN_TOKEN: std::sync::OnceLock<Option<String>> = std::sync::OnceLock::new();

/// The token from the macOS keychain, or None when the item is missing.
#[cfg(target_os = "macos")]
fn keychain_token() -> Option<String> {
    let output = std::process::Command::new("/usr/bin/security")
        .args([
            "find-generic-password",
            "-s",
            KEYCHAIN_SERVICE,
            "-a",
            KEYCHAIN_ACCOUNT,
            "-w",
        ])
        .output()
        .ok()?;
    if !output.status.success() {
        return None;
    }
    let token = String::from_utf8(output.stdout).ok()?;
    let token = token.trim();
    (!token.is_empty()).then(|| token.to_owned())
}

/// Other OSes have no keychain to read: the lab behaves as off for short
/// phrases, and a wake word says to add a token.
#[cfg(not(target_os = "macos"))]
fn keychain_token() -> Option<String> {
    None
}

/// The step the inference worker runs on each finished transcript: reads the
/// lab's gate, and asks Home Assistant when the transcript says to.
pub(crate) fn run(transcript: &str) -> Decision {
    let Some(config) = crate::labs::home_assistant_commands() else {
        return Decision::Paste;
    };
    decide(transcript, &config, token().as_deref())
}

/// The decision for `transcript` under `config`, with `token` to hand Home
/// Assistant, and the classifier's cached area and device names.
pub(crate) fn decide(
    transcript: &str,
    config: &HomeAssistantSettings,
    token: Option<&str>,
) -> Decision {
    let handled = |command: String, notice: String, failed: bool| {
        Decision::Handled(Box::new(Executed {
            command,
            notice,
            failed,
        }))
    };
    match classify(transcript, config.short_phrase_words, &cached_names()) {
        // A phrase that looks like no command is an ordinary dictation: it
        // pastes at once, with no Home Assistant call.
        Intent::None => Decision::Paste,
        // A short phrase without a token behaves as the lab were off: it
        // pastes, and no dictation is lost to a missing setup step.
        Intent::Try { .. } if token.is_none() => Decision::Paste,
        Intent::Try { text } => {
            match ask(&config.url(), config.device_id(), token.unwrap(), &text) {
                Ok(answer) => {
                    // Home Assistant answered, so the classifier's names
                    // can refresh while the connection is warm; an
                    // ordinary dictation never reaches this.
                    refresh_names(&config.url(), token.unwrap());
                    // Not recognised: paste as normal.
                    if answer.recognised() {
                        handled(text, answer.notice(), false)
                    } else {
                        Decision::Paste
                    }
                }
                Err(reason) => {
                    tracing::warn!(
                        %reason,
                        "Home Assistant could not be asked for a short phrase; pasting as normal"
                    );
                    Decision::Paste
                }
            }
        }
        Intent::Wake { command } => {
            let Some(token) = token else {
                return handled(command, "Add a Home Assistant token".into(), false);
            };
            // A wake word that says where the laptop is moves the device
            // instead of asking the conversation API.
            if let Some(room) = parse_room_phrase(&command) {
                return switch_room(&command, &room, config, token);
            }
            match ask(&config.url(), config.device_id(), token, &command) {
                Ok(answer) => {
                    refresh_names(&config.url(), token);
                    handled(
                        command,
                        answer.notice(),
                        matches!(answer, Answer::Unrecognised),
                    )
                }
                Err(reason) => {
                    tracing::warn!(%reason, "Home Assistant could not be asked for a command");
                    handled(command, "Home Assistant isn't reachable".into(), true)
                }
            }
        }
    }
}

/// A wake-word command that names the room the laptop is in: resolve the
/// room against Home Assistant's areas and move the saved device there.
/// Whatever happens, the dictation counts as a command and never pastes.
fn switch_room(command: &str, room: &str, config: &HomeAssistantSettings, token: &str) -> Decision {
    let handled = |notice: String, failed: bool| {
        Decision::Handled(Box::new(Executed {
            command: command.to_owned(),
            notice,
            failed,
        }))
    };
    let Some(device_id) = config.device_id() else {
        return handled("Set home_assistant.device_id first".into(), false);
    };
    let rooms = match areas(&config.url(), token) {
        Ok(rooms) => rooms,
        Err(reason) => {
            tracing::warn!(%reason, "Home Assistant's areas could not be read");
            return handled("Home Assistant isn't reachable".into(), true);
        }
    };
    match resolve_room(room, &rooms) {
        Resolution::Match(area) => match move_device(&config.url(), device_id, &area.id, token) {
            Ok(()) => handled(format!("Теперь я в {}", area.name), false),
            Err(reason) => {
                tracing::warn!(%reason, "the device could not be moved between areas");
                handled("Home Assistant couldn't move the device".into(), true)
            }
        },
        // No area sounds like the room, or two match equally well: the room
        // stays as it is, and the failure tone says so.
        Resolution::None | Resolution::Ambiguous => {
            handled(format!("Не знаю комнату «{room}»"), true)
        }
    }
}

/// Posts `text` to Home Assistant's conversation API and reads its answer.
/// `device_id`, when the saved setting names one, rides in the body so
/// Home Assistant resolves a command's area from that device. The error is a
/// person-readable reason, never the token.
fn ask(url: &str, device_id: Option<&str>, token: &str, text: &str) -> Result<Answer, String> {
    let endpoint = format!("{url}/api/conversation/process");
    let mut body = json!({
        "text": text,
        "language": LANGUAGE,
        "agent_id": AGENT_ID,
    });
    if let Some(device_id) = device_id {
        body["device_id"] = json!(device_id);
    }
    let body = body.to_string();
    let agent = crate::net::agent(&endpoint, |config| {
        config
            .http_status_as_error(false)
            .timeout_global(Some(TIMEOUT))
    });
    let mut response = agent
        .post(&endpoint)
        .header("Authorization", format!("Bearer {token}"))
        .header("Content-Type", "application/json")
        .send(&body)
        .map_err(|error| crate::net::unreachable(&endpoint, &error))?;
    if !response.status().is_success() {
        return Err(crate::net::unreachable(
            &endpoint,
            &ureq::Error::StatusCode(response.status().as_u16()),
        ));
    }
    let mut body = String::new();
    response
        .body_mut()
        .with_config()
        .limit(MAX_REPLY_BYTES + 1)
        .reader()
        .take(MAX_REPLY_BYTES + 1)
        .read_to_string(&mut body)
        .map_err(|error| format!("the reply could not be read ({error})"))?;
    if body.len() > MAX_REPLY_BYTES as usize {
        return Err("the reply was too large".into());
    }
    Ok(parse_answer(&body))
}

/// A reply bigger than this reads as unrecognised rather than read whole.
const MAX_REPLY_BYTES: u64 = 64 * 1024;

/// Home Assistant's areas, listed through its template API. The error is a
/// person-readable reason, never the token.
fn areas(url: &str, token: &str) -> Result<Vec<Area>, String> {
    let body = json!({ "template": AREAS_TEMPLATE }).to_string();
    let text = render_template(url, &body, token)?;
    Ok(parse_areas(&text))
}

/// The name of the area `device_id` sits in, rendered through the template
/// API: "" when the device has no area.
fn device_area(url: &str, device_id: &str, token: &str) -> Result<String, String> {
    let template = format!("{{{{ area_name(\"{device_id}\") or '' }}}}");
    let body = json!({ "template": template }).to_string();
    let name = render_template(url, &body, token)?;
    Ok(name.trim().to_owned())
}

/// POSTs `body` to Home Assistant's template API and reads the text it
/// rendered, with `ask`'s agent, token, and timeout handling.
fn render_template(url: &str, body: &str, token: &str) -> Result<String, String> {
    let endpoint = format!("{url}/api/template");
    let agent = crate::net::agent(&endpoint, |config| {
        config
            .http_status_as_error(false)
            .timeout_global(Some(TIMEOUT))
    });
    let mut response = agent
        .post(&endpoint)
        .header("Authorization", format!("Bearer {token}"))
        .header("Content-Type", "application/json")
        .send(body)
        .map_err(|error| crate::net::unreachable(&endpoint, &error))?;
    if !response.status().is_success() {
        return Err(crate::net::unreachable(
            &endpoint,
            &ureq::Error::StatusCode(response.status().as_u16()),
        ));
    }
    let mut text = String::new();
    response
        .body_mut()
        .with_config()
        .limit(MAX_REPLY_BYTES + 1)
        .reader()
        .take(MAX_REPLY_BYTES + 1)
        .read_to_string(&mut text)
        .map_err(|error| format!("the reply could not be read ({error})"))?;
    if text.len() > MAX_REPLY_BYTES as usize {
        return Err("the reply was too large".into());
    }
    Ok(text)
}

/// `url` as Home Assistant's WebSocket endpoint: http becomes ws, https
/// wss, and the WebSocket API rides at /api/websocket.
fn websocket_endpoint(url: &str) -> Result<String, String> {
    url.strip_prefix("https://")
        .map(|rest| ("wss", rest))
        .or_else(|| url.strip_prefix("http://").map(|rest| ("ws", rest)))
        .map(|(scheme, rest)| format!("{scheme}://{rest}/api/websocket"))
        .ok_or_else(|| format!("{url} is not an http Home Assistant URL"))
}

/// Moves the device to the area over Home Assistant's WebSocket API — its
/// REST API has no endpoint for a device's area — authenticating with the
/// token. The whole exchange has [`MOVE_TIMEOUT`] to finish; the error is a
/// person-readable reason, never the token.
fn move_device(url: &str, device_id: &str, area_id: &str, token: &str) -> Result<(), String> {
    use std::net::{TcpStream, ToSocketAddrs};
    use tungstenite::Message;
    use tungstenite::client::IntoClientRequest;

    let endpoint = websocket_endpoint(url)?;
    let address = url::Url::parse(&endpoint)
        .ok()
        .and_then(|url| Some((url.host_str()?.to_owned(), url.port_or_known_default()?)))
        .ok_or_else(|| format!("couldn't read where {endpoint} is"))?;
    let deadline = std::time::Instant::now() + MOVE_TIMEOUT;
    let remaining = || {
        deadline
            .saturating_duration_since(std::time::Instant::now())
            .max(Duration::from_millis(1))
    };
    let addresses = address
        .to_socket_addrs()
        .map_err(|_| "the name couldn't be looked up (DNS)".to_owned())?
        .collect::<Vec<_>>();
    let mut connection = None;
    for address in &addresses {
        if remaining().is_zero() {
            return Err("the connection timed out".into());
        }
        if let Ok(socket) = TcpStream::connect_timeout(address, remaining()) {
            connection = Some(socket);
            break;
        }
    }
    let socket = connection.ok_or("the connection failed".to_owned())?;
    let setup = |error: std::io::Error| format!("the socket couldn't be set up ({error})");
    socket.set_read_timeout(Some(remaining())).map_err(setup)?;
    socket.set_write_timeout(Some(remaining())).map_err(setup)?;
    let config = tungstenite::protocol::WebSocketConfig::default()
        .max_message_size(Some(MAX_REPLY_BYTES as usize))
        .max_frame_size(Some(MAX_REPLY_BYTES as usize));
    // Platform TLS and trusted roots, as net's ureq transport uses.
    let request = endpoint
        .as_str()
        .into_client_request()
        .map_err(|_| "the request couldn't be built".to_owned())?;
    let (mut socket, _) = tungstenite::client_tls_with_config(request, socket, Some(config), None)
        .map_err(|error| format!("the WebSocket handshake failed ({error})"))?;
    // The handshake: Home Assistant speaks first (auth_required), the token
    // answers, and auth_ok (or auth_invalid) ends it.
    loop {
        match socket.read() {
            Ok(Message::Text(text)) => {
                let kind = serde_json::from_str::<serde_json::Value>(&text)
                    .ok()
                    .and_then(|message| {
                        message
                            .get("type")
                            .and_then(|kind| kind.as_str())
                            .map(str::to_owned)
                    });
                match kind.as_deref() {
                    Some("auth_required") => ws_send(
                        &mut socket,
                        &json!({ "type": "auth", "access_token": token }),
                    )?,
                    Some("auth_ok") => break,
                    Some("auth_invalid") => return Err("the token was refused".into()),
                    _ => return Err("the WebSocket API answered unexpectedly".into()),
                }
            }
            Ok(Message::Ping(_)) => socket.flush().map_err(|error| ws_reason(&error))?,
            Ok(Message::Pong(_)) => {}
            Ok(_) => return Err("the WebSocket API closed before it authenticated".into()),
            Err(error) => return Err(ws_reason(&error)),
        }
    }
    ws_send(
        &mut socket,
        &json!({
            "id": 1,
            "type": "config/device_registry/update",
            "device_id": device_id,
            "area_id": area_id,
        }),
    )?;
    loop {
        match socket.read() {
            Ok(Message::Text(text)) => {
                let Ok(message) = serde_json::from_str::<serde_json::Value>(&text) else {
                    continue;
                };
                if message.get("id").and_then(|id| id.as_u64()) != Some(1) {
                    continue;
                }
                return if message
                    .get("success")
                    .and_then(|success| success.as_bool())
                    .unwrap_or(false)
                {
                    let _ = socket.close(None);
                    Ok(())
                } else {
                    Err("Home Assistant refused the move".into())
                };
            }
            Ok(Message::Ping(_)) => socket.flush().map_err(|error| ws_reason(&error))?,
            Ok(Message::Pong(_)) => {}
            Ok(_) => return Err("the WebSocket API closed before answering".into()),
            Err(error) => return Err(ws_reason(&error)),
        }
    }
}

/// Why a WebSocket step failed, in a person's words, never the token.
fn ws_reason(error: &tungstenite::Error) -> String {
    match error {
        tungstenite::Error::Io(detail) if detail.kind() == std::io::ErrorKind::WouldBlock => {
            "the connection timed out".into()
        }
        tungstenite::Error::Io(detail) => format!("the connection failed ({detail})"),
        tungstenite::Error::Tls(detail) => {
            format!("the certificate isn't trusted or the secure connection failed ({detail})")
        }
        error => error.to_string(),
    }
}

/// Sends `message` as the socket's next JSON text.
fn ws_send(
    socket: &mut tungstenite::WebSocket<tungstenite::stream::MaybeTlsStream<std::net::TcpStream>>,
    message: &serde_json::Value,
) -> Result<(), String> {
    socket
        .send(tungstenite::Message::Text(message.to_string().into()))
        .map_err(|error| ws_reason(&error))
}

/// `hex ha room`: the saved device's current area name, or "" when it sits
/// in none, read from the saved settings in this process.
pub(crate) fn current_area() -> Result<String, String> {
    let (config, token) = cli_setup()?;
    let device_id = config
        .device_id()
        .ok_or("home_assistant.device_id doesn't name this laptop's device")?
        .to_owned();
    device_area(&config.url(), &device_id, &token)
}

/// `hex ha room <name>`: resolve `name` against Home Assistant's areas and
/// move the saved device there, as the wake word would; Ok carries the
/// reply line.
pub(crate) fn move_to_room(name: &str) -> Result<String, String> {
    let (config, token) = cli_setup()?;
    let device_id = config
        .device_id()
        .ok_or("home_assistant.device_id doesn't name this laptop's device")?
        .to_owned();
    let rooms = areas(&config.url(), &token)?;
    match resolve_room(name, &rooms) {
        Resolution::Match(area) => {
            move_device(&config.url(), &device_id, &area.id, &token)?;
            Ok(format!("Теперь я в {}", area.name))
        }
        Resolution::None | Resolution::Ambiguous => Err(format!(
            "Не знаю комнату «{}»",
            home_signals::normalize(name)
        )),
    }
}

/// What the `hex ha` commands need in this process: the saved Home
/// Assistant settings and the token, with the reasons they may be missing.
fn cli_setup() -> Result<(HomeAssistantSettings, String), String> {
    let config = crate::app_settings::AppSettings::load()
        .map_err(|error| format!("couldn't read settings: {error:#}"))?
        .home_assistant;
    let token = token().ok_or(
        "no Home Assistant token: add the macOS keychain's hex-home-assistant \"token\" \
         (HEX_HA_TOKEN overrides it)",
    )?;
    Ok((config, token))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write as _;
    use std::net::{TcpListener, TcpStream};

    fn config(url: String, words: u16) -> HomeAssistantSettings {
        HomeAssistantSettings {
            url,
            device_id: String::new(),
            short_phrase_words: words,
        }
    }

    #[test]
    fn the_wake_word_strips_in_any_case_spelling_or_punctuation() {
        for (text, command) in [
            ("Алёша, включи свет", "включи свет"),
            ("алёша включи свет", "включи свет"),
            ("АЛЁША, ВКЛЮЧИ СВЕТ!", "ВКЛЮЧИ СВЕТ!"),
            ("Алеша: включи свет", "включи свет"),
            ("Алёша — включи свет", "включи свет"),
            ("  Алёша,   включи свет  ", "включи свет"),
            ("Алёша,включи свет", "включи свет"),
            ("Алёша.", ""),
        ] {
            assert_eq!(strip_wake_word(text), Some(command), "{text}");
        }
    }

    #[test]
    fn anything_else_is_not_the_wake_word() {
        for text in [
            "включи свет, Алёша",
            "Малёша включи свет",
            "Алёш включи свет",
            "алёшин свет",
            "",
        ] {
            assert_eq!(strip_wake_word(text), None, "{text}");
        }
    }

    #[test]
    fn short_phrases_count_whitespace_separated_words() {
        assert_eq!(count_words("один два три четыре пять шесть"), 6);
        assert_eq!(count_words("  один\tдва\nтри  "), 3);
        assert_eq!(count_words(""), 0);
        assert_eq!(count_words("один,"), 1);
    }

    #[test]
    fn a_wake_word_wakes_a_command_like_phrase_tries_and_the_rest_paste() {
        assert_eq!(
            classify("Алёша, включи свет на кухне", 6, &[]),
            Intent::Wake {
                command: "включи свет на кухне".into()
            }
        );
        // A long command after the wake word is still a command.
        assert_eq!(
            classify("Алёша, выключи свет на кухне и в коридоре", 2, &[]),
            Intent::Wake {
                command: "выключи свет на кухне и в коридоре".into()
            }
        );
        assert_eq!(
            classify("включи свет", 6, &[]),
            Intent::Try {
                text: "включи свет".into()
            }
        );
        // A known area beside a verb tries too, with the names to hand.
        assert_eq!(
            classify("на кухне поставь чай", 6, &["кухня".to_owned()]),
            Intent::Try {
                text: "на кухне поставь чай".into()
            }
        );
        // The word count alone no longer sends anything: a phrase with none
        // of the command's shapes stays a dictation.
        assert_eq!(
            classify("один два три четыре пять шесть", 6, &[]),
            Intent::None
        );
        for plain in ["привет", "спасибо", "ок", "да, ставь"] {
            assert_eq!(classify(plain, 6, &[]), Intent::None, "{plain}");
        }
        // Longer than the limit is never a command, whatever it names.
        assert_eq!(
            classify("пожалуйста включи свет на кухне и в коридоре", 6, &[]),
            Intent::None
        );
        // The wake word alone and an empty transcript never reach Home
        // Assistant.
        assert_eq!(classify("Алёша", 6, &[]), Intent::None);
        assert_eq!(classify("   ", 6, &[]), Intent::None);
    }

    #[test]
    fn room_phrases_parse_after_any_wording_case_or_punctuation() {
        for (command, room) in [
            ("я в ванной", "ванной"),
            (
                "Я сейчас в прихожей на первом этаже",
                "прихожей на первом этаже",
            ),
            ("я на кухне", "кухне"),
            ("Ноутбук в спальне.", "спальне"),
            ("ПЕРЕХОДИМ В ГОСТИНУЮ", "гостиную"),
            // ё reads as е, and trailing punctuation goes.
            ("я сейчас в третьём этаже", "третьем этаже"),
            ("я в ванной,", "ванной"),
        ] {
            assert_eq!(parse_room_phrase(command), Some(room.into()), "{command}");
        }
    }

    #[test]
    fn anything_else_is_not_a_room_phrase() {
        for command in [
            "включи свет",
            // The phrase must end at a word boundary, so "я включу" is not
            // "я в" plus a room.
            "я включу свет",
            "я вкурсе дела",
            "я в",
            "ноутбук",
            "мы переходим к делу",
            "перехожу на кухню",
            "",
        ] {
            assert_eq!(parse_room_phrase(command), None, "{command}");
        }
    }

    #[test]
    fn areas_parse_from_the_template_reply_skipping_partial_lines() {
        assert_eq!(
            parse_areas("abc123|Кухня\ndef456|Ванная\n"),
            vec![
                Area {
                    id: "abc123".into(),
                    name: "Кухня".into()
                },
                Area {
                    id: "def456".into(),
                    name: "Ванная".into()
                }
            ]
        );
        // Blank lines, and lines without both an id and a name, are skipped.
        assert_eq!(
            parse_areas("\nabc123|Кухня\n|Ванная\nx|\njunk"),
            vec![Area {
                id: "abc123".into(),
                name: "Кухня".into()
            }]
        );
    }

    #[test]
    fn rooms_resolve_through_case_endings_and_extra_words() {
        let rooms = parse_areas(
            "kitchen|Кухня\nbath|Ванная\nbed|Спальня\nhall|Прихожая\nliving|Гостиная\nkids|Детская\n",
        );
        for (room, id, name) in [
            ("ванной", "bath", "Ванная"),
            ("прихожей на первом этаже", "hall", "Прихожая"),
            ("спальне", "bed", "Спальня"),
            ("кухне", "kitchen", "Кухня"),
            ("гостиной", "living", "Гостиная"),
            ("детской", "kids", "Детская"),
            // Said whole, in either case.
            ("Кухня", "kitchen", "Кухня"),
            ("ванная", "bath", "Ванная"),
        ] {
            assert_eq!(
                resolve_room(room, &rooms),
                Resolution::Match(Area {
                    id: id.into(),
                    name: name.into()
                }),
                "{room}"
            );
        }
        // No area sounds like these.
        for room in ["шоке", "гараже", ""] {
            assert_eq!(resolve_room(room, &rooms), Resolution::None, "{room}");
        }
    }

    #[test]
    fn rooms_prefer_the_most_exact_area_and_two_equally_good_name_none() {
        // Said whole beats said first, which beats a stem opening a word.
        let rooms = parse_areas("bath|Ванная\nbath_room|Ванная комната\n");
        assert_eq!(
            resolve_room("ванная", &rooms),
            Resolution::Match(Area {
                id: "bath".into(),
                name: "Ванная".into()
            })
        );
        assert_eq!(
            resolve_room("ванная комната", &rooms),
            Resolution::Match(Area {
                id: "bath_room".into(),
                name: "Ванная комната".into()
            })
        );
        let rooms = parse_areas("bed|Спальня\nbed_kids|Спальня детей\n");
        assert_eq!(
            resolve_room("спальня детей", &rooms),
            Resolution::Match(Area {
                id: "bed_kids".into(),
                name: "Спальня детей".into()
            })
        );
        // A stem still names the shorter area when nothing more exact
        // matches.
        assert_eq!(
            resolve_room("спальне", &rooms),
            Resolution::Match(Area {
                id: "bed".into(),
                name: "Спальня".into()
            })
        );
        // Two areas matching equally well name no room at all.
        let rooms = parse_areas("one|Спальня\ntwo|Спальня2\n");
        assert_eq!(resolve_room("спальне", &rooms), Resolution::Ambiguous);
    }

    #[test]
    fn home_assistant_answers_parse_into_recognised_or_not() {
        let done = r#"{"response":{"response_type":"action_done","speech":{"plain":{"speech":"Готово"}}}}"#;
        assert_eq!(
            parse_answer(done),
            Answer::Recognised {
                speech: Some("Готово".into())
            }
        );
        let query = r#"{"response":{"response_type":"query_answer","speech":{"plain":{"speech":"23 градуса"}}}}"#;
        assert!(parse_answer(query).recognised());
        // An answer with no speech still counts as recognised.
        assert_eq!(
            parse_answer(r#"{"response":{"response_type":"action_done"}}"#),
            Answer::Recognised { speech: None }
        );
        let error = r#"{"response":{"response_type":"error","data":{"code":"no_intent_match"},"speech":{"plain":{"speech":"Не поняла"}}}}"#;
        assert_eq!(
            parse_answer(error),
            Answer::Error {
                code: Some("no_intent_match".into()),
                speech: Some("Не поняла".into())
            }
        );
        for code in ["no_valid_targets", "failed_to_handle"] {
            let error =
                format!(r#"{{"response":{{"response_type":"error","data":{{"code":"{code}"}}}}}}"#);
            assert!(
                matches!(parse_answer(&error), Answer::Error { code: Some(seen), .. } if seen == code),
                "{code}"
            );
        }
        assert_eq!(
            parse_answer(r#"{"response":{"response_type":"no_idea"}}"#),
            Answer::Unrecognised
        );
        assert_eq!(parse_answer("not json"), Answer::Unrecognised);
        assert_eq!(parse_answer(r#"{"speech":{}}"#), Answer::Unrecognised);
    }

    #[test]
    fn the_notice_names_what_home_assistant_said_or_why_not() {
        assert_eq!(
            Answer::Recognised {
                speech: Some("Готово".into())
            }
            .notice(),
            "Готово"
        );
        assert_eq!(Answer::Recognised { speech: None }.notice(), "Done");
        assert_eq!(
            Answer::Error {
                code: Some("no_intent_match".into()),
                speech: Some("Не поняла".into())
            }
            .notice(),
            "Не поняла"
        );
        assert_eq!(
            Answer::Error {
                code: Some("no_intent_match".into()),
                speech: None
            }
            .notice(),
            "Home Assistant didn't understand"
        );
        assert_eq!(
            Answer::Error {
                code: Some("no_valid_targets".into()),
                speech: None
            }
            .notice(),
            "Home Assistant found no such device"
        );
        assert_eq!(
            Answer::Unrecognised.notice(),
            "Home Assistant didn't answer"
        );
    }

    #[test]
    fn without_a_token_a_short_phrase_pastes_and_a_wake_word_asks_for_one() {
        let config = config("http://ha.lan:8123".into(), 6);
        assert_eq!(decide("включи свет", &config, None), Decision::Paste);
        assert_eq!(
            decide("Алёша, включи свет", &config, None),
            Decision::Handled(Box::new(Executed {
                command: "включи свет".into(),
                notice: "Add a Home Assistant token".into(),
                failed: false
            }))
        );
        // A long phrase never asks at all.
        assert_eq!(
            decide(
                "пожалуйста напиши письмо о том что свет включён",
                &config,
                None
            ),
            Decision::Paste
        );
        // A room switch asks the same.
        assert_eq!(
            decide("Алёша, я в ванной", &config, None),
            Decision::Handled(Box::new(Executed {
                command: "я в ванной".into(),
                notice: "Add a Home Assistant token".into(),
                failed: false
            }))
        );
    }

    #[test]
    fn a_room_switch_needs_a_saved_device_id() {
        let config = config("http://ha.lan:8123".into(), 6);
        assert_eq!(
            decide("Алёша, я в ванной", &config, Some("t")),
            Decision::Handled(Box::new(Executed {
                command: "я в ванной".into(),
                notice: "Set home_assistant.device_id first".into(),
                failed: false
            }))
        );
    }

    #[test]
    fn a_room_command_that_names_no_area_says_so_with_the_failure_tone() {
        let (url, served) = stub("200 OK", "kitchen|Кухня\n");
        let config = HomeAssistantSettings {
            device_id: "a1b2c3d4e5f6a7b8a9b0c1d2e3f4a5b6".into(),
            ..config(url, 6)
        };
        assert_eq!(
            decide("Алёша, я в ванной", &config, Some("t")),
            Decision::Handled(Box::new(Executed {
                command: "я в ванной".into(),
                notice: "Не знаю комнату «ванной»".into(),
                failed: true
            }))
        );
        // The areas came from the template API, not the conversation one.
        let (authorization, body) = served.join().unwrap();
        assert_eq!(authorization, "Bearer t");
        let sent: serde_json::Value = serde_json::from_str(&body).unwrap();
        assert!(sent["template"].as_str().unwrap().contains("areas()"));
    }

    #[test]
    fn a_room_command_moves_the_device_over_the_websocket_api() {
        use tungstenite::Message;

        // One listener serves the areas template over HTTP, then speaks the
        // WebSocket API's handshake and takes the move.
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}", listener.local_addr().unwrap());
        let areas = "bath|Ванная\nkitchen|Кухня\n".to_owned();
        let served = std::thread::spawn(move || {
            let (mut http, _) = listener.accept().unwrap();
            let (authorization, body) = read_request(&mut http);
            let reply = format!(
                "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{areas}",
                areas.len()
            );
            http.write_all(reply.as_bytes()).unwrap();
            let (stream, _) = listener.accept().unwrap();
            let mut socket = tungstenite::accept(stream).unwrap();
            socket
                .send(Message::Text(r#"{"type":"auth_required"}"#.into()))
                .unwrap();
            let auth = match socket.read().unwrap() {
                Message::Text(text) => text.to_string(),
                _ => panic!("no auth message"),
            };
            socket
                .send(Message::Text(r#"{"type":"auth_ok"}"#.into()))
                .unwrap();
            let moved = match socket.read().unwrap() {
                Message::Text(text) => text.to_string(),
                _ => panic!("no move message"),
            };
            socket
                .send(Message::Text(
                    r#"{"id":1,"type":"result","success":true,"result":{}}"#.into(),
                ))
                .unwrap();
            (authorization, body, auth, moved)
        });
        let device = "a1b2c3d4e5f6a7b8a9b0c1d2e3f4a5b6";
        let config = HomeAssistantSettings {
            device_id: device.into(),
            ..config(url, 6)
        };
        assert_eq!(
            decide("Алёша, я в ванной", &config, Some("test-token")),
            Decision::Handled(Box::new(Executed {
                command: "я в ванной".into(),
                notice: "Теперь я в Ванная".into(),
                failed: false
            }))
        );
        let (authorization, body, auth, moved) = served.join().unwrap();
        assert_eq!(authorization, "Bearer test-token");
        let sent: serde_json::Value = serde_json::from_str(&body).unwrap();
        assert!(sent["template"].as_str().unwrap().contains("areas()"));
        let auth: serde_json::Value = serde_json::from_str(&auth).unwrap();
        assert_eq!(auth["type"], "auth");
        assert_eq!(auth["access_token"], "test-token");
        let moved: serde_json::Value = serde_json::from_str(&moved).unwrap();
        assert_eq!(moved["type"], "config/device_registry/update");
        assert_eq!(moved["device_id"], device);
        assert_eq!(moved["area_id"], "bath");
    }

    #[test]
    fn a_short_command_alone_is_a_conversation_attempt_not_a_room_switch() {
        // A command-shaped phrase without the wake word never moves rooms:
        // Home Assistant's conversation agent answers it like any short
        // phrase.
        let (url, served) = stub("200 OK", r#"{"response":{"response_type":"action_done"}}"#);
        let config = HomeAssistantSettings {
            device_id: "a1b2c3d4e5f6a7b8a9b0c1d2e3f4a5b6".into(),
            ..config(url, 6)
        };
        assert_eq!(
            decide("включи свет в ванной", &config, Some("t")),
            Decision::Handled(Box::new(Executed {
                command: "включи свет в ванной".into(),
                notice: "Done".into(),
                failed: false
            }))
        );
        let (_, body) = served.join().unwrap();
        let sent: serde_json::Value = serde_json::from_str(&body).unwrap();
        assert_eq!(sent["text"], "включи свет в ванной");
    }

    #[test]
    fn a_plain_short_phrase_never_reaches_home_assistant() {
        // Anything these dictations sent would reach the waiting server:
        // "привет" and the phrase that started this make no Home Assistant
        // call at all.
        let (url, none) = maybe_serve(Duration::from_millis(300));
        let config = config(url, 6);
        for plain in [
            "привет",
            "сейчас закину задание, соберём",
            "да, ставь",
            "спасибо",
            "ок",
        ] {
            assert_eq!(
                decide(plain, &config, Some("t")),
                Decision::Paste,
                "{plain}"
            );
        }
        assert!(
            none.is_none(),
            "an ordinary dictation reached Home Assistant"
        );
    }

    #[test]
    fn a_taken_command_refreshes_the_names_that_catch_later_area_phrases() {
        // Serves: the conversation reply for "включи свет", the areas
        // template, the device-names template, then the conversation reply
        // for a phrase that names the kitchen beside a verb.
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}", listener.local_addr().unwrap());
        let served = std::thread::spawn(move || {
            let replies = [
                r#"{"response":{"response_type":"action_done"}}"#.to_owned(),
                "kitchen|Кухня\n".to_owned(),
                "Чайник\n".to_owned(),
                r#"{"response":{"response_type":"action_done"}}"#.to_owned(),
            ];
            let mut last = String::new();
            for reply in replies {
                let (mut stream, _) = listener.accept().unwrap();
                let (_, body) = read_request(&mut stream);
                last = body;
                let response = format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: {}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    if reply.starts_with('{') {
                        "application/json"
                    } else {
                        "text/plain"
                    },
                    reply.len(),
                    reply
                );
                stream.write_all(response.as_bytes()).unwrap();
            }
            last
        });
        let config = config(url, 6);
        assert_eq!(
            decide("включи свет", &config, Some("t")),
            Decision::Handled(Box::new(Executed {
                command: "включи свет".into(),
                notice: "Done".into(),
                failed: false
            }))
        );
        // The names the reply refreshed catch a verb that doesn't open the
        // phrase once it names the kitchen.
        assert_eq!(
            decide("на кухне поставь чай", &config, Some("t")),
            Decision::Handled(Box::new(Executed {
                command: "на кухне поставь чай".into(),
                notice: "Done".into(),
                failed: false
            }))
        );
        let last = served.join().unwrap();
        let sent: serde_json::Value = serde_json::from_str(&last).unwrap();
        assert_eq!(sent["text"], "на кухне поставь чай");
    }

    #[test]
    fn a_failed_names_read_leaves_the_classifier_on_its_own_words() {
        // Serves a conversation reply, then a broken areas template: the
        // names never arrive, so a place beside a verb pastes as an
        // ordinary dictation.
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}", listener.local_addr().unwrap());
        let served = std::thread::spawn(move || {
            let replies = [
                (
                    "200 OK",
                    r#"{"response":{"response_type":"action_done"}}"#.to_owned(),
                ),
                ("500 Internal Server Error", "oops".to_owned()),
            ];
            for (status, reply) in replies {
                let (mut stream, _) = listener.accept().unwrap();
                read_request(&mut stream);
                let response = format!(
                    "HTTP/1.1 {status}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    reply.len(),
                    reply
                );
                stream.write_all(response.as_bytes()).unwrap();
            }
        });
        let config = config(url, 6);
        assert_eq!(
            decide("включи свет", &config, Some("t")),
            Decision::Handled(Box::new(Executed {
                command: "включи свет".into(),
                notice: "Done".into(),
                failed: false
            }))
        );
        // The names never arrived, so a place beside a verb pastes as an
        // ordinary dictation.
        assert_eq!(
            decide("на кухне поставь чай", &config, Some("t")),
            Decision::Paste
        );
        served.join().unwrap();
    }

    #[test]
    fn the_names_refresh_waits_out_its_interval_success_or_failure() {
        // A failed read leaves the cache empty...
        let (url, served) = stub("500 Internal Server Error", "oops");
        refresh_names(&url, "t");
        served.join().unwrap();
        assert!(cached_names().is_empty());
        // ...and is not attempted again within the interval, so a broken
        // Home Assistant is never asked twice per command.
        let (url, none) = maybe_serve(Duration::from_millis(300));
        refresh_names(&url, "t");
        assert!(none.is_none(), "the names were read again at once");
        assert!(cached_names().is_empty());
    }

    #[test]
    fn an_unreachable_home_assistant_never_moves_rooms() {
        // A port with no listener: the connection is refused at once.
        let port = {
            let listener = TcpListener::bind("127.0.0.1:0").unwrap();
            listener.local_addr().unwrap().port()
        };
        let config = HomeAssistantSettings {
            device_id: "a1b2c3d4e5f6a7b8a9b0c1d2e3f4a5b6".into(),
            ..config(format!("http://127.0.0.1:{port}"), 6)
        };
        assert_eq!(
            decide("Алёша, я в ванной", &config, Some("t")),
            Decision::Handled(Box::new(Executed {
                command: "я в ванной".into(),
                notice: "Home Assistant isn't reachable".into(),
                failed: true
            }))
        );
    }

    /// A stub Home Assistant: one request answered with `status` and `json`,
    /// handing back the Authorization header and body it saw.
    fn stub(status: &str, json: &str) -> (String, std::thread::JoinHandle<(String, String)>) {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}", listener.local_addr().unwrap());
        let status = status.to_owned();
        let json = json.to_owned();
        let served = std::thread::spawn(move || {
            let (mut stream, _) = listener.accept().unwrap();
            let (authorization, body) = read_request(&mut stream);
            let reply = format!(
                "HTTP/1.1 {status}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                json.len(),
                json
            );
            stream.write_all(reply.as_bytes()).unwrap();
            (authorization, body)
        });
        (url, served)
    }

    /// A server that waits `wait` for one request, handing back its URL
    /// and the Authorization header and body it saw, or None when nothing
    /// came: the way a test sees that no request was made at all.
    fn maybe_serve(wait: Duration) -> (String, Option<(String, String)>) {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        listener.set_nonblocking(true).unwrap();
        let url = format!("http://{}", listener.local_addr().unwrap());
        let deadline = std::time::Instant::now() + wait;
        let seen = loop {
            match listener.accept() {
                Ok((mut stream, _)) => {
                    stream.set_nonblocking(false).unwrap();
                    break Some(read_request(&mut stream));
                }
                Err(error) if error.kind() == std::io::ErrorKind::WouldBlock => {
                    if std::time::Instant::now() >= deadline {
                        break None;
                    }
                    std::thread::sleep(Duration::from_millis(5));
                }
                Err(error) => panic!("{error}"),
            }
        };
        (url, seen)
    }

    /// Reads one HTTP request's head and body, handing back the
    /// Authorization header and body it saw.
    fn read_request(stream: &mut TcpStream) -> (String, String) {
        let mut request = String::new();
        let mut byte = [0u8; 1];
        while !request.ends_with("\r\n\r\n") {
            stream.read_exact(&mut byte).unwrap();
            request.push(byte[0] as char);
        }
        let length = request
            .lines()
            .find(|line| line.to_ascii_lowercase().starts_with("content-length:"))
            .and_then(|line| line.split(':').nth(1))
            .and_then(|value| value.trim().parse::<usize>().ok())
            .unwrap_or(0);
        let mut body = vec![0u8; length];
        stream.read_exact(&mut body).unwrap();
        let authorization = request
            .lines()
            .find(|line| line.to_ascii_lowercase().starts_with("authorization:"))
            .unwrap_or_default()
            .split_once(' ')
            .map(|(_, token)| token.to_owned())
            .unwrap_or_default();
        (authorization, String::from_utf8(body).unwrap())
    }

    #[test]
    fn a_recognised_short_phrase_never_pastes_and_shows_the_reply() {
        let (url, served) = stub(
            "200 OK",
            r#"{"response":{"response_type":"action_done","speech":{"plain":{"speech":"Готово"}}}}"#,
        );
        let config = config(url, 6);
        assert_eq!(
            decide("включи свет", &config, Some("test-token")),
            Decision::Handled(Box::new(Executed {
                command: "включи свет".into(),
                notice: "Готово".into(),
                failed: false
            }))
        );
        let (authorization, body) = served.join().unwrap();
        assert_eq!(authorization, "Bearer test-token");
        let sent: serde_json::Value = serde_json::from_str(&body).unwrap();
        assert_eq!(sent["text"], "включи свет");
        assert_eq!(sent["language"], "ru");
        assert_eq!(sent["agent_id"], "conversation.home_assistant");
    }

    #[test]
    fn a_saved_device_id_rides_in_the_body_trimmed() {
        let (url, served) = stub("200 OK", r#"{"response":{"response_type":"action_done"}}"#);
        let config = HomeAssistantSettings {
            device_id: " a1b2c3d4e5f6a7b8a9b0c1d2e3f4a5b6 ".into(),
            ..config(url, 6)
        };
        assert_eq!(
            decide("включи свет", &config, Some("test-token")),
            Decision::Handled(Box::new(Executed {
                command: "включи свет".into(),
                notice: "Done".into(),
                failed: false
            }))
        );
        let (_, body) = served.join().unwrap();
        let sent: serde_json::Value = serde_json::from_str(&body).unwrap();
        assert_eq!(sent["device_id"], "a1b2c3d4e5f6a7b8a9b0c1d2e3f4a5b6");
    }

    #[test]
    fn an_invalid_device_id_rides_nowhere_and_the_command_still_asks() {
        // Not 32 hexadecimal characters, or one character short: Home
        // Assistant is asked as if no device id were saved.
        for saved in ["zzz-not-a-device-id", "a1b2c3d4e5f6a7b8a9b0c1d2e3f4a5b"] {
            let (url, served) = stub("200 OK", r#"{"response":{"response_type":"action_done"}}"#);
            let config = HomeAssistantSettings {
                device_id: saved.into(),
                ..config(url, 6)
            };
            assert_eq!(
                decide("включи свет", &config, Some("test-token")),
                Decision::Handled(Box::new(Executed {
                    command: "включи свет".into(),
                    notice: "Done".into(),
                    failed: false
                }))
            );
            let (_, body) = served.join().unwrap();
            let sent: serde_json::Value = serde_json::from_str(&body).unwrap();
            assert!(sent.get("device_id").is_none(), "{saved}");
        }
    }

    #[test]
    fn an_empty_device_id_rides_nowhere() {
        let (url, served) = stub("200 OK", r#"{"response":{"response_type":"action_done"}}"#);
        let config = config(url, 6);
        assert_eq!(
            decide("Алёша, включи свет", &config, Some("test-token")),
            Decision::Handled(Box::new(Executed {
                command: "включи свет".into(),
                notice: "Done".into(),
                failed: false
            }))
        );
        let (_, body) = served.join().unwrap();
        let sent: serde_json::Value = serde_json::from_str(&body).unwrap();
        assert!(sent.get("device_id").is_none());
    }

    #[test]
    fn an_unrecognised_short_phrase_pastes_as_normal() {
        let (url, served) = stub(
            "200 OK",
            r#"{"response":{"response_type":"error","data":{"code":"no_intent_match"},"speech":{"plain":{"speech":"Не поняла"}}}}"#,
        );
        let config = config(url, 6);
        assert_eq!(
            decide("включи свет", &config, Some("test-token")),
            Decision::Paste
        );
        served.join().unwrap();
    }

    #[test]
    fn a_wake_word_command_is_never_pasted_whatever_home_assistant_answers() {
        let (url, served) = stub(
            "200 OK",
            r#"{"response":{"response_type":"error","data":{"code":"no_intent_match"},"speech":{"plain":{"speech":"Не поняла"}}}}"#,
        );
        let config = config(url, 2);
        assert_eq!(
            decide(
                "Алёша, включи свет на всей кухне пожалуйста",
                &config,
                Some("t")
            ),
            Decision::Handled(Box::new(Executed {
                command: "включи свет на всей кухне пожалуйста".into(),
                notice: "Не поняла".into(),
                failed: false
            }))
        );
        served.join().unwrap();
    }

    #[test]
    fn an_unreachable_home_assistant_never_takes_the_dictation() {
        // A port with no listener: the connection is refused at once.
        let port = {
            let listener = TcpListener::bind("127.0.0.1:0").unwrap();
            listener.local_addr().unwrap().port()
        };
        let config = config(format!("http://127.0.0.1:{port}"), 6);
        assert_eq!(
            decide("включи свет", &config, Some("t")),
            Decision::Paste,
            "a short phrase pastes when Home Assistant is unreachable"
        );
        assert_eq!(
            decide("Алёша, включи свет", &config, Some("t")),
            Decision::Handled(Box::new(Executed {
                command: "включи свет".into(),
                notice: "Home Assistant isn't reachable".into(),
                failed: true
            }))
        );
    }

    #[test]
    fn a_home_assistant_error_is_not_a_taken_command_for_a_short_phrase() {
        let (url, served) = stub("500 Internal Server Error", "oops");
        let config = config(url, 6);
        assert_eq!(decide("включи свет", &config, Some("t")), Decision::Paste);
        served.join().unwrap();
    }

    #[test]
    fn a_silent_home_assistant_times_out_and_never_takes_the_dictation() {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}", listener.local_addr().unwrap());
        // Accepted, then never answered.
        let held = std::thread::spawn(move || {
            let (stream, _) = listener.accept().unwrap();
            std::thread::sleep(TIMEOUT + Duration::from_secs(1));
            drop(stream);
        });
        let config = config(url, 6);
        assert_eq!(decide("включи свет", &config, Some("t")), Decision::Paste);
        assert_eq!(
            decide("Алёша, включи свет", &config, Some("t")),
            Decision::Handled(Box::new(Executed {
                command: "включи свет".into(),
                notice: "Home Assistant isn't reachable".into(),
                failed: true
            }))
        );
        held.join().unwrap();
    }
}
