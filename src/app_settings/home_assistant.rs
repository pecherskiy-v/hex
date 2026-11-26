//! Labs › Home Assistant commands' persisted settings (macOS): where Home
//! Assistant is and how many words make a short phrase. The access token is
//! deliberately not a setting — it never touches `settings.json` — and lives
//! in the macOS keychain instead (`crate::dictation::home_command`).

use super::*;

/// Where Home Assistant is, as `home_assistant.url`.
pub const DEFAULT_URL: &str = "http://ha.lan:8123";

/// How many words a dictation may have and still be offered to Home
/// Assistant, as `home_assistant.short_phrase_words`.
pub const DEFAULT_SHORT_PHRASE_WORDS: u16 = 6;

/// The word counts `home_assistant.short_phrase_words` accepts.
pub const SHORT_PHRASE_WORDS: std::ops::RangeInclusive<u16> = 1..=20;

/// Labs › Home Assistant commands' URL and short-phrase word count. The
/// lab's own switch is `labs.home_assistant_commands` (`LabsSettings`).
#[derive(Clone, Debug, Deserialize, Eq, PartialEq, Serialize)]
#[serde(default)]
pub struct HomeAssistantSettings {
    pub url: String,
    #[serde(deserialize_with = "deserialize_short_phrase_words")]
    pub short_phrase_words: u16,
}

impl Default for HomeAssistantSettings {
    fn default() -> Self {
        Self {
            url: DEFAULT_URL.to_owned(),
            short_phrase_words: DEFAULT_SHORT_PHRASE_WORDS,
        }
    }
}

impl HomeAssistantSettings {
    /// The URL with any trailing `/` taken off, so `/api/...` joins onto it.
    pub fn url(&self) -> String {
        self.url.trim().trim_end_matches('/').to_owned()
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn an_older_file_keeps_the_default_url_and_word_count() {
        let settings: HomeAssistantSettings = serde_json::from_str("{}").unwrap();
        assert_eq!(settings.url, DEFAULT_URL);
        assert_eq!(settings.short_phrase_words, DEFAULT_SHORT_PHRASE_WORDS);
    }

    #[test]
    fn the_url_trims_and_loses_its_trailing_slash() {
        let settings: HomeAssistantSettings =
            serde_json::from_str(r#"{"url": " http://ha.lan:8123/ "}"#).unwrap();
        assert_eq!(settings.url(), "http://ha.lan:8123");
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
