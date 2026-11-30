package ly.anoma.hex.typing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Own hold symbols' own shaping: the JSON the preference keeps, the editor's validation and the entries'
 * order (OwnHolds' companion — the class itself wraps the preference). */
class OwnHoldsTest {
    @Test fun theJsonReadsWhatItKeeps() {
        assertTrue(OwnHolds.parse(null).isEmpty())
        assertTrue(OwnHolds.parse("").isEmpty())
        assertEquals(mapOf('а' to listOf("«", "»")), OwnHolds.parse("""{"а":["«","»"]}"""))
        assertEquals(mapOf('а' to listOf("«", "»"), 'q' to listOf("@")), OwnHolds.parse("""{"а":["«","»"],"q":["@"]}"""))
        // A capital key is the letter's own lowercase one.
        assertEquals(mapOf('ф' to listOf("1")), OwnHolds.parse("""{"Ф":["1"]}"""))
        // Empty options keep nothing.
        assertTrue(OwnHolds.parse("""{"а":[]}""").isEmpty())
        assertTrue(OwnHolds.parse("""{"а":["",""]}""").isEmpty())
    }

    @Test fun theJsonRefusesWhatItIsNot() {
        // Not JSON, or JSON of another shape: nothing, never a broken keyboard.
        assertTrue(OwnHolds.parse("not json").isEmpty())
        assertTrue(OwnHolds.parse("[\"а\"]").isEmpty())
        assertTrue(OwnHolds.parse("\"а\"").isEmpty())
        assertTrue(OwnHolds.parse("""{"а":"«"}""").isEmpty())
        assertTrue(OwnHolds.parse("""{"аб":["«"]}""").isEmpty())
        assertTrue(OwnHolds.parse("""{"а":["«",1]}""").isEmpty())
        assertTrue(OwnHolds.parse("""{"а":["«"],"а":["»"]}""").isEmpty())
    }

    @Test fun joinEscapesAsJsonAsksAndParsesBack() {
        assertEquals("""{"а":["«","»"]}""", OwnHolds.join(linkedMapOf('а' to listOf("«", "»"))))
        // The quote, the slash and the controls are escaped; anything else passes as it is.
        assertEquals("""{"q":["a\"b\\c\n\t"]}""", OwnHolds.join(linkedMapOf('q' to listOf("a\"b\\c\n\t"))))
        assertEquals("""{"x":[""]}""", OwnHolds.join(linkedMapOf('x' to listOf(""))))
        val all = linkedMapOf('а' to listOf("«", "»"), 'q' to listOf("q@ex.com", " — "))
        assertEquals(all, OwnHolds.parse(OwnHolds.join(all)))
        assertEquals("{}", OwnHolds.join(linkedMapOf()))
    }

    @Test fun puttingReplacesTheLetterAndDroppingTakesItAway() {
        val all = linkedMapOf('а' to listOf("«"), 'q' to listOf("@"))
        assertEquals(linkedMapOf('а' to listOf("«"), 'q' to listOf("1", "2")), OwnHolds.shaped(all, 'q', listOf("1", "2")))
        // A capital letter is its lowercase one.
        assertEquals(linkedMapOf('а' to listOf("«"), 'q' to listOf("!")), OwnHolds.shaped(all, 'Q', listOf("!")))
        assertEquals(linkedMapOf('q' to listOf("@")), OwnHolds.dropped(all, 'а'))
        // Empty options take the letter away.
        assertEquals(linkedMapOf('q' to listOf("@")), OwnHolds.shaped(all, 'а', emptyList()))
        assertEquals(all, OwnHolds.dropped(all, 'z'))
    }

    @Test fun theEditorRefusesWhatDoesNotFit() {
        assertEquals(OwnHoldProblem.NoLetter, OwnHolds.problem("", listOf("«")))
        assertEquals(OwnHoldProblem.NoLetter, OwnHolds.problem("аб", listOf("«")))
        // Only keys the keyboard has: the letters of its rows, the digits, the symbol pages' marks.
        assertEquals(OwnHoldProblem.NotAKey, OwnHolds.problem("ø", listOf("«")))
        assertEquals(OwnHoldProblem.NotAKey, OwnHolds.problem("þ", listOf("«")))
        assertNull(OwnHolds.problem("1", listOf("¹")))
        assertEquals(OwnHoldProblem.NoOptions, OwnHolds.problem("а", emptyList()))
        assertEquals(OwnHoldProblem.TooLong, OwnHolds.problem("а", listOf("x".repeat(OwnHolds.LONGEST + 1))))
        assertEquals(OwnHoldProblem.TooMany, OwnHolds.problem("а", (1..OwnHolds.MOST + 1).map { "$it" }))
        // What fits: every letter of both rows, capital or not, with its options.
        assertNull(OwnHolds.problem("а", listOf("«", "»")))
        assertNull(OwnHolds.problem("Q", listOf("q@ex.com")))
        assertNull(OwnHolds.problem("ф", List(OwnHolds.MOST) { "ф" }))
        assertNull(OwnHolds.problem("z", listOf("x".repeat(OwnHolds.LONGEST))))
    }

    @Test fun theRowsOwnLettersAreTheTwoLayouts() {
        // Russian's Ё and Ъ hold on other keys (е and ь): they are no keys of their own.
        assertTrue('ё' !in OwnHolds.letters); assertTrue('ъ' !in OwnHolds.letters)
        assertTrue('й' in OwnHolds.letters); assertTrue('ю' in OwnHolds.letters)
        assertTrue('q' in OwnHolds.letters); assertTrue('m' in OwnHolds.letters)
    }

    @Test fun entriesMayHoldTheDigitsAndTheSymbolPagesToo() {
        // The number row's digits and the ?123 and =< pages' marks are keys like the letters, each with
        // their own hold options.
        for (key in listOf('1', '0', '@', '$', '!', '?', '%', '£', '[', '\\', '~'))
            assertTrue(key.toString(), key in OwnHolds.letters)
        // What is on no key holds nothing.
        for (key in listOf('þ', 'ą', ' ')) assertTrue(key.toString(), key !in OwnHolds.letters)
    }

    @Test fun theCornerShowsTheFirstOwnOptionBeforeTheDigitAndTheSymbol() {
        // The quick hold types the first of the key's own options, so the corner names that one, not the
        // standard symbol it also holds; without own options the digit, then the standard symbol.
        assertEquals("«", OwnHolds.cornerHint(listOf("«", "»"), '1', '@'))
        assertEquals("1", OwnHolds.cornerHint(emptyList(), '1', '@'))
        assertEquals("@", OwnHolds.cornerHint(emptyList(), null, '@'))
        assertNull(OwnHolds.cornerHint(emptyList(), null, null))
    }
}