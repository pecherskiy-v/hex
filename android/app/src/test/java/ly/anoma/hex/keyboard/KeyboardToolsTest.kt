package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardToolsTest {
    /** The row's five own buttons, as the strip lays them out before Settings › Keyboard › Top row's order. */
    private val five = listOf(StripTool.Emoji, StripTool.Paste, StripTool.Clipboard, StripTool.Settings, StripTool.Undo)

    private fun tools(secure: Boolean = false, busy: Boolean = false,
                      emoji: Boolean = true, hasClip: Boolean = true, canUndo: Boolean = true, history: Boolean = false,
                      order: List<StripTool> = five, enabled: Boolean = true) =
        KeyboardTools.tools(enabled = enabled, busy = busy, secure = { secure }, emoji = { emoji },
            canUndo = { canUndo }, clipboard = { hasClip }, history = { history }, order = order)

    @Test fun theStripShowsAllFourWithAClipAndAnAutocorrection() {
        assertEquals(listOf(StripTool.Emoji, StripTool.Paste, StripTool.Settings, StripTool.Undo), tools())
    }

    @Test fun emojiAndSettingsShowWithoutAClipOrUndo() {
        assertEquals(listOf(StripTool.Emoji, StripTool.Settings), tools(hasClip = false, canUndo = false))
    }

    @Test fun emojiNeedsTheLettersPage() {
        assertEquals(listOf(StripTool.Paste, StripTool.Settings, StripTool.Undo), tools(emoji = false))
    }

    @Test fun pasteNeedsAClip() {
        assertTrue(StripTool.Paste !in tools(hasClip = false))
        assertTrue(StripTool.Paste in tools(hasClip = true))
    }

    @Test fun undoNeedsAnAutocorrectionToRevert() {
        assertTrue(StripTool.Undo !in tools(canUndo = false))
        assertTrue(StripTool.Undo in tools(canUndo = true))
    }

    @Test fun nothingShowsInAPasswordField() {
        assertEquals(emptyList<StripTool>(), tools(secure = true))
    }

    @Test fun nothingShowsWhileTheStripIsBusy() {
        assertEquals(emptyList<StripTool>(), tools(busy = true))
    }

    @Test fun nothingShowsWithTheRowTurnedOff() {
        // Settings › Keyboard › Top row's master switch (Hex RU: the whole row, tools and buttons alike).
        assertEquals(emptyList<StripTool>(), tools(enabled = false))
        assertEquals(emptyList<StripTool>(), tools(enabled = false, order = StripTool.entries.toList(), history = true))
    }

    @Test fun nothingIsReadWhileTheRowIsOff() {
        var asked = 0
        KeyboardTools.tools(enabled = false, busy = false, secure = { asked++; false }, emoji = { asked++; true },
            canUndo = { asked++; true }, clipboard = { asked++; true }, history = { asked++; true })
        assertEquals(0, asked)
    }

    @Test fun theRowKeepsOurOwnButtonsInTheirOrder() {
        // Hex RU's strip: the cursor arrows, the empty place and Translator mode come with the upstream tools.
        assertEquals(listOf(StripTool.Emoji, StripTool.Paste, StripTool.Settings, StripTool.Undo, StripTool.ArrowsSide,
            StripTool.ArrowsUpDown, StripTool.Gap, StripTool.Translate), tools(order = StripTool.entries.toList()))
    }

    @Test fun nothingIsReadWhileTheStripIsBusy() {
        var asked = 0
        val secure = { asked++; false }
        val emoji = { asked++; true }
        val clipboard = { asked++; true }
        val canUndo = { asked++; true }
        val history = { asked++; true }
        KeyboardTools.tools(enabled = true, busy = true, secure = secure, emoji = emoji, canUndo = canUndo,
            clipboard = clipboard, history = history)
        assertEquals(0, asked)
        // A password field needs only the field, not its page, the clipboard or the editor.
        KeyboardTools.tools(enabled = true, busy = false, secure = { asked++; true }, emoji = emoji, canUndo = canUndo,
            clipboard = clipboard, history = history)
        assertEquals(1, asked)
        KeyboardTools.tools(enabled = true, busy = false, secure = secure, emoji = emoji, canUndo = canUndo,
            clipboard = clipboard, history = history)
        assertEquals(6, asked)
    }

    @Test fun anEmptyFieldKeepsItsLineForTheTools() {
        assertTrue(KeyboardTools.showsInEmptyField(before = "") { "" })
        assertTrue(KeyboardTools.showsInEmptyField(before = "") { null })
        assertFalse(KeyboardTools.showsInEmptyField(before = "I") { "" })
        assertFalse(KeyboardTools.showsInEmptyField(before = "") { "rest" })
    }

    @Test fun aSentenceEndKeepsItsLineForTheToolsWithTheLabOn() {
        assertTrue(KeyboardTools.showsAfterSentence(enabled = true, before = "gewechselt. "))
        assertTrue(KeyboardTools.showsAfterSentence(enabled = true, before = "Really? "))
        assertTrue(KeyboardTools.showsAfterSentence(enabled = true, before = "Wow! "))
        assertTrue(KeyboardTools.showsAfterSentence(enabled = true, before = "first line\n"))
        assertTrue(KeyboardTools.showsAfterSentence(enabled = true, before = "He said \"no.\" "))
        assertFalse(KeyboardTools.showsAfterSentence(enabled = false, before = "gewechselt. "))
        assertFalse(KeyboardTools.showsAfterSentence(enabled = true, before = "angezeigt "))
        assertFalse(KeyboardTools.showsAfterSentence(enabled = true, before = "gewechselt."))
        // An empty field is the empty-field rule's, which also asks for no text after the cursor.
        assertFalse(KeyboardTools.showsAfterSentence(enabled = true, before = ""))
    }

    @Test fun theTextAfterTheCursorIsReadOnlyForAnEmptyField() {
        var asked = 0
        KeyboardTools.showsInEmptyField(before = "word") { asked++; "" }
        assertEquals(0, asked)
        KeyboardTools.showsInEmptyField(before = "") { asked++; "" }
        assertEquals(1, asked)
    }

    @Test fun clipboardShowsAfterPasteWithClipboardHistoryOn() {
        assertEquals(listOf(StripTool.Emoji, StripTool.Paste, StripTool.Clipboard, StripTool.Settings, StripTool.Undo),
            tools(history = true))
        assertTrue(StripTool.Clipboard !in tools(history = false))
        assertEquals(emptyList<StripTool>(), tools(history = true, secure = true))
    }

    @Test fun theCursorArrowsAndTheEmptyPlaceAskForNothingButAPlaceInTheOrder() {
        // Clipboard waits for its history lab, as before; the rest ask for nothing.
        assertEquals(listOf(StripTool.Emoji, StripTool.Paste, StripTool.Settings, StripTool.Undo,
            StripTool.ArrowsSide, StripTool.ArrowsUpDown, StripTool.Gap, StripTool.Translate), tools(order = StripTool.entries.toList()))
        assertEquals(listOf(StripTool.ArrowsSide, StripTool.ArrowsUpDown, StripTool.Gap),
            tools(order = listOf(StripTool.ArrowsSide, StripTool.ArrowsUpDown, StripTool.Gap)))
        assertEquals(listOf(StripTool.ArrowsSide), tools(order = listOf(StripTool.ArrowsSide, StripTool.Clipboard),
            history = false))
    }

    @Test fun theButtonsComeInTheirScreensOrder() {
        val order = listOf(StripTool.Undo, StripTool.Paste, StripTool.ArrowsSide, StripTool.Emoji, StripTool.Settings)
        assertEquals(order, tools(order = order))
        assertEquals(listOf(StripTool.Paste, StripTool.ArrowsSide, StripTool.Settings),
            tools(order = order, canUndo = false, emoji = false))
    }
}
