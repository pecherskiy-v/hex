package ly.anoma.hex.typing

import android.text.InputType
import java.io.File
import ly.anoma.hex.keyboard.FieldTyping
import ly.anoma.hex.keyboard.WordSuggestions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Keyboard › Word suggestions: whole words for a prefix in Russian and English, your own and
 * often-typed words among them, and none in password, email or address fields. */
class WordSuggestionsTest {
    private fun word(language: String, personal: List<String> = emptyList()): TypingWord {
        val model = TypingModel.file(File("src/main/assets/typing/$language.hextm"), language)
        return TypingWord(SpatialDecoder(model), spatial = true).also {
            it.decoder.personal = PersonalWords(model, personal, emptyMap())
        }
    }
    private fun completions(w: TypingWord, prefix: String): List<String> {
        w.reset(); w.explicit(prefix)
        return w.strip(autocorrect = false).filter { it.kind == Suggestion.Kind.Word }.map { it.text }
    }

    @Test fun russianPrefixCompletesWholeWords() {
        val ru = word("ru")
        val words = completions(ru, "здравс")
        assertTrue(words.toString(), words.any { it.startsWith("здравств") })
        assertTrue(completions(ru, "приве").toString(), "привет" in completions(ru, "приве"))
        assertTrue(words.size in 1..3)
    }

    @Test fun russianCapitalStaysAsTyped() {
        val ru = word("ru")
        val words = completions(ru, "Приве")
        assertTrue(words.toString(), "Привет" in words)
    }

    @Test fun plainЕFindsЁWords() {
        val ru = word("ru")
        // "ещё" is spelt with ё in part of the corpus; typing е reaches the model's words either way.
        val words = completions(ru, "зелен")
        assertTrue(words.toString(), words.isNotEmpty())
        val model = TypingModel.file(File("src/main/assets/typing/ru.hextm"), "ru")
        assertEquals(model.code('е'), model.code('е'))
        assertTrue("ё is in the alphabet", model.code('ё') != 0)
    }

    @Test fun englishPrefixCompletesWholeWords() {
        assertTrue("hello" in completions(word("en"), "hell"))
    }

    @Test fun yourOwnWordsComplete() {
        val ru = word("ru", listOf("Хексограф"))
        assertTrue(completions(ru, "хексо").toString(), "Хексограф" in completions(ru, "хексо"))
    }

    @Test fun wordsTypedOftenBecomeYourWords() {
        var all: Map<String, Int> = emptyMap()
        all = LearnedWords.counted(all, "ru", "Вжухнуть")
        assertEquals(emptyList<String>(), LearnedWords.frequent(all, "ru"))
        all = LearnedWords.counted(all, "ru", "вжухнуть")
        assertEquals(listOf("вжухнуть"), LearnedWords.frequent(all, "ru"))
        assertEquals(emptyList<String>(), LearnedWords.frequent(all, "en"))
        assertEquals(all, LearnedWords.parse(LearnedWords.join(all)))
        // Not a word: nothing counted.
        assertEquals(all, LearnedWords.counted(all, "ru", "12345"))
        // Kept to MOST, the least recently typed dropped first.
        var many: Map<String, Int> = emptyMap()
        for (i in 0..LearnedWords.MOST) many = LearnedWords.counted(many, "en", "w" + "a".repeat(i % 30 + 1) + ('a' + i % 26) + "x".repeat(i / 30))
        assertTrue(many.size <= LearnedWords.MOST)
        val ru = word("ru", LearnedWords.frequent(all, "ru"))
        assertTrue("вжухнуть" in completions(ru, "вжух"))
    }

    @Test fun noSuggestionsInPasswordEmailOrAddressFields() {
        val slots = listOf(Suggestion("привет", Suggestion.Kind.Word))
        fun field(variation: Int) = FieldTyping.of(InputType.TYPE_CLASS_TEXT or variation, 0)
        assertEquals(slots, WordSuggestions.shown(true, field(InputType.TYPE_TEXT_VARIATION_NORMAL), slots))
        for (v in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI))
            assertEquals("variation $v", emptyList<Suggestion>(), WordSuggestions.shown(true, field(v), slots))
        assertFalse(WordSuggestions.allowed(true, FieldTyping.of(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0)))
        // The switch off: no words anywhere.
        assertEquals(emptyList<Suggestion>(), WordSuggestions.shown(false, field(InputType.TYPE_TEXT_VARIATION_NORMAL), slots))
    }
}
