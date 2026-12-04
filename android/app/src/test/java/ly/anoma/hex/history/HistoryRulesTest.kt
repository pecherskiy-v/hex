package ly.anoma.hex.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** History's rules with no file and no Android: what is kept, for how long, in what order, and how it is searched. */
class HistoryRulesTest {
    private val now = 1_700_000_000_000L
    private val day = HistoryRules.DAY_MS
    private fun entry(id: Long, at: Long = now - id * 60_000, kind: HistoryKind = HistoryKind.Dictation,
                      text: String = "текст $id", source: String? = null) = HistoryEntry(id, at, kind, text, source)
    private fun List<HistoryEntry>.ids() = map { it.id }

    @Test fun keptTextIsTrimmedCutToSizeAndNeverBlank() {
        assertEquals("привет", HistoryRules.kept("  привет\n\n"))
        assertEquals(HistoryRules.MAX_TEXT, HistoryRules.kept("x".repeat(HistoryRules.MAX_TEXT + 500))!!.length)
        assertNull(HistoryRules.kept("   \n\t "))
        assertNull(HistoryRules.kept(""))
        assertNull(HistoryRules.kept(null))
    }

    @Test fun entriesStandNewestFirstWhateverOrderTheyArriveIn() {
        val one = entry(1, at = now)
        val two = entry(2, at = now + 1_000)
        val three = entry(3, at = now - 1_000)
        val items = HistoryRules.add(HistoryRules.add(listOf(one), three), two)
        assertEquals(listOf(2L, 1L, 3L), items.ids())
        // The list given is left as it was.
        assertEquals(1, listOf(one).size)
    }

    @Test fun retentionKeepsWhatIsYoungEnoughAndLetsTheRestGo() {
        // Newest first, as the file keeps them; 6 is dated after now (a clock set back) and stays until its time comes.
        val items = listOf(entry(6, at = now + day), entry(1, at = now), entry(2, at = now - 1), entry(3, at = now - day),
            entry(4, at = now - 7 * day), entry(5, at = now - 30 * day))
        // One exactly as old as the retention goes.
        assertEquals(listOf(6L, 1L, 2L), HistoryRules.live(items, now, HistoryRetention.Day).ids())
        assertEquals(listOf(6L, 1L, 2L, 3L), HistoryRules.live(items, now, HistoryRetention.Week).ids())
        assertEquals(listOf(6L, 1L, 2L, 3L, 4L), HistoryRules.live(items, now, HistoryRetention.Month).ids())
        assertEquals(items, HistoryRules.live(items, now, HistoryRetention.Forever))
        assertEquals(emptyList<Long>(), HistoryRules.live(listOf(entry(5, at = now - 30 * day)), now, HistoryRetention.Month).ids())
    }

    @Test fun theRetentionNamedIsTheOneReadAndTheDefaultIsAMonth() {
        assertEquals(HistoryRetention.Week, HistoryRetention.of("Week"))
        assertEquals(HistoryRetention.Forever, HistoryRetention.of("Forever"))
        assertEquals(HistoryRetention.Month, HistoryRetention.of(null))
        assertEquals(HistoryRetention.Month, HistoryRetention.of("something else"))
    }

    @Test fun searchLooksThroughTextAndOriginalIgnoringCase() {
        val items = listOf(entry(1, text = "Привет мир"), entry(2, kind = HistoryKind.Translation, text = "Hello world", source = "Привет, мир"),
            entry(3, text = "Пока"))
        assertEquals(items, HistoryRules.search(items, "  "))
        assertEquals(listOf(1L, 2L), HistoryRules.search(items, "пРИВЕТ").ids())
        assertEquals(listOf(2L), HistoryRules.search(items, " World").ids())
        assertEquals(listOf(3L), HistoryRules.search(items, "пока").ids())
        assertTrue(HistoryRules.search(items, "ничего").isEmpty())
    }

    @Test fun deleteTakesOneEntryOutAndLeavesTheRest() {
        val items = listOf(entry(1), entry(2), entry(3))
        assertEquals(listOf(1L, 3L), HistoryRules.delete(items, 2).ids())
        assertEquals(items, HistoryRules.delete(items, 9))
    }

    @Test fun firstWordsAreWholeWordsWithAnEllipsisWhenCut() {
        assertEquals("раз два", HistoryRules.firstWords("  раз \n\n два  "))
        val long = (1..60).joinToString(" ") { "слово$it" }
        val cut = HistoryRules.firstWords(long, 30)
        assertTrue(cut, cut.endsWith("…") && cut.length <= 31 && cut.startsWith("слово1 слово2 "))
        assertTrue(cut, cut.dropLast(1).none { it == '…' })
        // No space to cut at: the limit is where it ends, after a whole character.
        assertEquals("a".repeat(30) + "…", HistoryRules.firstWords("a".repeat(100), 30))
        assertEquals("", HistoryRules.firstWords("   "))
    }
}
