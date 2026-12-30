package ly.anoma.hex.keyboard

import android.content.ClipData
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.content.ClipDescription
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** The strip's two lines (Settings › Keyboard › Top row › Suggestions on their own line, on by default): while there are
 * word suggestions or Android's inline chips, they take a line of their own above the tools', and the strip is the one
 * line it always was while there are none — no empty band. The tools, the Hex key, the menu key and the recording bar keep
 * their line at the keyboard's bottom, so nothing below the suggestions moves on the screen when the line comes or goes:
 * only the top edge does, with the strip's height. The line appears at once, goes only once it has been empty for a pause
 * (an empty strip between two of a word's own never reaches the layout), and at once for a dictation, the Hex menu, another
 * field or the keyboard closing. The panels opened over it count the lines the strip has; and the line is only where
 * suggestions can come — not in a password field, with Word suggestions or Keyboard tools off, turned, or in the strip
 * without keys, where the one line is as it always was. */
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
    @After fun noCopiesLeft() { ClipboardHistory.deleteAll(context); KeyboardPhoto.file(context).delete() }

    /** The field starts as the IME starts it, so the engine knows what it may suggest in it. */
    private fun editor(inputType: Int = text) = EditorInfo().apply { this.inputType = inputType; packageName = context.packageName; fieldId = 1 }
    private fun field(inputType: Int = text) = ime.engine.startInput(editor(inputType))
    /** The keys as the IME builds them for the field: the strip's lines from the field and the settings, the keys drawn. */
    private fun build(compact: Boolean = false) = KeyboardView(context, ime, compact).also { ime.engine.surface = it; ime.engine.configureTyping() }
    private fun views(view: View): Sequence<View> = sequenceOf(view) +
        ((view as? ViewGroup)?.children?.flatMap(::views) ?: emptySequence())
    private fun strip(view: KeyboardView) = views(view).filterIsInstance<StripView>().single()
    private fun keys(view: KeyboardView) = views(view).filterIsInstance<KeyPlaneView>().single()
    private fun board(view: KeyboardView) = keys(view).parent as View
    /** The strip's own child a view sits in: the suggestions' line, or the tools'. */
    private fun lineOf(view: View, strip: StripView): View { var v = view; while (v.parent !== strip) v = v.parent as View; return v }
    /** The tools' line: the strip's lower one, holding the idle row, the recording bar and the Hex key. */
    private fun toolsLine(strip: StripView) = lineOf(menuKey(strip), strip)
    private fun idleRow(strip: StripView) = menuKey(strip).parent as LinearLayout
    private fun menuKey(strip: StripView) = views(strip).first { it.contentDescription == context.getString(R.string.keyboard_menu) }
    /** The slots' row, told by the first slot's frame (named for TalkBack as what was typed). */
    private fun slotsRow(strip: StripView) = views(strip).first { it.contentDescription == context.getString(R.string.keyboard_keep, "helo") }.parent as LinearLayout
    private fun tool(view: KeyboardView, label: Int): View = views(view).first { it.contentDescription == context.getString(label) }
    private fun well(strip: StripView) = views(strip).filterIsInstance<DotScopeView>().first().parent as View
    /** Visible as a layout would show it: the view and every ancestor of it up to the root. (Not attached, `isShown` says no.) */
    private fun visible(view: View): Boolean { var v: View? = view; while (v != null) { if (v.visibility != View.VISIBLE) return false; v = v.parent as? View }; return true }
    /** A view's top edge in an ancestor's own coordinates, after a layout. */
    private fun topIn(view: View, ancestor: View): Int { var v: View = view; var top = 0; while (v !== ancestor) { top += v.top; v = v.parent as View }; return top }
    private fun leftIn(view: View, root: View): Int { var v: View = view; var left = 0; while (v !== root) { left += v.left; v = v.parent as View }; return left }
    /** A view's bottom edge above an ancestor's bottom: the keyboard is anchored at the screen's bottom, so this is what
     * must not change when the suggestions' line moves the ancestor's top. */
    private fun fromBottom(view: View, ancestor: View) = ancestor.height - topIn(view, ancestor) - view.height
    /** A view's centre line above the strip's bottom. */
    private fun centreFromBottom(view: View, strip: StripView) = strip.height - topIn(view, strip) - view.height / 2
    private fun layOut(view: KeyboardView, width: Int = 1080) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, width, view.measuredHeight)
    }
    /** The main looper's clock runs on by [ms]: the pause before the suggestions' line goes, an animation's frames. */
    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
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
    /** The recording bar's three — the well, ✕ and ✓ — each a centre line above the strip's bottom. */
    private fun barCentres(view: KeyboardView, strip: StripView): List<Int> {
        dictate(strip, SpeechPhase.Listening); layOut(view)
        val check = tool(view, R.string.keyboard_finish_dictation)
        val cancel = views(strip).first { it.contentDescription == context.getString(R.string.keyboard_cancel_dictation) }
        return listOf(well(strip), cancel, check).map { centreFromBottom(it, strip) }
    }
    private fun copy(text: String) = ClipboardHistory.copied(context, ClipDescription("copy", arrayOf("text/plain")),
        { ClipData.newPlainText("copy", text) }, secureField = false, noLearning = false)
    private fun copyChip(strip: StripView) = views(strip).filterIsInstance<TextView>()
        .firstOrNull { it.contentDescription == context.getString(R.string.keyboard_paste_copied, "pasted text") }
    /** With HEX_KEYBOARD_SNAPSHOT a directory, [picture] is written there as [name] — a look at the strip without a phone. */
    private fun keep(picture: Bitmap, name: String) {
        System.getenv("HEX_KEYBOARD_SNAPSHOT")?.let { dir ->
            File(dir).mkdirs(); File(dir, name).outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun aWordTypedShowsTheSlotsAboveAndTheToolsBelow() {
        field(); val view = build(); val strip = strip(view)
        assertTrue(view.ownLine)
        layOut(view)
        // Nothing to suggest: the strip is the one line it always was, with no empty band above it.
        assertEquals(line, strip.stripHeight); assertEquals(line, strip.height)
        typed(strip); layOut(view)
        // The slots, and every tool of the row, are up at once.
        assertTrue(visible(slotsRow(strip)))
        for (label in listOf(R.string.keyboard_arrow_left, R.string.keyboard_arrow_right, R.string.keyboard_tool_settings, R.string.keyboard_hex))
            assertTrue(context.getString(label), visible(tool(view, label)))
        // The slots are on a line of their own above the tools', the strip's own line under it: the two fill the strip.
        assertEquals(0, topIn(slotsRow(strip), strip))
        assertEquals(suggestLine, toolsLine(strip).top)
        assertEquals(suggestLine, topIn(slotsRow(strip), strip) + lineOf(slotsRow(strip), strip).height)
        assertEquals(line, toolsLine(strip).height)
        assertEquals(line + suggestLine, strip.stripHeight)
        assertEquals(strip.stripHeight, strip.height)
    }

    @Test fun nothingBelowTheLineMovesThroughAWord() {
        field(); val view = build(); val strip = strip(view)
        layOut(view)
        val oneLine = view.measuredHeight
        assertEquals(line + keys(view).height, oneLine)
        val arrow = tool(view, R.string.keyboard_arrow_left)
        val arrowBottom = fromBottom(arrow, view); val arrowLeft = leftIn(arrow, view)
        val keysBottom = fromBottom(keys(view), view)
        val hex = tool(view, R.string.keyboard_hex)
        val heights = ArrayList<Int>()
        // Nothing offered, a word with its fix, a long word, next words, an emoji, nothing again.
        for (offer in listOf(::nothing, ::typed,
            { strip.suggestions(listOf(Suggestion("extraordinarily", Suggestion.Kind.Typed), Suggestion("extraordinary", Suggestion.Kind.Fix), null)) },
            ::next, { strip.suggestions(listOf(null, null, Suggestion("😀", Suggestion.Kind.Emoji))) }, ::nothing)) {
            offer(strip); layOut(view)
            heights += view.measuredHeight
            // From the keyboard's bottom, which never moves, the arrow, the Hex key and the keys are where they were.
            assertEquals("the arrow keeps its distance from the bottom", arrowBottom, fromBottom(arrow, view))
            assertEquals(arrowLeft, leftIn(arrow, view))
            assertEquals("the keys keep theirs", keysBottom, fromBottom(keys(view), view))
            assertTrue(visible(arrow))
        }
        // One line with nothing, two with the word, the emoji and the next words, and two still after the last nothing:
        // the line waits out its pause before it goes.
        val twoLines = oneLine + suggestLine
        assertEquals(listOf(oneLine, twoLines, twoLines, twoLines, twoLines, twoLines), heights)
        idle(EMPTY_LINE_MS + 1); layOut(view)
        assertEquals(oneLine, view.measuredHeight)
        assertEquals(arrowBottom, fromBottom(arrow, view))
    }

    @Test fun theLineGoesOnlyAfterTheEmptyPause() {
        field(); val view = build(); val strip = strip(view)
        typed(strip); assertEquals(line + suggestLine, strip.stripHeight)
        // An empty strip between two of a word's own — a key's letters, the suggestions recomputed — never reaches the layout.
        nothing(strip); typed(strip); nothing(strip); typed(strip)
        assertEquals(line + suggestLine, strip.stripHeight)
        nothing(strip)
        idle(EMPTY_LINE_MS - 1)
        assertEquals("still up just before the pause ends", line + suggestLine, strip.stripHeight)
        typed(strip) // new ones come: the going is cancelled
        idle(EMPTY_LINE_MS * 2)
        assertEquals(line + suggestLine, strip.stripHeight)
        // Nothing for the whole pause: the line goes, and only then.
        nothing(strip); idle(EMPTY_LINE_MS - 1)
        assertEquals(line + suggestLine, strip.stripHeight)
        idle(2); layOut(view)
        assertEquals(line, strip.stripHeight); assertEquals(line, strip.height)
        // And back at once when a word is typed.
        typed(strip); layOut(view)
        assertEquals(line + suggestLine, strip.height)
        assertTrue(visible(slotsRow(strip)))
    }

    @Test fun theRecordingBarSharesTheOneLineStripsCentreLine() {
        // The well, ✕ and ✓ centre where they do on the one-line strip, from its bottom, whether the suggestions' line was
        // just shown before the dictation or there was nothing to suggest: the strip is the one line while recording.
        field()
        ime.feedback.suggestionsOwnLine = false
        val one = build(); layOut(one)
        val expected = barCentres(one, strip(one))
        // The three share one centre line, the strip's own (Gboard's mic: STRIP_CENTER from its top, from its bottom here).
        assertEquals(1, expected.toSet().size)
        assertTrue("Gboard's mic line, within layout's rounding", Math.abs(strip(one).height - expected[0] - px(KeyboardMetrics.STRIP_CENTER)) <= 1)
        ime.feedback.suggestionsOwnLine = true
        // A word's suggestions were up the moment before: the line goes with them, the keys and the tools' line stay.
        val after = build(); val strip = strip(after)
        typed(strip); layOut(after)
        assertEquals(line + suggestLine, strip.height)
        val arrow = tool(after, R.string.keyboard_arrow_left)
        val arrowBottom = fromBottom(arrow, after)
        assertEquals(expected, barCentres(after, strip))
        assertEquals(line, strip.stripHeight); assertEquals(line, strip.height)
        assertFalse(visible(slotsRow(strip)))
        assertEquals(View.GONE, idleRow(strip).visibility)
        assertEquals(0, fromBottom(keys(after), after))
        assertEquals(arrowBottom, fromBottom(arrow, after))
        // Dictation over: the word's suggestions have the line back at once.
        dictate(strip, SpeechPhase.Idle); layOut(after)
        assertEquals(line + suggestLine, strip.height)
        assertTrue(visible(slotsRow(strip)))
        // And with nothing to suggest before the dictation, the same centres.
        val bare = build(); val bareStrip = strip(bare)
        layOut(bare); assertEquals(line, bareStrip.height)
        assertEquals(expected, barCentres(bare, bareStrip))
        assertEquals(line, bareStrip.stripHeight)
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
        assertEquals(line, strip.stripHeight)
        // The chips alone bring the line up, in the slots' place, and the tools keep theirs.
        val chip = View(context).apply { layoutParams = ViewGroup.LayoutParams(120, 90) }
        strip.inlineSuggestions(listOf(chip), emptyList())
        assertEquals(line + suggestLine, strip.stripHeight)
        layOut(view)
        assertTrue(visible(chip))
        assertEquals(0, topIn(lineOf(chip, strip), strip))
        assertEquals(suggestLine, lineOf(chip, strip).height)
        assertTrue(visible(tool(view, R.string.keyboard_arrow_left)))
        assertTrue(visible(tool(view, R.string.keyboard_tool_settings)))
        // The service replaces its chips with the next response: two empty lists for an instant. The line waits.
        strip.inlineSuggestions(emptyList(), emptyList())
        assertEquals(line + suggestLine, strip.stripHeight)
        val next = View(context).apply { layoutParams = ViewGroup.LayoutParams(120, 90) }
        strip.inlineSuggestions(listOf(next), emptyList())
        idle(EMPTY_LINE_MS + 1)
        assertEquals(line + suggestLine, strip.stripHeight)
        // A word typed under them: the chips keep the line, the slots stand back.
        typed(strip); layOut(view)
        fun chain(v: View) = generateSequence(v) { it.parent as? View }.joinToString(" > ") { "${it.javaClass.simpleName}:${it.visibility}" }
        assertTrue(chain(next), visible(next)); assertFalse(chain(slotsRow(strip)), visible(slotsRow(strip)))
        assertEquals(line + suggestLine, strip.stripHeight)
        // Gone for good: the line goes after the pause, the word's slots too having gone with the chips' clearing.
        strip.inlineSuggestions(emptyList(), emptyList()); nothing(strip)
        idle(EMPTY_LINE_MS - 1)
        assertEquals(line + suggestLine, strip.stripHeight)
        idle(2); layOut(view)
        assertEquals(line, strip.height)
        // The service's chips are gone from the strip.
        assertNull(chip.parent); assertNull(next.parent)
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

    @Test fun theHexMenuTakesTheLineAtOnceAndGivesItBack() {
        // Nothing to suggest: the menu takes the keys' place and the window keeps its height.
        field(); val view = build(); val strip = strip(view)
        layOut(view); val height = view.measuredHeight
        view.openMenu(); layOut(view)
        assertEquals(height, view.measuredHeight)
        assertTrue(visible(strip))
        view.closeMenu(); layOut(view)
        assertEquals(height, view.measuredHeight)
        // A word typed: the menu hides the slots, and the line goes with them at once; the menu keeps the keys' place.
        typed(strip); layOut(view)
        assertEquals(height + suggestLine, view.measuredHeight)
        strip.choosing = true; strip.menuOpened(); strip.update()
        assertEquals(line, strip.stripHeight)
        layOut(view)
        // The menu is the keys' height, under the one line: the window is the suggestions' line shorter, and nothing
        // below the strip moved.
        assertEquals(height, view.measuredHeight)
        assertEquals(keys(view).menuHeight, board(view).height - strip.height)
        assertFalse(visible(slotsRow(strip)))
        strip.choosing = false; strip.menuClosed(); strip.update(); layOut(view)
        assertEquals(height + suggestLine, view.measuredHeight)
        assertEquals(keys(view).height, board(view).height - strip.height)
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
            assertEquals(line, strip.stripHeight)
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
        // The keys are built as the setting, the tools and the field say: able to put the line up in a text field.
        field()
        val two = ime.onCreateInputView() as KeyboardView
        assertTrue(two.ownLine)
        assertSame(two, ime.engine.surface)
        typed(strip(two)); assertEquals(line + suggestLine, strip(two).stripHeight)
        // Another field starts, with nothing typed in it yet: the line goes at once, whatever the last one offered.
        val info = editor(text); ime.onStartInput(info, false)
        assertEquals(line, strip(two).stripHeight)
        typed(strip(two)); assertEquals(line + suggestLine, strip(two).stripHeight)
        // The keyboard closes: the same, never carrying the words into its next showing.
        ime.onFinishInputView(false)
        assertEquals(line, strip(two).stripHeight)
        // The same field restarting (a recomposition, a resize) keeps the line.
        typed(strip(two))
        ime.onStartInput(editor(text), true)
        assertEquals(line + suggestLine, strip(two).stripHeight)
        // The password field after it starts: the IME builds the strip again, one line, for the line's answer differs.
        fun show(type: Int) { val info = editor(type); ime.onStartInput(info, false); ime.onStartInputView(info, false) }
        show(password)
        assertNotSame(two, ime.engine.surface)
        assertFalse((ime.engine.surface as KeyboardView).ownLine)
        // The text field after that: the line may come again.
        show(text)
        assertTrue((ime.engine.surface as KeyboardView).ownLine)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun theEmojiPanelCountsTheLinesTheStripHas() {
        // The panel stands over the keyboard it replaces, the strip's lines included: over a two-line strip it is exactly
        // the suggestions' line taller than over a one-line one, and the keyboard keeps its height when the panel closes,
        // less that line once the word the panel cleared has waited out its pause.
        field(); val one = build(); layOut(one); val oneHeight = one.measuredHeight
        one.openEmoji(); layOut(one); val oneOpen = one.measuredHeight
        assertTrue(oneOpen > oneHeight)
        one.closeEmoji(); layOut(one)
        assertEquals(oneHeight, one.measuredHeight)
        val two = build(); typed(strip(two)); layOut(two)
        assertEquals(oneHeight + suggestLine, two.measuredHeight)
        two.openEmoji(); layOut(two)
        assertEquals(oneOpen + suggestLine, two.measuredHeight)
        assertEquals(View.GONE, strip(two).visibility)
        two.closeEmoji(); layOut(two)
        assertEquals(oneHeight + suggestLine, two.measuredHeight)
        idle(EMPTY_LINE_MS + 1); layOut(two)
        assertEquals(oneHeight, two.measuredHeight)
    }

    @Test fun theLanguagePanelCountsTheLinesTheStripHas() {
        field(); val view = build(); val strip = strip(view)
        // Nothing to suggest: the panel takes the strip's one line, with the keys' and the bar's.
        ime.translator.toolTapped()
        view.openTranslatorPanel()
        val panel = ime.translator.languagesPanel!!
        assertEquals(strip.stripHeight + keys(view).menuHeight + ime.translator.barHeight(), panel.layoutParams.height)
        assertEquals(line + keys(view).menuHeight + ime.translator.barHeight(), panel.layoutParams.height)
        view.closeTranslatorPanel(); layOut(view)
        // A word typed, both lines: the panel is the board's height as it stood, the two lines in it.
        typed(strip); layOut(view)
        ime.translator.toolTapped(); view.openTranslatorPanel()
        assertEquals(line + suggestLine + keys(view).height + ime.translator.barHeight(), panel.layoutParams.height)
        assertEquals(View.GONE, strip.visibility)
        view.closeTranslatorPanel(); layOut(view)
        assertEquals(line + suggestLine, strip.height)
        ime.translator.close()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun thePhotoUnderTheKeysKeepsItsPlace() {
        // A picture taller than the keyboard, a steep gradient: any shift of its crop under the keys would show.
        val picture = Bitmap.createBitmap(16, 64, Bitmap.Config.ARGB_8888)
        for (y in 0 until 64) for (x in 0 until 16) picture.setPixel(x, y, 0xFF000000.toInt() or ((y * 4) shl 8) or (x * 16 shl 16))
        KeyboardPhoto.file(context).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 100, it) }
        ime.feedback.background = KeyboardBackground.Photo; ime.feedback.photoBlur = 0
        field(); val view = build(); val strip = strip(view)
        layOut(view)
        val oneLine = view.height
        val photo = views(view).filterIsInstance<ImageView>().first { it.scaleType == ImageView.ScaleType.CENTER_CROP }
        // The picture is as tall as the keyboard with the line up, its bottom the keyboard's: the line coming, which moves
        // the keyboard's top edge, leaves its crop where it was.
        assertEquals(oneLine + suggestLine, photo.height); assertEquals(oneLine, photo.bottom)
        val before = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(before))
        // Drawn, in the strip's band, under the veil: a colour of its own, not the board's.
        assertTrue("the picture shows at ${Color.green(before.getPixel(3, 5))}", Color.green(before.getPixel(3, 5)) in 40..200)
        typed(strip); layOut(view)
        assertEquals(oneLine + suggestLine, view.height)
        assertEquals(photo.height, view.height); assertEquals(view.height, photo.bottom)
        val after = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(after))
        // Everything that was on the keyboard still is, pixel for pixel, as far up as the tools' line: only the
        // suggestions' line above is new.
        for (x in intArrayOf(3, view.width / 2, view.width - 4))
            for (y in 1..oneLine) assertEquals("($x, $y)", before.getPixel(x, y - 1), after.getPixel(x, y + suggestLine - 1))
    }

    @Test fun oneHandedKeepsItsArrowOnTheKeys() {
        // One-handed's arrow is centred on the keys' part of the board, under the suggestions' line, so the line coming
        // doesn't move it. (The side and the arrow are placed as the keyboard's size arrives, inside that first layout:
        // the layout they ask for follows, as the root's does on a phone.)
        field(); ime.feedback.oneHand = OneHand.Left
        val view = build(); val strip = strip(view)
        layOut(view); view.requestLayout(); layOut(view)
        val arrow = views(view).first { it.contentDescription == context.getString(R.string.one_hand_restore) }
        assertTrue(visible(arrow))
        assertEquals(44 * density.roundToInt(), arrow.height)
        /** The arrow's centre above the middle of the board under the strip's line. */
        fun offCentre() = topIn(arrow, view) + arrow.height / 2 - (topIn(board(view), view) + strip.height + (board(view).height - strip.height) / 2)
        val fromBottom = fromBottom(arrow, view)
        assertTrue("centred on the keys' part, within rounding", Math.abs(offCentre()) <= 1)
        assertTrue(topIn(arrow, view) > 0 && topIn(arrow, view) + arrow.height < view.height)
        typed(strip); layOut(view)
        assertEquals(line + suggestLine, strip.height)
        assertEquals(fromBottom, this.fromBottom(arrow, view))
        assertTrue(Math.abs(offCentre()) <= 1)
    }

    /** Drawn as the phone would (Robolectric's native graphics): a word half typed, the slots above the tools. With
     * HEX_KEYBOARD_SNAPSHOT a directory, the picture is written there — a look at the two lines without a phone. */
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
        keep(picture, "strip-words.png")
    }

    /** The same with nothing to suggest — the one line, no band above it — and recording, the bar on that one line. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h915dp-420dpi")
    fun picturesOfTheEmptyStripAndTheRecordingBar() {
        field(); val view = build(); val strip = strip(view)
        val width = context.resources.displayMetrics.widthPixels
        layOut(view, width)
        assertEquals(line, strip.height)
        val empty = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(empty))
        val oneLineHeight = view.height
        keep(empty, "strip-empty.png")
        // The bar grows out of the Hex key over 240 ms: drawn once it is whole.
        typed(strip); layOut(view, width)
        val twoLinesHeight = view.height
        assertEquals(oneLineHeight + suggestLine, twoLinesHeight)
        dictate(strip, SpeechPhase.Listening); layOut(view, width); idle(500); layOut(view, width)
        assertEquals(oneLineHeight, view.height)
        val recording = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(recording))
        // The well is drawn on the strip's one line: its pixels differ from the empty strip's there, and nowhere else
        // below the line but the idle row's tools it replaces.
        assertNotEquals(empty.getPixel(view.width / 2, px(KeyboardMetrics.STRIP_CENTER)), recording.getPixel(view.width / 2, px(KeyboardMetrics.STRIP_CENTER)))
        assertNotEquals("the keys are drawn too", recording.getPixel(4, 4), recording.getPixel(view.width / 2, view.height - view.height / 8))
        keep(recording, "strip-rec.png")
    }

    @Test fun theSettingIsOnByDefault() {
        val prefs = TypingPreferences(context)
        assertTrue(prefs.suggestionsOwnLine)
        prefs.suggestionsOwnLine = false
        assertFalse(TypingPreferences(context).suggestionsOwnLine)
    }
}
