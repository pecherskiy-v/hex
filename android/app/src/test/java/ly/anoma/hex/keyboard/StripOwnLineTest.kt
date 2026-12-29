package ly.anoma.hex.keyboard

import android.content.ClipData
import android.graphics.Bitmap
import android.graphics.Canvas
import android.content.ClipDescription
import android.os.SystemClock
import java.io.File
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.children
import ly.anoma.hex.R
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.typing.Suggestion
import ly.anoma.hex.typing.TypingPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The strip's two lines (Settings › Keyboard › Top row › Suggestions on their own line, on by default): the word
 * suggestions take a line of their own above the tools', so the tools, the Hex key and the menu key stay in place while a
 * word is typed, and the keyboard keeps its height all through the word; the panels opened over it count both lines; and
 * the line is only where suggestions can come — not in a password field, with Word suggestions or Keyboard tools off,
 * turned, or in the strip without keys, where the one line is as it always was. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StripOwnLineTest {
    private val context = RuntimeEnvironment.getApplication()
    private lateinit var ime: HexKeyboard
    private val text = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    private val password = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    private val density get() = context.resources.displayMetrics.density
    private fun px(dp: Float) = (dp * density).toInt()
    private val line get() = px(KeyboardMetrics.STRIP)
    private val suggestLine get() = px(KeyboardMetrics.SUGGEST_ROW)

    @Before fun keyboard() {
        ime = Robolectric.buildService(HexKeyboard::class.java).create().get()
        ime.feedback.suggestionsOwnLine = true; ime.feedback.keyboardTools = true; ime.feedback.wordSuggestions = true
        ime.feedback.topRowHidden = emptySet() // the cursor arrows too, as the owner has them
        ClipboardHistory.deleteAll(context)
    }
    @After fun noCopiesLeft() { ClipboardHistory.deleteAll(context) }

    /** The field starts as the IME starts it, so the engine knows what it may suggest in it. */
    private fun editor(inputType: Int = text) = EditorInfo().apply { this.inputType = inputType; packageName = context.packageName; fieldId = 1 }
    private fun field(inputType: Int = text) = ime.engine.startInput(editor(inputType))
    /** The keys as the IME builds them for the field: the strip's lines from the field and the settings, the keys drawn. */
    private fun build(compact: Boolean = false) = KeyboardView(context, ime, compact).also { ime.engine.surface = it; ime.engine.configureTyping() }
    private fun views(view: View): Sequence<View> = sequenceOf(view) +
        ((view as? ViewGroup)?.children?.flatMap(::views) ?: emptySequence())
    private fun strip(view: KeyboardView) = views(view).filterIsInstance<StripView>().single()
    private fun keys(view: KeyboardView) = views(view).filterIsInstance<KeyPlaneView>().single()
    /** The strip's own child a view sits in: the suggestions' line, or the tools' row. */
    private fun lineOf(view: View, strip: StripView): View { var v = view; while (v.parent !== strip) v = v.parent as View; return v }
    /** The tools' line: the row holding the hint text, the tools, the menu key and the Hex key. */
    private fun toolsLine(strip: StripView) = views(strip).first { it.contentDescription == context.getString(R.string.keyboard_menu) }
        .let { lineOf(it, strip) }
    /** The slots' row, told by the first slot's frame (named for TalkBack as what was typed). */
    private fun slotsRow(strip: StripView) = views(strip).first { it.contentDescription == context.getString(R.string.keyboard_keep, "helo") }.parent as LinearLayout
    private fun tool(view: KeyboardView, label: Int): View = views(view).first { it.contentDescription == context.getString(label) }
    /** Visible as a layout would show it: the view and every ancestor of it up to the root. (Not attached, `isShown` says no.) */
    private fun visible(view: View): Boolean { var v: View? = view; while (v != null) { if (v.visibility != View.VISIBLE) return false; v = v.parent as? View }; return true }
    /** A view's top edge in an ancestor's own coordinates, after a layout. */
    private fun topIn(view: View, ancestor: View): Int { var v: View = view; var top = 0; while (v !== ancestor) { top += v.top; v = v.parent as View }; return top }
    private fun leftIn(view: View, root: View): Int { var v: View = view; var left = 0; while (v !== root) { left += v.left; v = v.parent as View }; return left }
    private fun layOut(view: KeyboardView, width: Int = 1080) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, width, view.measuredHeight)
    }
    /** A word half typed: what was typed on the left, the fix in the middle, a near word on the right. */
    private fun typed(strip: StripView) = strip.suggestions(listOf(Suggestion("helo", Suggestion.Kind.Typed),
        Suggestion("hello", Suggestion.Kind.Fix), Suggestion("hell", Suggestion.Kind.Word)))
    private fun next(strip: StripView) = strip.suggestions(Suggestion.place(listOf(Suggestion("I", Suggestion.Kind.Next), Suggestion("The", Suggestion.Kind.Next))))
    private fun nothing(strip: StripView) = strip.suggestions(List<Suggestion?>(Suggestion.SLOTS) { null })
    /** A dictation's phase as [KeyboardView.status] runs it: prepared, told, then the strip's lines laid out again. */
    private fun dictate(strip: StripView, phase: SpeechPhase) {
        val hint = context.getString(if (phase == SpeechPhase.Idle) R.string.keyboard_hint_hold else R.string.keyboard_recording)
        strip.prepare(phase, hint); strip.status(phase, hint, menuVisible = false); strip.update()
    }
    private fun copy(text: String) = ClipboardHistory.copied(context, ClipDescription("copy", arrayOf("text/plain")),
        { ClipData.newPlainText("copy", text) }, secureField = false, noLearning = false)
    private fun copyChip(strip: StripView) = views(strip).filterIsInstance<TextView>()
        .firstOrNull { it.contentDescription == context.getString(R.string.keyboard_paste_copied, "pasted text") }

    @Test fun aWordTypedShowsTheSlotsAboveAndTheToolsBelow() {
        field(); val view = build(); val strip = strip(view)
        assertTrue(view.ownLine)
        layOut(view)
        typed(strip); layOut(view)
        // The slots, and every tool of the row, are up at once.
        assertTrue(visible(slotsRow(strip)))
        for (label in listOf(R.string.keyboard_arrow_left, R.string.keyboard_arrow_right, R.string.keyboard_tool_settings, R.string.keyboard_hex))
            assertTrue(context.getString(label), visible(tool(view, label)))
        // The slots are on a line of their own above the tools', the strip's own line under it: the two fill the strip.
        assertEquals(0, topIn(slotsRow(strip), strip))
        assertEquals(suggestLine, toolsLine(strip).top)
        assertEquals(suggestLine, topIn(slotsRow(strip), strip) + lineOf(slotsRow(strip), strip).height)
        assertEquals(line + suggestLine, strip.stripHeight)
        assertEquals(strip.stripHeight, strip.height)
    }

    @Test fun theToolsStayWhereTheyAreThroughAWord() {
        field(); val view = build(); val strip = strip(view)
        layOut(view)
        val height = view.measuredHeight
        val arrow = tool(view, R.string.keyboard_arrow_left)
        val arrowTop = topIn(arrow, strip); val arrowLeft = leftIn(arrow, view)
        val heights = ArrayList<Int>()
        // Nothing offered, a word with its fix, a long word, next words, an emoji, nothing again.
        for (offer in listOf(::nothing, ::typed,
            { strip.suggestions(listOf(Suggestion("extraordinarily", Suggestion.Kind.Typed), Suggestion("extraordinary", Suggestion.Kind.Fix), null)) },
            ::next, { strip.suggestions(listOf(null, null, Suggestion("😀", Suggestion.Kind.Emoji))) }, ::nothing)) {
            offer(strip); layOut(view)
            heights += view.measuredHeight
            assertEquals("the arrow stays put", arrowTop to arrowLeft, topIn(arrow, strip) to leftIn(arrow, view))
            assertTrue(visible(arrow))
        }
        assertEquals(List(6) { height }, heights)
        assertEquals(strip.stripHeight + keys(view).height, height)
    }

    @Test fun anArrowsTouchLandsOnItMidWord() {
        field(); val view = build(); val strip = strip(view)
        typed(strip); layOut(view)
        val arrow = tool(view, R.string.keyboard_arrow_left)
        val x = (leftIn(arrow, view) + arrow.width / 2).toFloat(); val y = (topIn(arrow, view) + arrow.height / 2).toFloat()
        val now = SystemClock.uptimeMillis()
        assertTrue(view.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)))
        assertTrue("the press reached the arrow: nothing is over it", arrow.isPressed)
        assertTrue(view.dispatchTouchEvent(MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, y, 0)))
        assertFalse(arrow.isPressed)
    }

    @Test fun theSwapKeyIsGoneWithTwoLinesAndBackWithOne() {
        field(); ime.feedback.toolsBetweenWords = true
        val two = build(); typed(strip(two))
        assertTrue(views(two).none { visible(it) && it.contentDescription == context.getString(R.string.keyboard_tools_show) })
        // One line: the key is where it was.
        ime.feedback.suggestionsOwnLine = false
        val one = build(); typed(strip(one))
        assertTrue(views(one).any { visible(it) && it.contentDescription == context.getString(R.string.keyboard_tools_show) })
    }

    @Test fun theCopiedTextIsNotUsedUpBySuggestionsOnTheirOwnLine() {
        field(); ime.feedback.offerCopied = true; ime.feedback.clipboardHistory = true
        val view = build(); val strip = strip(view)
        copy("pasted text"); strip.update(); layOut(view)
        assertTrue(visible(copyChip(strip)!!))
        typed(strip); layOut(view)
        // Still offered, in the tools' line, under the slots.
        assertTrue(visible(copyChip(strip)!!))
        assertEquals(toolsLine(strip), lineOf(copyChip(strip)!!, strip))
        assertTrue(topIn(copyChip(strip)!!, strip) >= toolsLine(strip).top)
        assertTrue(visible(slotsRow(strip)))
    }

    @Test fun onOneLineTypingStillUsesTheCopyUp() {
        field(); ime.feedback.suggestionsOwnLine = false; ime.feedback.offerCopied = true; ime.feedback.clipboardHistory = true
        val view = build(); val strip = strip(view)
        copy("pasted text"); strip.update()
        assertTrue(visible(copyChip(strip)!!))
        typed(strip)
        assertFalse(visible(copyChip(strip)!!))
    }

    @Test fun inlineChipsTakeTheUpperLineAndLeaveTheTools() {
        field(); val view = build(); val strip = strip(view)
        layOut(view)
        typed(strip); layOut(view)
        assertTrue(visible(slotsRow(strip)))
        val chip = View(context).apply { layoutParams = ViewGroup.LayoutParams(120, 90) }
        strip.inlineSuggestions(listOf(chip), emptyList())
        layOut(view)
        assertTrue(visible(chip))
        assertEquals(0, topIn(lineOf(chip, strip), strip))
        assertEquals(suggestLine, lineOf(chip, strip).height)
        // The chips stand in the slots' place, as on the one line.
        assertFalse(visible(slotsRow(strip)))
        assertTrue(visible(tool(view, R.string.keyboard_arrow_left)))
        assertTrue(visible(tool(view, R.string.keyboard_tool_settings)))
    }

    @Test fun undoDictationStaysInTheToolsLineUnderTheSlots() {
        field(); val view = build(); val strip = strip(view)
        typed(strip); strip.undo(true); layOut(view)
        val chip = views(strip).filterIsInstance<TextView>().first { it.text.toString() == context.getString(R.string.keyboard_undo_dictation) }
        assertTrue(visible(chip))
        assertEquals(toolsLine(strip), lineOf(chip, strip))
        assertTrue(visible(slotsRow(strip)))
        assertTrue(topIn(chip, strip) >= toolsLine(strip).top)
    }

    @Test fun aNoticeStaysInTheToolsLineUnderTheSlots() {
        field(); val view = build(); val strip = strip(view)
        layOut(view)
        next(strip)
        strip.notice(StripNotice("An update is ready", context.getString(R.string.keyboard_note_dismiss), tap = {}, dismiss = {}))
        layOut(view)
        val notice = views(strip).filterIsInstance<TextView>().first { it.text.toString() == "An update is ready" }
        assertTrue(visible(notice))
        assertEquals(toolsLine(strip), lineOf(notice, strip))
        // The next words stand above it still: on their own line, the notice hides nothing.
        assertTrue(visible(views(strip).first { it.contentDescription == context.getString(R.string.keyboard_suggest, "I") }))
        // Typing starts: the notice goes, as before.
        typed(strip)
        assertFalse(visible(notice))
        assertTrue(visible(slotsRow(strip)))
    }

    @Test fun theLineStaysReservedAndEmptyWhileRecording() {
        field(); val view = build(); val strip = strip(view)
        layOut(view); val height = view.measuredHeight
        typed(strip); dictate(strip, SpeechPhase.Listening); layOut(view)
        assertEquals(height, view.measuredHeight)
        assertEquals(strip.stripHeight, strip.height)
        assertFalse(visible(slotsRow(strip)))
        assertEquals(View.GONE, toolsLine(strip).visibility)
        // The line's room stays: the bar sits under it, the strip as tall as before.
        assertTrue(visible(tool(view, R.string.keyboard_finish_dictation)))
        assertEquals(suggestLine, topIn(tool(view, R.string.keyboard_finish_dictation), strip))
        dictate(strip, SpeechPhase.Idle); layOut(view)
        assertEquals(height, view.measuredHeight)
        assertTrue(visible(slotsRow(strip)))
    }

    @Test fun passwordEmailAndAddressFieldsHaveTheOneLine() {
        for (type in listOf(password, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)) {
            field(type)
            val view = build(); val strip = strip(view)
            assertFalse(Integer.toHexString(type), view.ownLine)
            layOut(view)
            assertEquals(Integer.toHexString(type), line, strip.height)
            // There the suggestions still take the tools' line, as they always did.
            typed(strip)
            assertTrue(visible(slotsRow(strip)))
            assertFalse(visible(tool(view, R.string.keyboard_arrow_left)))
            assertEquals(toolsLine(strip), lineOf(slotsRow(strip), strip))
        }
    }

    @Test fun wordSuggestionsOffHasTheOneLine() {
        field(); ime.feedback.wordSuggestions = false
        val view = build()
        assertFalse(view.ownLine)
        assertEquals(line, strip(view).stripHeight)
    }

    @Test fun keyboardToolsOffHasTheOneLine() {
        field(); ime.feedback.keyboardTools = false
        val view = build()
        assertFalse(view.ownLine)
        assertEquals(line, strip(view).stripHeight)
    }

    @Test fun theSettingOffHasTheOneLine() {
        field(); ime.feedback.suggestionsOwnLine = false
        val view = build()
        assertFalse(view.ownLine)
        assertEquals(line, strip(view).stripHeight)
    }

    @Test
    @Config(qualifiers = "land")
    fun turnedStaysOneLine() {
        field()
        val view = build()
        assertFalse(view.ownLine)
        assertEquals(px(KeyboardMetrics.STRIP_LANDSCAPE), strip(view).stripHeight)
    }

    @Test fun theStripWithoutKeysStaysOneLine() {
        field()
        val view = build(compact = true)
        assertFalse(view.ownLine)
        assertEquals(line, strip(view).stripHeight)
    }

    @Test fun theLineIsDecidedAsAFieldStarts() {
        // The keys are built as the setting, the tools and the field say: two lines in a text field.
        field()
        val two = ime.onCreateInputView() as KeyboardView
        assertTrue(two.ownLine)
        assertSame(two, ime.engine.surface)
        // The password field after it starts: the IME builds the strip again, one line, for the line's answer differs.
        fun show(type: Int) { val info = editor(type); ime.onStartInput(info, false); ime.onStartInputView(info, false) }
        show(password)
        assertNotSame(two, ime.engine.surface)
        assertFalse((ime.engine.surface as KeyboardView).ownLine)
        // The text field after that: two lines again.
        show(text)
        assertTrue((ime.engine.surface as KeyboardView).ownLine)
    }

    @Test fun theHexMenuKeepsTheWindowsHeight() {
        field(); val view = build()
        layOut(view); val height = view.measuredHeight
        view.openMenu(); layOut(view)
        assertEquals(height, view.measuredHeight)
        assertTrue(visible(strip(view)))
        view.closeMenu(); layOut(view)
        assertEquals(height, view.measuredHeight)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun theEmojiPanelCountsBothLines() {
        // The panel stands over the keyboard it replaces, the strip's lines included: over the two-line strip it is
        // exactly the suggestions' line taller than over the one-line one, and each keyboard keeps its own height
        // when the panel closes.
        field(); ime.feedback.suggestionsOwnLine = false
        val one = build(); layOut(one); val oneHeight = one.measuredHeight
        one.openEmoji(); layOut(one); val oneOpen = one.measuredHeight
        assertTrue(oneOpen > oneHeight)
        ime.feedback.suggestionsOwnLine = true
        val two = build(); layOut(two); val twoHeight = two.measuredHeight
        assertEquals(suggestLine, twoHeight - oneHeight)
        two.openEmoji(); layOut(two)
        assertEquals(suggestLine, two.measuredHeight - oneOpen)
        two.closeEmoji(); layOut(two)
        assertEquals(twoHeight, two.measuredHeight)
    }

    @Test fun theLanguagePanelCountsBothLines() {
        field(); val view = build(); val strip = strip(view)
        // Before any layout the panel takes the strip's whole height, both lines, with the keys' and the bar's.
        ime.translator.toolTapped()
        view.openTranslatorPanel()
        val panel = ime.translator.languagesPanel!!
        assertEquals(strip.stripHeight + keys(view).menuHeight + ime.translator.barHeight(), panel.layoutParams.height)
        assertEquals(line + suggestLine + keys(view).menuHeight + ime.translator.barHeight(), panel.layoutParams.height)
        view.closeTranslatorPanel()
        // Laid out, it is the board's height as it stood, the two lines in it.
        layOut(view)
        view.openTranslatorPanel()
        assertEquals(line + suggestLine + keys(view).height + ime.translator.barHeight(), panel.layoutParams.height)
        view.closeTranslatorPanel(); ime.translator.close()
    }

    /** Drawn as the phone would (Robolectric's native graphics): a word half typed, the slots above the tools. With
     * HEX_KEYBOARD_SNAPSHOT set, the picture is written there — a look at the two lines without a phone. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h915dp-420dpi")
    fun aPictureOfAWordHalfTyped() {
        field(); val view = build(); val strip = strip(view)
        val width = context.resources.displayMetrics.widthPixels
        layOut(view, width)
        typed(strip); layOut(view, width)
        assertTrue(visible(slotsRow(strip)))
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(picture))
        // Not a blank board: the keys, the slots and the tools are drawn on it.
        assertNotEquals(picture.getPixel(4, 4), picture.getPixel(view.width / 2, view.height - view.height / 8))
        assertNotEquals(picture.getPixel(4, 4), picture.getPixel(view.width / 2, suggestLine / 2))
        System.getenv("HEX_KEYBOARD_SNAPSHOT")?.let { path ->
            File(path).parentFile?.mkdirs()
            File(path).outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun theSettingIsOnByDefault() {
        val prefs = TypingPreferences(context)
        assertTrue(prefs.suggestionsOwnLine)
        prefs.suggestionsOwnLine = false
        assertFalse(TypingPreferences(context).suggestionsOwnLine)
    }
}
