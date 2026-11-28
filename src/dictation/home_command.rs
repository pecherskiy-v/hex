//! Labs › Home Assistant commands (macOS): a finished transcript that starts
//! with the wake word "Алёша", or one short enough, is offered to Home
//! Assistant's conversation API before any mode processing or paste
//! (`crate::parakeet`'s inference worker, where the stop phrase is stripped).
//!
//! - A wake-word dictation is always sent and never pasted, whatever Home
//!   Assistant answers; its reply shows beside the HUD.
//! - A short dictation (at most `home_assistant.short_phrase_words` words,
//!   6 by default) is sent, and pastes as normal when Home Assistant doesn't
//!   take it, so no dictation is ever lost to the lab.
//! - Home Assistant that can't be reached, times out (1.5 s), or answers an
//!   HTTP error leaves a short dictation pasting as normal; a wake-word one
//!   says so beside the HUD and plays the failure tone.
//!
//! The access token never lives in `settings.json`: it comes from the macOS
//! keychain's generic password `hex-home-assistant` (account `token`), with
//! `HEX_HA_TOKEN` overriding it for tests. Without a token the lab behaves
//! as off for short phrases, and a wake word says to add one. A saved
//! `home_assistant.device_id` (32 hexadecimal characters) rides in every
//! request, so Home Assistant resolves a command with no room in it to that
//! device's area; anything else is sent without one.

use std::io::Read;
use std::time::Duration;

use serde_json::json;

use crate::app_settings::HomeAssistantSettings;

/// The words that hand the rest of a dictation to Home Assistant, in the two
/// spellings a speech model writes the name with: е and ё.
const WAKE_WORDS: [&str; 2] = ["алёша", "алеша"];

/// Punctuation a wake word may carry straight after it ("Алёша,").
const WAKE_PUNCTUATION: &str = ",.!?;:—–-";

/// How long Home Assistant has, connection to reply body, before the
/// command reads as unreachable.
const TIMEOUT: Duration = Duration::from_millis(1_500);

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
    /// Short enough to try: send `text`, and paste again when Home Assistant
    /// doesn't take it.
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

/// Whether a transcript is short enough to be offered to Home Assistant.
pub(crate) fn classify(transcript: &str, short_phrase_words: u16) -> Intent {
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
    if count_words(trimmed) <= usize::from(short_phrase_words) {
        return Intent::Try {
            text: trimmed.to_owned(),
        };
    }
    Intent::None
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
/// Assistant.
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
    match classify(transcript, config.short_phrase_words) {
        Intent::None => Decision::Paste,
        // A short phrase without a token behaves as the lab were off: it
        // pastes, and no dictation is lost to a missing setup step.
        Intent::Try { .. } if token.is_none() => Decision::Paste,
        Intent::Try { text } => match ask(&config.url(), config.device_id(), token.unwrap(), &text)
        {
            // Not recognised, or unreachable: paste as normal.
            Ok(answer) if !answer.recognised() => Decision::Paste,
            Ok(answer) => handled(text, answer.notice(), false),
            Err(reason) => {
                tracing::warn!(
                    %reason,
                    "Home Assistant could not be asked for a short phrase; pasting as normal"
                );
                Decision::Paste
            }
        },
        Intent::Wake { command } => {
            let Some(token) = token else {
                return handled(command, "Add a Home Assistant token".into(), false);
            };
            match ask(&config.url(), config.device_id(), token, &command) {
                Ok(answer) => handled(
                    command,
                    answer.notice(),
                    matches!(answer, Answer::Unrecognised),
                ),
                Err(reason) => {
                    tracing::warn!(%reason, "Home Assistant could not be asked for a command");
                    handled(command, "Home Assistant isn't reachable".into(), true)
                }
            }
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

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write as _;
    use std::net::TcpListener;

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
    fn a_wake_word_wakes_a_short_phrase_tries_and_a_long_one_pastes() {
        assert_eq!(
            classify("Алёша, включи свет на кухне", 6),
            Intent::Wake {
                command: "включи свет на кухне".into()
            }
        );
        // A long command after the wake word is still a command.
        assert_eq!(
            classify("Алёша, выключи свет на кухне и в коридоре", 2),
            Intent::Wake {
                command: "выключи свет на кухне и в коридоре".into()
            }
        );
        assert_eq!(
            classify("включи свет", 6),
            Intent::Try {
                text: "включи свет".into()
            }
        );
        assert_eq!(
            classify("один два три четыре пять шесть", 6),
            Intent::Try {
                text: "один два три четыре пять шесть".into()
            }
        );
        assert_eq!(
            classify("один два три четыре пять шесть семь", 6),
            Intent::None
        );
        // The wake word alone, an empty transcript, and one past the word
        // count never reach Home Assistant.
        assert_eq!(classify("Алёша", 6), Intent::None);
        assert_eq!(classify("   ", 6), Intent::None);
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
            let reply = format!(
                "HTTP/1.1 {status}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                json.len(),
                json
            );
            stream.write_all(reply.as_bytes()).unwrap();
            (authorization, String::from_utf8(body).unwrap())
        });
        (url, served)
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
