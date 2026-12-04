package ly.anoma.hex.history

import android.content.Context
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/** The History as it lives on the phone: one JSON file, read back whole after each write, kept to its retention,
 * and the app-wide [History] over it — written on its own thread, counted so a page can follow. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistoryFileTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val day = HistoryRules.DAY_MS
    private fun file(name: String) = File(context.cacheDir, "history-test/$name-${System.nanoTime()}.json").also { it.parentFile?.mkdirs() }
    /** The object writes on its own thread; wait for its work to show, a little at a time. */
    private fun until(what: String, seen: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!seen()) { if (System.currentTimeMillis() > end) throw AssertionError(what); Thread.sleep(20) }
    }

    @Test fun keepsWhatWasAddedNewestFirstAcrossReads() {
        val file = file("a")
        val store = HistoryFile(file)
        assertNull(store.add(HistoryKind.Dictation, "   "))
        assertNull(store.add(HistoryKind.Dictation, null))
        val first = store.add(HistoryKind.Dictation, "первая", now = 1_000)!!
        val second = store.add(HistoryKind.Translation, "Hello", "Привет", now = 2_000)!!
        assertEquals(1L, first.id)
        assertEquals(2L, second.id)
        // A fresh reader over the same file sees what was written, newest first, with the translation's original.
        val read = HistoryFile(file).items(now = 3_000)
        assertEquals(listOf("Hello", "первая"), read.map { it.text })
        assertEquals(HistoryKind.Translation, read[0].kind)
        assertEquals("Привет", read[0].source)
        assertEquals(HistoryKind.Dictation, read[1].kind)
        assertNull(read[1].source)
        // Numbers go on from where the file left them, and an older entry slides in under the newer one.
        val third = HistoryFile(file).add(HistoryKind.Dictation, "  третья  ", now = 1_500)!!
        assertEquals(3L, third.id)
        assertEquals(listOf("Hello", "третья", "первая"), HistoryFile(file).items(now = 3_000).map { it.text })
    }

    @Test fun readingLeavesOutWhatTheRetentionNoLongerKeepsAndWritesThatDown() {
        val file = file("b")
        val store = HistoryFile(file)
        store.add(HistoryKind.Dictation, "свежая", now = 10 * day)
        store.add(HistoryKind.Dictation, "старая", now = 4 * day)
        assertEquals(listOf("свежая", "старая"), store.items(now = 10 * day, retention = HistoryRetention.Week).map { it.text })
        // A day later the old one is a week old: it leaves the file now, not when something next writes.
        assertEquals(listOf("свежая"), HistoryFile(file).items(now = 11 * day, retention = HistoryRetention.Week).map { it.text })
        assertEquals(listOf("свежая"), HistoryFile(file).items(now = 11 * day, retention = HistoryRetention.Forever).map { it.text })
    }

    @Test fun deleteClearAndPutBackAsItWas() {
        val file = file("c")
        val store = HistoryFile(file)
        val a = store.add(HistoryKind.Dictation, "a", now = 1)!!
        val b = store.add(HistoryKind.Dictation, "b", now = 2)!!
        assertEquals("a", store.delete(a.id)!!.text)
        assertNull(store.delete(a.id))
        assertEquals(listOf("b"), store.items(now = 3).map { it.text })
        // Undo: the same time and text, a number of its own.
        val back = store.add(a)!!
        assertEquals(3L, back.id)
        assertEquals(1L, back.at)
        assertEquals(listOf("b", "a"), HistoryFile(file).items(now = 3).map { it.text })
        assertTrue(store.delete(b.id) != null)
        store.clear()
        assertTrue(HistoryFile(file).items(now = 3).isEmpty())
    }

    @Test fun aMissingOrRuinedFileCostsNoMoreThanWhatWasRuined() {
        val file = file("d")
        assertTrue(HistoryFile(file).items().isEmpty())
        // One entry ruined among whole ones costs that entry alone.
        file.writeText("""{"version":1,"items":[{"id":1,"at":5,"kind":"dictation","text":"целая"},"ruined",""" +
            """{"id":3,"at":7,"kind":"translation","text":"перевод","source":null}]}""")
        val items = HistoryFile(file).items(now = 10)
        assertEquals(listOf("целая", "перевод"), items.map { it.text })
        assertNull(items[1].source)
        assertEquals(4L, HistoryFile(file).add(HistoryKind.Dictation, "ещё", now = 9)!!.id)
        file.writeText("not json at all")
        assertTrue(HistoryFile(file).items(now = 10).isEmpty())
        // What is written after that stands in place of the ruin, whole.
        HistoryFile(file).add(HistoryKind.Dictation, "новая", now = 9)
        assertEquals(listOf("новая"), HistoryFile(file).items(now = 10).map { it.text })
        assertFalse(File(file.path + ".part").exists())
    }

    @Test fun theObjectKeepsItsRetentionAndFollowsItsChanges() {
        History.clear(context)
        assertEquals(HistoryRetention.Month, History.retention(context))
        History.setRetention(context, HistoryRetention.Week)
        assertEquals(HistoryRetention.Week, History.retention(context))
        val before = History.revision.value
        History.add(context, HistoryKind.Translation, "Hello", "Привет")
        until("the entry shows") { History.items(context).size == 1 }
        assertTrue(History.revision.value > before)
        val entry = History.items(context).single()
        assertEquals(HistoryKind.Translation, entry.kind)
        assertEquals("Привет", entry.source)
        History.add(context, HistoryKind.Dictation, "   ")
        History.delete(context, entry.id)
        until("the entry is gone") { History.items(context).isEmpty() }
        History.add(context, HistoryKind.Dictation, "снова")
        until("the entry is back") { History.items(context).size == 1 }
        val back = History.items(context).single()
        History.clear(context)
        until("cleared") { History.items(context).isEmpty() }
        History.restore(context, back)
        until("restored") { History.items(context).size == 1 }
        assertEquals("снова", History.items(context).single().text)
    }

    @Test fun nothingOfTheHistoryIsLogged() {
        History.clear(context)
        ShadowLog.clear()
        History.add(context, HistoryKind.Dictation, "тихая диктовка qx1")
        until("the entry shows") { History.items(context).size == 1 }
        History.items(context)
        History.clear(context)
        assertTrue(ShadowLog.getLogs().none { it.msg.contains("qx1") })
    }
}
