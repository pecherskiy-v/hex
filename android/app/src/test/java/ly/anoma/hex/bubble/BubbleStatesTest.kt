package ly.anoma.hex.bubble

import ly.anoma.hex.bubble.BubbleState.Copied
import ly.anoma.hex.bubble.BubbleState.Failed
import ly.anoma.hex.bubble.BubbleState.Idle
import ly.anoma.hex.bubble.BubbleState.Recording
import ly.anoma.hex.bubble.BubbleState.Transcribing
import ly.anoma.hex.bubble.BubbleTap.Nothing
import ly.anoma.hex.bubble.BubbleTap.Start
import ly.anoma.hex.bubble.BubbleTap.Stop
import ly.anoma.hex.speech.SpeechPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The button's states — idle, recording, transcribing, copied, a failure said — and what moves it from one to the next. */
class BubbleStatesTest {
    private val fallback = "Couldn’t transcribe. Try again."

    @Test fun aTapStartsWhenIdleAndStopsWhileRecordingAndDoesNothingElsewhere() {
        assertEquals(Start, BubbleStates.tap(Idle))
        assertEquals(Stop, BubbleStates.tap(Recording(5L)))
        assertEquals(Nothing, BubbleStates.tap(Transcribing))
        assertEquals(Nothing, BubbleStates.tap(Copied("текст")))
        assertEquals(Nothing, BubbleStates.tap(Failed("ничего")))
    }

    @Test fun idleRecordingTranscribingCopiedAsMicCaptureTellsIt() {
        var state: BubbleState = Idle
        assertFalse(BubbleStates.panel(state))
        state = BubbleStates.phase(state, SpeechPhase.Opening, null, 1_000L, fallback)
        assertEquals(Recording(1_000L), state)
        // Listening keeps the clock's start; so does an Opening that comes late.
        state = BubbleStates.phase(state, SpeechPhase.Listening, null, 1_050L, fallback)
        assertEquals(Recording(1_000L), state)
        assertTrue(BubbleStates.panel(state))
        state = BubbleStates.phase(state, SpeechPhase.Transcribing, null, 4_000L, fallback)
        assertEquals(Transcribing, state)
        // The text is handed over before MicCapture's Idle; Idle then brings its note, if there is one, beside the text.
        state = BubbleStates.text("привет")
        assertEquals(Copied("привет"), state)
        assertEquals(Copied("привет"), BubbleStates.phase(state, SpeechPhase.Idle, null, 4_100L, fallback))
        val noted = BubbleStates.phase(state, SpeechPhase.Idle, "Stopped at 1 minute", 4_100L, fallback)
        assertEquals(Copied("привет", "Stopped at 1 minute"), noted)
        assertEquals(2_500L, BubbleStates.settleMs(noted))
        assertTrue(BubbleStates.panel(noted))
    }

    @Test fun aNoteAloneIsTheFailureAndAnEndWithNeitherIsThePlainOne() {
        assertEquals(Failed("No speech heard"), BubbleStates.phase(Transcribing, SpeechPhase.Idle, "No speech heard", 0L, fallback))
        assertEquals(Failed("No speech heard"), BubbleStates.phase(Recording(0L), SpeechPhase.Idle, "No speech heard", 0L, fallback))
        assertEquals(Failed(fallback), BubbleStates.phase(Transcribing, SpeechPhase.Idle, null, 0L, fallback))
        // A failure stays as it is until its time is up.
        assertEquals(Failed("No speech heard"), BubbleStates.phase(Failed("No speech heard"), SpeechPhase.Idle, null, 0L, fallback))
        assertEquals(5_000L, BubbleStates.settleMs(Failed("x")))
        assertNull(BubbleStates.settleMs(Idle))
        assertNull(BubbleStates.settleMs(Recording(0L)))
        assertNull(BubbleStates.settleMs(Transcribing))
        assertFalse(BubbleStates.panel(Idle))
    }

    @Test fun aRecordingThatBeginsOverAnythingStartsTheClockAtNow() {
        assertEquals(Recording(99L), BubbleStates.phase(Idle, SpeechPhase.Opening, null, 99L, fallback))
        assertEquals(Recording(99L), BubbleStates.phase(Failed("x"), SpeechPhase.Listening, null, 99L, fallback))
        assertEquals(Recording(99L), BubbleStates.phase(Copied("x"), SpeechPhase.Opening, null, 99L, fallback))
        // A transcription that comes with no recording seen before it is just that.
        assertEquals(Transcribing, BubbleStates.phase(Idle, SpeechPhase.Transcribing, null, 99L, fallback))
    }

    @Test fun theClockReadsMinutesAndSeconds() {
        assertEquals("0:00", BubbleStates.clock(0L))
        assertEquals("0:07", BubbleStates.clock(7_400L))
        assertEquals("0:59", BubbleStates.clock(59_999L))
        assertEquals("1:05", BubbleStates.clock(65_000L))
        assertEquals("12:00", BubbleStates.clock(720_000L))
    }

    @Test fun hidingAsksFirstOnlyWhileRecording() {
        assertEquals(BubbleHide.Ask, BubbleStates.hide(Recording(5L)))
        // Idle, a transcription in progress and a result on the button go without a word: nothing is lost.
        assertEquals(BubbleHide.Hide, BubbleStates.hide(Idle))
        assertEquals(BubbleHide.Hide, BubbleStates.hide(Transcribing))
        assertEquals(BubbleHide.Hide, BubbleStates.hide(Copied("текст")))
        assertEquals(BubbleHide.Hide, BubbleStates.hide(Failed("ничего")))
    }

    @Test fun theKeyboardHidesEverythingButTheRecording() {
        assertFalse(BubbleStates.hidesForIme(Recording(5L)))
        assertTrue(BubbleStates.hidesForIme(Idle))
        assertTrue(BubbleStates.hidesForIme(Transcribing))
        assertTrue(BubbleStates.hidesForIme(Copied("текст")))
        assertTrue(BubbleStates.hidesForIme(Failed("ничего")))
    }

    @Test fun theLevelIsTheMicrophoneFromQuietToFull() {
        assertEquals(0f, BubbleStates.level(0f), 1e-6f)
        assertEquals(0.5f, BubbleStates.level(0.075f), 1e-6f)
        assertEquals(1f, BubbleStates.level(0.15f), 1e-6f)
        assertEquals(1f, BubbleStates.level(0.3f), 1e-6f)
    }
}
