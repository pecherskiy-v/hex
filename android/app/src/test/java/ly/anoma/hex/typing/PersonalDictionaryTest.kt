package ly.anoma.hex.typing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Личный словарь's own rules (PersonalDictionary's companion — the class itself wraps the store): what
 * the editor refuses, and what the search shows. */
class PersonalDictionaryTest {
    private val kept = listOf(
        UserWord(1, "спасибо", "спс", null),
        UserWord(2, "thanks", "thx", "en"),
        UserWord(3, "Хексе", null, "ru"),
    )

    @Test fun aWordAlreadyKeptExactlyIsRefusedItsOwnDuplicate() {
        // The same word with the same shortcut and language is a duplicate; any difference is a new entry.
        assertEquals(PersonalDictionary.Problem.Duplicate,
            PersonalDictionary.problem("спасибо", "спс", null, kept, editing = null))
        assertEquals(PersonalDictionary.Problem.Duplicate,
            PersonalDictionary.problem("Спасибо", "спс", null, kept, editing = null))
        assertEquals(null, PersonalDictionary.problem("спасибо", null, null, kept, editing = null))
        assertEquals(null, PersonalDictionary.problem("спасибо", "спс", "ru", kept, editing = null))
        assertEquals(null, PersonalDictionary.problem("благодарю", "спс", null, kept, editing = null))
        // The word being edited never stands in its own way.
        assertEquals(null, PersonalDictionary.problem("спасибо", "спс", null, kept, editing = 1))
    }

    @Test fun anEmptyOrOverlongWordIsRefused() {
        assertEquals(PersonalDictionary.Problem.Empty, PersonalDictionary.problem("", null, null, kept, editing = null))
        assertEquals(PersonalDictionary.Problem.Empty, PersonalDictionary.problem("  ", null, null, kept, editing = null))
        assertEquals(null, PersonalDictionary.problem("привет".repeat(8), null, null, kept, editing = null))
        assertEquals(PersonalDictionary.Problem.Length,
            PersonalDictionary.problem("привет".repeat(8) + "р", null, null, kept, editing = null))
    }

    @Test fun theSearchShowsWordsAndShortcutsCarryingIt() {
        fun find(query: String) = PersonalDictionary.matching(kept, query).map { it.word }
        assertEquals(listOf("спасибо", "thanks", "Хексе"), find(""))
        assertEquals(listOf("спасибо"), find("си"))
        assertEquals(listOf("Хексе"), find("ХЕ"))
        assertEquals(listOf("thanks"), find("THX"))
        assertEquals(listOf("спасибо"), find(" спс "))
        assertTrue(find("нет такого").isEmpty())
    }
}
