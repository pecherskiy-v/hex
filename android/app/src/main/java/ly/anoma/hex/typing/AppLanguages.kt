package ly.anoma.hex.typing

import android.content.Context
import android.content.SharedPreferences

/** Settings › Keyboard › Remember the language in each app: the side of the keys each app was last typed
 * in, kept in the app's own storage as "package=russian,other=false" — newest last, so the oldest goes
 * when one more app than [MOST] keeps a language. Package names and a boolean each; nothing ever leaves
 * the phone. Password, email and URL fields keep nothing, so a card number's field never becomes an app's
 * language. */
internal class AppLanguages internal constructor(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    /** The language [app] was last typed in: true for the Russian rows, false for the Latin ones; null
     * while nothing is kept for it. */
    fun languageOf(app: String): Boolean? = kept()[app]

    /** Keeps [russian] as the language last typed in [app]. */
    fun keep(app: String, russian: Boolean) {
        if (app.isEmpty()) return
        prefs.edit().putString(KEY, join(shaped(kept(), app, russian))).apply()
    }

    /** Every kept language, oldest first. */
    fun kept(): Map<String, Boolean> = parse(prefs.getString(KEY, null))

    /** Settings › Keyboard › Forget them all. */
    fun clear() = prefs.edit().remove(KEY).apply()

    companion object {
        const val FILE = "appLanguages"
        const val KEY = "languages"

        /** How many apps keep a language; the oldest written goes when one more joins. */
        const val MOST = 200

        /** The kept languages as their text: "app=true,other=false", newest last. */
        fun join(all: Map<String, Boolean>): String =
            all.entries.joinToString(",") { (app, russian) -> "$app=$russian" }

        /** The text as it was kept: anything shaped wrong is left out, and an app twice keeps its last
         * word, at the newer place. */
        fun parse(text: String?): Map<String, Boolean> {
            if (text.isNullOrEmpty()) return emptyMap()
            val all = LinkedHashMap<String, Boolean>()
            for (entry in text.split(',')) {
                val app = entry.substringBefore('=').trim()
                val russian = entry.substringAfter('=', "")
                if (app.isEmpty() || (russian != "true" && russian != "false")) continue
                all.remove(app)
                all[app] = russian == "true"
            }
            return all
        }

        /** [all] with [app] kept as [russian], newest last and no more than [MOST] apps in all. */
        fun shaped(all: Map<String, Boolean>, app: String, russian: Boolean): Map<String, Boolean> {
            if (app.isEmpty()) return all
            val next = LinkedHashMap(all)
            next.remove(app)
            next[app] = russian
            while (next.size > MOST) next.remove(next.keys.first())
            return next
        }
    }
}
