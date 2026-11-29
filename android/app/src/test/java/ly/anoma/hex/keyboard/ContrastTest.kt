package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The split between the two texts the keyboard writes: the labels on its keys and the words on its
 * board. Each must stand at least AA off what it is written on, whatever the theme — dark keys with
 * white labels sit on a light board whose own ink is dark, not white like the keys' labels. */
class ContrastTest {
    @Test fun everyKeyInkStandsOffItsKey() {
        (KeyColor.entries.mapNotNull { it.keys } + KeyboardTheme.entries.mapNotNull { it.keys }).forEach { set ->
            assertTrue(KeyColor.entries.filter { it.keys == set }.map { it.name }.ifEmpty { KeyboardTheme.entries.filter { it.keys == set }.map { it.name } }.toString(),
                Contrast.ratio(set.ink, set.keyFill) >= Contrast.ENOUGH)
        }
    }

    @Test fun everyBoardInkStandsOffItsBoard() {
        KeyboardTheme.entries.forEach {
            val board = it.board ?: return@forEach
            assertTrue(it.name, Contrast.ratio(Contrast.inkOn(board), board) >= Contrast.ENOUGH)
        }
    }

    @Test fun oceanKeepsWhiteLabelsWhileItsBoardInkGoesDark() {
        // The case that split them: Ocean's dark blue keys with white labels — and if the same dark
        // keys sat on a pale board, the board's own strip words and menu labels would go dark, not
        // white like the keys' labels.
        val ocean = KeyboardTheme.Ocean.keys!!
        assertEquals(0xFFFFFFFF.toInt(), ocean.ink)
        assertEquals(0x294875, ocean.keyFill and 0xFFFFFF)
        assertEquals(0xFFFFFFFF.toInt(), Contrast.inkOn(ocean.keyFill))
        // The pale board of Day under the same dark keys draws its own ink dark.
        val pale = KeyboardTheme.Day.board!!
        assertTrue(Contrast.luminance(pale) > 0.5)
        assertTrue(Contrast.luminance(Contrast.inkOn(pale)) < 0.2)
    }

    @Test fun whiteKeysKeepBlackLabelsEvenOnADarkPhone() {
        val white = KeyColor.White.keys!!
        assertEquals(0xFF000000.toInt(), white.ink)
        assertTrue(Contrast.ratio(white.ink, white.keyFill) >= Contrast.ENOUGH)
    }

    @Test fun theInkRunsToTheNearerExtremeAndOnlyGreysWhenItMust() {
        assertEquals(0xFF000000.toInt(), Contrast.inkOn(0xFFFFFF))
        assertEquals(0xFFFFFFFF.toInt(), Contrast.inkOn(0x000000))
        // A mid grey defeats both extremes, so the ink walks to whichever it needs.
        val grey = Contrast.inkOn(0x808080)
        assertTrue(Contrast.ratio(grey, 0xFF808080.toInt()) >= Contrast.ENOUGH)
        assertEquals(0xFF000000.toInt(), grey and 0xFF000000.toInt())
        assertEquals((grey ushr 8) and 0xFF, (grey ushr 16) and 0xFF)
        assertEquals((grey ushr 8) and 0xFF, grey and 0xFF)
    }

    @Test fun translucentKeysReadTheirLabelsOverBothBoards() {
        // A Key constructor key made translucent white lands on whatever the background shows — a
        // colour of one's own, or the picture; its ink must stand off the palest and the darkest.
        val fill = 0x99FFFFFF.toInt()
        listOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt()).forEach { under ->
            assertTrue(Contrast.ratio(Contrast.inkOn(Contrast.blended(fill, (fill ushr 24) and 0xFF, under)),
                Contrast.blended(fill, (fill ushr 24) and 0xFF, under)) >= Contrast.ENOUGH)
        }
    }

    @Test fun blendingLandsBetweenClearAndSolid() {
        val fill = 0xFF3366CC.toInt(); val under = 0xFFFFFFFF.toInt()
        assertEquals(under, Contrast.blended(fill, 0, under))
        assertEquals(fill, Contrast.blended(fill, Contrast.SOLID, under))
        val half = Contrast.blended(fill, 127, under)
        assertTrue((half ushr 16 and 0xFF) > 0x33 && (half ushr 16 and 0xFF) < 0xFF)
        // Out-of-range alphas are held inside.
        assertEquals(fill, Contrast.blended(fill, 300, under))
        assertEquals(under, Contrast.blended(fill, -5, under))
    }

    @Test fun ratiosReachTheTextbookNumbers() {
        assertEquals(21.0, Contrast.ratio(0xFFFFFFFF.toInt(), 0xFF000000.toInt()), 0.01)
        assertEquals(1.0, Contrast.ratio(0xFF808080.toInt(), 0xFF808080.toInt()), 0.0001)
    }
}
