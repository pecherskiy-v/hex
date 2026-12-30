//! macOS insertion and Paste Last adapter over the shared finished-dictation
//! output policy (`crate::dictation::modes::output`).
use super::pending_return::{PendingReturn, PendingSend};
use super::*;
use crate::dictation::modes::output::{
    DeliveryInput, DeliveryOutcome, InsertPlan, InsertResult, OutputAdapter, deliver,
    resolve_paste_last,
};
use crate::dictation::paste_last::LastDictation;
use crate::paste::PasteMode;

/// Labs › Home Assistant commands: one taken command on its way to the
/// output worker, boxed to keep `OutputJob` small.
pub(super) struct CommandJob {
    pub(super) job_id: DictationJobId,
    pub(super) command: Box<crate::dictation::home_command::Executed>,
    pub(super) context: ContextSnapshot,
    pub(super) timings: JobTimings,
    pub(super) recording: Option<crate::history::Recording>,
}

/// Delivers a finished dictation. A YOLO send leaves its Return in
/// `pending` for the output worker to press once its window ends.
pub(super) fn deliver_completed(
    target: TranscriptionTarget,
    completed: CompletedTranscript,
    remote_model: Option<String>,
    paste: &mut impl FnMut(&str, PasteMode, Option<&[f32]>) -> Result<String>,
    last_transcript: &mut Option<LastDictation>,
    history: Option<&History>,
    pending: &mut PendingSend,
    typing: Option<crate::macos_live_typing::Session>,
) -> Result<String, String> {
    let paste_started = Instant::now();
    let timings = completed.timings;
    let return_to = completed.return_to;
    let paste_audio = completed.paste_audio;
    let input = DeliveryInput {
        target,
        raw_text: completed.raw,
        text: completed.text,
        ocr_prompt: completed.ocr_prompt,
        nothing: completed.nothing,
        application: completed.application,
        bundle_name: completed.bundle_name,
        processing: completed.processing,
        audio_ms: timings.audio_ms,
        inference_ms: timings.inference_ms as u64,
        total_started: timings.total_started,
        recording: completed.recording,
        remote_model,
        allow_yolo: timings.send_gate.is_some(),
    };
    let mut adapter = MacOutputAdapter {
        target,
        return_to,
        send_gate: timings.send_gate,
        typing,
        paste_audio,
        paste,
        last_transcript,
        history,
        pending,
        text_paste_ms: None,
        inserted_at: None,
        history_ms: None,
    };
    let outcome = deliver(input, history, &mut adapter)?;
    let (text_paste_ms, history_ms) = (adapter.text_paste_ms, adapter.history_ms);
    let text = match outcome {
        DeliveryOutcome::VoicePromptNothing | DeliveryOutcome::EmptyOutput => String::new(),
        DeliveryOutcome::Delivered { text, recorded, .. } => {
            pending.recorded(recorded);
            text
        }
    };
    // `paste_ms` covers the whole output step, as it always has; it no longer
    // includes a YOLO Return's Escape window (`yolo_wait_ms` on "YOLO mode
    // pressed Return"). `text_paste_ms` is the insertion alone, and
    // `history_ms` the History record after it.
    tracing::info!(
        audio_ms = timings.audio_ms,
        queue_ms = timings.queue_ms,
        prepare_ms = timings.prepare_ms,
        inference_ms = timings.inference_ms,
        paste_ms = paste_started.elapsed().as_millis(),
        text_paste_ms,
        history_ms,
        total_ms = timings.total_started.elapsed().as_millis(),
        "dictation pipeline completed"
    );
    Ok(text)
}

struct MacOutputAdapter<'a, F> {
    target: TranscriptionTarget,
    return_to: Option<i32>,
    send_gate: Option<crate::dictation::yolo_mode::SendGate>,
    /// Labs › Live typing: the capture's input-method session, which commits
    /// the final text instead of pasting.
    typing: Option<crate::macos_live_typing::Session>,
    paste_audio: Option<Vec<f32>>,
    paste: &'a mut F,
    last_transcript: &'a mut Option<LastDictation>,
    history: Option<&'a History>,
    pending: &'a mut PendingSend,
    text_paste_ms: Option<u128>,
    inserted_at: Option<Instant>,
    history_ms: Option<u128>,
}

impl<F: FnMut(&str, PasteMode, Option<&[f32]>) -> Result<String>> OutputAdapter
    for MacOutputAdapter<'_, F>
{
    fn clipboard_text(&mut self) -> Option<String> {
        crate::dictation::clipboard_phrase::system_text()
    }

    fn cancel_pending(&mut self) {
        if let Some(session) = self.typing.take() {
            session.cancel();
        }
    }

    fn insert(&mut self, text: &str, plan: InsertPlan) -> Result<InsertResult, String> {
        let (mode, send) = match plan {
            InsertPlan::CopyOnly => (PasteMode::CopyOnly, false),
            InsertPlan::Paste {
                send,
                standalone: true,
            } => (PasteMode::Standalone, send),
            InsertPlan::Paste {
                send: true,
                standalone: false,
            } => (PasteMode::Send, true),
            InsertPlan::Paste {
                send: false,
                standalone: false,
            } => (PasteMode::Continue, false),
        };
        if matches!(plan, InsertPlan::Paste { .. }) {
            // Labs › Live typing: the final text is committed through the
            // input method, marked text and all, after returning to its app;
            // a failed or absent session falls back to the clipboard paste,
            // which needs its own keystroke grant below. It never sends.
            if let Err(error) = crate::paste::return_to_app::bring_to_front(self.return_to) {
                tracing::warn!(
                    %error,
                    "a dictation found another app in front and couldn't return to its own"
                );
                self.cancel_pending();
                return Err(error.to_string());
            }
            if let Some(session) = self.typing.take()
                && session.finish(text)
            {
                return Ok(InsertResult::default());
            }
        } else {
            // A copy-only dictation never types: its preedit clears.
            self.cancel_pending();
        }
        // A posting refusal means no keystroke can land, so say so before
        // another app is brought forward (macOS 27.3's keystroke grant).
        if !matches!(mode, PasteMode::CopyOnly) {
            crate::paste::ensure_keystroke_access().map_err(|error| error.to_string())?;
        }
        // Labs › Return to app: the app the capture started in comes back
        // first. When it can't, nothing is pasted; the shared delivery policy
        // records the text in History for Paste last dictation.
        if !matches!(mode, PasteMode::CopyOnly)
            && let Err(error) = crate::paste::return_to_app::bring_to_front(self.return_to)
        {
            tracing::warn!(
                %error,
                "a dictation found another app in front and couldn't return to its own"
            );
            return Err(error.to_string());
        }
        let audio = self.paste_audio.take();
        let started = Instant::now();
        let pasted =
            (self.paste)(text, mode, audio.as_deref()).map_err(|error| error.to_string())?;
        // The paste returns once ⌘V went, so this is when Return's settle
        // starts, counted once.
        let pasted_at = Instant::now();
        self.text_paste_ms = Some(pasted_at.duration_since(started).as_millis());
        self.inserted_at = Some(pasted_at);
        let generation = crate::paste::paste_generation();
        let gate = self.send_gate.take().filter(|_| send);
        let sent = gate.is_some();
        match gate {
            Some(gate) => self.pending.schedule(PendingReturn::new(
                gate,
                pasted_at,
                crate::dictation::context::frontmost_pid(),
                (pasted, self.target, mode, generation),
            )),
            None => correction_watch::watch_paste(&pasted, self.target, mode, false, generation),
        }
        Ok(InsertResult {
            sent,
            copied: matches!(mode, PasteMode::CopyOnly),
        })
    }

    fn remember_last(&mut self, last: LastDictation, recorded_in_history: bool) {
        self.history_ms = self.inserted_at.map(|at| at.elapsed().as_millis());
        if recorded_in_history {
            *self.last_transcript = Some(last);
        } else {
            recover_output(self.history, self.last_transcript, last);
        }
    }
}

#[cfg(test)]
pub(super) fn record_history(
    history: &History,
    target: TranscriptionTarget,
    sent: bool,
    completed: &mut CompletedTranscript,
) -> Option<u64> {
    let mut input = DeliveryInput {
        target,
        raw_text: completed.raw.clone(),
        text: completed.text.clone(),
        ocr_prompt: completed.ocr_prompt.clone(),
        nothing: completed.nothing,
        application: completed.application.clone(),
        bundle_name: completed.bundle_name.clone(),
        processing: completed.processing.clone(),
        audio_ms: completed.timings.audio_ms,
        inference_ms: completed.timings.inference_ms as u64,
        total_started: completed.timings.total_started,
        recording: completed.recording.take(),
        remote_model: None,
        allow_yolo: completed.timings.send_gate.is_some(),
    };
    crate::dictation::modes::output::record_history(history, target, sent, &mut input)
}

/// Labs › Home Assistant commands: a transcript Home Assistant took (or a
/// wake word it couldn't be sent to) shows its reply beside the HUD, records
/// a `Command` in History — which Paste Last skips — and never pastes, so
/// Paste Last keeps the last pasted dictation.
pub(super) fn deliver_command(
    job_id: DictationJobId,
    command: crate::dictation::home_command::Executed,
    context: ContextSnapshot,
    timings: JobTimings,
    recording: Option<crate::history::Recording>,
    history: Option<&History>,
) -> WorkerEvent {
    let crate::dictation::home_command::Executed {
        command: text,
        notice,
        failed,
    } = command;
    crate::rune_ui::live_text::show_notice(
        notice.clone(),
        crate::dictation::home_command::REPLY_VISIBLE,
    );
    tracing::info!(
        words = text.split_whitespace().count(),
        failed,
        audio_ms = timings.audio_ms,
        inference_ms = timings.inference_ms,
        total_ms = timings.total_started.elapsed().as_millis(),
        "home assistant command finished"
    );
    let draft = crate::history::HistoryDraft {
        kind: crate::history::HistoryKind::Command,
        raw_text: text.clone(),
        final_text: text.clone(),
        ocr_prompt: None,
        application: context.application,
        processing: None,
        audio_ms: timings.audio_ms,
        inference_ms: timings.inference_ms as u64,
        total_ms: timings.total_started.elapsed().as_millis() as u64,
        recording,
        model: crate::history::dictation_model(),
    };
    if let Some(history) = history
        && let Err(error) = history.record(draft)
    {
        tracing::warn!(%error, "could not record home assistant command history");
    }
    WorkerEvent::Command {
        job_id,
        command: text,
        failed: failed.then_some(notice),
    }
}

pub(super) fn recover_output(
    history: Option<&History>,
    last: &mut Option<LastDictation>,
    kept: LastDictation,
) {
    if let Some(history) = history {
        history.recover_output(kept);
        *last = None;
    } else {
        *last = Some(kept);
    }
}

/// Paste Last: reinsert the remembered dictation, standing alone when it
/// carries the signature line so the next dictation never joins it.
pub(super) fn paste_last(
    last: Option<&LastDictation>,
    recovered: Option<LastDictation>,
    paste: &mut impl FnMut(&str, PasteMode) -> Result<String>,
) -> Result<String, String> {
    let last = resolve_paste_last(last, recovered).map_err(str::to_owned)?;
    let mode = if last.standalone() {
        PasteMode::Standalone
    } else {
        PasteMode::Continue
    };
    paste(last.text(), mode).map_err(|error| error.to_string())?;
    Ok(last.text().to_owned())
}
