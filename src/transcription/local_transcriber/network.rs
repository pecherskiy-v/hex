//! The Linux/Windows engine slot can own either local weights or a network client.

use super::*;
use crate::transcription::network_asr::NetworkAsr;
use crate::transcription::transcript::{TimestampLevel, Transcript};

pub enum LocalTranscriber {
    Gguf(Box<GgufTranscriber>),
    Network(Box<NetworkAsr>),
}

impl LocalTranscriber {
    pub fn load(selection: &TranscriptionSelection) -> Result<Self> {
        if selection.model == TranscriptionModelId::NetworkServer {
            NetworkAsr::load(selection).map(Box::new).map(Self::Network)
        } else {
            GgufTranscriber::load(selection)
                .map(Box::new)
                .map(Self::Gguf)
        }
    }

    pub(crate) fn load_cancellable(
        selection: &TranscriptionSelection,
        canceled: &AtomicBool,
    ) -> Result<Self> {
        check_canceled(canceled)?;
        if selection.model == TranscriptionModelId::NetworkServer {
            return NetworkAsr::load(selection).map(Box::new).map(Self::Network);
        }
        GgufTranscriber::load_cancellable(selection, canceled)
            .map(Box::new)
            .map(Self::Gguf)
    }

    pub(crate) fn stream_options(&self) -> Option<&transcribe_cpp::StreamOptions> {
        match self {
            Self::Gguf(m) => m.stream_options(),
            Self::Network(m) => m.stream_options(),
        }
    }

    pub(crate) fn refresh_stream(&mut self) {
        match self {
            Self::Gguf(m) => m.refresh_stream(),
            Self::Network(m) => m.refresh(),
        }
    }

    pub(crate) fn stream_trailing_silence(&self) -> usize {
        match self {
            Self::Gguf(m) => m.stream_trailing_silence(),
            Self::Network(_) => 0,
        }
    }

    pub(crate) fn stream_requires_closing_mark(&self) -> bool {
        match self {
            Self::Gguf(m) => m.stream_requires_closing_mark(),
            Self::Network(_) => false,
        }
    }

    pub(crate) fn streams_buffered_parakeet(&mut self) -> bool {
        match self {
            Self::Gguf(m) => m.streams_buffered_parakeet(),
            Self::Network(_) => false,
        }
    }

    pub(crate) fn model_id(&self) -> TranscriptionModelId {
        match self {
            Self::Gguf(m) => m.model_id(),
            Self::Network(_) => TranscriptionModelId::NetworkServer,
        }
    }

    pub(crate) fn with_live<R>(
        &mut self,
        options: &transcribe_cpp::StreamOptions,
        cancel: &transcribe_cpp::CancelToken,
        drive: impl FnOnce(
            &mut dyn super::super::engine::streaming::StreamFeed,
            super::super::engine::streaming::LiveOptions,
        ) -> R,
    ) -> transcribe_cpp::Result<R> {
        let policy = super::super::engine::streaming::LiveOptions::for_model(self);
        match self {
            Self::Gguf(m) => m.with_stream(options, cancel, |stream| drive(stream, policy)),
            Self::Network(m) => m.with_live(cancel, drive),
        }
    }

    pub(crate) fn gguf_selection(&self) -> Option<&TranscriptionSelection> {
        match self {
            Self::Gguf(m) => m.gguf_selection(),
            Self::Network(_) => None,
        }
    }

    pub(crate) fn held_selection(&self) -> Option<&TranscriptionSelection> {
        match self {
            Self::Gguf(m) => m.gguf_selection(),
            Self::Network(m) => Some(&m.selection),
        }
    }

    pub(crate) fn matches_selection(&self, selection: &TranscriptionSelection) -> bool {
        match self {
            Self::Gguf(m) => m.matches_selection(selection),
            Self::Network(m) => &m.selection == selection,
        }
    }

    pub(crate) fn out_of_memory(&self) -> Option<&gpu_health::Failure> {
        match self {
            Self::Gguf(m) => m.out_of_memory(),
            Self::Network(_) => None,
        }
    }

    pub(crate) fn prewarm(&mut self) -> Result<()> {
        match self {
            Self::Gguf(m) => m.prewarm(),
            Self::Network(_) => Ok(()),
        }
    }

    pub(crate) fn transcribe_clip(&mut self, samples: Vec<f32>) -> Result<String> {
        match self {
            Self::Gguf(m) => m.transcribe_clip(samples),
            Self::Network(m) => m.transcribe(&samples).map(|t| t.text),
        }
    }

    pub(crate) fn transcribe_timed(&mut self, samples: Vec<f32>) -> Result<Transcript> {
        match self {
            Self::Gguf(m) => m.transcribe_timed(samples),
            Self::Network(m) => m.transcribe(&samples),
        }
    }

    pub(crate) fn timestamps(&self) -> TimestampLevel {
        match self {
            Self::Gguf(m) => m.timestamps(),
            Self::Network(_) => TimestampLevel::None,
        }
    }

    pub fn device_label(&self) -> &str {
        match self {
            Self::Gguf(m) => m.device_label(),
            Self::Network(_) => "Network server",
        }
    }

    pub(crate) fn backend(&self) -> &crate::transcription::SpeechBackend {
        static BACKEND: std::sync::LazyLock<crate::transcription::SpeechBackend> =
            std::sync::LazyLock::new(|| crate::transcription::SpeechBackend {
                kind: "network".into(),
                ..Default::default()
            });
        match self {
            Self::Gguf(m) => m.backend(),
            Self::Network(_) => &BACKEND,
        }
    }

    pub fn transcribe_words(&mut self, samples: &[f32]) -> Result<(String, Vec<TimedSpan>)> {
        match self {
            Self::Gguf(m) => m.transcribe_words(samples),
            Self::Network(m) => m.transcribe(samples).map(|t| (t.text, Vec::new())),
        }
    }

    pub(crate) fn transcribe_segments(&mut self, samples: Vec<f32>) -> Result<Transcript> {
        match self {
            Self::Gguf(m) => m.transcribe_segments(samples),
            Self::Network(m) => m.transcribe(&samples),
        }
    }

    pub fn transcribe(&mut self, samples: &[f32]) -> Result<String> {
        match self {
            Self::Gguf(m) => m.transcribe(samples),
            Self::Network(m) => m.transcribe(samples).map(|t| t.text),
        }
    }
}
