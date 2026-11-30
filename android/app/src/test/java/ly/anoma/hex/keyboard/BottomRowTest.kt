package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bottom row's cells: whatever Settings leaves in the row (the emoji key in it or in the strip, the
 * language key there or not, on the letters and the symbol pages alike), every key keeps its own cell —
 * the row's ten cells fill with no two keys over one another and no hole between them. */
class BottomRowTest {
    /** The row's keys over the combinations Settings and the pages make: Emoji key in the layout, in the
     * strip or in both (the symbol pages keep the key as their 1234 switch), and Russian layout's language
     * key on or off. */
    private val combos = setOf(false to false, true to false, false to true, true to true)

    @Test fun theRowIsItsTenCellsEveryTime() {
        for ((emoji, language) in combos) {
            val spans = BottomRow.spans(emoji, language)
            assertEquals(10f, spans.sumOf { it.second.toDouble() }.toFloat(), 0f)
            assertEquals(10f, spans.last().first + spans.last().second, 0f)
        }
    }

    @Test fun theKeysEachKeepTheirOwnCell() {
        for ((emoji, language) in combos) {
            val spans = BottomRow.spans(emoji, language)
            assertEquals(0f, spans.first().first, 0f)
            // The row is one run of cells: each key starts where the last one ends, so none sits over
            // another and none leaves a hole before the next.
            spans.zipWithNext().forEach { (before, after) -> assertEquals(before.first + before.second, after.first, 0f) }
        }
    }

    @Test fun theEmojiKeyAndTheLanguageKeyEachTakeTheirOwnCell() {
        // The row once laid the language key over the emoji key's old cell on the symbol pages and left
        // space a hole before it: "1234" and "EN" shared a cell.
        val spans = BottomRow.spans(emoji = true, language = true)
        assertEquals(3.5f, spans[3].first, 0f) // The language key after mode, comma and the emoji key.
        assertEquals(4.5f, spans[4].first, 0f) // Space right after it, no hole between.
        assertEquals(BottomRow.space(emoji = true, language = true), spans[4].second, 0f)
    }

    @Test fun spaceGivesTheEmojiCellToTheLanguageKeyNotToTheHole() {
        assertEquals(4f, BottomRow.space(emoji = true, language = false), 0f)
        assertEquals(3f, BottomRow.space(emoji = true, language = true), 0f)
        assertEquals(5f, BottomRow.space(emoji = false, language = false), 0f)
        assertEquals(4f, BottomRow.space(emoji = false, language = true), 0f)
    }

    /** The keys the row holds for each combination: mode and comma always, the emoji key when it is in the
     * layout (or the page is a symbol one), the language key when Russian layout is on, then space, period
     * and enter. */
    private fun keys(emoji: Boolean, language: Boolean) =
        listOf("mode", "comma") + (if (emoji) listOf("emoji") else emptyList()) +
            (if (language) listOf("language") else emptyList()) + listOf("space", "period", "enter")

    @Test fun everyCombinationOfEmojiPlaceRussianLayoutAndPageHasItsOwnCells() {
        for (place in EmojiKeyPlace.entries) for (russian in listOf(true, false))
            for (symbols in listOf(true, false)) {
                val emoji = place.inLayout || symbols
                val row = keys(emoji, russian)
                val spans = BottomRow.spans(emoji, russian)
                assertEquals(row.size, spans.size)
                assertTrue("the row fills its cells", spans.sumOf { it.second.toDouble() } == 10.0)
            }
    }
}
