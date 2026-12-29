package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** tinyasr's event JSON (tinyasr.h, crates/tinyasr/src/ffi.rs's events_json) as Kotlin reads it: the words, their
 * `join`, the partial that replaces the one before, the end-of-turn reading the shown text carries nothing of, and
 * the replace at the finish; and the live words a session accumulates from them. */
class TinyAsrEventsTest {
    private fun word(text: String, start: Number, end: Number, join: Boolean? = null) =
        "{\"text\":\"$text\",\"start\":$start,\"end\":$end" + (join?.let { ",\"join\":$it" } ?: "") + "}"

    @Test fun readsCommitsPartialsAndTheEndOfTurn() {
        val json = "[" +
            "{\"type\":\"commit\",\"words\":[" + word("Привет,", 0.52, 0.9) + "," + word("мир.", 1.0, 1.4) + "]}," +
            "{\"type\":\"partial\",\"open\":[" + word("Как", 1.8, 2.0) + "," + word("дела...", 2.0, 2.5) + "],\"tail\":[" + word("я", 2.6, 2.7) + "]}," +
            "{\"type\":\"eou\",\"at\":3.1,\"p\":0.93}" +
            "]"
        val events = TinyAsrEvents.parse(json)
        assertEquals(3, events.size)
        val commit = events[0] as TinyEvent.Commit
        assertEquals(listOf(TinyWord("Привет,", 0.52f, 0.9f), TinyWord("мир.", 1f, 1.4f)), commit.words)
        val partial = events[1] as TinyEvent.Partial
        assertEquals(listOf("Как", "дела..."), partial.open.map { it.text })
        assertEquals(listOf("я"), partial.tail.map { it.text })
        val eou = events[2] as TinyEvent.EndOfTurn
        assertEquals(3.1f, eou.at, 0f)
        assertEquals(0.93f, eou.p, 0.001f)
    }

    @Test fun aJoinWordAttachesToTheOneBeforeIt() {
        val words = TinyAsrEvents.words("[" + word("សួស្តី", 0.0, 0.2) + "," + word("ចៅ", 0.2, 0.4, join = true) + "," + word("។", 0.4, 0.5, join = true) + "]")
        assertEquals(listOf(false, true, true), words.map { it.join })
        assertEquals("សួស្តីចៅ។", TinyAsrEvents.text(words))
        // Without join every word gets its space, as the file API's pieces give them.
        assertEquals("Hello world. How are you", TinyAsrEvents.text(TinyAsrEvents.words(
            "[" + word("Hello", 0, 0.3) + "," + word("world.", 0.3, 0.6) + "," + word("How", 0.9, 1.1) + "," + word("are", 1.1, 1.3) + "," + word("you", 1.3, 1.5) + "]")))
    }

    @Test fun escapesAreReadAndAnythingElseIsEmpty() {
        val words = TinyAsrEvents.words("[{\"text\":\"hi\\u0009\\\"\\\\\\n\",\"start\":0.00,\"end\":1.24,\"join\":true}]")
        assertEquals("hi\t\"\\\n", words[0].text)
        assertTrue(words[0].join)
        assertTrue(TinyAsrEvents.parse("not json").isEmpty())
        assertTrue(TinyAsrEvents.parse("{\"type\":\"commit\"}").isEmpty())
        // An event this build doesn't know is skipped, the others read.
        assertEquals(1, TinyAsrEvents.parse("[{\"type\":\"future\",\"words\":[]},{\"type\":\"eou\",\"at\":1,\"p\":0.5}]").size)
        // A word without a text or with a broken number reads as nothing / zero.
        assertTrue(TinyAsrEvents.words("[{\"start\":0,\"end\":1}]").isEmpty())
        assertEquals(0f, TinyAsrEvents.words("[" + word("a", 0, 0) + "]")[0].start, 0f)
    }

    @Test fun aReplaceTakesEveryCommittedWord() {
        val events = TinyAsrEvents.parse("[{\"type\":\"replace\",\"words\":[" + word("First.", 0, 1) + "," + word("\\n\\n", 1, 1, join = true) + "," + word("Second.", 1, 2) + "]}]")
        val replace = events.single() as TinyEvent.Replace
        assertEquals(3, replace.words.size)
        // A join word attaches to the one before it, so the line breaks sit right after the full stop.
        assertEquals("First.\n\n Second.", TinyAsrEvents.text(replace.words))
    }

    @Test fun theLiveWordsGrowAndTheFinalIsTheCommittedOnes() {
        val words = LiveWords()
        assertEquals("", words.text())
        assertNull(words.firstStart)
        words.ingest(TinyAsrEvents.parse("[{\"type\":\"partial\",\"open\":[" + word("Привет,", 0.5, 0.9) + "],\"tail\":[]}]"))
        assertEquals("Привет,", words.text())
        // Nothing final yet: the coverage rule has no span.
        assertNull(words.firstStart)
        words.ingest(TinyAsrEvents.parse("[{\"type\":\"commit\",\"words\":[" + word("Привет,", 0.5, 0.9) + "]}," +
            "{\"type\":\"partial\",\"open\":[" + word("как", 1.2, 1.4) + "," + word("дела...", 1.4, 1.8) + "],\"tail\":[" + word("я", 1.9, 2.0) + "]}]"))
        assertEquals("Привет, как дела... я", words.text())
        assertEquals(0.5f, words.firstStart!!, 0f)
        assertEquals(0.9f, words.lastEnd!!, 0f)
        // A mark alone is not speech: the span stays where the words with letters are.
        words.ingest(TinyAsrEvents.parse("[{\"type\":\"commit\",\"words\":[" + word("—", 0.95, 1.0) + "]}]"))
        assertEquals(0.9f, words.lastEnd!!, 0f)
        assertEquals("Привет, —", words.finalText())
        assertEquals(2, words.committedCount)
        // The finish's events make everything final: the open sentence joins the committed words.
        // The finish: the last commit, the display's empty partial, and the end-of-turn reading.
        words.ingest(TinyAsrEvents.parse("[{\"type\":\"commit\",\"words\":[" + word("как", 1.2, 1.4) + "," + word("дела.", 1.4, 1.8) + "]}," +
            "{\"type\":\"partial\",\"open\":[],\"tail\":[]},{\"type\":\"eou\",\"at\":2.2,\"p\":0.95}]"))
        assertEquals("Привет, — как дела.", words.finalText())
        assertEquals("Привет, — как дела.", words.text())
        assertEquals(1.8f, words.lastEnd!!, 0f)
    }
}
