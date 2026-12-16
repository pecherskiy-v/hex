package ly.anoma.hex.typing

import android.content.ContentResolver
import android.content.ContentValues
import android.provider.UserDictionary

/** One word of Android's personal dictionary, as the editor keeps it: the word itself, the shortcut that
 * offers it (null for none) and the language it belongs to (null for every language). */
internal data class UserWord(val id: Long, val word: String, val shortcut: String?, val locale: String?)

/** Settings › Keyboard › Личный словарь: the words Android's own personal dictionary keeps
 * (UserDictionary.Words) — the store the keyboard suggests from ([PersonalWords]) — read and written as
 * Hex being the enabled keyboard allows. Where Android refuses the read, [read] says null and the page
 * offers the system's own screen instead. The editor's pure rules sit in [problem] and [matching]. */
internal class PersonalDictionary(private val resolver: ContentResolver) {

    /** The words kept, alphabetical; null where Android refuses the read. */
    fun read(): List<UserWord>? {
        val kept = ArrayList<UserWord>()
        try {
            resolver.query(UserDictionary.Words.CONTENT_URI, PROJECTION, null, null, null)?.use { rows ->
                while (rows.moveToNext()) kept.add(UserWord(rows.getLong(0), rows.getString(1).orEmpty(),
                    rows.getString(2)?.takeIf { it.isNotEmpty() }, rows.getString(3)?.takeIf { it.isNotEmpty() }))
            } ?: return null
        } catch (_: RuntimeException) {
            return null
        }
        kept.sortBy { it.word.lowercase() }
        return kept
    }

    /** [add]s a word, or [change]s the one [id] names. False where Android refuses the write. */
    fun add(word: String, shortcut: String?, locale: String?): Boolean = write(null, word, shortcut, locale)
    fun change(id: Long, word: String, shortcut: String?, locale: String?): Boolean = write(id, word, shortcut, locale)

    fun drop(id: Long): Boolean = try {
        resolver.delete(UserDictionary.Words.CONTENT_URI, "${UserDictionary.Words._ID} = ?", arrayOf(id.toString())) > 0
    } catch (_: RuntimeException) {
        false
    }

    /** Labs › Keyboard › Learn new words (#3020): [word] joins the dictionary for [language]'s locale, as Android's
     * own settings add it (the frequency above, no shortcut); false where Android refuses the write. The current input
     * method may change the dictionary without a permission; the keyboard's content observer reads the change back.
     * Call off the main thread. */
    fun add(word: String, language: String): Boolean = write(null, word, null, language)

    /** Labs › Keyboard › Learn new words: takes the entry [add] made for [word] in [language] out again (its line in the
     * strip was tapped). Any failure leaves the dictionary as it was. */
    fun remove(word: String, language: String): Boolean = try {
        resolver.delete(UserDictionary.Words.CONTENT_URI,
            "${UserDictionary.Words.WORD}=? AND ${UserDictionary.Words.LOCALE}=?",
            arrayOf(word, language)) > 0
    } catch (_: RuntimeException) {
        false
    }

    private fun write(id: Long?, word: String, shortcut: String?, locale: String?): Boolean = try {
        // The frequency Gboard writes: normal words, offered among the rest.
        val values = ContentValues(4).apply {
            put(UserDictionary.Words.WORD, word)
            put(UserDictionary.Words.FREQUENCY, 250)
            if (shortcut.isNullOrEmpty()) putNull(UserDictionary.Words.SHORTCUT) else put(UserDictionary.Words.SHORTCUT, shortcut)
            if (locale == null) putNull(UserDictionary.Words.LOCALE) else put(UserDictionary.Words.LOCALE, locale)
        }
        if (id == null) resolver.insert(UserDictionary.Words.CONTENT_URI, values) != null
        else resolver.update(UserDictionary.Words.CONTENT_URI, values, "${UserDictionary.Words._ID} = ?", arrayOf(id.toString())) > 0
    } catch (_: RuntimeException) {
        false
    }

    companion object {
        private val PROJECTION = arrayOf(UserDictionary.Words._ID, UserDictionary.Words.WORD,
            UserDictionary.Words.SHORTCUT, UserDictionary.Words.LOCALE)
        /** The longest word Android's own dictionary keeps. */
        const val LONGEST = 48

        /** The languages the editor offers a word for: every language, Russian or English. */
        val LANGUAGES = listOf<String?>(null, "ru", "en")

        /** Why the editor refuses a word, if it does: empty, too long, or one the dictionary already
         * keeps exactly ([kept], without [editing] itself — the word it stands for may be re-saved). */
        fun problem(word: String, shortcut: String?, locale: String?, kept: List<UserWord>, editing: Long?): Problem? = when {
            word.isBlank() -> Problem.Empty
            word.length > LONGEST -> Problem.Length
            kept.any { it.id != editing && it.word.equals(word, ignoreCase = true) && it.shortcut == shortcut && it.locale == locale } -> Problem.Duplicate
            else -> null
        }

        /** The words the search shows: a word or its shortcut carrying the query. */
        fun matching(words: List<UserWord>, query: String): List<UserWord> {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return words
            return words.filter { it.word.lowercase().contains(q) || it.shortcut?.lowercase()?.contains(q) == true }
        }
    }

    /** Why the editor refuses a word. Empty only stops the Save button; the rest are said under the field. */
    enum class Problem { Empty, Length, Duplicate }
}
