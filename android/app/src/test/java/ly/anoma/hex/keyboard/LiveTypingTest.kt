package ly.anoma.hex.keyboard

import android.content.SharedPreferences
import android.text.InputType
import android.view.inputmethod.EditorInfo
import java.io.File
import ly.anoma.hex.speech.Spoken
import ly.anoma.hex.speech.SpokenText
import ly.anoma.hex.typing.SpatialDecoder
import ly.anoma.hex.typing.Suggestion
import ly.anoma.hex.typing.TypingModel
import ly.anoma.hex.typing.TypingPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Dictation › Live typing in the field: the dictation's words as the editor's composing text, shaped as
 * the final will be, and the final replacing them in one commit; the person's typing, cursor move, cancel, a field
 * change or a dictation starting ending them with the composing text removed; never in a password or a key-event
 * field; two dictations in a row; and with the setting off, exactly the dictation it always was. */
class LiveTypingTest {
    private class MemoryPrefs : SharedPreferences {
        private val map = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val edits = HashMap<String, Any?>()
            private val removals = HashSet<String>()
            private var clearAll = false
            override fun putString(key: String?, value: String?) = apply { if (key != null) edits[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) edits[key] = values?.toSet() }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) edits[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) edits[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) edits[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) edits[key] = value }
            override fun remove(key: String?) = apply { if (key != null) removals += key }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) map.clear()
                removals.forEach(map::remove)
                map.putAll(edits)
            }
        }
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    /** An editor with a real composing region, as Android's InputConnection keeps one, counting what it is asked: each
     * compose replaces the region whole, commit and finishComposing end it, and a batch edit wraps what's inside it. */
    private class ComposingEditor(initial: String = "", cursor: Int = initial.length, val connectedField: Boolean = true) : KeyboardTextTarget {
        val text = StringBuilder(initial)
        var cursorStart = cursor
        var cursorEnd = cursor
        var composingStart = -1
        var composingEnd = -1
        val composed = ArrayList<String>()
        val committed = ArrayList<String>()
        val selections = ArrayList<Pair<Int, Int>>()
        var batches = 0
        /** The commits made inside a batch edit, per batch. */
        val batched = ArrayList<List<String>>()
        private var inBatch: ArrayList<String>? = null
        override val connected = connectedField

        override fun before(length: Int) = text.substring(0, cursorStart).takeLast(length)
        override fun after(length: Int) = text.substring(cursorEnd, minOf(text.length, cursorEnd + length))
        override fun selected(): String = if (cursorStart == cursorEnd) "" else text.substring(minOf(cursorStart, cursorEnd), maxOf(cursorStart, cursorEnd))
        override fun capsMode(mask: Int): Int {
            val b = before(64)
            return if (b.isEmpty() || b.endsWith(". ") || b.endsWith("\n")) mask else 0
        }
        private fun region(): Pair<Int, Int> = if (composingStart >= 0) composingStart to composingEnd
            else minOf(cursorStart, cursorEnd) to maxOf(cursorStart, cursorEnd)
        override fun commit(value: String): Boolean {
            val (lo, hi) = region()
            text.replace(lo, hi, value)
            cursorStart = lo + value.length; cursorEnd = cursorStart
            composingStart = -1; composingEnd = -1
            committed += value
            inBatch?.add(value)
            return true
        }
        override fun compose(value: String): Boolean {
            val (lo, hi) = region()
            text.replace(lo, hi, value)
            // As an editor does: an empty composing text removes the region (nothing is left to replace later).
            composingStart = if (value.isEmpty()) -1 else lo; composingEnd = if (value.isEmpty()) -1 else lo + value.length
            cursorStart = lo + value.length; cursorEnd = cursorStart
            composed += value
            inBatch?.add("compose:$value")
            return true
        }
        override fun finishComposing() { composingStart = -1; composingEnd = -1 }
        override fun deleteBefore(length: Int): Boolean {
            val lo = (cursorStart - length).coerceAtLeast(0)
            text.delete(lo, cursorStart)
            cursorStart = lo; cursorEnd = lo
            if (composingStart >= 0) composingStart = -1; composingEnd = -1
            return true
        }
        override fun deleteCodePointsBefore(count: Int): Boolean = deleteBefore(count)
        override fun beginBatch() { batches++; inBatch = ArrayList() }
        override fun endBatch() { batched += inBatch.orEmpty(); inBatch = null }
        override fun setSelection(start: Int, end: Int): Boolean {
            cursorStart = start.coerceIn(0, text.length); cursorEnd = end.coerceIn(0, text.length)
            selections += cursorStart to cursorEnd
            return true
        }
        override fun performEditorAction(id: Int) = true
        override fun defaultEditorAction() = true
        override fun sendKey(code: Int) {}
        fun composing() = if (composingStart >= 0) text.substring(composingStart, composingEnd).toString() else null
    }

    private class RecordingSurface : KeyboardSurface {
        var undoOffered: Boolean? = null
        override fun showPage(page: KeyboardPage) {}
        override fun shown(slots: List<Suggestion?>) {}
        override fun undoDictation(shown: Boolean) { undoOffered = shown }
    }

    private companion object {
        val model: TypingModel by lazy { TypingModel.file(File("src/main/assets/typing/en.hextm"), "en") }
        val TEXT = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
    }

    private class Harness(initial: String = "", cursor: Int = initial.length, inputType: Int = TEXT, connected: Boolean = true) {
        val editor = ComposingEditor(initial, cursor, connected)
        val surface = RecordingSurface()
        val engine = KeyboardEngine(
            target = editor,
            feedback = TypingPreferences(MemoryPrefs()),
            layoutLanguage = { Spoken.English },
            typingLanguage = { "en" },
            loadDecoder = { SpatialDecoder(model) },
            clock = { 1_000L },
            main = null,
        ).also {
            it.surface = surface
            it.startInput(EditorInfo().apply { this.inputType = inputType; initialSelStart = cursor; initialSelEnd = cursor })
            it.configureTyping()
        }
        fun field() = editor.text.toString()
    }

    // The final, exactly once, shaped as insertDictation shapes it ---------------------------------------------------

    @Test fun liveTextIsTheComposingTextAndTheFinalReplacesItInOneCommit() {
        val h = Harness("Hello ")
        assertTrue(h.engine.showLiveDictation(job = 1, text = "World", language = "en"))
        assertEquals("Hello world", h.field())
        assertEquals(listOf("world"), h.editor.composed)
        h.engine.insertDictation("World.", "en", liveJob = 1)
        assertEquals("Hello world.", h.field())
        assertNull(h.editor.composing())
        // One batch: the composing text out, the final in — one commit, and the editor sees one change.
        assertEquals(1, h.editor.batches)
        assertEquals(listOf(listOf("compose:", "world.")), h.editor.batched)
        assertEquals(listOf("world."), h.editor.committed)
        assertEquals("Hello world.", h.editor.text.toString())
        assertEquals(12, h.engine.selectionStart)
    }

    @Test fun liveTextShapedAsTheFinal_midSentenceAfterAFullStopAndBeforePunctuation() {
        // Mid-sentence: the capital the recognizer gave goes, and the space before stays.
        val mid = Harness("Hello ")
        mid.engine.showLiveDictation(1, "World", "en")
        assertEquals("Hello world", mid.field())
        mid.engine.insertDictation("World.", "en", liveJob = 1)
        val plain = Harness("Hello ").also { it.engine.insertDictation("World.", "en") }
        assertEquals(plain.field(), mid.field())
        assertEquals("Hello world.", mid.field())
        // After a full stop: the capital stays, with its space.
        val stop = Harness("Hi. ")
        stop.engine.showLiveDictation(1, "Thanks again", "en")
        assertEquals("Hi. Thanks again", stop.field())
        stop.engine.insertDictation("Thanks again.", "en", liveJob = 1)
        assertEquals(Harness("Hi. ").also { it.engine.insertDictation("Thanks again.", "en") }.field(), stop.field())
        // Before punctuation after the cursor: a space on both sides, as the final.
        val before = Harness("x y", cursor = 1)
        before.engine.showLiveDictation(1, "Word", "en")
        assertEquals("x word y", before.field())
        before.engine.insertDictation("Word.", "en", liveJob = 1)
        assertEquals(Harness("x y", cursor = 1).also { it.engine.insertDictation("Word.", "en") }.field(), before.field())
        assertEquals("x word. y", before.field())
    }

    @Test fun aSignedFinalGoesInAsItCameOverTheLiveText() {
        val h = Harness("Hi ")
        h.engine.showLiveDictation(1, "Thanks", "en")
        assertEquals("Hi thanks", h.field())
        h.engine.insertDictation("thanks\nSent from Hex", "en", signature = true, liveJob = 1)
        assertEquals("Hi thanks\nSent from Hex", h.field())
        assertEquals(Harness("Hi ").also { it.engine.insertDictation("thanks\nSent from Hex", "en", signature = true) }.field(), h.field())
        // The next dictation starts below the signature, live or not.
        h.engine.showLiveDictation(2, "Sure", "en")
        assertEquals("Hi thanks\nSent from Hex\nSure", h.field())
        h.engine.insertDictation("Sure.", "en", liveJob = 2)
        assertEquals("Hi thanks\nSent from Hex\nSure.", h.field())
    }

    @Test fun theWordsGrowAndShrinkAsTheModelHearsThem() {
        val h = Harness("")
        h.engine.showLiveDictation(1, "При", "ru")
        assertEquals("При", h.field())
        h.engine.showLiveDictation(1, "Привет, как", "ru")
        assertEquals("Привет, как", h.field())
        // The same text again composes nothing new.
        val composed = h.editor.composed.size
        h.engine.showLiveDictation(1, "Привет, как", "ru")
        assertEquals(composed, h.editor.composed.size)
        // The partial words vanish (a stray word the re-decode dropped): the composing text goes, the live text stays on.
        h.engine.showLiveDictation(1, "", "ru")
        assertEquals("", h.field())
        h.engine.showLiveDictation(1, "Привет", "ru")
        assertEquals("Привет", h.field())
        h.engine.insertDictation("Привет.", "ru", liveJob = 1)
        assertEquals("Привет.", h.field())
        assertEquals(1, h.editor.committed.size)
    }

    @Test fun undoDictationTakesTheLiveFinalBackAndTheOfferIsThere() {
        val h = Harness("Hello ")
        h.engine.showLiveDictation(1, "world", "en")
        h.engine.insertDictation("world.", "en", liveJob = 1)
        assertEquals(true, h.surface.undoOffered)
        h.engine.undoDictation()
        assertEquals("Hello ", h.field())
    }

    // The person acts while the words show ---------------------------------------------------------------------------

    @Test fun aKeyTypedRemovesTheComposingTextFirstAndTheFinalGoesInAsToday() {
        val h = Harness("Hello ")
        h.engine.showLiveDictation(1, "world", "en")
        h.engine.type("x")
        // The composing text went before the key: the key is right where the dictation started, nothing duplicated.
        assertEquals("Hello x", h.field())
        assertNull(h.editor.composing())
        h.engine.insertDictation("world.", "en", liveJob = 1)
        // As today: a dictation after a letter goes in after a space, lowercased.
        assertEquals("Hello x world.", h.field())
    }

    @Test fun aLetterTypedRemovesTheComposingTextFirst() {
        val h = Harness("say ")
        h.engine.showLiveDictation(1, "world", "en")
        val grid = layoutGrid()
        val t = grid.centres.getValue('t')
        h.engine.letter("t", t.x, t.y, grid)
        assertEquals("say t", h.field())
        assertNull(h.editor.composing())
    }

    @Test fun deletePickingAPasteAndEnterEachEndTheLiveTextAndActAsTheyAlwaysDid() {
        // Each action while the words show leaves exactly the field it leaves with no live text.
        fun sameField(action: KeyboardEngine.() -> Unit): Pair<String, String> {
            val with = Harness("Hello ").also { it.engine.showLiveDictation(1, "world", "en") }
            with.engine.action()
            val without = Harness("Hello ")
            without.engine.action()
            return with.field() to without.field()
        }
        fun run(name: String, action: KeyboardEngine.() -> Unit) {
            val (live, plain) = sameField(action)
            assertEquals(name, plain, live)
        }
        run("delete") { delete() }
        run("paste") { pasted() }
        run("enter") { enter() }
        run("pick") { pickSuggestion("world") }
        run("space") { space() }
        run("a mark") { type(".") }
        val h = Harness("Hello ")
        h.engine.showLiveDictation(1, "world", "en")
        h.engine.delete()
        assertNull(h.editor.composing())
    }

    @Test fun aCursorMoveByThePersonRemovesTheComposingTextAndPutsTheCursorWhereTheyPutIt() {
        val h = Harness("Hello  there", cursor = 6)
        h.engine.showLiveDictation(1, "world", "en")
        assertEquals("Hello world there", h.field())
        // The editor reports the person's tap at the start of "there" (after the composing text): ours is removed and
        // the cursor goes to where that is without it.
        h.engine.updateSelection(11, 11, 12, 12, candidatesStart = 6, candidatesEnd = 11)
        assertEquals("Hello  there", h.field())
        assertNull(h.editor.composing())
        assertEquals(7 to 7, h.editor.selections.last())
        // The final goes in as today, at the cursor.
        h.engine.insertDictation("world.", "en", liveJob = 1)
        assertEquals("Hello  world. there", h.field())
    }

    @Test fun ourOwnSelectionEchoesLateAndInBatchesDoNotEndTheLiveText() {
        val h = Harness("Hello ")
        h.engine.showLiveDictation(1, "world", "en")
        h.engine.showLiveDictation(1, "world again", "en")
        // The echo of the first compose arrives after the second: a length we set, from where we set it.
        h.engine.updateSelection(6, 6, 11, 11, candidatesStart = 6, candidatesEnd = 11)
        assertEquals("Hello world again", h.field())
        assertEquals("world again", h.editor.composing())
        // Then the second's.
        h.engine.updateSelection(11, 11, 17, 17, candidatesStart = 6, candidatesEnd = 17)
        assertEquals("world again", h.editor.composing())
        // An update naming none of our composing texts is the person's.
        h.engine.updateSelection(17, 17, 2, 2, candidatesStart = 6, candidatesEnd = 17)
        assertNull(h.editor.composing())
        assertEquals("Hello ", h.field())
    }

    @Test fun anEchoWithoutAComposingRegionAfterAnEmptyTextIsOurs() {
        val h = Harness("Hello ")
        h.engine.showLiveDictation(1, "word", "en")
        h.engine.showLiveDictation(1, "", "en")
        h.engine.updateSelection(6, 6, 6, 6, candidatesStart = -1, candidatesEnd = -1)
        // Still live: the words come back when the model has them.
        assertTrue(h.engine.showLiveDictation(1, "words", "en"))
        assertEquals("Hello words", h.field())
    }

    @Test fun anEchoAfterTheWordsCameBackKeepsThem() {
        val h = Harness("Hello ")
        h.engine.showLiveDictation(1, "word", "en")
        h.engine.showLiveDictation(1, "", "en")
        h.engine.showLiveDictation(1, "words", "en")
        assertEquals("Hello words", h.field())
        // The echo of the new composing text, with the editor's last selection where the empty one left it.
        h.engine.updateSelection(6, 6, 11, 11, candidatesStart = 6, candidatesEnd = 11)
        assertEquals("words", h.editor.composing())
        assertEquals("Hello words", h.field())
        h.engine.insertDictation("words.", "en", liveJob = 1)
        assertEquals("Hello words.", h.field())
    }

    @Test fun anEditorNamingNoComposingRegionDoesNotEndTheLiveTextWithItsEchoes() {
        // An editor that composes without reporting a region (candidates -1, -1): each echo, the cursor at our text's end,
        // is ours by where it is, and the words stay and grow.
        val h = Harness("Hello ")
        assertTrue(h.engine.showLiveDictation(1, "word", "en"))
        h.engine.updateSelection(6, 6, 10, 10, candidatesStart = -1, candidatesEnd = -1)
        assertEquals("word", h.editor.composing())
        assertEquals("Hello word", h.field())
        assertTrue(h.engine.showLiveDictation(1, "words", "en"))
        // The first echo again, late, after the text grew: a length we set, from where we set it.
        h.engine.updateSelection(6, 6, 10, 10, candidatesStart = -1, candidatesEnd = -1)
        assertEquals("words", h.editor.composing())
        h.engine.updateSelection(10, 10, 11, 11, candidatesStart = -1, candidatesEnd = -1)
        assertEquals("words", h.editor.composing())
        assertEquals("Hello words", h.field())
        // The final replaces them in one commit, as with a region.
        h.engine.insertDictation("words.", "en", liveJob = 1)
        assertEquals("Hello words.", h.field())
        assertEquals(1, h.editor.batches)
        assertEquals(listOf("words."), h.editor.committed)
    }

    @Test fun aRealMoveWithoutARegionStillEndsTheLiveText() {
        val h = Harness("Hello  there", cursor = 6)
        h.engine.showLiveDictation(1, "world", "en")
        assertEquals("Hello world there", h.field())
        // The person taps at the start of "there": not where our cursor is or was, region or no region.
        h.engine.updateSelection(11, 11, 2, 2, candidatesStart = -1, candidatesEnd = -1)
        assertEquals("Hello  there", h.field())
        assertNull(h.editor.composing())
        assertEquals(2 to 2, h.engine.selectionStart to h.engine.selectionEnd)
        // A tap past the end our text has had ends it as well; the cursor lands where that is without the text.
        val again = Harness("Hello  there", cursor = 6)
        again.engine.showLiveDictation(1, "words", "en")
        again.engine.updateSelection(11, 11, 12, 12, candidatesStart = -1, candidatesEnd = -1)
        assertEquals("Hello  there", again.field())
        assertNull(again.editor.composing())
        assertEquals(7 to 7, again.engine.selectionStart to again.engine.selectionEnd)
        // And a tap inside our words: at their start once they are gone.
        val inside = Harness("Hello  there", cursor = 6)
        inside.engine.showLiveDictation(1, "words", "en")
        inside.engine.updateSelection(11, 11, 8, 8, candidatesStart = -1, candidatesEnd = -1)
        assertEquals("Hello  there", inside.field())
        assertNull(inside.editor.composing())
        assertEquals(6 to 6, inside.engine.selectionStart to inside.engine.selectionEnd)
    }

    @Test fun withoutAKnownCursorARegionlessEchoCannotBeToldAndEndsTheText() {
        // The editor never said where its cursor was: nothing places our text, so a regionless update can't be read as ours.
        val h = Harness("Hello ")
        h.engine.startInput(EditorInfo().apply { inputType = TEXT; initialSelStart = -1; initialSelEnd = -1 })
        assertTrue(h.engine.showLiveDictation(1, "word", "en"))
        assertEquals("Hello word", h.field())
        h.engine.updateSelection(6, 6, 10, 10, candidatesStart = -1, candidatesEnd = -1)
        assertEquals("Hello ", h.field())
        assertNull(h.editor.composing())
    }

    @Test fun cancelRemovesTheComposingTextAndOnlyItsOwnDictations() {
        val h = Harness("Hello ")
        h.engine.showLiveDictation(7, "world", "en")
        h.engine.endLiveDictation(job = 8)
        assertEquals("Hello world", h.field())
        h.engine.endLiveDictation(job = 7)
        assertEquals("Hello ", h.field())
        assertNull(h.editor.composing())
        // Nothing shows after the end until the dictation's words come again.
        h.engine.endLiveDictation()
        h.engine.endLiveDictation()
        assertEquals("Hello ", h.field())
    }

    // Fields and keyboards ------------------------------------------------------------------------------------------

    @Test fun noLiveTextInAPasswordFieldAKeyEventEditorOrWithoutAConnection() {
        val password = Harness("", inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertFalse(password.engine.canShowLiveDictation)
        assertFalse(password.engine.showLiveDictation(1, "secret", "en"))
        assertEquals("", password.field())
        assertTrue(password.editor.composed.isEmpty())
        val terminal = Harness("", inputType = InputType.TYPE_NULL)
        assertFalse(terminal.engine.showLiveDictation(1, "ls", "en"))
        assertEquals("", terminal.field())
        val gone = Harness("", connected = false)
        assertFalse(gone.engine.showLiveDictation(1, "word", "en"))
        assertTrue(gone.editor.composed.isEmpty())
    }

    @Test fun aNewFieldDropsTheLiveTextAndTheFinalGoesInAsToday() {
        val h = Harness("Hello ")
        h.engine.showLiveDictation(1, "world", "en")
        assertEquals("Hello world", h.field())
        val composed = h.editor.composed.size
        // Another field opens: nothing is composed into it (the old field's text was removed by onFinishInput's leave).
        h.engine.startInput(EditorInfo().apply { inputType = TEXT; initialSelStart = 4; initialSelEnd = 4 })
        assertEquals(composed, h.editor.composed.size)
        // The new field's own text and no composing region, as its editor would hold it.
        h.editor.text.setLength(0); h.editor.text.append("New "); h.editor.cursorStart = 4; h.editor.cursorEnd = 4
        h.editor.composingStart = -1; h.editor.composingEnd = -1
        h.engine.insertDictation("world.", "en", liveJob = 1)
        // As today, in the new field at its cursor.
        assertEquals("New world.", h.field())
    }

    @Test fun leavingTheEditorRemovesTheComposingTextAndADictationStartingClearsIt() {
        val h = Harness("Hello ")
        h.engine.showLiveDictation(1, "world", "en")
        h.engine.clearForDictation()
        assertEquals("Hello ", h.field())
        // The earlier dictation's final then goes in as today, under the new one's live text, before it.
        h.engine.showLiveDictation(2, "again", "en")
        h.engine.insertDictation("world.", "en", liveJob = 1)
        assertEquals("Hello world. again", h.field())
        assertEquals(" again", h.editor.composing())
        h.engine.leave()
        assertEquals("Hello world.", h.field())
    }

    @Test fun anEarlierFinalLandsBeforeTheLiveTextWithoutDestroyingIt() {
        val h = Harness("Hello ")
        h.engine.showLiveDictation(2, "again", "en")
        h.engine.insertDictation("World.", "en", liveJob = 1)
        // The composing text went first, the final went in as today, and the live words came back after it — read afresh,
        // so they take their place after the final as a dictation would.
        assertEquals("Hello world. again", h.field())
        assertEquals(" again", h.editor.composing())
        h.engine.insertDictation("again.", "en", liveJob = 2)
        assertEquals("Hello world. again.", h.field())
        // The final takes the composing text's place with the spacing the composing text had.
        assertEquals(listOf("world.", " again."), h.editor.committed)
    }

    @Test fun aFinalWithALiveJobForAGoneFieldInsertsAsToday() {
        val h = Harness("Hi ")
        // The field changed (the live state dropped) before the final with a live job came: a plain insertion, no batch.
        h.engine.startInput(EditorInfo().apply { inputType = TEXT; initialSelStart = 3; initialSelEnd = 3 })
        h.engine.insertDictation("there.", "en", liveJob = 5)
        assertEquals("Hi there.", h.field())
        assertEquals(0, h.editor.batches)
        assertEquals(listOf("there."), h.editor.committed)
    }

    // The setting off --------------------------------------------------------------------------------------------------

    @Test fun withNoLiveTextShownADictationIsExactlyWhatItAlwaysWas() {
        val h = Harness("Hello ")
        h.engine.insertDictation("World.", "en", liveJob = 9)
        assertEquals("Hello world.", h.field())
        assertEquals(listOf("world."), h.editor.committed)
        assertTrue(h.editor.composed.isEmpty())
        assertTrue(h.engine.showLiveDictation(9, "World", "en"))
        assertEquals("Hello world. World", h.field())
    }

    private fun layoutGrid() = KeyboardAuditFixesTestHelper.grid()
}

/** The keys' grid for a letter tap, as KeyboardAuditFixesTest lays it out. */
internal object KeyboardAuditFixesTestHelper {
    fun grid(): ly.anoma.hex.typing.KeyGrid {
        val rows = KeyboardLetters.rows("en")
        val cols = rows.maxOf { it.length }
        val centres = LinkedHashMap<Char, ly.anoma.hex.typing.KeyPoint>()
        val caps = ArrayList<ly.anoma.hex.typing.KeyRect>()
        val cells = ArrayList<ly.anoma.hex.typing.KeyRect>()
        val rowIdx = ArrayList<Int>()
        val keys = ArrayList<Char>()
        for ((r, line) in rows.withIndex()) for ((i, c) in line.withIndex()) {
            if (!c.isLetter()) continue
            val cx = ((cols - line.length) / 2.0 + i + 0.5) * 40.0
            val cy = (r + 0.5) * 56.0
            centres[c] = ly.anoma.hex.typing.KeyPoint(cx, cy)
            keys += c
            caps += ly.anoma.hex.typing.KeyRect(cx - 17.0, cy - 24.0, cx + 17.0, cy + 24.0)
            cells += ly.anoma.hex.typing.KeyRect(cx - 20.0, cy - 28.0, cx + 20.0, cy + 28.0)
            rowIdx += r
        }
        val plane = ly.anoma.hex.typing.TouchPlane("38|portrait|", keys.toCharArray(), caps.toTypedArray(), cells.toTypedArray(), rowIdx.toIntArray(), 40.0, 56.0)
        return ly.anoma.hex.typing.KeyGrid(centres, 40.0, 56.0, ly.anoma.hex.typing.KeyRect(64.0, 212.0, 304.0, 257.0), plane)
    }
}
