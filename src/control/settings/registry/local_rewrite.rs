//! The Local rewrite lab and its Ollama provider settings.

use super::{Key, Kind, key};

pub(super) const PROVIDER: Key = key(
    "dictation_processing.rewrite.provider",
    Kind::Choice(&["opencode", "local"]),
    "Provider for dictation rewrites. The local provider requires the Local rewrite lab.",
);

pub(super) const BASE_URL: Key = key(
    "dictation_processing.rewrite.local_base_url",
    Kind::Text,
    "Base HTTP or HTTPS URL for the local Ollama server",
);

pub(super) const DEFAULT_MODEL: Key = key(
    "dictation_processing.rewrite.local_default_model",
    Kind::Text,
    "Ollama model used when a mode has no model selected",
);

pub(super) const CONNECT_TIMEOUT: Key = key(
    "dictation_processing.rewrite.local_connect_timeout_ms",
    Kind::Integer {
        min: 1,
        max: u64::MAX,
    },
    "Local rewrite connection timeout in milliseconds",
);

pub(super) const KEEP_ALIVE: Key = key(
    "dictation_processing.rewrite.local_keep_alive",
    Kind::Text,
    "How long Ollama keeps the model loaded, as a duration such as 30m",
);

pub(super) const LAB: Key = key(
    "labs.local_rewrite",
    Kind::Bool,
    "Allow dictation rewrites through a configured Ollama server",
);
