package ly.anoma.hex.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the button sits: against one edge, whole on the screen, its height kept in proportion on another screen. */
class BubbleGeometryTest {
    @Test fun snapsToTheNearerEdge() {
        assertEquals(0, BubbleGeometry.snap(10, 72, 1080))
        assertEquals(0, BubbleGeometry.snap(500, 72, 1080))
        assertEquals(1008, BubbleGeometry.snap(505, 72, 1080))
        assertEquals(1008, BubbleGeometry.snap(1_000, 72, 1080))
    }

    @Test fun onTheRightOnlyWhenFlushRightAndNotAlsoFlushLeft() {
        assertTrue(BubbleGeometry.right(1008, 72, 1080))
        assertFalse(BubbleGeometry.right(0, 72, 1080))
        assertFalse(BubbleGeometry.right(100, 72, 1080))
        // A button as wide as the screen is flush with both: it counts as the left one.
        assertFalse(BubbleGeometry.right(0, 1080, 1080))
    }

    @Test fun keptWholeOnTheScreen() {
        assertEquals(0, BubbleGeometry.keepY(-50, 72, 1920))
        assertEquals(1_000, BubbleGeometry.keepY(1_000, 72, 1920))
        assertEquals(1_848, BubbleGeometry.keepY(5_000, 72, 1920))
        assertEquals(0, BubbleGeometry.keepY(500, 2000, 1920))
    }

    @Test fun lettingGoOverTheZoneIsWithinItsGenerousCircle() {
        // The zone's centre is the bottom centre of the screen, a margin above the edge.
        assertEquals(540f to 1_792f, BubbleGeometry.zoneCentre(1080, 1920, 128f))
        assertEquals(0f, BubbleGeometry.zoneCentre(1080, 64, 128f).second)
        assertTrue(BubbleGeometry.overZone(540f, 1_792f, 540f, 1_792f, 48f))
        assertTrue(BubbleGeometry.overZone(580f, 1_792f, 540f, 1_792f, 48f))
        assertTrue(BubbleGeometry.overZone(540f, 1_760f, 540f, 1_792f, 48f))
        // A little past the circle is past it.
        assertFalse(BubbleGeometry.overZone(600f, 1_792f, 540f, 1_792f, 48f))
        assertFalse(BubbleGeometry.overZone(540f, 1_700f, 540f, 1_792f, 48f))
    }

    @Test fun theHeightKeepsItsProportionOnAnotherScreen() {
        val part = BubbleGeometry.part(924, 72, 1920)
        assertEquals(500, part)
        assertEquals(444, BubbleGeometry.y(part, 72, 960))
        // And back on the screen it came from: the very height.
        assertEquals(924, BubbleGeometry.y(part, 72, 1920))
        assertEquals(1_848, BubbleGeometry.y(BubbleGeometry.WHOLE, 72, 1920))
        assertEquals(1000, BubbleGeometry.part(5_000, 72, 1920))
        assertEquals(0, BubbleGeometry.part(10, 72, 72))
        assertEquals(0, BubbleGeometry.y(1000, 72, 72))
    }
}
