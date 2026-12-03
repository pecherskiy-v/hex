package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Test

/** The cores a whisper.cpp decode's pool is kept on, from the kernel's cpu_capacity ratings: a bit per core at
 * least half as strong as the strongest, none when the rule can't tell the cores apart or a rating is missing. */
class SpeechThreadsTest {
    @Test fun twoOfEightAreFast() {
        // A Snapdragon 695: two big cores at 1708, six little ones at 588 — the little ones are under half the
        // strongest, so the pool keeps to cores 6 and 7.
        assertEquals((1L shl 6) or (1L shl 7), fastCoreMask(listOf(588, 588, 588, 588, 588, 588, 1708, 1708)))
    }

    @Test fun everyCoreCountingAsFastMeansNoRestriction() {
        // An 8 Elite: every core at least half the strongest, so the rule can't tell them apart.
        assertEquals(0L, fastCoreMask(listOf(1024, 2048, 2048, 2048)))
        // A little core within half of the biggest is fast too: nothing to leave out.
        assertEquals(0L, fastCoreMask(listOf(1800, 900, 900, 900, 900, 1800)))
    }

    @Test fun anUnratedCoreOrNoRatingsLeaveThePoolAnywhere() {
        assertEquals(0L, fastCoreMask(listOf(1024, 1024, null, 2048)))
        assertEquals(0L, fastCoreMask(listOf(null, null)))
        assertEquals(0L, fastCoreMask(emptyList()))
    }

    @Test fun aZeroRatingIsNoCore() {
        assertEquals(0L, fastCoreMask(listOf(0, 0)))
        // One rated core among zeros: the pool keeps to it.
        assertEquals(0b100L, fastCoreMask(listOf(0, 0, 100)))
    }

    @Test fun theBitSitsOnTheCoresOwnNumber() {
        // Cores 0 and 5 fast of six, the rest under half the strongest: bits 0 and 5.
        assertEquals((1L or (1L shl 5)), fastCoreMask(listOf(1800, 800, 800, 800, 800, 1800)))
    }

    @Test fun moreCoresThanCanBeNamedLeaveItAnywhere() {
        assertEquals(0L, fastCoreMask(List(65) { 1000 }))
    }
}
