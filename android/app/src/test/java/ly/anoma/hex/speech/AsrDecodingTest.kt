package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class AsrVocabTest {
    @Test
    fun parsesTokensIdsAndTheBlank() {
        val vocab = AsrVocab("<unk> 0\n<|nospeech|> 1\n▁hello 2\n▁world 3\nа 4\n<blk> 5\n")
        assertEquals(listOf("<unk>", "<|nospeech|>", " hello", " world", "а", "<blk>"), vocab.tokens)
        assertEquals(5, vocab.blank)
    }

    @Test
    fun crlfAndMissingTrailingNewlineReadTheSame() {
        val lf = AsrVocab("▁a 0\n<blk> 1")
        val crlf = AsrVocab("▁a 0\r\n<blk> 1\r\n")
        assertEquals(lf.tokens, crlf.tokens)
        assertEquals(lf.blank, crlf.blank)
    }

    @Test(expected = IllegalArgumentException::class)
    fun withoutABlankItRefusesTheVocabulary() {
        AsrVocab("▁a 0\n▁b 1\n")
    }
}

class AsrTextTest {
    @Test
    fun sentencePiecesSpacesAreTheSpaces() {
        assertEquals("привет мир", asrText(listOf(" при", "вет", " ", "мир")))
    }

    @Test
    fun aLeadingSpaceGoes() {
        assertEquals("hello", asrText(listOf(" ", "hello")))
    }

    @Test
    fun aWhitespaceRunCollapsesToOneSpace() {
        assertEquals("a b", asrText(listOf("a", " ", " ", "b")))
    }

    @Test
    fun aSpaceBeforePunctuationGoes() {
        assertEquals("hello, world", asrText(listOf("hello", " ,", " world")))
    }

    @Test
    fun aSpaceBetweenTwoPunctuationMarksGoesToo() {
        assertEquals("..", asrText(listOf(".", " ", ".")))
    }

    @Test
    fun aCyrillicWordStillCountsAsAWord() {
        assertEquals("мир идёт", asrText(listOf(" мир", " ", " идёт")))
    }

    @Test
    fun anEmptyTokenStreamStaysEmpty() {
        assertEquals("", asrText(emptyList()))
    }
}

class CtcTokensTest {
    /** Frames of [best] tokens (the blank is 9); the collapse of onnx-asr's mask-and-diff. */
    private fun tokens(vararg best: Int): IntArray {
        val size = 10
        val logits = FloatArray(best.size * size)
        best.forEachIndexed { frame, token -> logits[frame * size + token] = 1f }
        return ctcTokens(logits, best.size, size, 9)
    }

    @Test
    fun repeatsCollapse() {
        assertEquals(listOf(0).toList(), tokens(0, 0, 0).toList())
    }

    @Test
    fun aBlankSeparatesARepeat() {
        assertEquals(listOf(0, 0).toList(), tokens(0, 9, 0).toList())
    }

    @Test
    fun blanksGo() {
        assertEquals(listOf(0, 1).toList(), tokens(0, 9, 9, 1).toList())
    }

    @Test
    fun framesPastTheLengthAreMasked() {
        val size = 10
        val logits = FloatArray(4 * size)
        intArrayOf(0, 9, 1, 0).forEachIndexed { frame, token -> logits[frame * size + token] = 1f }
        // Four frames of tokens, but the encoder said two: only the first counts, the rest never emitted.
        assertEquals(listOf(0).toList(), ctcTokens(logits, 2, size, 9).toList())
    }
}

class TdtGreedyTest {
    private val blank = 2
    private val size = 3

    /** A decoder_joint output for one frame: [token scores…, duration scores…]. */
    private fun logits(token: Int, duration: Int) = FloatArray(size + 5).also {
        it[token] = 1f
        it[size + duration] = 1f
    }

    @Test
    fun tokensAndDurationsAdvanceTheFramesTheyStandFor() {
        // Frame 0 emits token 0 over duration 1; frame 1 emits token 1 over duration 2 (frame 2 skipped).
        val calls = mutableListOf<Int>()
        val ids = tdtGreedy(3, blank, 10, size) { frame -> calls.add(frame); logits(if (frame == 0) 0 else 1, if (frame == 0) 1 else 2) }
        assertEquals(listOf(0, 1).toList(), ids.toList())
        assertEquals(listOf(0, 1), calls)
    }

    @Test
    fun aBlankPassesOneFrameEmittingNothing() {
        val ids = tdtGreedy(2, blank, 10, size) { logits(blank, 0) }
        assertEquals(0, ids.size)
    }

    @Test
    fun durationZeroEmitsSeveralTokensOnOneFrameThenPasses() {
        var step = 0
        val ids = tdtGreedy(1, blank, 3, size) {
            // Two tokens with duration 0 (both on frame 0), then a blank with duration 0 ends the frame.
            val token = when (step) { 0 -> 0; 1 -> 1; else -> blank }
            step++
            logits(token, 0)
        }
        assertEquals(listOf(0, 1).toList(), ids.toList())
    }

    @Test
    fun atMostMaxTokensPerStepOnOneFrame() {
        var emissions = 0
        val ids = tdtGreedy(1, blank, 2, size) { emissions++; logits(0, 0) }
        assertEquals(2, ids.size)
        // The loop leaves the frame after the second token (the max), so the decoder ran exactly twice.
        assertEquals(2, emissions)
    }
}

class AsrConfigTest {
    @Test
    fun readsTheNumbersOnnxAsrNames() {
        val config = AsrConfig("""{"model_type": "nemo-conformer-tdt", "features_size": 128, "subsampling_factor": 8}""")
        assertEquals(128, config.featuresSize)
        assertEquals(8, config.subsamplingFactor)
        assertEquals(10, config.maxTokensPerStep)
    }

    @Test
    fun anythingElseIsTheDefaults() {
        val config = AsrConfig("{}")
        assertEquals(80, config.featuresSize)
        assertEquals(8, config.subsamplingFactor)
    }
}
