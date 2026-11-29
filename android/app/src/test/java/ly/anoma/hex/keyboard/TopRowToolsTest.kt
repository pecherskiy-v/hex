package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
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
}
