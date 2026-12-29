package ly.anoma.hex.speech

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A dictation that showed its words while it recorded (Settings › Dictation › Live typing), walked from its recording's
 * stop to its text going in without a microphone: the live thread finishes the session, the transcription takes its words
 * with the finish's times, and the final goes in by its job number through insertLive — so the keyboard replaces the
 * composing text with it — although the session itself is gone by then. [MicCapture.Ticket] does each step as
 * MicCapture's threads call it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class LiveTicketTest {
    /** A live session at its end: nothing more to hear, an answer ready for finish, and whether it was released. */
    private class Session(private val answer: LiveResult?) : LiveDictation {
        var finished = false
        var closed = false
        override fun push(pcm: ShortArray, count: Int): String? = null
        override fun finish(): LiveResult? { finished = true; return answer }
        override fun close() { closed = true }
    }

    /** The recognizer's whole decode, counting itself, with times of its own. */
    private class Decoder : Recognizer {
        var decodes = 0
        val spent = Spent(0, 3_000L, 4_000L, 9, null, false, RanOn.TinyAsr, 4)
        override fun decode(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long) = Heard("decoded whole").also { decodes++ }
        override fun spent(job: Long) = spent
    }

    /** Voiced 40 ms blocks after the session's last word (0.9 s) and past its 400 ms edge (1.3 s): eight blocks, the 320 ms
     * the rule asks for before it sends the recording to the decode. */
    private val late = IntArray(8) { 21_440 + it * 640 }

    private fun ticket(shown: MutableList<String> = ArrayList()) = MicCapture.Ticket(
        SpeechOptions(Style.Polished, DictationLanguage.English, true), field = 3, end = null, audio = null, post = { it.run() }) { _, _, text -> shown += text }

    /** Where [ticket]'s text goes in: (field, text) through insert, (job, raw, field) through insertLive. */
    private class Landing {
        val plain = ArrayList<String>()
        val live = ArrayList<Triple<Long, String, Int>>()
        fun land(ticket: MicCapture.Ticket, insertLive: Boolean = true) = ticket.land(
            { text, _, _, field -> plain += "$field:$text" },
            if (insertLive) { job, text, raw, _, field -> live += Triple(job, text, field) } else null)
    }

    @Test fun theFinalGoesInByItsJobAfterTheSessionFinishedAndTookItsTimes() {
        val spent = Spent(0, 1_000L, 2_000L, 7, null, false, RanOn.TinyAsr, 4)
        val session = Session(LiveResult("world", 1, 0.1f, 0.9f, spent))
        val ticket = ticket()
        ticket.live = session
        ticket.liveWanted = true
        // The recording ended: the live thread finishes the session before the transcription reads its answer.
        ticket.finishLive(session)
        assertTrue(session.finished)
        assertNull("the session is gone once it finished", ticket.live)
        // The transcription: the session's words cover the recording, so they are the text, and Diagnostics gets the
        // finish's times — never a decode's, there was none.
        val decoder = Decoder()
        val heard = ticket.rawText(decoder, ShortArray(16_000), 16_000)
        assertEquals("world", heard.text)
        assertEquals(0, decoder.decodes)
        assertTrue(ticket.liveUsed)
        assertSame(spent, ticket.spent)
        // The drain: by its job number, through insertLive; insert never runs.
        ticket.text = heard.text; ticket.heard = "world"; ticket.done = true
        val landing = Landing()
        landing.land(ticket)
        assertEquals(listOf(Triple(ticket.job, "world", 3)), landing.live)
        assertTrue(landing.plain.isEmpty())
    }

    @Test fun anUncoveredSessionIsDecodedWholeWithTheDecodesTimesAndItsFinalStillByItsJob() {
        // The session's words leave speech outside them: the recording goes to the decode, with the decode's times — and the
        // final still goes in by its job, as the words show in the field until it replaces them.
        val session = Session(LiveResult("world", 1, 0.1f, 0.9f, Spent(0, 1_000L, 2_000L, 7, null, false, RanOn.TinyAsr, 4)))
        val ticket = ticket()
        ticket.live = session
        ticket.liveWanted = true
        ticket.voiced = late
        ticket.finishLive(session)
        val decoder = Decoder()
        val heard = ticket.rawText(decoder, ShortArray(32_000), 32_000)
        assertEquals("decoded whole", heard.text)
        assertEquals(1, decoder.decodes)
        assertFalse(ticket.liveUsed)
        assertSame(decoder.spent, ticket.spent)
        ticket.text = heard.text
        val landing = Landing()
        landing.land(ticket)
        assertEquals(listOf(Triple(ticket.job, "decoded whole", 3)), landing.live)
        assertTrue(landing.plain.isEmpty())
    }

    @Test fun aDictationWithoutASessionGoesInAsAnyOther() {
        val plainTicket = ticket().apply { text = "world"; heard = "world" }
        val landing = Landing()
        landing.land(plainTicket)
        assertEquals(listOf("3:world"), landing.plain)
        assertTrue(landing.live.isEmpty())
        // Words shown, but the keyboard can't take the final that way (no insertLive): as any dictation's.
        val shown = ticket().apply { liveWanted = true; text = "world" }
        val other = Landing()
        other.land(shown, insertLive = false)
        assertEquals(listOf("3:world"), other.plain)
        assertTrue(other.live.isEmpty())
        // Nothing to insert: nothing goes in either way.
        val nothing = Landing()
        nothing.land(ticket().apply { liveWanted = true; note = "No speech heard" })
        assertTrue(nothing.plain.isEmpty() && nothing.live.isEmpty())
    }

    @Test fun theSessionsAnswerIsGivenAtOnceAndTheFirstOneStays() {
        // The finish answers before the transcription asks: no waiting, and a later "none" (the end that follows the final
        // going in) never replaces it — nor the other way round.
        val outcome = LiveOutcome()
        val answer = LiveResult("world", 1, 0.1f, 0.9f, null)
        outcome.set(answer)
        outcome.set(null)
        assertSame(answer, outcome.result)
        assertSame(answer, outcome.await(seconds = 0))
        val discarded = LiveOutcome()
        discarded.set(null)
        discarded.set(answer)
        assertNull(discarded.await(seconds = 0))
        // Not answered yet: the wait passes and nothing is claimed.
        assertNull(LiveOutcome().await(seconds = 0))
    }

    @Test fun aFailedSessionAnswersNothingAndIsDecodedWhole() {
        val session = Session(null)
        val ticket = ticket()
        ticket.live = session
        ticket.liveWanted = true
        ticket.finishLive(session)
        val decoder = Decoder()
        assertEquals("decoded whole", ticket.rawText(decoder, ShortArray(16_000), 16_000).text)
        assertEquals(1, decoder.decodes)
        assertSame(decoder.spent, ticket.spent)
    }
}
