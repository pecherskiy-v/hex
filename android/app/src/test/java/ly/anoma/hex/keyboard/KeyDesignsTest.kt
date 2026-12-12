package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Оформление › Key constructor's own logic: the shapes and groups it names, the JSON its
 * choices keep, and how a single key's choice stands over its group's. */
class KeyDesignsTest {
    @Test fun shapesAndGroupsResolveFromTheirOwnKeys() {
        KeyShape.entries.forEach { assertEquals(it, KeyShape.of(it.key)) }
        KeyGroup.entries.forEach { assertEquals(it, KeyGroup.of(it.key)) }
        assertNull(KeyShape.of("triangle"))
        assertNull(KeyGroup.of("punctuation"))
        assertNull(KeyShape.of(null))
    }

    @Test fun everyShapeHoldsItsLabelNoBiggerThanTheKeycap() {
        KeyShape.entries.forEach { assertTrue(it.name, it.letterScale <= 1f) }
        // The plain keycap is the size it always was; the closest figures shrink the most.
        assertEquals(1f, KeyShape.Plain.letterScale)
        assertTrue(KeyShape.Star.letterScale < KeyShape.Circle.letterScale)
    }

    @Test fun choicesSaveAndReadBackThroughTheirJSON() {
        val groups = mapOf(
            KeyGroup.Letters to KeyChoice(shape = KeyShape.Circle, fill = 0xFFDC2626.toInt(), alpha = 80),
            KeyGroup.Enter to KeyChoice(shape = KeyShape.Star, ink = 0xFF000000.toInt()))
        val keys = mapOf("а" to KeyChoice(shape = KeyShape.Heart), "space" to KeyChoice(fill = 0xFF2563EB.toInt()))
        val (readGroups, readKeys) = KeyDesigns.parse(KeyDesigns.join(groups, keys))
        assertEquals(groups, readGroups)
        assertEquals(keys, readKeys)
    }

    @Test fun nothingKeptIsNothingRead() {
        val (groups, keys) = KeyDesigns.parse(null)
        assertTrue(groups.isEmpty() && keys.isEmpty())
        assertEquals(emptyMap<KeyGroup, KeyChoice>() to emptyMap<String, KeyChoice>(), KeyDesigns.parse("{}"))
        // Empty choices never make the file at all.
        assertEquals("{\"groups\":{},\"keys\":{}}", KeyDesigns.join(emptyMap(), mapOf("а" to KeyChoice())))
    }

    @Test fun whatTheFileDoesNotSayIsLeftOut() {
        // Not JSON, unknown groups, shapes and colours, and a key named too long to be one.
        val (groups, keys) = KeyDesigns.parse("{\"groups\":{\"letters\":{\"shape\":\"triangle\",\"fill\":\"red\"},\"nope\":{}," +
            "\"digits\":{\"shape\":\"cloud\",\"fill\":\"oops\",\"alpha\":300,\"ink\":\"#XYZXYZ\"}},\"keys\":{\"а\":{\"shape\":\"heart\"}," +
            "\"abcdefghi\":{\"shape\":\"star\"}},\"other\":[]}")
        assertEquals(mapOf(KeyGroup.Digits to KeyChoice(shape = KeyShape.Cloud, alpha = 100)), groups)
        assertEquals(mapOf("а" to KeyChoice(shape = KeyShape.Heart)), keys)
    }

    @Test fun aKeysOwnChoiceStandsOverItsGroupsFieldByField() {
        val json = KeyDesigns.join(
            mapOf(KeyGroup.Letters to KeyChoice(shape = KeyShape.Circle, fill = 0xFFDC2626.toInt(), alpha = 80)),
            mapOf("а" to KeyChoice(shape = KeyShape.Heart, alpha = 40)))
        val (groups, keys) = KeyDesigns.parse(json)
        // The key's own shape and transparency, its group's colour, no ink of anyone's choosing.
        fun choice(id: String) = run {
            val g = groups[KeyGroup.Letters] ?: KeyChoice(); val k = keys[id] ?: KeyChoice()
            KeyChoice(k.shape ?: g.shape, k.fill ?: g.fill, k.alpha ?: g.alpha, k.ink ?: g.ink)
        }
        assertEquals(KeyChoice(KeyShape.Heart, 0xFFDC2626.toInt(), 40, null), choice("а"))
        assertEquals(KeyChoice(KeyShape.Circle, 0xFFDC2626.toInt(), 80, null), choice("б"))
    }

    @Test fun aColourMayCarryItsOwnAlphaFromTheFile() {
        val (groups, _) = KeyDesigns.parse("{\"groups\":{\"space\":{\"fill\":\"#8000B3FF\"}}}")
        assertEquals(0x8000B3FF.toInt(), groups[KeyGroup.Space]?.fill)
        val (_, keys) = KeyDesigns.parse("{\"keys\":{\"enter\":{\"ink\":\"#FFFFFF\"}}}")
        assertEquals(0xFFFFFFFF.toInt(), keys["enter"]?.ink)
    }

    @Test fun aPressedShapeKeepsItsTransparencyWhileItDarkens() {
        val fill = 0x66FF8000.toInt()
        val pressed = shaded(fill)
        assertEquals(0x66, (pressed ushr 24) and 0xFF)
        assertTrue((pressed ushr 16 and 0xFF) < 0xFF)
        assertTrue((pressed and 0xFF) < 0x66 + 0x60) // orange darkens, not to black in one step
        // Opaque colours press opaque.
        assertEquals(0xFF, (shaded(0xFFDC2626.toInt()) ushr 24) and 0xFF)
    }

    @Test fun thePaletteReadsOnBothKindsOfBoard() {
        KeyDesigns.palette.forEach { rgb ->
            val color = 0xFF000000.toInt() or rgb
            assertTrue("%06X".format(rgb), Contrast.ratio(Contrast.inkOn(color), color) >= Contrast.ENOUGH)
            // Half the fill over a dark board still names an ink that reads there.
            val over = Contrast.blended(color, 127, 0xFF0D2036.toInt())
            assertTrue(Contrast.ratio(Contrast.inkOn(over), over) >= Contrast.ENOUGH)
        }
    }

    @Test fun thePaletteOffersBlackAndWhiteFirstOfItsColours() {
        // «По умолчанию» ahead of them all is no colour at all, only in the palette the page draws;
        // black and white come right after it, the basic pair before the hues.
        assertEquals(0x000000, KeyDesigns.palette[0])
        assertEquals(0xFFFFFF, KeyDesigns.palette[1])
        assertEquals(0xDC2626, KeyDesigns.palette[2])
    }

    @Test fun aColourTakenBackKeepsTheAbsenceNotAThemeMatch() {
        // A colour of one's own chosen, then «По умолчанию»: the fill is gone from what is kept — no
        // "fill" written at all, never a colour that happens to match the theme — so the keys take the
        // theme's colour again and move with it; the choice's other fields stand.
        val chosen = KeyChoice(shape = KeyShape.Heart, fill = 0xFFDC2626.toInt())
        val (kept, _) = KeyDesigns.parse(KeyDesigns.join(mapOf(KeyGroup.Letters to chosen), emptyMap()))
        assertEquals(0xFFDC2626.toInt(), kept[KeyGroup.Letters]?.fill)
        val takenBack = kept[KeyGroup.Letters]!!.copy(fill = null)
        val json = KeyDesigns.join(mapOf(KeyGroup.Letters to takenBack), emptyMap())
        assertFalse(json, json.contains("fill"))
        val (read, _) = KeyDesigns.parse(json)
        assertNull(read[KeyGroup.Letters]?.fill)
        assertEquals(KeyShape.Heart, read[KeyGroup.Letters]?.shape)
        // The label's ink the same way: taken back, nothing kept of it.
        val inkBack = takenBack.copy(ink = null)
        assertFalse(KeyDesigns.join(mapOf(KeyGroup.Letters to inkBack), emptyMap()).contains("ink"))
    }

    @Test fun aStarsPointsRunTipToTipAroundItsCentre() {
        val points = starPoints(10f)
        assertEquals(20, points.size)
        // The first tip straight up, the inner points just over half the outer's reach.
        assertEquals(0f, points[0], 0.001f)
        assertEquals(10f, points[1], 0.001f)
        for (point in 0 until 10) {
            val reach = if (point % 2 == 0) 10.0 else 10.0 * 0.55
            assertEquals(reach, Math.hypot(points[point * 2].toDouble(), points[point * 2 + 1].toDouble()), 0.001)
        }
    }
}
