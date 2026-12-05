package ly.anoma.hex.bubble

import ly.anoma.hex.speech.SpeechPhase

/** What the bubble is showing: the button alone, the red recording with its clock, the wait while the recognizer
 * works, or the result — the copied text's first words, or a failure said in one sentence. */
internal sealed class BubbleState {
    object Idle : BubbleState()
    /** [since]: uptime ms when the recording began, for the clock. */
    class Recording(val since: Long) : BubbleState() {
        override fun equals(other: Any?) = other is Recording && other.since == since
        override fun hashCode() = since.hashCode()
    }
    object Transcribing : BubbleState()
    /** The text went into the clipboard; [note] is MicCapture's, when one came with the text (the 1-minute stop). */
    data class Copied(val text: String, val note: String? = null) : BubbleState()
    data class Failed(val line: String) : BubbleState()
}

/** What a tap on the button means. */
internal enum class BubbleTap { Start, Stop, Nothing }

/** What a try at hiding the button comes to: a recording asks first, so a drag onto ✕ never loses a dictation by
 * accident; anywhere else the button simply goes. */
internal enum class BubbleHide { Hide, Ask }

/** The bubble's logic without Android: what a tap does in a state, how MicCapture's phases and notes move it, how
 * long a result stays and how the clock reads. */
internal object BubbleStates {
    /** A tap starts a dictation when idle and finishes one while recording; while transcribing or showing a result it
     * does nothing, so a result is never cut short by a stray tap. */
    fun tap(state: BubbleState): BubbleTap = when (state) {
        is BubbleState.Idle -> BubbleTap.Start
        is BubbleState.Recording -> BubbleTap.Stop
        else -> BubbleTap.Nothing
    }

    /** MicCapture's word on the dictation. Opening and Listening are the recording, from when it began if it began
     * before the bubble knew; Transcribing keeps the bubble busy; Idle comes with the text already handed over
     * ([text]), or with a note when there is none — a note beside a copied text explains it, alone it is the failure,
     * and an end with neither is [fallback]. */
    fun phase(state: BubbleState, phase: SpeechPhase, note: String?, now: Long, fallback: String): BubbleState = when (phase) {
        SpeechPhase.Opening, SpeechPhase.Listening -> state as? BubbleState.Recording ?: BubbleState.Recording(now)
        SpeechPhase.Transcribing -> BubbleState.Transcribing
        SpeechPhase.Idle -> when (state) {
            is BubbleState.Copied -> if (note != null) state.copy(note = note) else state
            is BubbleState.Failed, BubbleState.Idle -> if (note != null) BubbleState.Failed(note) else state
            else -> BubbleState.Failed(note ?: fallback)
        }
    }

    /** The text is in: the bubble says it copied it. */
    fun text(text: String) = BubbleState.Copied(text)

    /** A try at hiding the button: while it records, the question «Остановить запись?» comes first — what was heard
     * is still to be transcribed, and only «Остановить» may end it. Idle, transcribing or showing a result, it hides. */
    fun hide(state: BubbleState): BubbleHide =
        if (state is BubbleState.Recording) BubbleHide.Ask else BubbleHide.Hide

    /** Whether the keyboard's showing takes the button away in this state. Not while it records: the red button is
     * the way to stop the microphone, and the keyboard must not take it away with the clock still running. */
    fun hidesForIme(state: BubbleState) = state !is BubbleState.Recording

    /** How long a result stays on the bubble before the button is alone again. */
    fun settleMs(state: BubbleState): Long? = when (state) {
        is BubbleState.Copied -> 2_500L
        is BubbleState.Failed -> 5_000L
        else -> null
    }

    /** The recording's clock as the bubble shows it: 0:07, 1:05, 12:00. */
    fun clock(ms: Long): String {
        val seconds = ms / 1000
        return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    }

    /** Whether the side panel is out beside the button. */
    fun panel(state: BubbleState) = state !is BubbleState.Idle

    /** The microphone's level (RMS, [ly.anoma.hex.speech.VOICED_RMS] and up) as the pulse's strength, 0 to 1. */
    fun level(rms: Float) = (rms / 0.15f).coerceIn(0f, 1f)
}
