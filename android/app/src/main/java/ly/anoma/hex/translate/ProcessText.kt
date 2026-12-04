package ly.anoma.hex.translate

import android.content.Intent
import ly.anoma.hex.keyboard.TranslateLang
import ly.anoma.hex.keyboard.TranslatePair

/** What another app handed Hex from its text-selection menu (ACTION_PROCESS_TEXT): the selected text and whether the
 * field it came from takes a replacement. Null when there is nothing to translate. */
internal data class ProcessTextRequest(val text: String, val editable: Boolean)

internal object ProcessText {
    const val ACTION = Intent.ACTION_PROCESS_TEXT
    const val EXTRA_TEXT = Intent.EXTRA_PROCESS_TEXT
    const val EXTRA_READONLY = Intent.EXTRA_PROCESS_TEXT_READONLY
    /** The menu translates at most this much of a selection. A longer one is cut, the window says so, and its
     * translation can be copied but never replaces the whole selection. */
    const val MAX_CHARS = 4000

    /** The selection as the menu takes it: trimmed, and editable unless the app said its field is read-only. */
    fun read(text: CharSequence?, readonly: Boolean?): ProcessTextRequest? {
        val trimmed = text?.toString()?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return ProcessTextRequest(trimmed, readonly != true)
    }

    /** The text that goes to the translator and whether it had to be cut. */
    fun source(text: String): Pair<String, Boolean> = text.take(MAX_CHARS) to (text.length > MAX_CHARS)
}

/** The writing a selection is in, as far as its letters tell: enough to tell Russian from the Latin languages and
 * Chinese, which is all the menu needs to choose its direction. */
internal enum class Script(val language: TranslateLang) {
    Cyrillic(TranslateLang.Ru), Latin(TranslateLang.En), Han(TranslateLang.Zh);

    companion object {
        /** The script most of [text]'s letters are in, or null when it has none. */
        fun of(text: String): Script? {
            val counts = IntArray(entries.size)
            for (c in text) {
                val script = when {
                    c in 'Ѐ'..'ԯ' -> Cyrillic
                    c in 'A'..'Z' || c in 'a'..'z' || c in 'À'..'ɏ' || c in 'Ḁ'..'ỿ' -> Latin
                    c in '㐀'..'䶿' || c in '一'..'鿿' || c in '豈'..'﫿' -> Han
                    else -> null
                } ?: continue
                counts[script.ordinal]++
            }
            val best = counts.indices.maxByOrNull { counts[it] } ?: return null
            return entries[best].takeIf { counts[best] > 0 }
        }

        /** The script a language is written in (the Latin languages share one). */
        fun of(lang: TranslateLang): Script = when (lang) {
            TranslateLang.Ru, TranslateLang.Uk -> Cyrillic
            TranslateLang.Zh -> Han
            else -> Latin
        }
    }
}

/** The pair the menu translates with. The target is the translator's own from Settings (the keyboard's translator mode
 * keeps it): the pair's target, unless the selection is written in that language's script and the pair's other
 * language isn't — then the pair's other language, so the menu never hands back what it was given; where both share a
 * script (Russian and Ukrainian) it can't tell, and the pair's own direction stands. While the pair is still the one
 * the keyboard starts with, never changed, the menu reads into Russian whatever isn't Russian and Russian into English.
 * The source language is guessed from the selection's script among the pair's languages, else the script's own. */
internal fun menuPair(pair: TranslatePair, chosen: Boolean, text: String): TranslatePair {
    val script = Script.of(text)
    val target = when {
        !chosen -> if (script == Script.Cyrillic) TranslateLang.En else TranslateLang.Ru
        script != null && Script.of(pair.to) == script && Script.of(pair.from) != script -> pair.from
        else -> pair.to
    }
    val source = script?.let { s -> listOf(pair.from, pair.to).firstOrNull { it != target && Script.of(it) == s } }
        ?: script?.language?.takeIf { it != target }
        ?: pair.from.takeIf { it != target } ?: pair.to
    return TranslatePair(source, target)
}
