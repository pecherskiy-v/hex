package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A long recording's own pieces: where the 30-second cuts fall — at the pauses, never mid-word — and how
 * the pieces' texts join back into one dictation. */
class PiecewiseDictationTest {
    /** The voiced blocks' positions of speech in the given sample ranges, a 40 ms block a step. */
    private fun blocks(vararg speech: IntRange, rate: Int = 1000): List<Int> =
        speech.flatMap { range -> (range.start until range.endInclusive step rate / 25).toList() }

    @Test fun aShortRecordingIsOnePieceWhole() {
        assertEquals(listOf(0 until 2_000), speechPieces(2_000, blocks(0 until 2_000), rate = 1_000))
        // However the speech sits in it: the recording is the piece, its quiet edges trimmed.
        assertEquals(listOf(0 until 2_520), speechPieces(3_000, blocks(1_000 until 2_500), rate = 1_000))
    }

    @Test fun piecesCutAtThePausesInsideTheirWindow() {
        // 10 s of speech, 10 s of quiet, twice over: the first piece runs to the pause's middle that
        // falls inside its 30 s, the next takes up from there.
        val voiced = blocks(0 until 10_000, 20_000 until 30_000, 40_000 until 50_000)
        assertEquals(listOf(0 until 15_000, 15_000 until 35_000, 35_000 until 50_000), speechPieces(50_000, voiced, rate = 1_000))
    }

    @Test fun aPauselessRecordingCutsAtItsWindowEdge() {
        // Half a minute of unbroken speech: no pause to cut at, the piece runs its whole window.
        assertEquals(listOf(0 until 30_000, 30_000 until 60_000, 60_000 until 70_000),
            speechPieces(70_000, blocks(0 until 70_000), rate = 1_000))
    }

    @Test fun aShortWindowRunsWholeAndNothingFollowsTheLastWord() {
        // Under half a minute in all: one piece, whatever pauses sit inside it.
        val voiced = blocks(0 until 1_000, 2_000 until 3_000, 4_000 until 5_000)
        assertEquals(listOf(0 until 5_000), speechPieces(9_000, voiced, rate = 1_000))
        // No voice, or nothing recorded: no piece.
        assertTrue(speechPieces(9_000, emptyList(), rate = 1_000).isEmpty())
        assertTrue(speechPieces(0, blocks(0 until 1_000), rate = 1_000).isEmpty())
    }

    @Test fun thePiecesJoinWithTheSpacesBetweenThem() {
        assertEquals("скажи Ночь вслух", joinedSpeech(listOf("скажи", "Ночь", "вслух")))
        // A closing mark takes no space before it; a piece's own line break is kept as it breaks.
        assertEquals("One. two words", joinedSpeech(listOf("One.", "two words")))
        assertEquals("para\nnext line", joinedSpeech(listOf("para", "\nnext line")))
        assertEquals("say «Night» out", joinedSpeech(listOf("say «Night»", "out")))
        // Whitespace either side collapses to the one separator, and empties go nowhere.
        assertEquals("one two", joinedSpeech(listOf("one", "  two")))
        assertEquals("one two", joinedSpeech(listOf("one ", "two")))
        assertEquals("one", joinedSpeech(listOf("", "one", " ")))
        assertEquals("", joinedSpeech(listOf("", " ")))
    }
}
