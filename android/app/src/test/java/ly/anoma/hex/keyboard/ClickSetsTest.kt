package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The click sets as they are drawn: every set carries four sounds of its own — the letters', space's,
 * delete's and enter's — each a whole WAV file of 20–150 ms, drawn the same on every phone. */
class ClickSetsTest {
    /** A WAV file's whole length, in ms, as its header tells it. */
    private fun ms(wav: ByteArray): Int {
        fun word(at: Int) = (wav[at].toInt() and 255) or ((wav[at + 1].toInt() and 255) shl 8)
        fun pair(at: Int) = word(at) or (word(at + 2) shl 16)
        assertEquals("RIFF", String(wav, 0, 4)); assertEquals("WAVE", String(wav, 8, 4))
        assertEquals("fmt ", String(wav, 12, 4)); assertEquals("data", String(wav, 36, 4))
        assertEquals(16, pair(16)); assertEquals(1, word(20)); assertEquals(1, word(22))
        assertEquals(44100, pair(24)); assertEquals(88200, pair(28)); assertEquals(2, word(32)); assertEquals(16, word(34))
        assertEquals(pair(40) + 44, wav.size)
        return (pair(40) / 2 * 1000 + 44100 - 1) / 44100
    }

    @Test fun everySetCarriesFourSoundsOfItsOwn() {
        for (set in ClickSet.entries) {
            val sounds = ClickSound.entries.map { ClickWavs.wav(set, it) }
            assertEquals(4, sounds.size)
            for (sound in ClickSound.entries) {
                val length = ms(ClickWavs.wav(set, sound))
                assertTrue("$set $sound draws $length ms", length in 20..150)
                assertEquals("the drawing says the file's length", length, ClickWavs.ms(set, sound))
            }
            // Four sounds of its own: no two of a set the same.
            assertEquals(4, sounds.toSet().size)
        }
    }

    @Test fun theSetsAreDrawnApart() {
        for (sound in ClickSound.entries)
            assertEquals("each set's $sound is its own", ClickSet.entries.size,
                ClickSet.entries.map { ClickWavs.wav(it, sound) }.toSet().size)
    }

    /** The same drawing every time: nothing of the phone's moment (no clock, no random seed of it) is in it. */
    @Test fun theDrawingIsTheSameEveryTime() {
        for (set in ClickSet.entries) for (sound in ClickSound.entries)
            assertTrue(ClickWavs.wav(set, sound).contentEquals(ClickWavs.wav(set, sound)))
    }

    /** Пишущая машинка's Enter is its carriage's bell: the one sound of the sets that rings out. */
    @Test fun theTypewritersEnterIsItsCarriageBell() {
        assertTrue(ClickWavs.ms(ClickSet.Typewriter, ClickSound.Enter) >= 100)
        assertTrue(ClickWavs.ms(ClickSet.Typewriter, ClickSound.Enter) >
            ClickWavs.ms(ClickSet.Typewriter, ClickSound.Letter))
    }

    /** A set read from its saved key, and the ones an older or edited store may carry. */
    @Test fun aSavedSetReadsBackAndOthersFallToTheClick() {
        assertEquals(ClickSet.Click, ClickSet.of(null))
        assertEquals(ClickSet.Click, ClickSet.of("gone"))
        for (set in ClickSet.entries) assertEquals(set, ClickSet.of(set.key))
        assertFalse(ClickSet.Click == ClickSet.of("typewriter"))
    }
}
