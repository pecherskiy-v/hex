package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The colour pickers' own arithmetic: a colour as #RRGGBB, hue–saturation–value against
 * red-green-blue, and the colours of one's own the phone remembers. */
class OwnColorsTest {
    @Test fun aColourReadsAsSixHexDigitsOrNotAtAll() {
        assertNull(KeyDesigns.color(""))
        assertNull(KeyDesigns.color("#12345"))
        assertNull(KeyDesigns.color("#1234567"))
        assertNull(KeyDesigns.color("#HHHHHH"))
        assertNull(KeyDesigns.color("red"))
        assertNull(KeyDesigns.color("#DC262"))
        assertEquals(0xFFDC2626.toInt(), KeyDesigns.color("#DC2626"))
        // The digits read either case, and the name's own # is optional.
        assertEquals(0xFFDC2626.toInt(), KeyDesigns.color("dc2626"))
        // A colour may carry its own alpha first, kept as it comes.
        assertEquals(0x8000B3FF.toInt(), KeyDesigns.color("#8000B3FF"))
    }

    @Test fun hexWritesWhatItReads() {
        listOf(0xFFDC2626.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0x2563EB, 0x8000B3FF.toInt()).forEach { color ->
            assertEquals(color and 0xFFFFFF, KeyDesigns.color(hexOf(color))!! and 0xFFFFFF)
        }
        // Six digits, a # before them, the alpha left out of the pickers' text.
        assertEquals("#DC2626", hexOf(0xFFDC2626.toInt()))
        assertEquals("#00B3FF", hexOf(0x8000B3FF.toInt()))
    }

    @Test fun hsvKnowsTheColoursByName() {
        fun hue(color: Int) = colorToHsv(color)[0]
        // The primaries and the pairs between them, each a whole turn of sixty.
        assertEquals(0f, hue(0xFFFF0000.toInt()), 0.5f)
        assertEquals(60f, hue(0xFFFFFF00.toInt()), 0.5f)
        assertEquals(120f, hue(0xFF00FF00.toInt()), 0.5f)
        assertEquals(180f, hue(0xFF00FFFF.toInt()), 0.5f)
        assertEquals(240f, hue(0xFF0000FF.toInt()), 0.5f)
        assertEquals(300f, hue(0xFFFF00FF.toInt()), 0.5f)
        // White carries no hue and no pallor; black has nothing at all.
        val white = colorToHsv(0xFFFFFFFF.toInt())
        assertEquals(0f, white[1], 1e-4f); assertEquals(1f, white[2], 1e-4f)
        val black = colorToHsv(0xFF000000.toInt())
        assertEquals(0f, black[1], 1e-4f); assertEquals(0f, black[2], 1e-4f)
        assertEquals(0f, colorToHsv(0xFF808080.toInt())[1], 1e-4f)
    }

    @Test fun rgbKnowsTheColoursByName() {
        assertEquals(0xFFFF0000.toInt(), hsvToColor(0f, 1f, 1f))
        assertEquals(0xFFFFFF00.toInt(), hsvToColor(60f, 1f, 1f))
        assertEquals(0xFF00FF00.toInt(), hsvToColor(120f, 1f, 1f))
        assertEquals(0xFF00FFFF.toInt(), hsvToColor(180f, 1f, 1f))
        assertEquals(0xFF0000FF.toInt(), hsvToColor(240f, 1f, 1f))
        assertEquals(0xFFFF8000.toInt(), hsvToColor(30f, 1f, 1f))
        assertEquals(0xFFFFFFFF.toInt(), hsvToColor(0f, 0f, 1f))
        assertEquals(0xFF000000.toInt(), hsvToColor(0f, 1f, 0f))
        // Half pallor on red is pink; half brightness dims every channel alike; no pallor at all is grey.
        assertEquals(0xFFFF8080.toInt(), hsvToColor(0f, 0.5f, 1f))
        assertEquals(0xFF800000.toInt(), hsvToColor(0f, 1f, 0.5f))
        assertEquals(0xFF808080.toInt(), hsvToColor(0f, 0f, 128f / 255f))
        // The hue wraps at red: 360 itself is 0, and a negative turn comes round the other way.
        assertEquals(0xFFFF0000.toInt(), hsvToColor(360f, 1f, 1f))
        assertEquals(hsvToColor(0f, 1f, 1f), hsvToColor(-0f, 1f, 1f))
        assertEquals(0xFF0000FF.toInt(), hsvToColor(-120f, 1f, 1f))
        // What runs past whole is clipped whole.
        assertEquals(0xFFFF0000.toInt(), hsvToColor(0f, 1.5f, 1.5f))
    }

    @Test fun hsvAndRgbEachReturnTheOther() {
        val colours = KeyDesigns.palette.toList() + listOf(0x000000, 0xFFFFFF, 0x808080, 0x0F1E2D, 0xF3A4B7, 0x51C741, 0xFE0000)
        colours.forEach { rgb ->
            val hsv = colorToHsv(0xFF000000.toInt() or rgb)
            val back = hsvToColor(hsv[0], hsv[1], hsv[2])
            assertTrue("%06X".format(rgb), Math.abs((back ushr 16 and 0xFF) - (rgb ushr 16 and 0xFF)) <= 1 &&
                Math.abs((back ushr 8 and 0xFF) - (rgb ushr 8 and 0xFF)) <= 1 &&
                Math.abs((back and 0xFF) - (rgb and 0xFF)) <= 1)
        }
    }

    @Test fun recentColoursKeepNewestFirstWithoutDoubles() {
        val red = 0xFFDC2626.toInt()
        val teal = 0xFF0D9488.toInt()
        assertEquals(listOf(red), OwnColors.keptWith(red, emptyList()))
        assertEquals(listOf(teal, red), OwnColors.keptWith(teal, listOf(red)))
        // A colour kept again moves to the front, not twice.
        assertEquals(listOf(red, teal), OwnColors.keptWith(red, listOf(teal, red)))
        // Whatever alpha a colour carried, it is the colour that is remembered.
        assertEquals(listOf(red, teal), OwnColors.keptWith(red and 0xFFFFFF, listOf(teal, red)))
    }

    @Test fun onlyTheLastFewColoursStayRemembered() {
        val colours = (0 until OwnColors.MOST + 3).map { 0xFF000000.toInt() or (0x0A0B0C + it * 0x010101) }
        // Kept one after another, as picking them keeps them.
        var kept = emptyList<Int>()
        colours.forEach { kept = OwnColors.keptWith(it, kept) }
        assertEquals(colours.takeLast(OwnColors.MOST).reversed(), kept)
    }

    @Test fun recentColoursSaveAndReadBackThroughTheirJSON() {
        val colours = listOf(0xFFDC2626.toInt(), 0xFF0D9488.toInt(), 0x2563EB)
        assertEquals(colours.map { 0xFF000000.toInt() or (it and 0xFFFFFF) }, OwnColors.parse(OwnColors.join(colours)))
        assertEquals("[]", OwnColors.join(emptyList()))
        assertTrue(OwnColors.parse(null).isEmpty())
        // A hand-edited mess is nothing kept, not a crash — and only the colours in it are.
        assertTrue(OwnColors.parse("oops").isEmpty())
        assertTrue(OwnColors.parse("{\"groups\":{}}").isEmpty())
        assertEquals(listOf(0xFFDC2626.toInt()), OwnColors.parse("[\"red\",\"#DC2626\"]"))
        assertEquals(listOf(0xFFDC2626.toInt(), 0xFF0D9488.toInt()), OwnColors.parse("[\"#DC2626\",\"#0D9488\",\"#0D9488\"]"))
        // Never more than the few that fit.
        val many = (0 until OwnColors.MOST + 2).map { "#%06X".format(0x100000 + it * 0x001100) }
        assertEquals(OwnColors.MOST, OwnColors.parse(OwnColors.join(many.map { KeyDesigns.color(it)!! })).size)
    }
}
