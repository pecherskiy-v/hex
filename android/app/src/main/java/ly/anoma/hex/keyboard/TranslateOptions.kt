package ly.anoma.hex.keyboard

import android.content.Context

/** Translator mode's saved settings, read and written by the keyboard and by Settings › Keyboard › Translation
 * languages: on or off, the pair, whether packs download over Wi-Fi only (on by default), and the pairs used
 * lately. Nothing here leaves the phone. */
internal class TranslatorOptions(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var on: Boolean
        get() = prefs.getBoolean("on", false)
        set(value) { prefs.edit().putBoolean("on", value).apply() }

    /** The pair the mode translates with; an older save's unknown language falls back to Russian → English. */
    var pair: TranslatePair
        get() = TranslatePair(TranslateLanguages.of(prefs.getString("from", null)) ?: TranslateLang.Ru,
            TranslateLanguages.of(prefs.getString("to", null)) ?: TranslateLang.En)
        set(value) {
            prefs.edit().putString("from", value.from.code).putString("to", value.to.code).apply()
            remember(value)
        }

    /** Whether the person has chosen a pair at all: false while the keyboard still starts with its own RU→EN,
     * which the text-selection menu (ProcessText) reads as "into Russian, or into English from Russian". */
    val pairChosen get() = prefs.contains("to")

    /** Whether a language pack downloads over Wi-Fi only. On by default: a pack is about 30 MB. */
    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifiOnly", true)
        set(value) { prefs.edit().putBoolean("wifiOnly", value).apply() }

    /** The pairs used lately, newest first, at most [MOST]. */
    var recent: List<TranslatePair>
        get() = prefs.getString("recent", null).orEmpty().split(',').mapNotNull(::parse).take(MOST)
        private set(value) {
            val kept = value.take(MOST)
            prefs.edit().putString("recent", kept.joinToString(",") { "${it.from.code}>${it.to.code}" }).apply()
        }

    /** Puts [pair] first among the pairs used lately, once in the list, and forgets past [MOST]. */
    fun remember(pair: TranslatePair) { recent = listOf(pair) + recent.filter { it != pair } }

    companion object {
        const val FILE = "translator"
        /** The pairs the panel shows on top. */
        const val MOST = 5

        private fun parse(text: String): TranslatePair? {
            val (from, to) = text.split('>').takeIf { it.size == 2 } ?: return null
            val a = TranslateLanguages.of(from) ?: return null
            val b = TranslateLanguages.of(to) ?: return null
            return TranslatePair(a, b)
        }
    }
}

/** Whether a language pack may download now. [wifiOnly] is Settings › Keyboard › Translation languages' switch. */
internal object DownloadRules {
    /** What a person's own download request does over mobile data with the switch on. */
    enum class Verdict { Start, Ask }

    /** A person asked for a download: at once over Wi-Fi or with the switch off, over mobile data only after
     * they confirm (the switch is theirs to override, not the app's). */
    fun asked(wifiOnly: Boolean, onWifi: Boolean): Verdict = if (wifiOnly && !onWifi) Verdict.Ask else Verdict.Start

    /** The translator warming a pair on its own: over Wi-Fi, or over anything with the switch off — never over
     * mobile data on its own. */
    fun automatic(wifiOnly: Boolean, onWifi: Boolean): Boolean = !wifiOnly || onWifi
}
