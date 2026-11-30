package ly.anoma.hex.keyboard

import ly.anoma.hex.speech.DictationLanguage
import ly.anoma.hex.speech.Spoken
import ly.anoma.hex.speech.typingLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Russian layout (Settings › Keyboard › Russian layout): ЙЦУКЕН's own rows, the two letters its rows
 * hold rather than draw, the symbol pages it shares with the Latin layouts, and the language key beside
 * space that switches between them. */
class RussianLayoutTest {
    private fun page(language: Spoken = Spoken.Russian, symbols: Boolean = false, more: Boolean = false) =
        KeyboardPage(language, symbols, more, shifted = false, locked = false, enter = EnterKey(null, 0))

    /** The letters the rows draw, without the two that hold theirs rather than draw a key. */
    private val plain get() = page().lines.joinToString("").filter { it != 'е' && it != 'ь' }

    @Test fun theRowsAreJtsukensOwn() {
        assertEquals(listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю"), KeyboardLetters.rows("ru"))
        assertEquals(KeyboardLetters.rows(Spoken.Russian.layoutCode), page().lines)
        // Eleven keys on rows 1 and 2, nine between shift and delete, each of them its own cell wide.
        assertEquals(11, KeyboardMetrics.columns(page().lines))
        val side = KeyboardMetrics.sideWidth(page(), page().lines)
        assertEquals(1f, side, 0f)
        assertEquals(1f, (KeyboardMetrics.columns(page().lines) - 2 * side) / page().lines[2].length, 0.0001f)
    }

    @Test fun everyKeyIsItsOwnLowercaseCyrillicLetter() {
        val letters = page().lines.joinToString("")
        assertEquals(31, letters.length)
        assertEquals(letters.length, letters.toSet().size)
        assertTrue(letters.all { it in 'а'..'я' })
        // Shift types the same key's capital, so every letter has one of its own.
        assertTrue(letters.all { it.uppercaseChar() != it })
    }

    @Test fun theRowsHoldЪAndЁRatherThanDrawThem() {
        assertEquals(listOf("е", "ё"), LetterFeedback.options('е', "ru"))
        assertEquals(listOf("ь", "ъ"), LetterFeedback.options('ь', "ru"))
        assertEquals(listOf("Е", "Ё"), LetterFeedback.options('Е', "ru"))
        assertEquals(listOf("Ь", "Ъ"), LetterFeedback.options('Ь', "ru"))
        // Nothing else holds anything: Russian's marks are the same keys every layout shares.
        assertTrue(plain.all { LetterFeedback.options(it, "ru").isEmpty() })
        // A held key offers its letter and its own, with no digit before them (row 1 keeps its corner hints).
        assertEquals(listOf("е", "ё"), LetterFeedback.holds('е', "ru", null))
        assertEquals(listOf("1", "е", "ё"), LetterFeedback.holds('е', "ru", '1'))
    }

    @Test fun theSymbolPagesAreTheLayoutsSharedOnes() {
        for (more in listOf(false, true)) {
            val shown = page(symbols = true, more = more)
            assertEquals(page(Spoken.English, symbols = true, more = more).lines, shown.lines)
            assertEquals(if (more) "<" else ",", shown.commaText)
            assertEquals(if (more) ">" else ".", shown.periodText)
        }
        // The digits and marks of the ?123 page's corner hints stay on the letters, as on every layout.
        assertEquals("1", page().hint(0, 0)?.toString())
        assertEquals("0", page().hint(0, 9)?.toString())
        assertEquals(null, page().hint(1, 0))
    }

    @Test fun theKeysHaveNoTypingModelOfTheirOwn() {
        // No ru.hextm ships: nothing of English's reaches the strip or autocorrects Russian text, and a
        // swipe there types nothing, as for a dictation language without a layout.
        assertEquals(null, typingLayout(Spoken.Russian, DictationLanguage.English))
        assertEquals(null, typingLayout(null, DictationLanguage.Russian))
    }

    @Test fun theLanguageKeySwitchesBetweenRussianAndTheLatinLayout() {
        // The setting on, the key's choice decides; off, the keyboard is the Latin one it always was.
        assertEquals(Spoken.Russian, RussianLayout.layout(enabled = true, chosen = true, pinned = null, dictated = null))
        assertEquals(Spoken.English, RussianLayout.layout(enabled = true, chosen = false, pinned = null, dictated = null))
        assertEquals(Spoken.German, RussianLayout.layout(enabled = false, chosen = true, pinned = Spoken.German, dictated = null))
        // The Latin side is the layout without it: pinned in Settings, else the dictation language's, else English.
        assertEquals(Spoken.French, RussianLayout.layout(true, false, Spoken.French, DictationLanguage.German.layout))
        assertEquals(Spoken.Spanish, RussianLayout.layout(true, false, null, DictationLanguage.Spanish.layout))
        assertEquals(Spoken.English, RussianLayout.layout(true, false, null, DictationLanguage.Polish.layout))
        // Pressing flips the choice, whichever side shows.
        assertEquals(true, RussianLayout.pressed(false))
        assertEquals(false, RussianLayout.pressed(true))
    }

    @Test fun theLanguageKeyNamesTheLayoutItSwitchesTo() {
        assertEquals("RU", RussianLayout.label(Spoken.English, Spoken.English))
        assertEquals("RU", RussianLayout.label(Spoken.German, Spoken.German))
        assertEquals("EN", RussianLayout.label(Spoken.Russian, Spoken.English))
        assertEquals("FR", RussianLayout.label(Spoken.Russian, Spoken.French))
    }

    @Test fun theSpaceBarNamesTheLanguageOfTheKeysShowing() {
        // The bar reads the showing layout ([RussianLayout.layout], what KeyPlaneView.refreshSpace draws),
        // never the dictation language its hold opens: the Russian keys say Русский even while dictating
        // English, and the Latin side names its own layout, the pinned one included.
        assertEquals("Русский", RussianLayout.layout(true, true, null, DictationLanguage.English.layout).label)
        assertEquals("English", RussianLayout.layout(true, false, null, DictationLanguage.English.layout).label)
        assertEquals("Deutsch", RussianLayout.layout(true, false, Spoken.German, DictationLanguage.English.layout).label)
        assertEquals("Norsk", RussianLayout.layout(true, false, null, DictationLanguage.Norwegian.layout).label)
    }

    @Test fun theKeysKeepTheLatinSymbolsOfTheirSpots() {
        // Rows 2 and 3 keep the Latin key's symbol at the same place, row 1 its top-row set for where the
        // number row has taken the digits, and nothing lies past the Latin rows' end.
        assertEquals("@", LetterFeedback.letterSymbol('ф')?.toString())
        assertEquals("?", LetterFeedback.letterSymbol('ь')?.toString())
        assertEquals("*", LetterFeedback.letterSymbol('я')?.toString())
        assertEquals("%", LetterFeedback.letterSymbol('й', topRow = true)?.toString())
        assertEquals("}", LetterFeedback.letterSymbol('з', topRow = true)?.toString())
        assertNull(LetterFeedback.letterSymbol('х', topRow = true))
        assertNull(LetterFeedback.letterSymbol('ж'))
        assertNull(LetterFeedback.letterSymbol('э'))
        assertNull(LetterFeedback.letterSymbol('б'))
        assertNull(LetterFeedback.letterSymbol('ю'))
        // A held key offers its spot's symbol first and its own letters after: ъ stays on ь, ё on е.
        // The place, not the sound: е sits on t's key and у on e's, as the physical rows line up.
        assertEquals(listOf("?", "ь", "ъ"), LetterFeedback.holds('ь', "ru", null, symbolsOnLetters = true))
        assertEquals(listOf("@"), LetterFeedback.holds('ф', "ru", null, symbolsOnLetters = true))
        assertEquals(listOf("[", "е", "ё"), LetterFeedback.holds('е', "ru", null, symbolsOnLetters = true, topRow = true))
        assertEquals(listOf("|"), LetterFeedback.holds('у', "ru", null, symbolsOnLetters = true, topRow = true))
        assertEquals(listOf("е", "ё"), LetterFeedback.holds('е', "ru", null))
        // Row 1 keeps its digit by place first, as on the Latin keys, ё following it on е.
        assertEquals(listOf("1"), LetterFeedback.holds('й', "ru", '1'))
        assertEquals(listOf("5", "е", "ё"), LetterFeedback.holds('е', "ru", '5'))
        // The corner hints read the same by place: the digit while the number row is off, its spot's
        // symbol when the row has taken it away.
        assertEquals("1", page().hint(0, 0)?.toString() ?: LetterFeedback.letterSymbol('й', topRow = true)?.toString())
        val numbered = page().copy(numberRow = true)
        assertNull(numbered.hint(0, 0))
        assertEquals("%", numbered.hint(0, 0) ?: LetterFeedback.letterSymbol('й', topRow = true)?.toString())
        assertEquals("?", numbered.hint(2, 6) ?: LetterFeedback.letterSymbol('ь')?.toString())
    }
}
