package ly.anoma.hex.typing

import android.content.Context
import ly.anoma.hex.keyboard.KeyboardLetters
import ly.anoma.hex.words.Json
import ly.anoma.hex.words.StrictJson

/** Settings › Оформление › Own hold symbols: what a held key offers of your own, before the standard
 * options. One entry a key of the Russian or the Latin rows, the number row's digits or the ?123 and =<
 * pages' marks, with its own strings; kept as JSON in the typing preferences — {"а":["«","»"],"q":
 * ["q@ex.com"]} — written here and read strictly, as the words file is ([StrictJson]), the shaping pure
 * for tests. */
internal class OwnHolds(context: Context) {
    private val prefs = context.getSharedPreferences("typing", Context.MODE_PRIVATE)

    /** The [letter] key's own options, in their kept order, as its hold shows them first; none by default. */
    fun holds(letter: Char): List<String> = read()[letter.lowercaseChar()].orEmpty()

    fun put(letter: Char, options: List<String>) {
        prefs.edit().putString(KEY, join(shaped(read(), letter, options))).apply()
    }

    fun drop(letter: Char) {
        prefs.edit().putString(KEY, join(dropped(read(), letter))).apply()
    }

    /** The entries as kept, a letter and its options, in their kept order. */
    fun entries(): List<Pair<Char, List<String>>> = read().map { (letter, options) -> letter to options }

    private fun read(): Map<Char, List<String>> = parse(prefs.getString(KEY, null))

    companion object {
        /** The typing preferences' own name for the JSON. */
        const val KEY = "ownHolds"
        /** How many options one key keeps: what a held key's menu has room for of its own. */
        const val MOST = 8
        /** How long one option may run: symbols and short strings, as a hold types them. */
        const val LONGEST = 48

        /** The keys an entry may hold options for: the Russian rows' own letters and the Latin ones's, the
         * number row's digits, and the marks of the ?123 and =< pages. */
        val letters: Set<Char> by lazy {
            (KeyboardLetters.rows("ru") + KeyboardLetters.rows("en") + KeyboardLetters.numbers() +
                KeyboardLetters.symbols()).joinToString("").toSet()
        }

        /** The corner hint a key shows for what a quick hold types: its first own option, else the row's
         * digit, else the standard symbol it holds; none while it holds none of them. */
        fun cornerHint(own: List<String>, digit: Char?, symbol: Char?): String? =
            own.firstOrNull() ?: digit?.toString() ?: symbol?.toString()

        /** The JSON as kept: a letter's own options under its lowercase key, empty ones dropped. Anything
         * else the file says is left out, so a hand-edited mess never breaks the keys. */
        fun parse(json: String?): Map<Char, List<String>> {
            if (json.isNullOrEmpty()) return emptyMap()
            val obj = runCatching { StrictJson.parse(json) as? Json.Obj }.getOrNull() ?: return emptyMap()
            val all = LinkedHashMap<Char, List<String>>()
            for ((key, value) in obj.members) {
                val letter = key.singleOrNull()?.lowercaseChar() ?: continue
                val array = value as? Json.Arr ?: continue
                if (array.items.any { it !is Json.Str }) continue
                val options = array.items.map { (it as Json.Str).value }.filter { it.isNotEmpty() }
                if (options.isNotEmpty()) all[letter] = options
            }
            return all
        }

        /** The map as its JSON: {"а":["«","»"]}, keys in their kept order, strings escaped as JSON asks. */
        fun join(all: Map<Char, List<String>>): String = all.entries.joinToString(",", "{", "}") { (letter, options) ->
            quoted(letter.toString()) + ":[" + options.joinToString(",") { quoted(it) } + "]"
        }

        /** [letter]'s own [options] among [all], in the letter's own place; empty options take it away. */
        fun shaped(all: Map<Char, List<String>>, letter: Char, options: List<String>): Map<Char, List<String>> =
            if (options.isEmpty()) dropped(all, letter) else LinkedHashMap(all).apply { put(letter.lowercaseChar(), options) }

        fun dropped(all: Map<Char, List<String>>, letter: Char): Map<Char, List<String>> = all - letter.lowercaseChar()

        /** What is wrong with an entry as typed, or null when the letter is one of the keys' own and its
         * options fit. */
        fun problem(letter: String, options: List<String>): OwnHoldProblem? = when {
            letter.length != 1 -> OwnHoldProblem.NoLetter
            letter[0].lowercaseChar() !in letters -> OwnHoldProblem.NotAKey
            options.isEmpty() -> OwnHoldProblem.NoOptions
            options.size > MOST -> OwnHoldProblem.TooMany
            options.any { it.isEmpty() || it.length > LONGEST } -> OwnHoldProblem.TooLong
            else -> null
        }

        /** A string as JSON writes it: quoted, with the quote, the slash and the controls escaped. */
        private fun quoted(text: String): String = StringBuilder().append('"').apply {
            for (c in text) when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
            }
        }.append('"').toString()
    }
}

/** Why Own hold symbols' editor refuses what was typed. */
internal enum class OwnHoldProblem { NoLetter, NotAKey, NoOptions, TooMany, TooLong }
