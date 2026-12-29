//! The Linux/Windows engine slot can own local GGUF weights, TinyASR, or a
//! network client.

use super::*;
use crate::transcription::network_asr::NetworkAsr;
use crate::transcription::tiny_asr::TinyAsr;
use crate::transcription::transcript::{TimestampLevel, Transcript};

pub enum LocalTranscriber {
    Gguf(Box<GgufTranscriber>),
    TinyAsr(Box<TinyAsr>),
    Network(Box<NetworkAsr>),
}

impl LocalTranscriber {
    pub fn load(selection: &TranscriptionSelection) -> Result<Self> {
        match selection.model {
            TranscriptionModelId::NetworkServer => {
                NetworkAsr::load(selection).map(Box::new).map(Self::Network)
            }
            TranscriptionModelId::TinyAsr => {
                TinyAsr::load(selection).map(Box::new).map(Self::TinyAsr)
            }
            _ => GgufTranscriber::load(selection)
                .map(Box::new)
                .map(Self::Gguf),
        }
    }

    pub(crate) fn load_cancellable(
        selection: &TranscriptionSelection,
        canceled: &AtomicBool,
    ) -> Result<Self> {
        check_canceled(canceled)?;
        match selection.model {
            TranscriptionModelId::NetworkServer => {
                NetworkAsr::load(selection).map(Box::new).map(Self::Network)
            }
            TranscriptionModelId::TinyAsr => {
                TinyAsr::load(selection).map(Box::new).map(Self::TinyAsr)
            }
            _ => GgufTranscriber::load_cancellable(selection, canceled)
                .map(Box::new)
                .map(Self::Gguf),
        }
    }

    /// Whether a live stream can open on this model as loaded: the stream
    /// options a GGUF model or the network server probed, or TinyASR, which
    /// always streams on the CPU.
    pub(crate) fn can_stream(&self) -> bool {
        match self {
            Self::Gguf(m) => m.stream_options().is_some(),
            Self::Network(m) => m.stream_options().is_some(),
            Self::TinyAsr(_) => true,
        }
    }

    /// Whether this model's family can stream on some device.
    pub(crate) fn supports_streaming(&self) -> bool {
        match self {
            Self::Gguf(m) => m.supports_streaming(),
            Self::TinyAsr(_) => true,
            Self::Network(_) => false,
        }
    }

    pub(crate) fn refresh_stream(&mut self) {
        match self {
            Self::Gguf(m) => m.refresh_stream(),
            Self::Network(m) => m.refresh(),
            Self::TinyAsr(_) => {}
        }
    }

    pub(crate) fn stream_trailing_silence(&self) -> usize {
        match self {
            Self::Gguf(m) => m.stream_trailing_silence(),
            Self::Network(_) | Self::TinyAsr(_) => 0,
        }
    }

    pub(crate) fn stream_requires_closing_mark(&self) -> bool {
        match self {
            Self::Gguf(m) => m.stream_requires_closing_mark(),
            Self::Network(_) | Self::TinyAsr(_) => false,
        }
    }

    pub(crate) fn streams_buffered_parakeet(&mut self) -> bool {
        match self {
            Self::Gguf(m) => m.streams_buffered_parakeet(),
            Self::Network(_) | Self::TinyAsr(_) => false,
        }
    }

    pub(crate) fn model_id(&self) -> TranscriptionModelId {
        match self {
            Self::Gguf(m) => m.model_id(),
            Self::TinyAsr(_) => TranscriptionModelId::TinyAsr,
            Self::Network(_) => TranscriptionModelId::NetworkServer,
        }
    }

    pub(crate) fn with_live<R>(
        &mut self,
        cancel: &transcribe_cpp::CancelToken,
        drive: impl FnOnce(
            &mut dyn super::super::engine::streaming::StreamFeed,
            super::super::engine::streaming::LiveOptions,
        ) -> R,
    ) -> transcribe_cpp::Result<R> {
        let policy = super::super::engine::streaming::LiveOptions::for_model(self);
        match self {
            Self::Gguf(m) => {
                // The engine asks `can_stream` first; a missing geometry here
                // means the probe never passed on this device.
                let options = m.stream_options().cloned().ok_or_else(|| {
                    transcribe_cpp::Error::NotImplemented(
                        "the active transcriber cannot stream".into(),
                    )
                })?;
                m.with_stream(&options, cancel, |stream| drive(stream, policy))
            }
            Self::TinyAsr(m) => m.with_live(cancel, policy, drive),
            Self::Network(m) => m.with_live(cancel, drive),
        }
    }

    pub(crate) fn gguf_selection(&self) -> Option<&TranscriptionSelection> {
        match self {
            Self::Gguf(m) => m.gguf_selection(),
            Self::TinyAsr(_) | Self::Network(_) => None,
        }
    }

    /// The selection of a model whose weights Hex loaded itself (GGUF or
    /// TinyASR), to unload and reload it; the network client holds none.
    pub(crate) fn loaded_selection(&self) -> Option<&TranscriptionSelection> {
        match self {
            Self::Gguf(m) => m.gguf_selection(),
            Self::TinyAsr(m) => Some(m.selection()),
            Self::Network(_) => None,
        }
    }

    pub(crate) fn held_selection(&self) -> Option<&TranscriptionSelection> {
        match self {
            Self::Gguf(m) => m.gguf_selection(),
            Self::TinyAsr(m) => Some(m.selection()),
            Self::Network(m) => Some(&m.selection),
        }
    }

    pub(crate) fn matches_selection(&self, selection: &TranscriptionSelection) -> bool {
        match self {
            Self::Gguf(m) => m.matches_selection(selection),
            Self::TinyAsr(m) => m.selection() == selection,
            Self::Network(m) => &m.selection == selection,
        }
    }

    pub(crate) fn out_of_memory(&self) -> Option<&gpu_health::Failure> {
        match self {
            Self::Gguf(m) => m.out_of_memory(),
            Self::TinyAsr(_) | Self::Network(_) => None,
        }
    }

    pub(crate) fn prewarm(&mut self) -> Result<()> {
        match self {
            Self::Gguf(m) => m.prewarm(),
            Self::TinyAsr(m) => m.prewarm(),
            Self::Network(_) => Ok(()),
        }
    }

    pub(crate) fn transcribe_clip(&mut self, samples: Vec<f32>) -> Result<String> {
        match self {
            Self::Gguf(m) => m.transcribe_clip(samples),
            Self::TinyAsr(m) => m.transcribe_with_language(&samples).map(|heard| heard.text),
            Self::Network(m) => m.transcribe(&samples).map(|t| t.text),
        }
    }

    pub(crate) fn transcribe_timed(&mut self, samples: Vec<f32>) -> Result<Transcript> {
        match self {
            Self::Gguf(m) => m.transcribe_timed(samples),
            Self::TinyAsr(m) => m.transcribe_timed(&samples),
            Self::Network(m) => m.transcribe(&samples),
        }
    }

    pub(crate) fn timestamps(&self) -> TimestampLevel {
        match self {
            Self::Gguf(m) => m.timestamps(),
            Self::TinyAsr(m) => m.timestamps(),
            Self::Network(_) => TimestampLevel::None,
        }
    }

    pub fn device_label(&self) -> &str {
        match self {
            Self::Gguf(m) => m.device_label(),
            Self::TinyAsr(_) => "TinyASR",
            Self::Network(_) => "Network server",
        }
    }

    pub(crate) fn backend(&self) -> &crate::transcription::SpeechBackend {
        static NETWORK: std::sync::LazyLock<crate::transcription::SpeechBackend> =
            std::sync::LazyLock::new(|| crate::transcription::SpeechBackend {
                kind: "network".into(),
                ..Default::default()
            });
        static TINYASR: std::sync::LazyLock<crate::transcription::SpeechBackend> =
            std::sync::LazyLock::new(|| crate::transcription::SpeechBackend {
                kind: "cpu".into(),
                device: "TinyASR".into(),
                ..Default::default()
            });
        match self {
            Self::Gguf(m) => m.backend(),
            Self::TinyAsr(_) => &TINYASR,
            Self::Network(_) => &NETWORK,
        }
    }

    pub fn transcribe_words(&mut self, samples: &[f32]) -> Result<(String, Vec<TimedSpan>)> {
        match self {
            Self::Gguf(m) => m.transcribe_words(samples),
            Self::TinyAsr(m) => {
                let transcript = m.transcribe_timed(samples)?;
                let words = transcript
                    .words
                    .iter()
                    .map(|word| (word.start_ms, word.end_ms, word.text.clone()))
                    .collect();
                Ok((transcript.text, words))
            }
            Self::Network(m) => m.transcribe(samples).map(|t| (t.text, Vec::new())),
        }
    }

    pub(crate) fn transcribe_segments(&mut self, samples: Vec<f32>) -> Result<Transcript> {
        match self {
            Self::Gguf(m) => m.transcribe_segments(samples),
            Self::TinyAsr(m) => m.transcribe_timed(&samples),
            Self::Network(m) => m.transcribe(&samples),
        }
    }

    pub fn transcribe(&mut self, samples: &[f32]) -> Result<String> {
        match self {
            Self::Gguf(m) => m.transcribe(samples),
            Self::TinyAsr(m) => m.transcribe_with_language(samples).map(|heard| heard.text),
            Self::Network(m) => m.transcribe(samples).map(|t| t.text),
        }
    }
}
