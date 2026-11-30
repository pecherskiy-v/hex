package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Оформление › Theme's and Keyboard background's own logic: the ready themes and their boards,
 * the background's choices, and the photo's dim, blur, average and decoding sample, each kept inside its
 * bounds whatever the preferences hold. */
class KeyboardThemeTest {
    @Test fun themesResolveFromTheirOwnKeys() {
        assertEquals(KeyboardTheme.System, KeyboardTheme.of(null))
        assertEquals(KeyboardTheme.System, KeyboardTheme.of("middle"))
        // The theme that was Own photo is gone; its old key reads as the System board it fell back to.
        assertEquals(KeyboardTheme.System, KeyboardTheme.of("photo"))
        KeyboardTheme.entries.forEach { assertEquals(it, KeyboardTheme.of(it.key)) }
    }

    @Test fun systemLeavesTheBoardToThePhoneAndReadyThemesCarryOne() {
        assertNull(KeyboardTheme.System.keys)
        assertNull(KeyboardTheme.System.board)
        // Every whole-board theme carries its own board colour; the picture is the background's, apart.
        KeyboardTheme.entries.filter { it != KeyboardTheme.System }.forEach {
            assertTrue(it.name, it.keys != null && it.board != null)
        }
    }

    @Test fun backgroundsResolveFromTheirOwnKeys() {
        assertEquals(KeyboardBackground.None, KeyboardBackground.of(null))
        assertEquals(KeyboardBackground.None, KeyboardBackground.of("wallpaper"))
        KeyboardBackground.entries.forEach { assertEquals(it, KeyboardBackground.of(it.key)) }
    }

    @Test fun theAppFollowsTheKeyboardSThemeLightAndDark() {
        fun dark(theme: KeyboardTheme, backdrop: Int? = null, background: KeyboardBackground = KeyboardBackground.None) =
            appDark(theme, background, backdrop, system = false) to appDark(theme, background, backdrop, system = true)
        // Ночь a dark app, День a light one — even on a phone that is dark itself.
        assertEquals(true to true, dark(KeyboardTheme.Night))
        assertEquals(false to false, dark(KeyboardTheme.Day))
        // Системная is the phone's own light and dark.
        assertEquals(false to true, dark(KeyboardTheme.System))
        // Another theme follows its board's brightness: Ocean dark, Day's pale board light.
        assertEquals(true to true, dark(KeyboardTheme.Ocean))
        // The background stands over any theme: a dark colour a dark app under День, a light one a
        // light app under Ночь, the picture's average the same way (None while there is no picture).
        assertEquals(true to true, dark(KeyboardTheme.Day, 0xFF123456.toInt(), KeyboardBackground.Color))
        assertEquals(false to false, dark(KeyboardTheme.Night, 0xFFFEDCBA.toInt(), KeyboardBackground.Color))
        assertEquals(true to true, dark(KeyboardTheme.Day, 0xFF0A0A0A.toInt(), KeyboardBackground.Photo))
        assertEquals(false to false, dark(KeyboardTheme.Day, 0xFFF0F0F0.toInt(), KeyboardBackground.Photo))
        assertEquals(false to true, dark(KeyboardTheme.Night, null, KeyboardBackground.Photo))
        // Without a colour of one's own («По умолчанию»), the colour choice leaves the board the theme
        // keeps, as None — the theme's own brightness, the phone's for Системная.
        assertEquals(true to true, dark(KeyboardTheme.Night, null, KeyboardBackground.Color))
        assertEquals(false to false, dark(KeyboardTheme.Day, null, KeyboardBackground.Color))
        assertEquals(false to true, dark(KeyboardTheme.System, null, KeyboardBackground.Color))
    }

    @Test fun backgroundColoursParseAsThePreferenceWritesThem() {
        // The colour the colour choice keeps, read as the page writes it back.
        assertEquals(0xFFE5E8EC.toInt(), KeyDesigns.color("#E5E8EC"))
        assertEquals(0x80FFFFFF.toInt(), KeyDesigns.color("#80FFFFFF"))
        assertNull(KeyDesigns.color("#E5E8E"))
        assertNull(KeyDesigns.color("#GGGGGG"))
        assertNull(KeyDesigns.color(""))
    }

    @Test fun aPictureAveragedToItsOwnColourCarriesTheVeil() {
        // A clear white picture averages white; the veil darkens it; an empty one has no colour at all.
        assertEquals(0xFFFFFFFF.toInt(), KeyboardPhoto.averaged(intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()), 0))
        val veiled = KeyboardPhoto.averaged(intArrayOf(0xFFFFFFFF.toInt()), 50)!!
        assertTrue(((veiled ushr 16) and 0xFF) < 0xFF)
        assertEquals(0xFF000000.toInt(), veiled and 0xFF000000.toInt())
        assertNull(KeyboardPhoto.averaged(intArrayOf(), 30))
        // A mix of two colours sits between them, red and blue alike (255 over 2 lands at 127).
        val mixed = KeyboardPhoto.averaged(intArrayOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt()), 0)!!
        assertEquals(0x7F, (mixed ushr 16) and 0xFF)
        assertEquals(0x7F, mixed and 0xFF)
    }

    @Test fun aThemeSBoardPaintsOpaqueSoTheBoardReallyShows() {
        // A colour without its alpha paints nothing, leaving the window's own light under the keys
        // while the keys' white labels read as pale marks on it.
        KeyboardTheme.entries.forEach {
            val board = it.board ?: return@forEach
            assertEquals(it.name, 0xFF, (board ushr 24) and 0xFF)
        }
    }

    @Test fun theKeyColorsChoiceWinsOverTheThemeWhileItIsNotAutomatic() {
        // KeyPaints' rule: a Key colors choice apart from Automatic replaces the theme's key set, and the
        // theme's own keys stand while the choice is Automatic.
        assertEquals(KeyColor.Navy.keys, themeKeys(KeyboardTheme.Night, KeyColor.Navy))
        assertEquals(KeyboardTheme.Night.keys, themeKeys(KeyboardTheme.Night, KeyColor.Automatic))
        assertEquals(KeyColor.Navy.keys, themeKeys(KeyboardTheme.System, KeyColor.Navy))
        assertNull(themeKeys(KeyboardTheme.System, KeyColor.Automatic))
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

    @Test fun readyKeysStayOpaqueNowThePictureIsTheBackgroundS() {
        fun alpha(c: Int) = (c ushr 24) and 0xFF
        assertEquals(0xFF, alpha(KeyboardTheme.Night.keys!!.keyFill))
        assertEquals(0xFF, alpha(KeyColor.Navy.keys!!.keyFill))
    }
}

/** The key set the keys draw with for a theme and a Key colors choice, as KeyPaints picks it. */
private fun themeKeys(theme: KeyboardTheme, color: KeyColor) = color.keys ?: theme.keys
