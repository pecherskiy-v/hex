//! TinyASR, Telegram's small on-device recognizer, run through the engine's
//! own Rust sources (`crates/tinyasr`, Apache-2.0) on the CPU with the Silero
//! VAD Hex embeds. One model file covers English, Russian, and Ukrainian, and
//! every run takes exactly one of them: the setting's language, or Russian
//! when a caller hands it Auto. It never detects a language.
//!
//! A live stream is a `tinyasr::Session`: its streaming pass writes words as
//! the shortcut is held, and the full-context re-decode of the open sentence
//! corrects them; the committed words plus the open sentence and the live
//! tail are published as the stream's partial text. A finished recording is a
//! `tinyasr::Transcription`: the full-context pass alone, sentence by
//! sentence, each word with its own time. Both borrow the loaded `Models`
//! for exactly the length of the run, so the owner never outlives a session
//! and no `unsafe` is needed to keep one alive.

use std::io::Read;
use std::time::Instant;

use color_eyre::eyre::{Result, WrapErr, bail, eyre};
use sha2::{Digest, Sha256};
use tinyasr::{DEFAULT_BEAM, DEFAULT_CONTEXT_SCORE, Event, Models, Options, Session, Word};

use super::artifacts::TINYASR_VAD;
use super::engine::Partial;
use super::engine::streaming::{LiveOptions, StreamFeed};
use super::models::{
    TranscriptionModelId, TranscriptionSelection, definition, is_installed, model_path, validate,
};
use super::transcript::{Heard, TimestampLevel, Transcript, TranscriptSegment};
use crate::dictation::vocabulary;

/// Silero VAD v5 as TinyASR's repository publishes it, gzip-packed, so no
/// model downloads a detector of its own (`artifacts::TINYASR_VAD` pins it).
pub(crate) const VAD: &[u8] = include_bytes!("../../resources/tinyasr/silero_vad.onnx.gz");

/// Threads the recognizer runs on at most: past four its own measurements
/// stop improving, and the dictation thread and the audio owner need cores too.
const MAX_THREADS: usize = 4;
/// A model file unpacked past this is not a model Hex knows.
const MAX_UNPACKED_BYTES: u64 = 256 * 1024 * 1024;
/// Silence a warm-up runs: enough to start the thread pool on a VAD pass.
const PREWARM_SAMPLES: usize = 16_000;

/// The loaded TinyASR model: weights read-only after the load, so every
/// session and transcription borrows them.
pub(crate) struct TinyAsr {
    selection: TranscriptionSelection,
    models: Models,
}

impl TinyAsr {
    /// Loads the selection's model: the installed archive is unpacked in
    /// memory, the embedded VAD with it, and the engine's threads start on
    /// first use. The archive stays on disk as downloaded.
    pub(crate) fn load(selection: &TranscriptionSelection) -> Result<Self> {
        let model = validate(selection)?;
        if !is_installed(&model, &selection.language) {
            bail!("{} is not installed", model.name);
        }
        let path = model_path(&model)?;
        let started = Instant::now();
        let archive =
            std::fs::read(&path).wrap_err_with(|| format!("could not read {}", path.display()))?;
        let recognizer = gunzip(&archive, MAX_UNPACKED_BYTES)
            .wrap_err_with(|| format!("could not unpack {}", path.display()))?;
        let unpacked_ms = started.elapsed().as_millis();
        let vad = gunzip(VAD, MAX_UNPACKED_BYTES).wrap_err("could not unpack the Silero VAD")?;
        // The embedded detector is checked against its pin, so a wrong or
        // damaged resource fails here rather than as a model error.
        let vad_pin: &dyn super::models::PinnedFile = &TINYASR_VAD;
        let vad_sha256: String = Sha256::digest(VAD)
            .iter()
            .map(|byte| format!("{byte:02x}"))
            .collect();
        if VAD.len() as u64 != vad_pin.bytes() || vad_sha256 != vad_pin.sha256() {
            bail!(
                "the embedded Silero VAD is not the file Hex pins ({} bytes, sha256 {vad_sha256})",
                VAD.len()
            );
        }
        let mut models = Models::load(tinyasr::Files {
            asr: &recognizer,
            vad: &vad,
        })
        .map_err(|error| eyre!("could not load {}: {error}", model.name))?;
        drop((recognizer, vad, archive));
        models.set_threads(threads());
        tracing::info!(
            load_ms = started.elapsed().as_millis(),
            unpacked_ms,
            threads = threads(),
            langs = ?models.langs(),
            chunk_ms = models.chunk_ms(),
            "loaded TinyASR"
        );
        Ok(Self {
            selection: selection.clone(),
            models,
        })
    }

    pub(crate) fn selection(&self) -> &TranscriptionSelection {
        &self.selection
    }

    /// The model's finest native timings: every word is timed.
    pub(crate) fn timestamps(&self) -> TimestampLevel {
        TimestampLevel::Word
    }

    /// Starts the engine's thread pool before audio arrives, with a pass
    /// over silence. The weights never leave memory, so unlike a GPU model
    /// there is nothing else to warm; a run right after a load still pays
    /// its first decode's own allocations.
    pub(crate) fn prewarm(&mut self) -> Result<()> {
        let started = Instant::now();
        let silence = vec![0.0; PREWARM_SAMPLES];
        self.transcribe_with_language(&silence)?;
        tracing::info!(
            prewarm_ms = started.elapsed().as_millis(),
            "prewarmed TinyASR"
        );
        Ok(())
    }

    /// The one language a run recognizes in: the setting's, or Russian when
    /// the setting says Auto (`ModelDefinition::runtime_language`).
    fn language(&self) -> String {
        definition(TranscriptionModelId::TinyAsr)
            .runtime_language(&self.selection.language)
            .to_owned()
    }

    /// The vocabulary terms this run biases its beam toward, read as the run
    /// starts so a settings change applies to the next one: the saved list and
    /// the capture's screen terms, as Parakeet's bias hears them, and only
    /// while the boost is on.
    fn context_phrases() -> Option<Vec<String>> {
        if !vocabulary::uses_terms_for(TranscriptionModelId::TinyAsr) {
            return None;
        }
        let terms = vocabulary::transcription_terms(
            vocabulary::MAX_TINYASR_TERMS,
            vocabulary::TINYASR_VOCABULARY_CHARS,
        );
        (!terms.is_empty()).then_some(terms)
    }

    /// A finished recording's transcription in `language`, beam 4, with the
    /// vocabulary as its context phrases.
    fn transcription(&self, language: &str) -> Result<tinyasr::Transcription<'_>> {
        let mut transcription = tinyasr::Transcription::new(&self.models, language, DEFAULT_BEAM)
            .map_err(|error| eyre!("TinyASR: {error}"))?;
        if let Some(phrases) = Self::context_phrases() {
            let phrases: Vec<&str> = phrases.iter().map(String::as_str).collect();
            transcription.set_context_phrases(&phrases, DEFAULT_CONTEXT_SCORE);
        }
        Ok(transcription)
    }

    /// A whole clip's text. The engine's own VAD decides what holds speech,
    /// so silence yields nothing rather than invented words.
    pub(crate) fn transcribe_with_language(&mut self, samples: &[f32]) -> Result<Heard> {
        let mut transcription = self.transcription(&self.language())?;
        transcription.push(samples);
        transcription.finish();
        let mut transcript = Transcript::default();
        for piece in transcription.by_ref() {
            check_job_cancel()?;
            add_segment(&piece, &mut transcript);
        }
        Ok(Heard {
            text: joined(&transcript),
            language: None,
            ocr_prompt: None,
        })
    }

    /// [`Self::transcribe_with_language`] with every word's own time, one
    /// segment per decoded sentence.
    pub(crate) fn transcribe_timed(&mut self, samples: &[f32]) -> Result<Transcript> {
        let language = self.selection.language.clone();
        self.transcribe_segments_in(samples, &language)
    }

    /// [`Self::transcribe_timed`] in `language` for this run only (Labs ›
    /// Transcribe meetings again). A language this model doesn't have falls
    /// back to the loaded selection's.
    pub(crate) fn transcribe_segments_in(
        &mut self,
        samples: &[f32],
        language: &str,
    ) -> Result<Transcript> {
        let model = definition(TranscriptionModelId::TinyAsr);
        let asked = model.runtime_language(language);
        let language = if model.supports_language(asked) {
            asked.to_owned()
        } else {
            self.language()
        };
        let mut transcription = self.transcription(&language)?;
        transcription.push(samples);
        transcription.finish();
        let mut transcript = Transcript::default();
        for piece in transcription.by_ref() {
            check_job_cancel()?;
            add_segment(&piece, &mut transcript);
        }
        transcript.text = joined(&transcript);
        Ok(transcript)
    }

    /// Opens one live session and hands it to `drive` as the engine's
    /// stream. The session borrows the loaded weights and ends with `drive`.
    pub(crate) fn with_live<R>(
        &mut self,
        cancel: &transcribe_cpp::CancelToken,
        policy: LiveOptions,
        drive: impl FnOnce(&mut dyn StreamFeed, LiveOptions) -> R,
    ) -> transcribe_cpp::Result<R> {
        let mut session = Session::new(&self.models, &self.language(), Options::default())
            .map_err(|error| transcribe_cpp::Error::NotImplemented(format!("TinyASR: {error}")))?;
        if let Some(phrases) = Self::context_phrases() {
            let phrases: Vec<&str> = phrases.iter().map(String::as_str).collect();
            session.set_context_phrases(&phrases, DEFAULT_CONTEXT_SCORE);
        }
        let mut stream = TinyAsrStream::new(session, cancel.clone());
        Ok(drive(&mut stream, policy))
    }
}

/// What the live stream listens to: the session's events for the audio fed
/// so far, and the last ones at the end of audio.
trait Feed {
    fn push(&mut self, samples: &[f32]) -> Vec<Event>;
    fn finish(&mut self) -> Vec<Event>;
}

impl Feed for Session<'_> {
    fn push(&mut self, samples: &[f32]) -> Vec<Event> {
        Session::push(self, samples)
    }

    fn finish(&mut self) -> Vec<Event> {
        Session::finish(self)
    }
}

/// One live TinyASR session as the engine drives it. The committed words only
/// grow; the open sentence is replaced by each re-decode and the streaming
/// tail follows it. Once canceled it refuses further audio and its finalize,
/// so a job that missed its deadline stops computing.
struct TinyAsrStream<S> {
    session: S,
    cancel: transcribe_cpp::CancelToken,
    committed: Vec<Word>,
    open: Vec<Word>,
    tail: Vec<Word>,
}

impl<S: Feed> TinyAsrStream<S> {
    fn new(session: S, cancel: transcribe_cpp::CancelToken) -> Self {
        Self {
            session,
            cancel,
            committed: Vec::new(),
            open: Vec::new(),
            tail: Vec::new(),
        }
    }

    fn ingest(&mut self, events: Vec<Event>) {
        for event in events {
            match event {
                Event::Commit(words) => self.committed.extend(words),
                Event::Replace(words) => self.committed = words,
                Event::Partial { open, tail } => {
                    self.open = open;
                    self.tail = tail;
                }
                Event::Eou { .. } => {}
            }
        }
    }
}

impl<S: Feed> StreamFeed for TinyAsrStream<S> {
    fn feed(&mut self, samples: &[f32]) -> Result<(), String> {
        if self.cancel.is_cancelled() {
            return Err("the stream was canceled".into());
        }
        let events = self.session.push(samples);
        self.ingest(events);
        Ok(())
    }

    fn finalize(&mut self) -> Result<String, String> {
        if self.cancel.is_cancelled() {
            return Err("the stream was canceled".into());
        }
        let events = self.session.finish();
        self.ingest(events);
        Ok(text(&self.committed))
    }

    fn partial(&self) -> Partial {
        partial_text(&self.committed, &self.open, &self.tail)
    }

    fn text_start_ms(&self) -> Option<u64> {
        spoken(&self.committed)
            .next()
            .map(|word| milliseconds(word.start))
    }

    fn text_end_ms(&self) -> Option<u64> {
        spoken(&self.committed)
            .next_back()
            .map(|word| milliseconds(word.end))
    }
}

/// Everything said so far: the committed words and the open sentence as the
/// stable text, the streaming tail as the tentative words after a space.
pub(crate) fn partial_text(committed: &[Word], open: &[Word], tail: &[Word]) -> Partial {
    let mut stable = text(committed);
    let open = text(open);
    if !open.is_empty() {
        if !stable.is_empty() {
            stable.push(' ');
        }
        stable.push_str(&open);
    }
    let tail = text(tail);
    Partial {
        stable,
        tentative: if tail.is_empty() {
            String::new()
        } else {
            format!(" {tail}")
        },
    }
}

/// The words with letters or digits, in order: the ones whose times say
/// where the speech is.
fn spoken(words: &[Word]) -> impl DoubleEndedIterator<Item = &Word> {
    words
        .iter()
        .filter(|word| word.text.chars().any(char::is_alphanumeric))
}

/// The segments' texts joined with one space, as an untimed run's text.
fn joined(transcript: &Transcript) -> String {
    transcript
        .segments
        .iter()
        .map(|segment| segment.text.as_str())
        .collect::<Vec<_>>()
        .join(" ")
}

/// Stops between a recording's sentences once the job's waiter gave up, as a
/// GGUF run does between its chunks.
fn check_job_cancel() -> Result<()> {
    if super::gguf_session::job_cancel().is_some_and(|cancel| cancel.is_cancelled()) {
        bail!("transcription was cancelled");
    }
    Ok(())
}

/// A time in seconds from the audio's start, in whole milliseconds.
fn milliseconds(seconds: f32) -> u64 {
    (seconds.max(0.0) * 1_000.0).round() as u64
}

/// The words as one line. A `join` word (a syllable of a Khmer word, a
/// Chinese character) attaches to the one before it; every other word gets
/// a space.
pub(crate) fn text(words: &[Word]) -> String {
    let mut text = String::new();
    for word in words {
        if !text.is_empty() && !word.join {
            text.push(' ');
        }
        text.push_str(&word.text);
    }
    text
}

/// One decoded sentence as a segment, its words as word timings. Empty text
/// adds nothing.
fn add_segment(piece: &[Word], transcript: &mut Transcript) {
    let Some((first, rest)) = piece.split_first() else {
        return;
    };
    let last = rest.last().unwrap_or(first);
    // A mark with no word around it says nothing.
    if spoken(piece).next().is_none() {
        return;
    }
    let text = text(piece);
    let start_ms = milliseconds(first.start) as i64;
    transcript.segments.push(TranscriptSegment {
        start_ms,
        end_ms: milliseconds(last.end) as i64,
        text,
    });
    for word in spoken(piece) {
        transcript.words.push(TranscriptSegment {
            start_ms: milliseconds(word.start) as i64,
            end_ms: milliseconds(word.end) as i64,
            text: word.text.clone(),
        });
    }
}

/// Unpacks a gzip archive, refusing one that unpacks past `limit` bytes.
fn gunzip(archive: &[u8], limit: u64) -> std::io::Result<Vec<u8>> {
    let mut bytes = Vec::new();
    flate2::read::GzDecoder::new(archive)
        .take(limit)
        .read_to_end(&mut bytes)?;
    if bytes.len() as u64 >= limit {
        return Err(std::io::Error::new(
            std::io::ErrorKind::InvalidData,
            "the archive unpacks past the size Hex allows",
        ));
    }
    Ok(bytes)
}

/// Threads the recognizer runs on: the performance cores, at most four.
fn threads() -> usize {
    performance_cores().clamp(1, MAX_THREADS)
}

/// The performance cores of this computer: Apple silicon names them
/// (`hw.perflevel0.physicalcpu`); an Intel Mac has only physical cores to
/// count, and elsewhere the logical CPUs stand in, as nothing portable
/// tells the fast ones there.
fn performance_cores() -> usize {
    #[cfg(target_os = "macos")]
    for name in [c"hw.perflevel0.physicalcpu", c"hw.physicalcpu"] {
        if let Some(cores) = sysctl_int(name) {
            return cores;
        }
    }
    std::thread::available_parallelism().map_or(1, |cores| cores.get())
}

/// An integer `sysctl` value, when this computer has it.
#[cfg(target_os = "macos")]
fn sysctl_int(name: &std::ffi::CStr) -> Option<usize> {
    let mut value: libc::c_int = 0;
    let mut size = std::mem::size_of::<libc::c_int>();
    // SAFETY: `value` and `size` name an int and its size, which sysctlbyname
    // fills; nothing else is read or written.
    let found = unsafe {
        libc::sysctlbyname(
            name.as_ptr(),
            &mut value as *mut libc::c_int as *mut libc::c_void,
            &mut size,
            std::ptr::null_mut(),
            0,
        )
    } == 0;
    (found && value > 0).then_some(value as usize)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::dictation::vocabulary::{VocabularyBoost, VocabularyEntry};
    use crate::transcription::artifacts::TINYASR_VAD;
    use crate::transcription::models::AUTO_LANGUAGE;

    fn word(text: &str, start: f32, end: f32, join: bool) -> Word {
        Word {
            text: text.into(),
            start,
            end,
            join,
        }
    }

    fn tiny(selection_language: &str, models: Models) -> TinyAsr {
        TinyAsr {
            selection: TranscriptionSelection {
                model: TranscriptionModelId::TinyAsr,
                language: selection_language.into(),
            },
            models,
        }
    }

    #[test]
    fn words_join_with_spaces_unless_they_attach_to_the_one_before() {
        let words = [
            word("Привет,", 0.1, 0.5, false),
            word("мир", 0.6, 0.9, false),
            word(".", 0.9, 0.95, true),
        ];
        assert_eq!(text(&words), "Привет, мир.");
        assert_eq!(text(&[]), "");
    }

    #[test]
    fn a_decoded_sentence_becomes_one_segment_and_its_words_are_timed() {
        let piece = [
            word("Привет,", 0.1, 0.5, false),
            word("мир.", 0.6, 0.9, false),
        ];
        let mut transcript = Transcript::default();
        add_segment(&piece, &mut transcript);
        assert_eq!(transcript.segments.len(), 1);
        assert_eq!(transcript.segments[0].start_ms, 100);
        assert_eq!(transcript.segments[0].end_ms, 900);
        assert_eq!(transcript.segments[0].text, "Привет, мир.");
        assert_eq!(transcript.words.len(), 2);
        assert_eq!(transcript.words[1].start_ms, 600);
        assert_eq!(transcript.words[1].text, "мир.");
        // Nothing said, or only a mark, adds nothing.
        add_segment(&[], &mut transcript);
        add_segment(&[word("…", 0.0, 0.1, false)], &mut transcript);
        add_segment(&[word(".", 0.0, 0.1, true)], &mut transcript);
        assert_eq!(transcript.segments.len(), 1);
        assert_eq!(transcript.words.len(), 2);
    }

    /// The partial shows the committed and open words as stable text and the
    /// streaming tail as tentative words after a space.
    #[test]
    fn a_partial_shows_committed_and_open_words_then_the_tail() {
        let committed = vec![word("Первое", 0.0, 0.4, false), word(".", 0.4, 0.45, true)];
        let open = vec![word("Второе", 1.0, 1.4, false)];
        let tail = vec![word("сло", 1.5, 1.6, false)];
        assert_eq!(
            partial_text(&committed, &open, &tail),
            Partial {
                stable: "Первое. Второе".into(),
                tentative: " сло".into(),
            }
        );
        // Only a tail: nothing stable yet.
        assert_eq!(
            partial_text(&[], &[], &tail),
            Partial {
                stable: String::new(),
                tentative: " сло".into(),
            }
        );
        assert_eq!(partial_text(&[], &[], &[]), Partial::default());
    }

    /// A session's events, scripted for a test: what each feed reports, and
    /// the finish, with the audio it was fed.
    struct Scripted {
        pushes: std::collections::VecDeque<Vec<Event>>,
        finish: Vec<Event>,
        fed: Vec<f32>,
    }

    impl Scripted {
        fn new(pushes: Vec<Vec<Event>>, finish: Vec<Event>) -> Self {
            Self {
                pushes: pushes.into(),
                finish,
                fed: Vec::new(),
            }
        }
    }

    impl Feed for Scripted {
        fn push(&mut self, samples: &[f32]) -> Vec<Event> {
            self.fed.extend_from_slice(samples);
            self.pushes.pop_front().unwrap_or_default()
        }

        fn finish(&mut self) -> Vec<Event> {
            std::mem::take(&mut self.finish)
        }
    }

    /// Words spaced 0.3 s apart from `from`, as a session times them.
    fn timed(texts: &[&str], from: f32) -> Vec<Word> {
        texts
            .iter()
            .enumerate()
            .map(|(index, text)| {
                word(
                    text,
                    from + index as f32 * 0.3,
                    from + (index + 1) as f32 * 0.3,
                    false,
                )
            })
            .collect()
    }

    /// The engine's stream path end to end on scripted events: the partial
    /// text unfolds from the session's events as audio is fed, and the finish
    /// feeds the rest of the clip before the final text.
    #[test]
    fn the_stream_unfolds_partial_text_and_finalizes_through_the_engine_s_path() {
        use crate::transcription::engine::streaming::{PauseCap, finish_stream};
        let scripted = Scripted::new(
            vec![
                vec![Event::Partial {
                    open: timed(&["При", "вет"], 0.0),
                    tail: timed(&["ми"], 0.6),
                }],
                vec![
                    Event::Commit(timed(&["Привет,"], 0.0)),
                    Event::Partial {
                        open: Vec::new(),
                        tail: timed(&["мир"], 0.6),
                    },
                ],
            ],
            vec![Event::Commit(timed(&["мир."], 0.6))],
        );
        let cancel = transcribe_cpp::CancelToken::new();
        let mut stream = TinyAsrStream::new(scripted, cancel);
        // As the engine wraps it: pauses capped, the clip authoritative.
        let clip = vec![0.5; 3_200];
        let mut capped = PauseCap::new(&mut stream, 0);
        capped.feed(&clip[..1_600]).unwrap();
        assert_eq!(
            capped.partial(),
            Partial {
                stable: "При вет".into(),
                tentative: " ми".into(),
            }
        );
        assert_eq!(capped.text_start_ms(), None, "nothing is committed yet");
        let text = finish_stream(&mut capped, &clip, 1_600).unwrap();
        assert_eq!(text, "Привет, мир.");
        drop(capped);
        assert_eq!(
            stream.session.fed.len(),
            clip.len(),
            "the stream heard the whole clip"
        );
        assert_eq!(stream.text_start_ms(), Some(0));
        assert_eq!(stream.text_end_ms(), Some(900));
    }

    /// A canceled stream refuses further audio and its finalize, so a job
    /// that missed its deadline stops computing instead of finishing.
    #[test]
    fn a_canceled_stream_refuses_to_feed_or_finalize() {
        let scripted = Scripted::new(vec![vec![Event::Commit(timed(&["Слово"], 0.0))]], vec![]);
        let cancel = transcribe_cpp::CancelToken::new();
        let mut stream = TinyAsrStream::new(scripted, cancel.clone());
        stream.feed(&[0.0; 1_600]).unwrap();
        assert_eq!(stream.partial().stable, "Слово");
        cancel.cancel();
        assert!(stream.feed(&[0.0; 1_600]).unwrap_err().contains("canceled"));
        assert!(stream.finalize().unwrap_err().contains("canceled"));
    }

    /// A stream that heard nothing finalizes to no text, which the engine's
    /// finish refuses: the whole clip then runs offline, as for any stream.
    #[test]
    fn a_stream_that_heard_nothing_is_refused_so_the_clip_runs_offline() {
        use crate::transcription::engine::streaming::finish_stream;
        let scripted = Scripted::new(vec![], vec![]);
        let cancel = transcribe_cpp::CancelToken::new();
        let mut stream = TinyAsrStream::new(scripted, cancel);
        let clip = vec![0.5; 1_600];
        let error = finish_stream(&mut stream, &clip, 0).unwrap_err();
        assert_eq!(error, "the stream returned no text");
    }

    #[test]
    fn times_round_to_whole_milliseconds_and_never_go_negative() {
        assert_eq!(milliseconds(0.0), 0);
        assert_eq!(milliseconds(1.2345), 1235);
        assert_eq!(milliseconds(-0.5), 0);
    }

    #[test]
    fn the_embedded_vad_is_the_file_hex_pins() {
        use sha2::{Digest, Sha256};
        let vad: &dyn super::super::models::PinnedFile = &TINYASR_VAD;
        assert_eq!(VAD.len() as u64, vad.bytes());
        let digest: String = Sha256::digest(VAD)
            .iter()
            .map(|byte| format!("{byte:02x}"))
            .collect();
        assert_eq!(digest, vad.sha256());
        let unpacked = gunzip(VAD, MAX_UNPACKED_BYTES).unwrap();
        assert_eq!(unpacked.len(), 2_204_103);
        assert!(
            unpacked.starts_with(&[0x08]),
            "an ONNX protobuf starts with a field 1 varint"
        );
    }

    #[test]
    fn an_archive_unpacking_past_the_limit_is_refused() {
        let mut packed = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::default());
        std::io::Write::write_all(&mut packed, &[0u8; 65_536]).unwrap();
        let packed = packed.finish().unwrap();
        assert!(gunzip(&packed, 65_536).is_err());
        assert_eq!(gunzip(&packed, 65_537).unwrap().len(), 65_536);
    }

    #[test]
    fn threads_follow_the_performance_cores_up_to_four() {
        assert!((1..=MAX_THREADS).contains(&threads()));
    }

    /// The catalog counts exactly the terms the engine reads, and the engine
    /// takes them as its context phrases under the saved boost (the boost
    /// gate itself is `vocabulary::terms_used`, Parakeet's).
    #[test]
    fn the_vocabulary_reaches_the_engine_as_context_phrases() {
        let entry = VocabularyEntry {
            term: "OpenCode".into(),
            sounds_like: Vec::new(),
        };
        let model = definition(TranscriptionModelId::TinyAsr);
        vocabulary::apply(std::slice::from_ref(&entry), VocabularyBoost::Normal);
        assert_eq!(
            TinyAsr::context_phrases(),
            Some(vec!["OpenCode".to_owned()])
        );
        assert_eq!(model.vocabulary_terms_read(std::slice::from_ref(&entry)), 1);
        let many: Vec<_> = (0..100)
            .map(|n| VocabularyEntry {
                term: format!("Term{n}"),
                sounds_like: Vec::new(),
            })
            .collect();
        assert_eq!(
            model.vocabulary_terms_read(&many),
            vocabulary::MAX_TINYASR_TERMS
        );
        vocabulary::apply(&many, VocabularyBoost::Normal);
        assert_eq!(
            TinyAsr::context_phrases().map(|terms| terms.len()),
            Some(vocabulary::MAX_TINYASR_TERMS)
        );
        vocabulary::apply(&[], VocabularyBoost::Normal);
        assert_eq!(TinyAsr::context_phrases(), None);
    }

    /// The real model, from the archive as Hex downloads it: the production
    /// load path, then the offline pass over the Russian fixture with every
    /// word timed, in the selected language and in Russian for Auto.
    #[test]
    #[ignore = "needs the TinyASR files: set HEX_TINYASR_MODEL_DIR to a folder holding en-ru-uk.tzf.gz as downloaded"]
    fn the_real_model_loads_from_the_archive_and_transcribes_the_fixture() {
        use crate::transcription::models::{set_test_models_dir, validate};
        let directory = real_model_dir();
        let models_dir = std::env::temp_dir().join(format!(
            "hex-tinyasr-real-{}-{}",
            std::process::id(),
            line!()
        ));
        std::fs::create_dir_all(&models_dir).unwrap();
        let archive = directory.join("en-ru-uk.tzf.gz");
        std::fs::copy(&archive, models_dir.join("en-ru-uk.tzf.gz")).unwrap();
        set_test_models_dir(Some(models_dir.clone()));
        let selection = TranscriptionSelection {
            model: TranscriptionModelId::TinyAsr,
            language: "ru".into(),
        };
        assert!(validate(&selection).is_ok());
        let mut tiny = TinyAsr::load(&selection).unwrap();
        assert_eq!(tiny.selection(), &selection);
        assert_eq!(tiny.timestamps(), TimestampLevel::Word);
        assert_eq!(tiny.language(), "ru");
        tiny.prewarm().unwrap();
        let speech = russian_fixture();
        let transcript = tiny.transcribe_timed(&speech).unwrap();
        eprintln!("offline: {}", transcript.text);
        assert!(!transcript.text.is_empty(), "the fixture holds speech");
        assert!(!transcript.words.is_empty());
        assert!(
            transcript
                .words
                .windows(2)
                .all(|pair| pair[0].start_ms <= pair[1].start_ms),
            "word times never go backwards"
        );
        assert_eq!(
            transcript.segments[0].start_ms,
            transcript.words[0].start_ms
        );
        assert!(
            transcript
                .words
                .iter()
                .all(|word| word.end_ms > word.start_ms)
        );
        let heard = tiny.transcribe_with_language(&speech).unwrap();
        assert_eq!(heard.text, transcript.text);
        assert_eq!(heard.language, None);
        // English and Ukrainian are the same model's other languages.
        for language in ["en", "uk"] {
            tiny.selection.language = language.into();
            assert!(
                !tiny
                    .transcribe_with_language(&speech)
                    .unwrap()
                    .text
                    .is_empty()
            );
        }
        // Auto runs Russian; a language the model lacks falls back to it.
        tiny.selection.language = "en".into();
        assert_eq!(tiny.language(), "en");
        tiny.selection.language = AUTO_LANGUAGE.into();
        assert_eq!(tiny.language(), "ru");
        let ukrainian = tiny.transcribe_segments_in(&speech, "uk").unwrap();
        assert!(!ukrainian.text.is_empty(), "Ukrainian is the same model's");
        // A language the model lacks falls back to the selection's.
        let fell_back = tiny.transcribe_segments_in(&speech, "de").unwrap();
        assert_eq!(
            fell_back.text, transcript.text,
            "German falls back to the selection's language"
        );
        // The engine itself refuses a language the model lacks.
        assert!(tiny.models.langs().iter().all(|code| *code != "de"));
        assert!(tinyasr::Transcription::new(&tiny.models, "de", DEFAULT_BEAM).is_err());
        // Silence yields nothing.
        assert_eq!(
            tiny.transcribe_with_language(&vec![0.0; 16_000])
                .unwrap()
                .text,
            ""
        );
        set_test_models_dir(None);
        std::fs::remove_dir_all(models_dir).unwrap();
    }

    /// The real model's stream: partial text is published while the audio
    /// arrives, and the finished stream's text agrees with the offline pass.
    #[test]
    #[ignore = "needs the TinyASR files: set HEX_TINYASR_MODEL_DIR to a folder holding en-ru-uk.tzf.gz as downloaded"]
    fn the_real_model_streams_the_fixture_with_partials() {
        let mut tiny = tiny("ru", real_models());
        let speech = russian_fixture();
        let offline = tiny.transcribe_with_language(&speech).unwrap().text;
        let cancel = transcribe_cpp::CancelToken::new();
        let mut partials = Vec::new();
        let mut fed = 0;
        let mut first_partial_at = None;
        let mut streamed = String::new();
        tiny.with_live(&cancel, LiveOptions::network(), |stream, _| {
            for chunk in speech.chunks(1_600) {
                stream.feed(chunk).unwrap();
                fed += chunk.len();
                let partial = stream.partial();
                if first_partial_at.is_none()
                    && (!partial.stable.is_empty() || !partial.tentative.is_empty())
                {
                    first_partial_at = Some(fed);
                }
                partials.push(partial);
            }
            streamed = stream.finalize().unwrap();
        })
        .unwrap();
        eprintln!("stream: {streamed}");
        assert!(
            !streamed.is_empty(),
            "the stream wrote the fixture's speech"
        );
        // Live text appeared before the clip ended, as words while you talk.
        let shown_before_end = partials
            .iter()
            .take(partials.len() - 1)
            .any(|partial| !partial.stable.is_empty() || !partial.tentative.is_empty());
        assert!(shown_before_end, "no partial was published during the hold");
        assert!(first_partial_at.is_some_and(|at| at < speech.len()));
        // A tail, when the streaming pass is behind the re-decode, shows as
        // tentative words after a space.
        assert!(
            partials
                .iter()
                .all(|partial| partial.tentative.is_empty() || partial.tentative.starts_with(' ')),
            "{partials:?}"
        );
        eprintln!(
            "{} partials, the first with text after {} samples: {:?}",
            partials.len(),
            first_partial_at.unwrap_or(0),
            partials.iter().find(|partial| !partial.stable.is_empty())
        );
        let offline_words = words_of(&offline);
        let stream_words = words_of(&streamed);
        let shared = offline_words
            .iter()
            .filter(|word| stream_words.contains(word))
            .count();
        assert!(
            shared * 10 >= offline_words.len().min(stream_words.len()) * 7,
            "the stream and the offline pass disagree: {streamed:?} against {offline:?}"
        );
    }

    /// The dictation engine's own stream path on the real model (macOS): the
    /// worker opens a TinyASR stream, live text arrives while the clip is
    /// fed, and the finished stream is the transcript with no fallback; a
    /// stream that heard only silence falls back to the whole clip.
    #[cfg(target_os = "macos")]
    #[test]
    #[ignore = "needs the TinyASR files: set HEX_TINYASR_MODEL_DIR to a folder holding en-ru-uk.tzf.gz as downloaded"]
    fn the_engine_streams_through_a_tinyasr_model_and_falls_back_from_silence() {
        use crate::transcription::engine::{Source, TranscriptionEngine};
        use crate::transcription::models::set_test_models_dir;
        use crate::transcription::{Transcriber, WarmTranscriber};
        let directory = real_model_dir();
        let models_dir = std::env::temp_dir().join(format!(
            "hex-tinyasr-engine-{}-{}",
            std::process::id(),
            line!()
        ));
        std::fs::create_dir_all(&models_dir).unwrap();
        std::fs::copy(
            directory.join("en-ru-uk.tzf.gz"),
            models_dir.join("en-ru-uk.tzf.gz"),
        )
        .unwrap();
        set_test_models_dir(Some(models_dir.clone()));
        let selection = TranscriptionSelection {
            model: TranscriptionModelId::TinyAsr,
            language: "ru".into(),
        };
        let mut tiny = TinyAsr::load(&selection).unwrap();
        let offline_text = tiny
            .transcribe_with_language(&russian_fixture())
            .unwrap()
            .text;
        let warm = WarmTranscriber::serving(Transcriber::TinyAsr(Box::new(tiny)));
        // TinyASR streams on the CPU: no GPU rule, no load probe.
        let engine = TranscriptionEngine::start(warm).unwrap();
        assert!(engine.streams());
        assert_eq!(engine.stream_refusal(), None);
        assert_eq!(engine.held_selection(), Some(selection.clone()));
        assert!(engine.holds(&selection));
        let engine = engine.with_live_text();

        let speech = russian_fixture();
        let mut stream = engine.begin_ignoring_head(0).expect("TinyASR streams");
        let mut live = Vec::new();
        // Fed as a capture feeds it, in real time, so the worker keeps up.
        let feeding = Instant::now();
        for (index, chunk) in speech.chunks(1_600).enumerate() {
            let due = std::time::Duration::from_secs_f64(index as f64 * 0.1);
            std::thread::sleep(due.saturating_sub(feeding.elapsed()));
            stream.feed(chunk);
            if let Some(partial) = stream.take_partial()
                && !(partial.stable.is_empty() && partial.tentative.is_empty())
            {
                live.push((stream.fed() / 16, partial));
            }
        }
        std::thread::sleep(std::time::Duration::from_millis(200));
        assert!(!live.is_empty(), "live text arrived while the clip was fed");
        eprintln!(
            "engine live text first at {} ms: {:?}",
            live[0].0, live[0].1.stable
        );
        let pending = engine
            .finish_with(
                Some(stream),
                speech.clone(),
                Box::new(|_, _| -> std::result::Result<Heard, String> {
                    panic!("a healthy stream never runs offline")
                }),
            )
            .unwrap();
        let transcribed = pending.wait().unwrap();
        eprintln!("engine stream: {}", transcribed.text);
        assert_eq!(transcribed.source, Source::Stream);
        assert_eq!(transcribed.model, Some(TranscriptionModelId::TinyAsr));
        assert_eq!(transcribed.language, None);
        let shared = words_of(&transcribed.text)
            .iter()
            .filter(|word| words_of(&offline_text).contains(word))
            .count();
        assert!(
            shared * 10 >= words_of(&offline_text).len() * 7,
            "{} against {offline_text}",
            transcribed.text
        );

        // A stream over silence writes nothing: the clip runs offline, as the
        // dictation worker's own closure would run it.
        let offline = |selection: &TranscriptionSelection| {
            let selection = selection.clone();
            Box::new(
                move |model: &mut WarmTranscriber,
                      clip: Vec<f32>|
                      -> std::result::Result<Heard, String> {
                    let transcriber = model
                        .activate(&selection)
                        .map_err(|error| format!("{error:#}"))?;
                    transcriber
                        .transcribe_with_language(clip)
                        .map_err(|error| format!("{error:#}"))
                },
            )
                as Box<
                    dyn FnOnce(&mut WarmTranscriber, Vec<f32>) -> std::result::Result<Heard, String>
                        + Send,
                >
        };
        let mut silence = engine.begin().expect("a second stream opens");
        silence.feed(&vec![0.0; 32_000]);
        let pending = engine
            .finish_with(Some(silence), vec![0.0; 32_000], offline(&selection))
            .unwrap();
        let transcribed = pending.wait().unwrap();
        match &transcribed.source {
            Source::Fallback(reason) => assert!(reason.contains("no text"), "{reason}"),
            source => panic!("expected a fallback, got {source:?}"),
        }
        assert_eq!(transcribed.text, "");

        // The offline path through the engine's own model.
        let pending = engine
            .finish_with(None, speech, offline(&selection))
            .unwrap();
        let transcribed = pending.wait().unwrap();
        assert_eq!(transcribed.source, Source::Offline);
        assert_eq!(transcribed.text, offline_text);
        set_test_models_dir(None);
        drop(engine);
        std::fs::remove_dir_all(models_dir).unwrap();
    }

    fn words_of(text: &str) -> Vec<String> {
        text.split_whitespace()
            .map(|word| {
                word.trim_matches(|c: char| !c.is_alphanumeric())
                    .to_lowercase()
            })
            .filter(|word| !word.is_empty())
            .collect()
    }

    /// The Russian developer-terms fixture the GigaAM models are checked
    /// with, as 16 kHz samples.
    fn russian_fixture() -> Vec<f32> {
        let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("tests/fixtures/gigaam-dev/test1.wav");
        let mut reader = hound::WavReader::open(&path).unwrap();
        reader
            .samples::<i16>()
            .map(|sample| f32::from(sample.unwrap()) / 32768.0)
            .collect()
    }

    /// The folder `HEX_TINYASR_MODEL_DIR` names, with the model files as
    /// Hex downloads them.
    fn real_model_dir() -> std::path::PathBuf {
        std::path::PathBuf::from(std::env::var("HEX_TINYASR_MODEL_DIR").expect(
            "HEX_TINYASR_MODEL_DIR names a folder with en-ru-uk.tzf.gz and silero_vad.onnx",
        ))
    }

    /// The real model from `HEX_TINYASR_MODEL_DIR`: the unpacked `.tzf` when
    /// the folder has it, else the archive as downloaded.
    fn real_models() -> Models {
        let directory = real_model_dir();
        let vad_path = directory.join("silero_vad.onnx");
        let vad_path = if vad_path.exists() {
            vad_path
        } else {
            let packed = std::fs::read(directory.join("silero_vad.onnx.gz")).unwrap();
            let unpacked = gunzip(&packed, MAX_UNPACKED_BYTES).unwrap();
            let path =
                std::env::temp_dir().join(format!("hex-tinyasr-vad-{}.onnx", std::process::id()));
            std::fs::write(&path, unpacked).unwrap();
            path
        };
        let asr_path = directory.join("en-ru-uk.tzf");
        let mut models = if asr_path.exists() {
            Models::load_file(&asr_path, &vad_path).unwrap()
        } else {
            let packed = std::fs::read(directory.join("en-ru-uk.tzf.gz")).unwrap();
            let asr = gunzip(&packed, MAX_UNPACKED_BYTES).unwrap();
            Models::load(tinyasr::Files {
                asr: &asr,
                vad: &std::fs::read(&vad_path).unwrap(),
            })
            .unwrap()
        };
        models.set_threads(threads());
        models
    }
}
