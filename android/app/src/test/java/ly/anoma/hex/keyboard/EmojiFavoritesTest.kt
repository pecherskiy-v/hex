package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The emoji panel's favourites' own shaping: the list the preference keeps, the hold's toggle and the
 * one-line limit (EmojiFavorites' companion — the class itself wraps the preference). */
class EmojiFavoritesTest {
    @Test fun thePreferenceSplitsDropsAndUniquifies() {
        assertTrue(EmojiFavorites.parse(null).isEmpty())
        assertTrue(EmojiFavorites.parse("").isEmpty())
        assertEquals(listOf("😀"), EmojiFavorites.parse("😀"))
        assertEquals(listOf("😀", "😁"), EmojiFavorites.parse("😀,😁"))
        // Empty pieces — a trailing comma, say — never become favourites.
        assertEquals(listOf("😀", "😁"), EmojiFavorites.parse("😀,😁,"))
        assertEquals(listOf("😀", "😁"), EmojiFavorites.parse("😀,,😁"))
        // A double (the preference written twice, say) is kept once.
        assertEquals(listOf("😀", "😁"), EmojiFavorites.parse("😀,😁,😀"))
    }

    @Test fun joinPutsBackWhatParseReads() {
        assertEquals("😀,😁", EmojiFavorites.join(listOf("😀", "😁")))
        listOf(null, "", "😀", "😀,😁,😀", ",,😀,,", "😀,😁,😂,🤣,😅").forEach { joined ->
            val once = EmojiFavorites.parse(joined)
            assertEquals(once, EmojiFavorites.parse(EmojiFavorites.join(once)))
        }
    }

    @Test fun aHoldPutsTheEmojiFirstAndAHoldThereTakesItOut() {
        val row = listOf("😀", "😁")
        assertEquals(listOf("😂", "😀", "😁"), EmojiFavorites.toggled(row, "😂"))
        assertEquals(listOf("😀"), EmojiFavorites.toggled(row, "😁"))
        // Toggled twice, the row is what it was.
        assertEquals(row, EmojiFavorites.toggled(EmojiFavorites.toggled(row, "😂"), "😂"))
    }

    @Test fun theRowHoldsOneLineOfThem() {
        val full = (0 until EmojiFavorites.LIMIT).map { "e$it" }
        // Full already: the newest comes first and the oldest falls off the end.
        assertEquals(listOf("new") + full.dropLast(1), EmojiFavorites.toggled(full, "new"))
        // One short of full: the newest comes first and the rest stay.
        assertEquals(listOf("new") + full.dropLast(1), EmojiFavorites.toggled(full.dropLast(1), "new"))
        // Taking one out of a full row leaves room for it again, back at the head.
        val oneOut = EmojiFavorites.toggled(full, "e${EmojiFavorites.LIMIT - 2}")
        assertEquals(full.filter { it != "e${EmojiFavorites.LIMIT - 2}" }, oneOut)
        assertEquals(listOf("e${EmojiFavorites.LIMIT - 2}") + oneOut, EmojiFavorites.toggled(oneOut, "e${EmojiFavorites.LIMIT - 2}"))
    }

    @Test fun theLineIsWhatThePanelHasRoomFor() {
        assertEquals(24, EmojiFavorites.LIMIT)
    }
}
