package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Keyboard › Top row: the order its buttons are kept in, which of them are hidden, how a drag
 * rearranges the list, and how an older install's arrows and alignment are carried into the pairs and the
 * empty place they became. */
class TopRowToolsTest {
    private val rest = listOf(StripTool.Paste, StripTool.Clipboard, StripTool.Settings, StripTool.Undo,
        StripTool.ArrowsSide, StripTool.ArrowsUpDown, StripTool.Gap)

    @Test fun nothingSavedIsTheKeysOwnOrderWithTheArrowsLast() {
        assertEquals(StripTool.entries.toList(), TopRowTools.order(null))
    }

    @Test fun aSavedOrderReadsBackThroughItsKeptForm() {
        val moved = listOf(StripTool.Settings, StripTool.Emoji, StripTool.ArrowsSide, StripTool.Paste,
            StripTool.Clipboard, StripTool.Undo, StripTool.ArrowsUpDown)
        assertEquals(moved + StripTool.Gap + StripTool.Translate, TopRowTools.order(TopRowTools.kept(moved)))
    }

    @Test fun namesTheListDoesNotKnowAreDropped() {
        assertEquals(StripTool.entries.toList(), TopRowTools.order("emoji,paste,keyboard,clipboard,settings,undo,left,right,up,down,nope"))
    }

    @Test fun aNameTwiceInTheListShowsOnce() {
        assertEquals(StripTool.entries.toList(), TopRowTools.order("emoji,emoji,paste,clipboard,settings,undo,arrowsSide,arrowsUpDown,gap"))
    }

    @Test fun aButtonAModelListLacksIsAppendedAtTheEnd() {
        assertEquals(listOf(StripTool.Emoji, StripTool.Paste) + StripTool.entries.drop(2),
            TopRowTools.order("emoji,paste"))
    }

    @Test fun theArrowsAndTheEmptyPlaceAreHiddenUntilShown() {
        assertEquals(setOf(StripTool.ArrowsSide, StripTool.ArrowsUpDown, StripTool.Gap), TopRowTools.hidden(null))
    }

    @Test fun hiddenButtonsReadBackThroughTheirKeptForm() {
        val shown = setOf(StripTool.ArrowsSide, StripTool.Undo)
        assertEquals(shown, TopRowTools.hidden(TopRowTools.kept(shown)))
    }

    @Test fun everyButtonHiddenIsAnEmptyListKept() {
        assertEquals(emptySet<StripTool>(), TopRowTools.hidden(TopRowTools.kept(emptySet())))
    }

    @Test fun aDragPassesARowByTradingPlacesWithIt() {
        val order = listOf(StripTool.Emoji, StripTool.Paste, StripTool.Settings, StripTool.Undo)
        // Passing the row below, each takes the other's place.
        assertEquals(listOf(StripTool.Paste, StripTool.Emoji, StripTool.Settings, StripTool.Undo),
            TopRowTools.moved(order, StripTool.Emoji, StripTool.Paste))
        // Dragged up, the same the other way round.
        assertEquals(listOf(StripTool.Emoji, StripTool.Settings, StripTool.Paste, StripTool.Undo),
            TopRowTools.moved(order, StripTool.Settings, StripTool.Paste))
        // Two rows down is two passes.
        assertEquals(listOf(StripTool.Paste, StripTool.Settings, StripTool.Emoji, StripTool.Undo),
            TopRowTools.moved(TopRowTools.moved(order, StripTool.Emoji, StripTool.Paste), StripTool.Emoji, StripTool.Settings))
    }

    @Test fun aRowDroppedOnItselfOrNothingMovesNothing() {
        val order = listOf(StripTool.Emoji, StripTool.Paste, StripTool.Settings)
        assertEquals(order, TopRowTools.moved(order, StripTool.Emoji, StripTool.Emoji))
        assertEquals(order, TopRowTools.moved(order, StripTool.Gap, StripTool.Emoji))
    }

    @Test fun theStripShowsTheOrderItsScreenKeepsLessItsHiddenButtons() {
        val order = listOf(StripTool.Clipboard, StripTool.Emoji, StripTool.Gap, StripTool.Undo)
        val hidden = setOf(StripTool.Emoji)
        assertEquals(listOf(StripTool.Clipboard, StripTool.Gap, StripTool.Undo), order.filter { it !in hidden })
    }

    @Test fun anOlderSaveCarriesItsArrowsIntoThePairsAtTheirFirstButtonSPlace() {
        val carried = TopRowTools.carried("emoji,undo,left,paste,up", "left,up,down", right = false)!!
        assertEquals(listOf(StripTool.Emoji, StripTool.Undo, StripTool.ArrowsSide, StripTool.Paste,
            StripTool.ArrowsUpDown, StripTool.Clipboard, StripTool.Settings, StripTool.Translate, StripTool.Gap), carried.order)
        // Left was hidden but right shown, so the pair shows; up and down both hidden, so theirs doesn't.
        assertEquals(setOf(StripTool.ArrowsUpDown), carried.hidden)
    }

    @Test fun theOlderAlignmentBecomesTheEmptyPlace() {
        // Right: the place at the row's head, everything after it pushed to its end — and shown.
        val right = TopRowTools.carried("emoji,paste", null, right = true)!!
        assertEquals(listOf(StripTool.Gap, StripTool.Emoji, StripTool.Paste, StripTool.Clipboard,
            StripTool.Settings, StripTool.Undo, StripTool.ArrowsSide, StripTool.ArrowsUpDown, StripTool.Translate), right.order)
        assertEquals(setOf(StripTool.ArrowsSide, StripTool.ArrowsUpDown), right.hidden)
        // Left: the place at the row's end, shown the same.
        val left = TopRowTools.carried("emoji,paste", "left,right,up,down", right = false)!!
        assertEquals(left.order.last(), StripTool.Gap)
        assertEquals(setOf(StripTool.ArrowsSide, StripTool.ArrowsUpDown), left.hidden)
        // Never touched: the place waits at the end, hidden with the arrows.
        val untouched = TopRowTools.carried(null, null, right = null)
        assertEquals(null, untouched)
    }

    @Test fun aSaveAlreadyInItsOwnNamesCarriesThroughUnchanged() {
        val again = TopRowTools.carried("gap,emoji,paste", "arrowsSide,gap", right = true)!!
        assertEquals(listOf(StripTool.Gap, StripTool.Emoji, StripTool.Paste) +
            listOf(StripTool.Clipboard, StripTool.Settings, StripTool.Undo, StripTool.ArrowsSide, StripTool.ArrowsUpDown, StripTool.Translate), again.order)
        assertEquals(setOf(StripTool.ArrowsSide, StripTool.Gap), again.hidden)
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
