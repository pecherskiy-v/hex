package ly.anoma.hex.typing

import android.content.SharedPreferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Keyboard › Remember the language in each app: the side of the keys each app was last typed
 * in, kept on the phone and never sent anywhere. */
class AppLanguagesTest {
    private class Memory : SharedPreferences {
        var kept: String? = null
        override fun getAll() = mapOf("languages" to (kept ?: ""))
        override fun getString(key: String, defValue: String?) = if (key == "languages") kept ?: defValue else defValue
        override fun getStringSet(key: String, defValue: MutableSet<String>?) = defValue
        override fun getInt(key: String, defValue: Int) = defValue
        override fun getLong(key: String, defValue: Long) = defValue
        override fun getFloat(key: String, defValue: Float) = defValue
        override fun getBoolean(key: String, defValue: Boolean) = defValue
        override fun contains(key: String) = key == "languages" && kept != null
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {}
        override fun edit() = object : SharedPreferences.Editor {
            override fun putString(key: String, value: String?) = apply { if (key == "languages") kept = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = this
            override fun putInt(key: String, value: Int) = this
            override fun putLong(key: String, value: Long) = this
            override fun putFloat(key: String, value: Float) = this
            override fun putBoolean(key: String, value: Boolean) = this
            override fun remove(key: String) = apply { if (key == "languages") kept = null }
            override fun clear() = apply { kept = null }
            override fun apply() {}
            override fun commit() = true
        }
    }

    private fun languages() = AppLanguages(Memory())

    /** The task's own example: Telegram keeps Russian, the browser English, and each gives back the last
     * language typed in it — Telegram switched to English keeps English. */
    @Test fun eachAppKeepsTheLanguageItWasLastTypedIn() {
        val apps = languages()
        assertNull(apps.languageOf("org.telegram.messenger"))
        apps.keep("org.telegram.messenger", true)
        apps.keep("com.android.browser", false)
        assertEquals(true, apps.languageOf("org.telegram.messenger"))
        assertEquals(false, apps.languageOf("com.android.browser"))
        apps.keep("org.telegram.messenger", false)
        assertEquals(false, apps.languageOf("org.telegram.messenger"))
        assertEquals(false, apps.languageOf("com.android.browser"))
    }

    @Test fun atMostTwoHundredAppsKeepALanguage() {
        val apps = languages()
        for (i in 1..AppLanguages.MOST) apps.keep("app$i", i % 2 == 0)
        assertEquals(false, apps.languageOf("app1"))
        apps.keep("app${AppLanguages.MOST + 1}", true)
        assertNull(apps.languageOf("app1")) // The oldest written goes.
        assertEquals(true, apps.languageOf("app2"))
        assertEquals(AppLanguages.MOST, apps.kept().size)
    }

    @Test fun forgettingRemovesThemAll() {
        val apps = languages()
        apps.keep("org.telegram.messenger", true)
        apps.clear()
        assertNull(apps.languageOf("org.telegram.messenger"))
        assertTrue(apps.kept().isEmpty())
    }

    @Test fun theKeptTextReadsBackThroughItsKeptForm() {
        val all = AppLanguages.parse("a.b=true,c.d=false")
        assertEquals(mapOf("a.b" to true, "c.d" to false), all)
        assertEquals("a.b=true,c.d=false", AppLanguages.join(all))
    }

    @Test fun anythingShapedWrongIsLeftOut() {
        assertEquals(emptyMap<String, Boolean>(), AppLanguages.parse(null))
        assertEquals(emptyMap<String, Boolean>(), AppLanguages.parse(""))
        assertEquals(mapOf("a.b" to true, "e.f" to true), AppLanguages.parse("a.b=true,noise,=false,c.d=maybe,,e.f=true"))
    }

    @Test fun anAppTwiceKeepsItsLastWordAtTheNewerPlace() {
        assertEquals(mapOf("first" to false, "a.b" to true), AppLanguages.parse("a.b=false,first=false,a.b=true"))
        // A language kept again moves to the newest place, so the oldest goes when the cap is reached.
        assertEquals(mapOf("a" to false, "b" to false, "a.b" to true), AppLanguages.shaped(mapOf("a" to false, "a.b" to false, "b" to false), "a.b", true))
    }
}
