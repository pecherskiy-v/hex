package ly.anoma.hex.typing

import android.content.SharedPreferences
import ly.anoma.hex.keyboard.EmojiKeyPlace
import ly.anoma.hex.keyboard.StripTool
import ly.anoma.hex.keyboard.TopRowTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun theTopRowsButtonsSitAtTheirLeftEndUntilMovedToTheRight() {
        val typing = preferences()
        assertFalse(typing.topRowRight)
        typing.topRowRight = true
        assertTrue(typing.topRowRight)
    }
}
