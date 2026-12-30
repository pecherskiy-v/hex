package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Keyboard › Top row › Suggestions on their own line, decided without a view: when the strip has the line
 * ([suggestionsOwnLine]), and what the engine does with it ([KeyboardTools.nextWordsYield]). */
class SuggestionsOwnLineTest {
    private fun line(setting: Boolean = true, tools: Boolean = true, words: Boolean = true, landscape: Boolean = false, compact: Boolean = false) =
        suggestionsOwnLine(setting, tools, words, landscape, compact)

    @Test fun theLineComesWithTheSettingInAFieldThatMaySuggest() {
        assertTrue(line())
        assertFalse(line(words = false))
    }

    @Test fun nothingOfTheLineWithTheSettingOff() = assertFalse(line(setting = false))

    @Test fun nothingOfTheLineWithKeyboardToolsOff() {
        // The line is what keeps the tools in sight while a word is typed: with none, the one line is as it was.
        assertFalse(line(tools = false))
    }

    @Test fun nothingOfTheLineInAFieldWithoutSuggestions() {
        // Word suggestions off, or a password, email or address field: nothing would ever stand in the line.
        assertFalse(line(words = false))
    }

    @Test fun nothingOfTheLineTurnedOrWithoutKeys() {
        assertFalse(line(landscape = true))
        assertFalse(line(compact = true))
        assertFalse(line(landscape = true, compact = true))
    }

    @Test fun theNextWordsNeverGiveWayToTheToolsOnTheirOwnLine() {
        // An empty field with Keyboard tools on, a sentence's end with the lab on: the one line goes to the tools.
        assertTrue(KeyboardTools.nextWordsYield(ownLine = false, tools = true, between = false, before = "") { "" })
        assertTrue(KeyboardTools.nextWordsYield(ownLine = false, tools = false, between = true, before = "Really? ") { null })
        // On their own line the next words show, and the text after the cursor is never read for it.
        var asked = 0
        assertFalse(KeyboardTools.nextWordsYield(ownLine = true, tools = true, between = true, before = "") { asked++; "" })
        assertEquals(0, asked)
        assertFalse(KeyboardTools.nextWordsYield(ownLine = true, tools = true, between = true, before = "Really? ") { null })
    }

    @Test fun theKeyboardGrowsByTheLinesHeightOnly() {
        // The line's own height, in dp, as the strip adds it.
        assertEquals(40f, KeyboardMetrics.SUGGEST_ROW)
        assertTrue(KeyboardMetrics.SUGGEST_ROW <= 40f)
    }
}
