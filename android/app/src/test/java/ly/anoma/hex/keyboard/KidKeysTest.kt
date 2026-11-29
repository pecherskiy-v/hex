package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Оформление › Kids' style's own logic: the figures and colours the keys take in turn, the pressed
 * shadow, the bigger letters and the star's shape. */
class KidKeysTest {
    @Test fun stylesResolveFromTheirOwnKeys() {
        assertEquals(KidStyle.Off, KidStyle.of(null))
        assertEquals(KidStyle.Off, KidStyle.of("triangle"))
        KidStyle.entries.forEach { assertEquals(it, KidStyle.of(it.key)) }
    }

    @Test fun aChosenFigureIsEveryKeysAndAlternatingWalksTheFour() {
        KidStyle.entries.filter { it != KidStyle.Off && it != KidStyle.Alternate }.forEach { style ->
            val own = KidFigure.entries.first { it.name.equals(style.key, ignoreCase = true) }
            assertEquals(own, KidKeys.figure(0, style))
            assertEquals(own, KidKeys.figure(41, style))
        }
        assertEquals(KidFigure.Circle, KidKeys.figure(0, KidStyle.Off))
        assertEquals(KidFigure.Circle, KidKeys.figure(0, KidStyle.Alternate))
        assertEquals(KidFigure.Cloud, KidKeys.figure(1, KidStyle.Alternate))
        assertEquals(KidFigure.Star, KidKeys.figure(2, KidStyle.Alternate))
        assertEquals(KidFigure.Heart, KidKeys.figure(3, KidStyle.Alternate))
        assertEquals(KidFigure.Circle, KidKeys.figure(4, KidStyle.Alternate))
        // Negative counts (none are built, but a turn never crashes).
        assertEquals(KidKeys.figure(1, KidStyle.Alternate), KidKeys.figure(-3, KidStyle.Alternate))
    }

    @Test fun neighboursNeverShareAColour() {
        for (at in 0 until KidKeys.palette.size * 3) assertEquals(KidKeys.color(at), KidKeys.color(at + KidKeys.palette.size))
        for (at in 0 until KidKeys.palette.size - 1) assertTrue(KidKeys.color(at).toString(), KidKeys.color(at) != KidKeys.color(at + 1))
        // Opaque and bright: white letters on every colour keep 3:1 or more.
        KidKeys.palette.indices.forEach { at ->
            val c = KidKeys.color(at)
            assertEquals(0xFF, (c ushr 24) and 0xFF)
            assertTrue(KidStyle.of("circle").name, luminance(c) < 0.35)
        }
    }

    @Test fun aPressedFigureIsItsOwnColourInShadow() {
        val red = KidKeys.color(0)
        val pressed = KidKeys.pressed(red)
        assertEquals(red and 0xFF000000.toInt(), pressed and 0xFF000000.toInt())
        assertTrue((pressed ushr 16 and 0xFF) < (red ushr 16 and 0xFF))
        assertTrue((pressed ushr 8 and 0xFF) < (red ushr 8 and 0xFF))
        assertTrue((pressed and 0xFF) < (red and 0xFF))
    }

    @Test fun kidsLettersAreBiggerThanTheirOwnSize() {
        assertTrue(KidKeys.LETTER_SCALE > 1f)
    }

    @Test fun everyFigureHoldsAWholeLetterOnItsOwnScale() {
        // A letter must sit inside its figure, not over its edge: each scale is sane, the circle takes the
        // full up-sized letter, and the shapes whose edges close in take a smaller one.
        KidFigure.entries.forEach { figure ->
            val scale = KidKeys.letterScale(figure)
            assertTrue("$figure", scale in 0.5f..1f)
            if (figure == KidFigure.Circle) assertEquals(1f, scale) else assertTrue("$figure", scale < 1f)
        }
        // Off, there is no figure to fit: the scale touches nothing.
        assertEquals(1f, KidKeys.letterScale(KidKeys.figure(0, KidStyle.Off)))
    }

    @Test fun aStarPointsUpAndStaysInsideItsReach() {
        val points = KidKeys.starPoints(10f)
        assertEquals(20, points.size)
        // The first point is the tip, straight up.
        assertEquals(0f, points[0], 0.0001f)
        assertEquals(10f, points[1], 0.0001f)
        // Plump between the tips: a star's inner radius about half its reach, or a letter drawn over it
        // spills out between the arms.
        val inner = Math.hypot(points[2].toDouble(), points[3].toDouble())
        assertTrue(inner.toString(), inner in 5.0..6.0)
        // Every point sits within the outer reach, tips on it and the rest inside.
        for (i in 0 until 10) {
            val x = points[i * 2]; val y = points[i * 2 + 1]
            assertTrue(Math.hypot(x.toDouble(), y.toDouble()) <= 10.0001)
            if (i % 2 == 0) assertEquals(10.0, Math.hypot(x.toDouble(), y.toDouble()), 0.0001)
            else assertTrue(Math.hypot(x.toDouble(), y.toDouble()) < 10.0)
        }
        // Five tips, spread evenly: each two tenths of a turn past the last (atan2 wraps past pi).
        for (tip in 0 until 5) {
            val angle = Math.atan2(points[(tip * 2) * 2 + 1].toDouble(), points[(tip * 2) * 2].toDouble())
            val want = Math.PI / 2 + tip * 2 * Math.PI / 5
            val wrapped = (((angle - want + Math.PI) % (2 * Math.PI) + 2 * Math.PI) % (2 * Math.PI)) - Math.PI
            assertEquals(0.0, wrapped, 0.0001)
        }
    }

    /** A colour's relative luminance, as KeyboardTheme works it out for boards. */
    private fun luminance(c: Int): Double {
        fun channel(v: Int): Double { val f = v / 255.0; return if (f <= 0.03928) f / 12.92 else Math.pow((f + 0.055) / 1.055, 2.4) }
        return 0.2126 * channel(c ushr 16 and 0xFF) + 0.7152 * channel(c ushr 8 and 0xFF) + 0.0722 * channel(c and 0xFF)
    }
}
