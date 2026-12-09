package ly.anoma.hex.typing

import android.content.Context

/** Words you type often, counted on this phone only and never sent anywhere: a word left as typed
 * (not autocorrected, not in a password, email or address field, not where the field asks not to be
 * learned from) counts once per language; from [FREQUENT] uses it joins your own words
 * ([PersonalWords]), so the strip completes it like a word from Личный словарь. At most [MOST] words are
 * kept per phone, the least recently typed dropped first. The rules are pure ([counted], [frequent],
 * [parse], [join]); [LearnedWordsStore] keeps them in the app's own preferences. */
internal object LearnedWords {
    const val FREQUENT = 2
    const val MOST = 500
    private val WORD = Regex("[\\p{L}']{2,40}")

    /** [all] after [word] was typed once more in [language], newest last; unchanged for something that isn't a word. */
    fun counted(all: Map<String, Int>, language: String, word: String): LinkedHashMap<String, Int> {
        val next = LinkedHashMap(all)
        val lower = word.lowercase()
        if (!WORD.matches(lower) || '|' in language || '=' in language) return next
        val key = "$language|$lower"
        val count = (next.remove(key) ?: 0) + 1
        next[key] = count
        while (next.size > MOST) next.remove(next.keys.first())
        return next
    }

    /** The words of [language] typed at least [FREQUENT] times. */
    fun frequent(all: Map<String, Int>, language: String): List<String> =
        all.filter { it.value >= FREQUENT && it.key.startsWith("$language|") }.map { it.key.substringAfter('|') }

    fun join(all: Map<String, Int>) = all.entries.joinToString("\n") { "${it.key}=${it.value}" }

    fun parse(text: String?): LinkedHashMap<String, Int> {
        val all = LinkedHashMap<String, Int>()
        for (line in text.orEmpty().lineSequence()) {
            val key = line.substringBeforeLast('=', "")
            val count = line.substringAfterLast('=', "").toIntOrNull() ?: continue
            if ('|' in key && count > 0) all[key] = count
        }
        return all
    }
}

/** [LearnedWords] in the app's own storage (no backup, nothing leaves the phone). */
internal class LearnedWordsStore(context: Context) {
    private val prefs = context.getSharedPreferences("learned_words", Context.MODE_PRIVATE)

    /** Counts [word]; true when it just became frequent, so your words should be read again. */
    @Synchronized fun typed(language: String, word: String): Boolean {
        val before = LearnedWords.parse(prefs.getString(KEY, null))
        val after = LearnedWords.counted(before, language, word)
        prefs.edit().putString(KEY, LearnedWords.join(after)).apply()
        val key = "$language|${word.lowercase()}"
        return (before[key] ?: 0) < LearnedWords.FREQUENT && (after[key] ?: 0) >= LearnedWords.FREQUENT
    }

    @Synchronized fun frequent(language: String) = LearnedWords.frequent(LearnedWords.parse(prefs.getString(KEY, null)), language)

    private companion object { const val KEY = "counts" }
}
