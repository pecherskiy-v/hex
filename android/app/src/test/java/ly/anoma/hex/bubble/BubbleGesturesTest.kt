package ly.anoma.hex.bubble

import ly.anoma.hex.bubble.BubbleGesture.DoubleTap
import ly.anoma.hex.bubble.BubbleGesture.DragEnd
import ly.anoma.hex.bubble.BubbleGesture.DragStart
import ly.anoma.hex.bubble.BubbleGesture.DragTo
import ly.anoma.hex.bubble.BubbleGesture.LongPress
import ly.anoma.hex.bubble.BubbleGesture.Tap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The button's touch: what the finger did, told with the times it did it in, and what waits to be told when. */
class BubbleGesturesTest {
    private val g = BubbleGestures(slop = 8f)

    @Test fun aFingerThatStaysAndLetsGoIsATapOnceNoSecondComes() {
        assertTrue(g.down(10f, 10f, 0L).isEmpty())
        assertTrue(g.move(14f, 13f).isEmpty())
        assertEquals(500L, g.due())
        assertTrue(g.up(80L).isEmpty())
        // The tap waits the double-tap window for a second one.
        assertEquals(380L, g.due())
        assertTrue(g.fire(379L).isEmpty())
        assertEquals(listOf(Tap), g.fire(380L))
        assertNull(g.due())
        assertTrue(g.fire(1_000L).isEmpty())
    }

    @Test fun aSecondTapWithinTheWindowIsADoubleTapAndTheFirstIsNeverToldAlone() {
        g.down(10f, 10f, 0L); g.up(80L)
        assertTrue(g.fire(300L).isEmpty())
        g.down(12f, 11f, 200L)
        assertEquals(listOf(DoubleTap), g.up(260L))
        assertNull(g.due())
        assertTrue(g.fire(5_000L).isEmpty())
    }

    @Test fun aTapLongAfterTheFirstIsItsOwnTap() {
        g.down(0f, 0f, 0L); g.up(50L)
        assertEquals(listOf(Tap), g.fire(350L))
        g.down(0f, 0f, 10_000L); g.up(10_050L)
        assertEquals(listOf(Tap), g.fire(10_350L))
        assertNull(g.due())
    }

    @Test fun twoSlowTapsAreTwoTaps() {
        g.down(0f, 0f, 0L); g.up(50L)
        // The second finger comes down before the first tap's window is over, and lets go after it: no double.
        g.down(0f, 0f, 200L)
        assertEquals(350L, g.due())
        assertEquals(listOf(Tap), g.fire(350L))
        assertEquals(700L, g.due())
        assertTrue(g.up(400L).isEmpty())
        assertEquals(listOf(Tap), g.fire(700L))
    }

    @Test fun aFingerThatStaysDownIsALongPressAndItsGoingUpIsNothing() {
        g.down(0f, 0f, 0L)
        assertTrue(g.move(3f, 3f).isEmpty())
        assertEquals(500L, g.due())
        assertEquals(listOf(LongPress), g.fire(500L))
        assertNull(g.due())
        assertTrue(g.up(900L).isEmpty())
        assertNull(g.due())
        assertTrue(g.fire(5_000L).isEmpty())
    }

    @Test fun aFingerThatLeavesTheSlopDragsAndIsNeitherATapNorAHold() {
        g.down(100f, 100f, 0L)
        assertTrue(g.move(104f, 103f).isEmpty())
        // The drag counts from where it began, so the button doesn't jump by the slop.
        assertEquals(listOf(DragStart, DragTo(0f, 0f)), g.move(120f, 110f))
        assertEquals(listOf(DragTo(20f, 20f)), g.move(140f, 130f))
        assertNull(g.due())
        assertEquals(listOf(DragEnd), g.up(500L))
        assertNull(g.due())
        assertTrue(g.fire(5_000L).isEmpty())
    }

    @Test fun aWaitWhoseTimeCameIsToldBeforeTheNextTouchIsRead() {
        // The post was late and the finger is already going up 800 ms later: it was a long press, and no tap.
        g.down(0f, 0f, 0L)
        assertEquals(listOf(LongPress), g.up(800L))
        assertNull(g.due())
        // And a tap still waiting is told before a new touch begins.
        g.down(0f, 0f, 10_000L); g.up(10_050L)
        assertEquals(listOf(Tap), g.down(0f, 0f, 10_900L))
        assertEquals(11_400L, g.due())
    }

    @Test fun aCancelEndsADragAndForgetsATap() {
        g.down(0f, 0f, 0L); g.move(20f, 0f)
        assertEquals(listOf(DragEnd), g.cancel())
        assertTrue(g.up(10L).isEmpty())
        assertNull(g.due())
        g.down(0f, 0f, 0L); g.up(10L)
        assertTrue(g.cancel().isEmpty())
        assertNull(g.due())
        assertTrue(g.fire(1_000L).isEmpty())
    }
}
