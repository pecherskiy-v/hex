//! Labs › Home Assistant commands' persisted settings (macOS): where Home
//! Assistant is, which of its devices resolves a command's area, and the
//! most words a phrase may have and still be offered as a command. The access token is deliberately not a
//! setting — it never touches `settings.json` — and lives in the macOS
//! keychain instead (`crate::dictation::home_command`).

use super::*;

/// Where Home Assistant is, as `home_assistant.url`.
pub const DEFAULT_URL: &str = "http://ha.lan:8123";

/// The `home_assistant.device_id` a fresh install has: none, so requests
/// carry no device id.
pub const DEFAULT_DEVICE_ID: &str = "";

/// How many characters a Home Assistant device id has, as
/// `home_assistant.device_id` accepts.
const DEVICE_ID_LEN: usize = 32;

/// The most words a dictation may have and still be offered to Home
/// Assistant when it looks like a command, as
/// `home_assistant.short_phrase_words`: an upper bound, never the reason a
/// phrase is sent.
pub const DEFAULT_SHORT_PHRASE_WORDS: u16 = 6;

/// The word counts `home_assistant.short_phrase_words` accepts.
pub const SHORT_PHRASE_WORDS: std::ops::RangeInclusive<u16> = 1..=20;

/// Labs › Home Assistant commands' URL, device id, and short-phrase word
/// count. The lab's own switch is `labs.home_assistant_commands`
/// (`LabsSettings`).
#[derive(Clone, Debug, Deserialize, Eq, PartialEq, Serialize)]
#[serde(default)]
pub struct HomeAssistantSettings {
    pub url: String,
    pub device_id: String,
    #[serde(deserialize_with = "deserialize_short_phrase_words")]
    pub short_phrase_words: u16,
}

impl Default for HomeAssistantSettings {
    fn default() -> Self {
        Self {
            url: DEFAULT_URL.to_owned(),
            device_id: DEFAULT_DEVICE_ID.to_owned(),
            short_phrase_words: DEFAULT_SHORT_PHRASE_WORDS,
        }
    }
}

impl HomeAssistantSettings {
    /// The URL with any trailing `/` taken off, so `/api/...` joins onto it.
    pub fn url(&self) -> String {
        self.url.trim().trim_end_matches('/').to_owned()
    }

    /// The device id Home Assistant resolves a command's area with, when the
    /// saved value names one: trimmed, and only its 32 hexadecimal
    /// characters, as Home Assistant's device ids are. Empty sends none, and
    /// anything else sends none too, leaving one warning that doesn't echo
    /// the value.
    pub fn device_id(&self) -> Option<&str> {
        let id = self.device_id.trim();
        if id.is_empty() {
            return None;
        }
        if id.len() == DEVICE_ID_LEN && id.chars().all(|c| c.is_ascii_hexdigit()) {
            return Some(id);
        }
        tracing::warn!(
            "home_assistant.device_id is not 32 hexadecimal characters; \
             commands are sent without a device id"
        );
        None
    }
}

/// A saved `short_phrase_words` must name one of [`SHORT_PHRASE_WORDS`];
/// another value fails to load, so the field returns to its default with the
/// usual launch note.
fn deserialize_short_phrase_words<'de, D>(deserializer: D) -> Result<u16, D::Error>
where
    D: serde::Deserializer<'de>,
{
    let words = u16::deserialize(deserializer)?;
    if SHORT_PHRASE_WORDS.contains(&words) {
        Ok(words)
    } else {
        Err(serde::de::Error::custom(format!(
            "expected {} to {} words",
            SHORT_PHRASE_WORDS.start(),
            SHORT_PHRASE_WORDS.end()
        )))
    }
}

/// The saved Home Assistant settings as the running app last applied them,
/// so a dictation's Home Assistant step never reads the file.
static APPLIED: OnceLock<RwLock<HomeAssistantSettings>> = OnceLock::new();

/// The settings the running app last applied (macOS).
pub(crate) fn home_assistant_settings() -> HomeAssistantSettings {
    APPLIED
        .get_or_init(|| RwLock::new(HomeAssistantSettings::default()))
        .read()
        .unwrap_or_else(|error| error.into_inner())
        .clone()
}

/// Stores the settings the running app just applied.
pub(crate) fn store_home_assistant_settings(settings: &HomeAssistantSettings) {
    *APPLIED
        .get_or_init(|| RwLock::new(HomeAssistantSettings::default()))
        .write()
        .unwrap_or_else(|error| error.into_inner()) = settings.clone();
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn an_older_file_keeps_the_default_url_and_word_count() {
        let settings: HomeAssistantSettings = serde_json::from_str("{}").unwrap();
        assert_eq!(settings.url, DEFAULT_URL);
        assert_eq!(settings.device_id, DEFAULT_DEVICE_ID);
        assert_eq!(settings.short_phrase_words, DEFAULT_SHORT_PHRASE_WORDS);
    }

    #[test]
    fn the_url_trims_and_loses_its_trailing_slash() {
        let settings: HomeAssistantSettings =
            serde_json::from_str(r#"{"url": " http://ha.lan:8123/ "}"#).unwrap();
        assert_eq!(settings.url(), "http://ha.lan:8123");
    }

    #[test]
    fn a_device_id_trims_and_only_32_hexadecimal_characters_are_taken() {
        let id = "a1b2c3d4e5f6a7b8a9b0c1d2e3f4a5b6";
        let settings: HomeAssistantSettings =
            serde_json::from_str(&format!(r#"{{"device_id": " {id} "}}"#)).unwrap();
        assert_eq!(settings.device_id(), Some(id));
        // Either case of a letter is a device id.
        let upper: HomeAssistantSettings =
            serde_json::from_str(r#"{"device_id": "A1B2C3D4E5F6A7B8A9B0C1D2E3F4A5B6"}"#).unwrap();
        assert_eq!(upper.device_id(), Some("A1B2C3D4E5F6A7B8A9B0C1D2E3F4A5B6"));
        // Empty, blank, or not 32 hexadecimal characters sends none.
        for saved in [
            "",
            "   ",
            "not-a-device-id",
            "a1b2c3d4e5f6a7b8a9b0c1d2e3f4a5b",
            "zzzz",
        ] {
            let settings: HomeAssistantSettings =
                serde_json::from_str(&format!(r#"{{"device_id": "{saved}"}}"#)).unwrap();
            assert_eq!(settings.device_id(), None, "{saved}");
        }
    }

    #[test]
    fn a_word_count_outside_the_range_fails_to_load() {
        assert!(
            serde_json::from_str::<HomeAssistantSettings>(r#"{"short_phrase_words": 0}"#).is_err()
        );
        assert!(
            serde_json::from_str::<HomeAssistantSettings>(r#"{"short_phrase_words": 21}"#).is_err()
        );
        let settings: HomeAssistantSettings =
            serde_json::from_str(r#"{"short_phrase_words": 3}"#).unwrap();
        assert_eq!(settings.short_phrase_words, 3);
    }
}
