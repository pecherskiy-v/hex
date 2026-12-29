package ly.anoma.hex.speech

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rule that sends a live dictation to a whole decode: voiced audio outside the session's words. The blocks are
 * 40 ms (640 samples), the edges 400 ms, the voiced amount 320 ms (eight blocks). */
class LiveCoverageTest {
    /** Voiced blocks from [from] to [to] seconds, every block. */
    private fun voiced(from: Float, to: Float): IntArray {
        val block = 640
        val out = ArrayList<Int>()
        var at = (from * 16_000).toInt()
        val end = (to * 16_000).toInt()
        while (at + block <= end) { out += at; at += block }
        return out.toIntArray()
    }

    @Test fun wordsInsideTheSpeechCoverTheRecording() {
        val speech = voiced(1f, 4f)
        assertTrue(liveCovers(1.02f, 3.98f, speech))
        // Speech up to the edge before and after is still covered: a word's soft edges.
        assertTrue(liveCovers(1.4f, 3.6f, speech))
    }

    @Test fun voicedAudioWellAfterTheLastWordIsNotCovered() {
        val speech = voiced(0f, 5f)
        assertFalse("a sentence after the last word was dropped", liveCovers(0.1f, 3f, speech))
        // Right at the edge: the 400 ms after the word's end don't count, nor do seven blocks (280 ms) past it.
        assertTrue(liveCovers(0.1f, 4.5f, speech))
        assertTrue(liveCovers(0.1f, 4.3f, speech))
        assertFalse(liveCovers(0.1f, 4.2f, speech))
    }

    @Test fun voicedAudioWellBeforeTheFirstWordIsNotCovered() {
        val speech = voiced(0f, 5f)
        assertFalse("a word clipped at the start", liveCovers(1.5f, 4.9f, speech))
        assertTrue(liveCovers(0.5f, 4.9f, speech))
        assertTrue(liveCovers(0.7f, 4.9f, speech))
        assertFalse(liveCovers(0.75f, 4.9f, speech))
    }

    @Test fun lessThanEightBlocksOutsideCountForNothing() {
        // Seven voiced blocks (280 ms) after the edge are under the 320 ms the rule asks for; eight send it to the decode.
        val block = 640
        val late = { n: Int -> IntArray(n) { 4 * 16_000 + it * block } }
        val early = { n: Int -> IntArray(n) { it * block } }
        assertTrue(liveCovers(0.9f, 3.5f, late(7)))
        assertFalse(liveCovers(0.9f, 3.5f, late(8)))
        assertTrue(liveCovers(0.9f, 3.5f, early(7)))
        assertFalse(liveCovers(0.9f, 3.5f, early(8)))
        // The same both sides at once: under the amount each side, covered; the rule is per side.
        assertTrue(liveCovers(0.9f, 3.5f, late(7) + early(7)))
    }

    @Test fun noWordsNoCoverage() {
        assertFalse(liveCovers(null, null, voiced(0f, 2f)))
        assertFalse(liveCovers(1f, null, voiced(0f, 2f)))
        assertFalse(liveCovers(2f, 1f, voiced(0f, 2f)))
        assertTrue(liveCovers(0.5f, 1.5f, IntArray(0)))
    }
}
