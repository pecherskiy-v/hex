package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Keyboard › Top row: the order its buttons are kept in, which of them are hidden, and how a
 * button moves in the list. */
class TopRowToolsTest {
    @Test fun nothingSavedIsTheKeysOwnOrderWithTheArrowsLast() {
        assertEquals(StripTool.entries.toList(), TopRowTools.order(null))
    }

    @Test fun aSavedOrderReadsBackThroughItsKeptForm() {
        val moved = listOf(StripTool.Settings, StripTool.Emoji, StripTool.Left, StripTool.Paste, StripTool.Clipboard,
            StripTool.Undo, StripTool.Right, StripTool.Up, StripTool.Down)
        assertEquals(moved, TopRowTools.order(TopRowTools.kept(moved)))
    }

    @Test fun namesTheListDoesNotKnowAreDropped() {
        assertEquals(StripTool.entries.toList(), TopRowTools.order("emoji,paste,keyboard,clipboard,settings,undo,left,right,up,down,nope"))
    }

    @Test fun aNameTwiceInTheListShowsOnce() {
        assertEquals(StripTool.entries.toList(), TopRowTools.order("emoji,emoji,paste,clipboard,settings,undo,left,right,up,down"))
    }

    @Test fun aButtonAModelListLacksIsAppendedAtTheEnd() {
        assertEquals(listOf(StripTool.Emoji, StripTool.Paste) + StripTool.entries.drop(2),
            TopRowTools.order("emoji,paste"))
    }

    @Test fun theArrowsAreHiddenUntilShown() {
        assertEquals(setOf(StripTool.Left, StripTool.Right, StripTool.Up, StripTool.Down), TopRowTools.hidden(null))
    }

    @Test fun hiddenButtonsReadBackThroughTheirKeptForm() {
        val shown = setOf(StripTool.Left, StripTool.Undo)
        assertEquals(shown, TopRowTools.hidden(TopRowTools.kept(shown)))
    }

    @Test fun everyButtonHiddenIsAnEmptyListKept() {
        assertEquals(emptySet<StripTool>(), TopRowTools.hidden(TopRowTools.kept(emptySet())))
    }

    @Test fun movingAButtonSwapsItWithItsNeighbour() {
        val order = listOf(StripTool.Emoji, StripTool.Paste, StripTool.Settings, StripTool.Undo)
        assertEquals(listOf(StripTool.Paste, StripTool.Emoji, StripTool.Settings, StripTool.Undo),
            TopRowTools.moved(order, StripTool.Emoji, up = false))
        assertEquals(listOf(StripTool.Emoji, StripTool.Settings, StripTool.Paste, StripTool.Undo),
            TopRowTools.moved(order, StripTool.Settings, up = true))
    }

    @Test fun aButtonAtAnEndStaysThere() {
        val order = listOf(StripTool.Emoji, StripTool.Paste, StripTool.Settings)
        assertEquals(order, TopRowTools.moved(order, StripTool.Emoji, up = true))
        assertEquals(order, TopRowTools.moved(order, StripTool.Settings, up = false))
    }

    @Test fun aButtonNoListHoldsMovesNothing() {
        val order = listOf(StripTool.Emoji, StripTool.Paste)
        assertEquals(order, TopRowTools.moved(order, StripTool.Down, up = true))
        assertEquals(order, TopRowTools.moved(order, StripTool.Down, up = false))
    }

    @Test fun theStripShowsTheOrderItsScreenKeepsLessItsHiddenButtons() {
        val order = listOf(StripTool.Clipboard, StripTool.Emoji, StripTool.Undo)
        val hidden = setOf(StripTool.Emoji)
        assertEquals(listOf(StripTool.Clipboard, StripTool.Undo), order.filter { it !in hidden })
    }

    // The fit of a line the strip measured: a button 40 dp, the menu key 100 dp with its words and
    // 40 dp as its Hex mark, as the strip asks for them in dp.
    private fun fit(buttons: Int, free: Float) = topRowFit(buttons, free, button = 40f, menuWords = 100f, menuMark = 40f)

    @Test fun noButtonsLeaveTheMenuKeysWordsItsOwn() {
        val line = fit(0, free = 50f)
        assertTrue(line.menuWords)
        assertFalse(line.scrolls)
    }

    @Test fun theButtonsKeepTheMenuKeysWordsWhileTheyFitBesideThem() {
        // Nine buttons at 40 dp beside the 100 dp key need 460 dp; with that and more, the key keeps its words.
        assertTrue(fit(9, free = 460f).menuWords)
        assertFalse(fit(9, free = 459.5f).menuWords)
        assertFalse(fit(9, free = 460f).scrolls)
        // A short row keeps its words on a narrow line too.
        assertTrue(fit(2, free = 200f).menuWords)
    }

    @Test fun theMenuKeyGivesUpItsWordsBeforeAButtonIsLost() {
        // Nine buttons and the mark fit where the words did not: no scrolling, the key shrinks only.
        val line = fit(9, free = 400f)
        assertFalse(line.menuWords)
        assertFalse(line.scrolls)
    }

    @Test fun theButtonsScrollOnlyWhileEvenTheMarkDoesNotFit() {
        // 9 × 40 + 40 = 400 exactly fits; under it, the buttons take the line and scroll.
        assertFalse(fit(9, free = 400f).scrolls)
        assertTrue(fit(9, free = 399f).scrolls)
        // While they scroll, the words are long gone.
        assertFalse(fit(9, free = 399f).menuWords)
    }

    @Test fun aNarrowLineStillShowsItsButtonsWholeByScrolling() {
        // One button beside the mark fits however narrow the words' 100 dp would make it.
        val line = fit(1, free = 60f)
        assertFalse(line.menuWords)
        assertTrue(line.scrolls)
    }

    @Test fun aMenuKeyHiddenLeavesItsWholeWidthToTheButtons() {
        // The key hidden takes no width at all: nine buttons fit where the mark alone did not.
        val hidden = topRowFit(9, free = 380f, button = 40f, menuWords = 0f, menuMark = 0f)
        assertTrue(hidden.menuWords)
        assertFalse(hidden.scrolls)
        // And ten would scroll, the line's own width the only limit left.
        assertTrue(topRowFit(10, free = 380f, button = 40f, menuWords = 0f, menuMark = 0f).scrolls)
    }
}
