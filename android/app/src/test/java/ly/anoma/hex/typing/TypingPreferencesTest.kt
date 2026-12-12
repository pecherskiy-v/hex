package ly.anoma.hex.typing

import android.content.SharedPreferences
import ly.anoma.hex.keyboard.ClickSet
import ly.anoma.hex.keyboard.EmojiKeyPlace
import ly.anoma.hex.keyboard.HexKeyPlace
import ly.anoma.hex.keyboard.TopRowAlign
import ly.anoma.hex.keyboard.KeyboardBackground
import ly.anoma.hex.keyboard.KeyboardHeight
import ly.anoma.hex.keyboard.KeyboardTheme
import ly.anoma.hex.keyboard.KeyColor
import ly.anoma.hex.keyboard.OneHand
import ly.anoma.hex.keyboard.StripTool
import ly.anoma.hex.keyboard.TopRowTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The keyboard's own settings as they are kept: a choice saves, reads back and falls to its default in a
 * fresh store. The preferences are an in-memory stand-in for Android's. */
class TypingPreferencesTest {
    /** What Android would keep on the phone, in memory. */
    private class Memory : SharedPreferences {
        val values = HashMap<String, Any?>()
        private val listeners = ArrayList<SharedPreferences.OnSharedPreferenceChangeListener>()

        override fun getAll(): Map<String, *> = values
        override fun getString(key: String, defValue: String?) = values[key] as String? ?: defValue
        override fun getStringSet(key: String, defValue: MutableSet<String>?) = values[key] as MutableSet<String>? ?: defValue
        override fun getInt(key: String, defValue: Int) = values[key] as Int? ?: defValue
        override fun getLong(key: String, defValue: Long) = values[key] as Long? ?: defValue
        override fun getFloat(key: String, defValue: Float) = values[key] as Float? ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = values[key] as Boolean? ?: defValue
        override fun contains(key: String) = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) { listeners.add(listener) }
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) { listeners.remove(listener) }
        override fun edit() = object : SharedPreferences.Editor {
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { this@Memory.values[key] = values }
            override fun putString(key: String, value: String?) = apply { values[key] = value }
            override fun putInt(key: String, value: Int) = apply { values[key] = value }
            override fun putLong(key: String, value: Long) = apply { values[key] = value }
            override fun putFloat(key: String, value: Float) = apply { values[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { values[key] = value }
            override fun remove(key: String) = apply { values.remove(key) }
            override fun clear() = apply { values.clear() }
            override fun apply() = listeners.forEach { it.onSharedPreferenceChanged(this@Memory, null) }
            override fun commit() = true
        }
    }

    private fun preferences() = TypingPreferences(Memory())

    @Test fun theSpaceBarDictatesAndItsSwipeSwitchesTheLanguageByDefault() {
        val typing = preferences()
        assertTrue(typing.spaceHoldDictates)
        assertTrue(typing.spaceSwipeLanguage)
    }

    @Test fun aTurnedOffSpaceHoldAndSwipeSave() {
        val typing = preferences()
        typing.spaceHoldDictates = false
        typing.spaceSwipeLanguage = false
        assertFalse(typing.spaceHoldDictates)
        assertFalse(typing.spaceSwipeLanguage)
    }

    @Test fun theEmojiKeyIsWhereItAlwaysWasUntilMoved() {
        val typing = preferences()
        assertEquals(EmojiKeyPlace.Both, typing.emojiKeyPlace)
        typing.emojiKeyPlace = EmojiKeyPlace.Strip
        assertEquals(EmojiKeyPlace.Strip, typing.emojiKeyPlace)
        typing.emojiKeyPlace = EmojiKeyPlace.Layout
        assertEquals(EmojiKeyPlace.Layout, typing.emojiKeyPlace)
    }

    /** A store no one has written: the emoji key in the layout and the strip's Emoji button, both —
     * the setting never falls to the strip alone on its own. */
    @Test fun aStoreNobodyWroteKeepsTheEmojiKeyInBothPlaces() {
        val place = preferences().emojiKeyPlace
        assertEquals(EmojiKeyPlace.Both, place)
        assertTrue(place.inLayout)
        assertTrue(place.inStrip)
    }

    @Test fun aNameTheStoreDoesNotKnowFallsBackToBoth() {
        val memory = Memory()
        memory.values[TypingPreferences.EMOJI_KEY_PLACE] = "edge"
        assertEquals(EmojiKeyPlace.Both, TypingPreferences(memory).emojiKeyPlace)
    }

    @Test fun theTopRowsOrderSavesAndTheArrowsStayHiddenUntilShown() {
        val typing = preferences()
        assertEquals(StripTool.entries.toList(), typing.topRowOrder)
        assertEquals(TopRowTools.hiddenByDefault, typing.topRowHidden)
        typing.topRowOrder = listOf(StripTool.Undo, StripTool.Emoji)
        typing.topRowHidden = setOf(StripTool.Emoji)
        // A saved order reads back whole: the buttons it left out follow, so none is lost.
        assertEquals(listOf(StripTool.Undo, StripTool.Emoji) + StripTool.entries.filter { it != StripTool.Undo && it != StripTool.Emoji },
            typing.topRowOrder)
        assertEquals(setOf(StripTool.Emoji), typing.topRowHidden)
    }

    @Test fun anOlderTopRowIsCarriedIntoThePairsAndTheEmptyPlace() {
        val memory = Memory()
        memory.values[TypingPreferences.TOP_ROW_ORDER] = "emoji,undo,left,paste,up"
        memory.values[TypingPreferences.TOP_ROW_HIDDEN] = "left,up,down"
        memory.values[TypingPreferences.TOP_ROW_RIGHT] = true
        val typing = TypingPreferences(memory)
        // Right is the empty place at the row's head; the arrows are pairs now, shown when either of their
        // buttons was — and what was carried is kept, so a second read changes nothing again.
        assertEquals(StripTool.Gap, typing.topRowOrder.first())
        assertEquals(setOf(StripTool.ArrowsUpDown), typing.topRowHidden)
        memory.values[TypingPreferences.TOP_ROW_ORDER] = typing.topRowOrder.joinToString(",") { it.key }
        memory.values[TypingPreferences.TOP_ROW_HIDDEN] = typing.topRowHidden.joinToString(",") { it.key }
        assertEquals(TypingPreferences(memory).topRowOrder, typing.topRowOrder)
        assertEquals(TypingPreferences(memory).topRowHidden, typing.topRowHidden)
    }

    @Test fun theHexMenuButtonStaysOffTheRowWithItsMarkAloneUntilAskedFor() {
        val typing = preferences()
        // Hidden by default (a hold of Enter opens the menu), and the mark alone when it is shown.
        assertFalse(typing.topRowMenuKey)
        assertFalse(typing.topRowMenuLabel)
        typing.topRowMenuKey = true
        typing.topRowMenuLabel = true
        assertTrue(typing.topRowMenuKey)
        assertTrue(typing.topRowMenuLabel)
        typing.topRowMenuLabel = false
        assertTrue(typing.topRowMenuKey)
        assertFalse(typing.topRowMenuLabel)
    }

    @Test fun theKeyboardBackgroundStaysTheThemeSOwnUntilChanged() {
        val typing = preferences()
        assertEquals(KeyboardBackground.None, typing.background)
        typing.background = KeyboardBackground.Color
        assertEquals(KeyboardBackground.Color, typing.background)
        typing.background = KeyboardBackground.Photo
        assertEquals(KeyboardBackground.Photo, typing.background)
        // The colour choice's own colour, kept as the page writes it and read back opaque — none of
        // one's own while the page has never kept one, so the theme's board plays.
        assertNull(typing.backgroundColor)
        typing.backgroundColor = 0xFF123456.toInt()
        assertEquals(0xFF123456.toInt(), typing.backgroundColor)
        // A colour no one can read reads as none of one's own.
        val memory = Memory()
        memory.values[TypingPreferences.BACKGROUND_COLOR] = "12 34"
        assertNull(TypingPreferences(memory).backgroundColor)
    }

    @Test fun theBackgroundColourOfOneSOwnIsTakenBackAsTheKeySGone() {
        val memory = Memory()
        val typing = TypingPreferences(memory)
        // A colour kept writes its key; «По умолчанию» keeps the absence itself — the key gone, not a
        // null or a colour matching the theme written — so the board follows the theme until a colour
        // of one's own is kept again.
        typing.backgroundColor = 0xFF123456.toInt()
        assertTrue(memory.contains(TypingPreferences.BACKGROUND_COLOR))
        typing.backgroundColor = null
        assertNull(typing.backgroundColor)
        assertFalse(memory.contains(TypingPreferences.BACKGROUND_COLOR))
    }

    @Test fun theThemeThatWasThePictureMovesToTheBackgroundOnce() {
        val memory = Memory()
        memory.values[TypingPreferences.THEME] = "photo"
        val typing = TypingPreferences(memory)
        // Reading the background moves the choice: the picture stays, the theme becomes the System
        // board it always fell back to, and it moves but once.
        assertEquals(KeyboardBackground.Photo, typing.background)
        assertEquals(KeyboardTheme.System, typing.theme)
        assertEquals("system", memory.values[TypingPreferences.THEME])
        assertEquals("photo", memory.values[TypingPreferences.BACKGROUND])
        // A later theme choice of one's own keeps the background where it was.
        typing.theme = KeyboardTheme.Night
        assertEquals(KeyboardBackground.Photo, typing.background)
        assertEquals(KeyboardTheme.Night, typing.theme)
    }

    @Test fun theKeysKeepTheLookTheyAlwaysHadUntilAppearanceChangesIt() {
        val typing = preferences()
        assertEquals(KeyColor.Automatic, typing.keyColor)
        assertFalse(typing.keyBorders)
        assertEquals(7, typing.keyCorner)
        assertEquals(100, typing.letterSize)
        assertTrue(typing.keyHints)
        assertTrue(typing.keySound)
        assertEquals(100, typing.soundVolume)
        assertEquals(100, typing.hapticStrength)
        assertEquals(OneHand.Off, typing.oneHand)
        assertEquals(KeyboardHeight.Normal, typing.height)
    }

    @Test fun theKeysLookSavesAndReadsBack() {
        val typing = preferences()
        typing.keyColor = KeyColor.Burgundy
        typing.keyBorders = true
        typing.keyCorner = 12
        typing.letterSize = 80
        typing.keyHints = false
        typing.keySound = false
        typing.soundVolume = 30
        typing.hapticStrength = 60
        typing.oneHand = OneHand.Left
        assertEquals(KeyColor.Burgundy, typing.keyColor)
        assertTrue(typing.keyBorders)
        assertEquals(12, typing.keyCorner)
        assertEquals(80, typing.letterSize)
        assertFalse(typing.keyHints)
        assertFalse(typing.keySound)
        assertEquals(30, typing.soundVolume)
        assertEquals(60, typing.hapticStrength)
        assertEquals(OneHand.Left, typing.oneHand)
    }

    @Test fun aThemeChosenUnderTheOldLabFlagPlaysWithoutIt() {
        // The flag Labs gated the colours with is gone; the choice it kept is the one that reads now.
        val memory = Memory()
        memory.values["keyColors"] = false
        memory.values[TypingPreferences.KEY_COLOR] = "burgundy"
        assertEquals(KeyColor.Burgundy, TypingPreferences(memory).keyColor)
    }

    @Test fun theHeightSliderKeepsAnOlderStepsChoice() {
        val memory = Memory()
        memory.values[TypingPreferences.HEIGHT] = "tall"
        assertEquals(117, TypingPreferences(memory).height.percent)
        val moved = TypingPreferences(memory)
        moved.height = KeyboardHeight.of(85)
        assertEquals(85, moved.height.percent)
        assertEquals(85, TypingPreferences(memory).height.percent)
    }

    @Test fun theTapsLevelIsZeroWhileTheHapticsSwitchIsOff() {
        val typing = preferences()
        assertTrue(typing.haptics)
        assertEquals(100, typing.hapticLevel)
        typing.hapticStrength = 40
        assertEquals(40, typing.hapticLevel)
        typing.haptics = false
        assertEquals(0, typing.hapticLevel)
    }

    /** Оформление's click: the set it plays in saves, Щелчок until another is chosen; the vibrate switch
     * sounds in vibrate mode by default and its turning off saves too. */
    @Test fun theClickSetAndItsVibrateSwitchSave() {
        val memory = Memory()
        val typing = TypingPreferences(memory)
        assertEquals(ClickSet.Click, typing.clickSet)
        assertTrue(typing.soundInVibrate)
        typing.clickSet = ClickSet.Typewriter
        typing.soundInVibrate = false
        assertEquals(ClickSet.Typewriter, typing.clickSet)
        assertFalse(typing.soundInVibrate)
        // Read back as the keyboard reads it, from what the phone keeps.
        assertEquals(ClickSet.Typewriter, TypingPreferences(memory).clickSet)
        assertFalse(TypingPreferences(memory).soundInVibrate)
    }

    /** The Hex key's place (Settings › Keyboard › Top row › Hex button): right as it always was, saved as
     * the choice it is, and an older install's key at the left end carried into the same place among the
     * choices. */
    @Test fun theHexKeySitsAtTheRightEndUntilItsPlaceIsChosen() {
        val memory = Memory()
        val typing = TypingPreferences(memory)
        assertEquals(HexKeyPlace.Right, typing.hexKeyPlace)
        typing.hexKeyPlace = HexKeyPlace.Between
        assertEquals(HexKeyPlace.Between, typing.hexKeyPlace)
        assertEquals(HexKeyPlace.Between, TypingPreferences(memory).hexKeyPlace)
    }

    @Test fun anOlderHexKeyOnTheLeftCarriesIntoItsPlace() {
        val memory = Memory()
        memory.values[TypingPreferences.HEX_KEY_LEFT] = true
        assertEquals(HexKeyPlace.Left, TypingPreferences(memory).hexKeyPlace)
        // Carried once: the choice it became is what the phone keeps.
        assertEquals(HexKeyPlace.Left.key, memory.values[TypingPreferences.HEX_KEY_PLACE])
        // An install that never asked stays on the right.
        assertEquals(HexKeyPlace.Right, preferences().hexKeyPlace)
    }

    /** The top row's alignment: left, as the row always was, until another is chosen and saved. */
    @Test fun theTopRowAlignsLeftUntilAnotherEndIsChosen() {
        val memory = Memory()
        val typing = TypingPreferences(memory)
        assertEquals(TopRowAlign.Start, typing.topRowAlign)
        typing.topRowAlign = TopRowAlign.Center
        assertEquals(TopRowAlign.Center, typing.topRowAlign)
        assertEquals(TopRowAlign.Center, TypingPreferences(memory).topRowAlign)
    }

    /** The digits' own size: an older install's letter size stands in for both until the digits are given
     * theirs; each then saves and reads back on its own. */
    @Test fun theDigitsTakeTheLettersSizeUntilGivenTheirOwn() {
        val memory = Memory()
        val typing = TypingPreferences(memory)
        assertEquals(100, typing.digitSize)
        typing.letterSize = 85
        assertEquals(85, typing.digitSize)
        typing.digitSize = 120
        typing.letterSize = 70
        assertEquals(120, typing.digitSize)
        assertEquals(120, TypingPreferences(memory).digitSize)
        assertEquals(70, TypingPreferences(memory).letterSize)
    }

    /** Remembering each app's language is on by default. */
    @Test fun eachAppsLanguageIsRememberedByDefault() {
        assertTrue(preferences().rememberAppLanguage)
    }
}