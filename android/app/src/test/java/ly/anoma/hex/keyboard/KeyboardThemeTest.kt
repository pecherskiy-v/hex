package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Оформление › Theme's own logic: the ready themes and their boards, and Own photo's dim, blur and
 * decoding sample, each kept inside its bounds whatever the preferences hold. */
class KeyboardThemeTest {
    @Test fun themesResolveFromTheirOwnKeys() {
        assertEquals(KeyboardTheme.System, KeyboardTheme.of(null))
        assertEquals(KeyboardTheme.System, KeyboardTheme.of("middle"))
        KeyboardTheme.entries.forEach { assertEquals(it, KeyboardTheme.of(it.key)) }
    }

    @Test fun systemLeavesTheBoardToThePhoneAndReadyThemesCarryOne() {
        assertNull(KeyboardTheme.System.keys)
        assertNull(KeyboardTheme.System.board)
        // Every whole-board theme but Own photo carries its own board colour; Own photo's is the picture itself.
        KeyboardTheme.entries.filter { it != KeyboardTheme.System && it != KeyboardTheme.Photo }.forEach {
            assertTrue(it.name, it.keys != null && it.board != null)
        }
    }

    @Test fun aThemeSBoardPaintsOpaqueSoTheBoardReallyShows() {
        // A colour without its alpha paints nothing, leaving the window's own light under the keys
        // while the keys' white labels read as pale marks on it.
        KeyboardTheme.entries.forEach {
            val board = it.board ?: return@forEach
            assertEquals(it.name, 0xFF, (board ushr 24) and 0xFF)
        }
    }

    @Test fun aThemeWinsOverTheKeyColorsChoice() {
        // KeyPaints' rule: a whole-board theme's key set replaces the Key colors choice's.
        assertEquals(KeyboardTheme.Night.keys, themeKeys(KeyboardTheme.Night, KeyColor.Navy))
        assertEquals(KeyColor.Navy.keys, themeKeys(KeyboardTheme.System, KeyColor.Navy))
    }

    @Test fun boardsSplitLightAndDarkAtHalfLuminance() {
        assertFalse(KeyboardTheme.isDark(0xFFFFFF))
        assertFalse(KeyboardTheme.isDark(KeyboardTheme.Day.board!!))
        assertTrue(KeyboardTheme.isDark(0x000000))
        assertTrue(KeyboardTheme.isDark(KeyboardTheme.Night.board!!))
        assertTrue(KeyboardTheme.isDark(KeyboardTheme.Ocean.board!!))
        // A mid grey sits either side of the split without a jump.
        assertEquals(KeyboardTheme.isDark(0x777777), KeyboardTheme.isDark(0x787878))
    }

    @Test fun rulesStepAwayFromTheirBoard() {
        fun red(c: Int) = (c ushr 16) and 0xFF
        val dark = KeyboardTheme.rule(0x0A0A0A)
        assertTrue(red(dark) > 0x0A)
        val light = KeyboardTheme.rule(0xF0F0F0)
        assertTrue(red(light) < 0xF0)
        // Opaque, whatever the board.
        assertEquals(0xFF000000.toInt(), dark and 0xFF000000.toInt())
        assertEquals(0xFF000000.toInt(), light and 0xFF000000.toInt())
    }

    @Test fun theVeilNeverHidesTheKeysEntirely() {
        assertEquals(0, KeyboardPhoto.dimAlpha(0))
        assertEquals(178, KeyboardPhoto.dimAlpha(100))
        assertEquals(0, KeyboardPhoto.dimAlpha(-20))
        assertEquals(178, KeyboardPhoto.dimAlpha(300))
        // Half the slider is half the veil.
        assertEquals(89, KeyboardPhoto.dimAlpha(50))
    }

    @Test fun theBlurStaysBetweenSharpAndAbout24dp() {
        assertEquals(0f, KeyboardPhoto.blurRadius(0, 2.75f))
        assertEquals(24f * 2.75f, KeyboardPhoto.blurRadius(100, 2.75f))
        assertEquals(0f, KeyboardPhoto.blurRadius(-5, 1f))
        assertEquals(24f, KeyboardPhoto.blurRadius(400, 1f))
    }

    @Test fun aPictureIsDecodedAboutTwoPixelsPerScreenPixel() {
        assertEquals(1, KeyboardPhoto.sample(1080, 1920, 1080))
        assertEquals(2, KeyboardPhoto.sample(2160, 3840, 1080))
        assertEquals(2, KeyboardPhoto.sample(4000, 3000, 1080))
        assertEquals(4, KeyboardPhoto.sample(8000, 6000, 1080))
        assertEquals(1, KeyboardPhoto.sample(500, 500, 1080))
    }

    @Test fun ownPhotoKeepsItsKeysTranslucentAndTheOthersOpaque() {
        fun alpha(c: Int) = (c ushr 24) and 0xFF
        assertEquals(0x99, alpha(KeyboardTheme.Photo.keys!!.keyFill))
        assertEquals(0xFF, alpha(KeyboardTheme.Night.keys!!.keyFill))
        assertEquals(0xFF, alpha(KeyColor.Navy.keys!!.keyFill))
    }
}

/** The key set the keys draw with for a theme and a Key colors choice, as KeyPaints picks it. */
private fun themeKeys(theme: KeyboardTheme, color: KeyColor) = theme.keys ?: color.keys
