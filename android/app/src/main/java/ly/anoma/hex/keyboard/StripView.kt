package ly.anoma.hex.keyboard

import android.animation.ValueAnimator
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import ly.anoma.hex.R
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.typing.Suggestion
import ly.anoma.hex.useInter
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The strip above the keys, with the Hex mark at its trailing end where Gboard has its mic (its leading end
 * with Labs › Keyboard › Hex key on the left).
 * Idle it shows three suggestions (the likeliest, or the autocorrection in a small chip, in the
 * middle) or a hint and the Hex menu button. Dictating, the mark becomes ✓ and the strip becomes
 * the recording bar: the dot waveform's well grows out of it, with ✕ to the well's left.
 * [compact] is Labs › Keyboard › Hardware keyboard's strip without keys: no Hex menu key, and no tools or emoji
 * panel whose page the keys are needed for. [ownLine] is Settings › Keyboard › Top row › Suggestions on their own
 * line: the suggestions and Android's inline chips may then stand in a line of their own above the tools', which is
 * up while there are any of them and goes when there are none — the rest of the time the strip is the one line it
 * always was. The tools, the Hex key and the menu key keep the lower line, in its place at the keyboard's bottom, so
 * nothing in it moves when the line comes or goes: the keyboard grows and shrinks at its top edge ([stripHeight]). */
internal class StripView(context: Context, private val ime: HexKeyboard, private val host: KeyboardView,
                         private val compact: Boolean = false, private val ownLine: Boolean = false) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).roundToInt()
    private fun px(value: Float) = (value * density).roundToInt()
    // The theme's colours where one is chosen (KeyboardView's paints), else the phone's own light or dark.
    // [ink] and [quiet] colour what sits on a key of the theme's own (the Undo chip, the recording
    // bar's well); the words, the tools and the menu key sit on the board itself, so they take the
    // board's own ink, dark on a light board and light on a dark one.
    private val ink = host.paints.ink
    private val boardInk = host.paints.boardInk
    private val boardQuiet = host.paints.boardQuiet
    private val key = host.paints.key
    private val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    /** The tools' own line, the strip as it always was. */
    private val line = px(if (landscape) KeyboardMetrics.STRIP_LANDSCAPE else KeyboardMetrics.STRIP)
    /** The suggestions' line above the tools' while it is up ([ownLine], [suggestUp]); 0 when the suggestions share
     * the tools' line. */
    private val suggestHeight = if (ownLine) px(KeyboardMetrics.SUGGEST_ROW) else 0
    /** Whether the suggestions' line is up now: something stands in it, or did a moment ago ([lineFor]). */
    private var suggestUp = false
    /** The suggestions' line's height as it is now: [suggestHeight] while up, else 0. */
    val suggestLine get() = if (suggestUp) suggestHeight else 0
    /** The suggestions' line's height while it is down: what the keyboard is shorter by just now — the photo under
     * the keys keeps it, so the line coming doesn't shift the picture. */
    val suggestLineDown get() = suggestHeight - suggestLine
    /** The strip's whole height as it is now: the tools' line, and the suggestions' above it while it is up. What the
     * keyboard gives the strip and the panels keep. */
    val stripHeight get() = line + suggestLine
    private val centre = px(if (landscape) KeyboardMetrics.STRIP_CENTER_LANDSCAPE else KeyboardMetrics.STRIP_CENTER)
    private val side = px(KeyboardMetrics.SIDE)
    private val hexWidth = px(KeyboardMetrics.HEX_KEY)
    private val pill = px(KeyboardMetrics.PILL)
    private val cancelWidth = dp(40)

    private val idleRow = LinearLayout(context)
    private val statusText = TextView(context)
    /** The tools' own line: everything that is the strip as it always was, laid out in exactly its height at the
     * strip's bottom whatever the suggestions' line above it does — so the recording bar's well, ✕ and ✓ centre where
     * they do on the one-line strip, and the tools, the Hex key and the menu key never move. */
    private val toolsLine = FrameLayout(context)
    // The suggestions' own line above the tools' ([ownLine]): the slots' and the inline chips' parent then, where
    // they take nothing from the line below. Built only with the line, and shown only while it is up.
    private val suggestRow = LinearLayout(context)
    private val slotRow = LinearLayout(context)
    // Android's inline autofill suggestions (Labs › Keyboard › Password manager suggestions), in the
    // slots' place while the service has any: its own chips, which Hex lays out and never reads.
    private val inlineArea = LinearLayout(context)
    private val inlineRow = HorizontalScrollView(context)
    private val inlineChips = LinearLayout(context)
    // Pinned suggestions may not scroll (Android's inline contract), so they sit at the area's edge.
    private val inlinePinned = LinearLayout(context)
    private val slotViews = List(3) { FrameLayout(context) }
    private val words = List(3) { Word(context) }
    private val measurePaint = TextPaint()
    private val dividers = List(2) { View(context) }
    private var offered = arrayOfNulls<String>(3)
    private val menuKey = TextView(context)
    // The tools in the hint's place while the strip has nothing else to show: emoji, paste, Hex's
    // Keyboard settings, undo of the last autocorrection and the cursor arrows — which of them show,
    // and in what order, is Settings › Keyboard › Top row's.
    private val toolsRow = LinearLayout(context)
    private var shownTools: List<StripTool> = emptyList() // Before init: placeHexKey reads it while building.
    // The buttons' line: a scroll the moment the buttons outgrow it, so none is ever cut off — and filled
    // to the line's whole width, so the empty place between its halves can stretch.
    private val toolsScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        addView(toolsRow, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }
    private val toolEmoji = toolButton(R.drawable.ic_emoji, R.string.keyboard_emoji) { host.openEmoji() }
    private val toolPaste = toolButton(R.drawable.ic_paste, R.string.keyboard_tool_paste) { ime.pasteClipboard() }
    private val toolClipboard = toolButton(R.drawable.ic_clipboard, R.string.keyboard_menu_clipboard) { host.openClipboard() }
    private val toolSettings = toolButton(R.drawable.ic_settings, R.string.keyboard_tool_settings) { ime.openKeyboardSettings() }
    private val toolTranslate = toolButton(R.drawable.ic_translate, R.string.translator_button) { ime.translator.toolTapped() }
    private val toolUndo = toolButton(R.drawable.ic_undo, R.string.keyboard_tool_undo) { ime.engine.undoAutocorrection() }
    private val toolLeft = arrowTool(KeyEvent.KEYCODE_DPAD_LEFT, R.drawable.ic_arrow_left, R.string.keyboard_arrow_left)
    private val toolRight = arrowTool(KeyEvent.KEYCODE_DPAD_RIGHT, R.drawable.ic_arrow_right, R.string.keyboard_arrow_right)
    private val toolUp = arrowTool(KeyEvent.KEYCODE_DPAD_UP, R.drawable.ic_arrow_up, R.string.keyboard_arrow_up)
    private val toolDown = arrowTool(KeyEvent.KEYCODE_DPAD_DOWN, R.drawable.ic_arrow_down, R.string.keyboard_arrow_down)
    /** Every tool's buttons by their name, in the order the keys' own list keeps ([layTools] lays them out);
     * the arrow pairs lay two each, and the empty place is [toolGap], laid by itself. */
    private val toolButtons = linkedMapOf(
        StripTool.Emoji to listOf(toolEmoji), StripTool.Paste to listOf(toolPaste),
        StripTool.Clipboard to listOf(toolClipboard), StripTool.Settings to listOf(toolSettings),
        StripTool.Undo to listOf(toolUndo), StripTool.Translate to listOf(toolTranslate), StripTool.ArrowsSide to listOf(toolLeft, toolRight),
        StripTool.ArrowsUpDown to listOf(toolUp, toolDown))
    /** Top row's empty place: the stretch between the buttons above it and those below. */
    private val toolGap = View(context)
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    // Labs › Keyboard › Keyboard tools between words: a key at the line's start that swaps the suggestions for the
    // tools and back. The tools stay until the suggestions change (typing, a pick, another field).
    private val toolsKey = toolButton(R.drawable.ic_tools, R.string.keyboard_tools_show) { toolsPinned = !toolsPinned; update() }
    private var toolsPinned = false
    // Labs › Keyboard › Clipboard keys: Copy, Paste and Clipboard right beside the Hex key while the strip is idle.
    private val clipKeysRow = LinearLayout(context)
    private val clipCopy = toolButton(R.drawable.ic_copy, R.string.keyboard_tool_copy) { ime.copyField() }
    private val clipPaste = toolButton(R.drawable.ic_paste, R.string.keyboard_tool_paste) { ime.pasteClipboard() }
    private val clipHistory = toolButton(R.drawable.ic_clipboard, R.string.keyboard_menu_clipboard) { host.openClipboard() }
    // Undo dictation, in the slots' place after a dictation (iPhone Hex's chip).
    private val undoChip = TextView(context)
    private val undoBox = FrameLayout(context)
    private var undoing = false
    /** The hint line holds a dictation's note ("No speech heard", "Stopped at 1 minute"), not the idle hint. */
    private var noting = false
    // A dismissible line in the hint's place (Hex Preview's update): it goes for this field once typing starts.
    private val noticeRow = LinearLayout(context)
    private val noticeText = TextView(context)
    private val noticeClose = FrameLayout(context)
    private var notice: StripNotice? = null
    // Labs › Keyboard › Offer what I just copied: the text copied in the last 2 minutes, once, in the tools' place.
    private val copyRow = LinearLayout(context)
    private val copyChip = TextView(context)
    private val copyClose = FrameLayout(context)
    private var copy: CopiedText? = null
    private val copyExpired = Runnable { update() }

    private val well = FrameLayout(context)
    private val scope = DotScopeView(context, ink)
    /** How much recording is left, on the well through its last half minute before the limit: the timer
     * that says the dictation is about to stop itself. */
    private val countdown = TextView(context).apply {
        useInter(600); gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f); setTextColor(ink)
        visibility = GONE; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    /** The headset mark: a small icon in the well's top end corner while the recording really comes from a headset
     * (Settings › Диктовка › Микрофон's headset or Automatic's, as MicCapture reads AudioRecord's route), saying so for
     * TalkBack; nothing for the phone's own microphone. Over the wave, where its faintest dots are: it moves no
     * button and the wave keeps its place. */
    private val headsetMark = ImageView(context).apply {
        setImageResource(R.drawable.ic_headset)
        imageTintList = ColorStateList.valueOf(ink)
        alpha = .75f
        contentDescription = context.getString(R.string.keyboard_headset_microphone)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        visibility = GONE
    }
    /** MicCapture's last word on the route, shown while the phase is Listening and hidden otherwise. */
    private var headset = false
    private var listening = false
    private val cancelKey = FrameLayout(context)
    private val hexKey = FrameLayout(context)
    private val hexFace = View(context)
    private val mark = ImageView(context)
    private val check = ImageView(context)
    private val spinner = ProgressBar(context, null, 0, android.R.style.Widget_Material_ProgressBar_Small)

    private var idle = true
    /** The Hex key's place as [placeHexKey] last laid the strip out: its side for the recording bar's
     * growth, and whether it sits in the tools' own line. */
    private var hexKeyLeft = false
    private var hexBetween = false
    private var reveal: ValueAnimator? = null
    /** The strip's look as [showIdle] last drew it: the idle row, or the recording bar. [status] tells the
     * change from this, not from [idle] itself — [prepare] has set that to the coming phase by then, so a
     * dictation that started would find nothing changed and never draw its bar. */
    private var drawnIdle = true
    private val holdHint = context.getString(R.string.keyboard_hint_hold)
    var hint = holdHint
        private set
    /** The Hex menu replaces the keys. */
    var choosing = false
    val recording get() = !idle

    // The Hex key: a tap dictates (✓ then finishes), a still hold of 350 ms is push to talk, and
    // a slide of 10 dp opens the menu, as on iPhone. It stays mounted while it turns into ✓, so
    // a hold's own finger-up finishes the dictation it started.
    private var held = false
    private var tracking = false
    private var originX = 0f
    private var originY = 0f
    private val slide = 10 * density
    private val hold = Runnable { if (tracking) held = ime.beginSpeech() }
    /** The suggestions' line's going, posted for [EMPTY_LINE_MS] once its last slot and chip went empty ([lineFor]). */
    private val main = Handler(Looper.getMainLooper())
    private var dropPosted = false
    private val dropLine = Runnable { dropPosted = false; setLine(false) }

    init {
        // Everything centres on the line Gboard's toolbar icons sit on, a little above the middle.
        toolsLine.setPadding(0, 0, 0, (line - 2 * centre).coerceAtLeast(0))
        toolsLine.clipChildren = false
        clipChildren = false

        statusText.apply {
            useInter(500); setTextColor(boardQuiet); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, dp(4), 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setOnClickListener { if (choosing) host.backInMenu() }
        }
        toolsKey.visibility = GONE
        idleRow.addView(toolsKey, LinearLayout.LayoutParams(dp(40), -1))
        idleRow.addView(statusText, LinearLayout.LayoutParams(0, -1, 1f))
        noticeText.apply {
            // Two lines when it must, shrinking from 14 dp down to 10 only as far as it must, as a dictation's note beside
            // the ↶ chip does: "Swipe typing isn’t available in Nederlands yet" names its language even at 360 dp.
            useInter(500); setTextColor(boardInk); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false; setLineSpacing(0f, 0.85f)
            setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, TypedValue.COMPLEX_UNIT_DIP)
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, dp(4), 0); isFocusable = true
            setOnClickListener { notice?.let { notice = null; update(); it.tap() } }
        }
        noticeClose.apply {
            isFocusable = true
            addView(icon(R.drawable.ic_cancel), LayoutParams(dp(16), dp(16), Gravity.CENTER))
            setOnClickListener { notice?.let { notice = null; update(); it.dismiss() } }
        }
        noticeRow.addView(noticeText, LinearLayout.LayoutParams(0, -1, 1f))
        noticeRow.addView(noticeClose, LinearLayout.LayoutParams(dp(40), -1))
        noticeRow.visibility = GONE
        idleRow.addView(noticeRow, LinearLayout.LayoutParams(0, -1, 1f))
        for (i in 0..2) {
            if (i > 0) slotRow.addView(dividers[i - 1].apply { setBackgroundColor(host.paints.rule) },
                LinearLayout.LayoutParams(maxOf(1, dp(1) / 2 + 1), dp(20)).apply { gravity = Gravity.CENTER_VERTICAL })
            words[i].apply {
                useInter(450); gravity = Gravity.CENTER; setTextColor(boardInk); setTextSize(TypedValue.COMPLEX_UNIT_DIP, StripText.SIZE)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false
                setPadding(dp(10), 0, dp(10), 0); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            slotViews[i].apply {
                isFocusable = true
                setOnClickListener { host.flushRollover(); offered[i]?.let(ime.engine::pickSuggestion) }
                addView(words[i], LayoutParams(LayoutParams.WRAP_CONTENT, dp(30), Gravity.CENTER))
            }
            slotRow.addView(slotViews[i], LinearLayout.LayoutParams(0, -1, 1f))
        }
        // The slots and the service's chips take the suggestions' line where there is one, the tools' line otherwise.
        val slots = if (ownLine) suggestRow else idleRow
        slots.addView(slotRow, LinearLayout.LayoutParams(0, -1, 1f))
        inlineArea.orientation = LinearLayout.HORIZONTAL
        inlineArea.gravity = Gravity.CENTER_VERTICAL
        inlineChips.gravity = Gravity.CENTER_VERTICAL
        inlineRow.isHorizontalScrollBarEnabled = false
        inlineRow.addView(inlineChips, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, -1))
        inlineArea.addView(inlineRow, LinearLayout.LayoutParams(0, -1, 1f))
        inlinePinned.gravity = Gravity.CENTER_VERTICAL
        inlineArea.addView(inlinePinned, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, -1))
        inlineArea.visibility = GONE
        slots.addView(inlineArea, LinearLayout.LayoutParams(0, -1, 1f))
        toolsScroll.visibility = GONE
        idleRow.addView(toolsScroll, LinearLayout.LayoutParams(0, -1, 1f))
        layTools()
        undoBox.apply {
            undoChip.apply {
                text = context.getString(R.string.keyboard_undo_dictation); useInter(500); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f); setTextColor(ink)
                gravity = Gravity.CENTER; includeFontPadding = false; isFocusable = true
                background = shape(key, dp(15).toFloat()); setPadding(dp(12), 0, dp(14), 0)
                compoundDrawablePadding = dp(6)
                setCompoundDrawablesRelativeWithIntrinsicBounds(context.getDrawable(R.drawable.ic_undo)?.mutate()?.apply {
                    setTint(ink); setBounds(0, 0, dp(16), dp(16))
                }, null, null, null)
                setOnClickListener { host.flushRollover(); ime.engine.undoDictation() }
            }
            addView(undoChip, LayoutParams(LayoutParams.WRAP_CONTENT, dp(30), Gravity.CENTER))
            visibility = GONE
        }
        idleRow.addView(undoBox, LinearLayout.LayoutParams(0, -1, 1f))
        copyChip.apply {
            useInter(500); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f); setTextColor(ink)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL; includeFontPadding = false; isFocusable = true
            background = shape(key, dp(15).toFloat()); setPadding(dp(12), 0, dp(14), 0)
            compoundDrawablePadding = dp(6)
            setCompoundDrawablesRelativeWithIntrinsicBounds(context.getDrawable(R.drawable.ic_clipboard)?.mutate()?.apply {
                setTint(ink); setBounds(0, 0, dp(16), dp(16))
            }, null, null, null)
            setOnClickListener { host.flushRollover(); copy?.let { ClipboardHistory.offered(it.copiedAt); copy = null; ime.pasteCopied(it.text); update() } }
        }
        copyClose.apply {
            isFocusable = true; contentDescription = context.getString(R.string.keyboard_note_dismiss)
            addView(icon(R.drawable.ic_cancel), LayoutParams(dp(16), dp(16), Gravity.CENTER))
            setOnClickListener { copy?.let { ClipboardHistory.offered(it.copiedAt); copy = null; update() } }
        }
        copyRow.gravity = Gravity.CENTER_VERTICAL
        copyRow.addView(copyChip, LinearLayout.LayoutParams(0, dp(30), 1f).apply {
            marginStart = dp(4)
        })
        copyRow.addView(copyClose, LinearLayout.LayoutParams(dp(40), -1))
        copyRow.visibility = GONE
        idleRow.addView(copyRow, LinearLayout.LayoutParams(0, -1, 1f))
        menuKey.apply {
            useInter(550); gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f); setTextColor(boardInk)
            setOnClickListener { host.flushRollover(); if (choosing) host.closeMenu() else host.openMenu() }
            setPadding(dp(8), 0, dp(8), 0); isFocusable = true; minimumWidth = dp(40)
        }
        idleRow.addView(menuKey, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, -1))
        if (compact) menuKey.visibility = GONE
        clipKeysRow.gravity = Gravity.CENTER_VERTICAL
        listOf(clipCopy, clipPaste, clipHistory).forEach { clipKeysRow.addView(it, LinearLayout.LayoutParams(dp(36), -1)) }
        clipKeysRow.visibility = GONE
        idleRow.addView(clipKeysRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, -1))
        // The suggestions' line first, so TalkBack reads it before the tools under it; up only while it has something
        // to show ([lineFor]). The tools' own line sits at the strip's bottom in its own height whatever that line does.
        if (ownLine) addView(suggestRow, LayoutParams(-1, suggestHeight).apply { marginStart = side; marginEnd = side })
        suggestRow.visibility = GONE
        addView(toolsLine, LayoutParams(-1, line, Gravity.BOTTOM))
        toolsLine.addView(idleRow, LayoutParams(-1, -1))

        well.background = shape(host.paints.popup, pill / 2f)
        well.clipToOutline = true
        well.addView(scope, LayoutParams(-1, -1).apply { marginStart = dp(10); marginEnd = dp(10) })
        well.addView(countdown, LayoutParams(-2, -1, Gravity.CENTER))
        well.addView(headsetMark, LayoutParams(dp(11), dp(11), Gravity.TOP or Gravity.END).apply { topMargin = dp(3); marginEnd = dp(6) })
        // TalkBack says "Recording" once the bar is really listening and "Transcribing" when it changes (a live
        // region: a pane title would stay behind as the keyboard window's name).
        scope.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        scope.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        toolsLine.addView(well, LayoutParams(-1, pill, Gravity.CENTER_VERTICAL))

        cancelKey.apply {
            contentDescription = context.getString(R.string.keyboard_cancel_dictation); isFocusable = true
            setOnClickListener { ime.cancelSpeech() }
            addView(View(context).apply { isDuplicateParentStateEnabled = true; background = pressable(host.paints.modifier) },
                LayoutParams(pill, pill, Gravity.CENTER))
            addView(icon(R.drawable.ic_cancel, ink), LayoutParams(dp(19), dp(19), Gravity.CENTER))
        }
        toolsLine.addView(cancelKey, LayoutParams(cancelWidth, -1))

        hexKey.apply {
            isFocusable = true
            hexFace.isDuplicateParentStateEnabled = true
            addView(hexFace, LayoutParams(pill, pill, Gravity.CENTER))
            mark.setImageResource(R.drawable.hex_mark)
            addView(mark, LayoutParams(px(KeyboardMetrics.MARK), px(KeyboardMetrics.MARK), Gravity.CENTER))
            check.setImageResource(R.drawable.ic_check)
            addView(check, LayoutParams(dp(19), dp(19), Gravity.CENTER))
            spinner.indeterminateTintList = ColorStateList.valueOf(ink)
            spinner.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(spinner, LayoutParams(dp(18), dp(18), Gravity.CENTER))
            setOnClickListener { ime.toggleSpeech() }
            setOnTouchListener { v, e -> hexTouch(v, e) }
        }
        if (hexKey.parent == null) toolsLine.addView(hexKey, LayoutParams(hexWidth, -1))
        placeHexKey()
        showIdle(true)
    }

    /** The Hex key's place (Settings › Keyboard › Top row › Hex button): its usual one at the strip's end —
     * right, where Gboard has its mic, or left for the other hand — where the recording
     * well grows out of it towards the other end; between the arrows ← and →, a key of their own line, the
     * recording bar then growing from the strip's middle; or hidden, its ✓ still coming for the dictation
     * itself. The idle row (hint, suggestions, menu key) keeps its order in whatever room the key leaves.
     * The key moves between parents only here — from init or a Settings change, never under a finger — and
     * each parent is cleared of it first (a view reused over two parents once crashed the keyboard). The
     * keyboard is always laid out left to right, so start is the left. */
    fun placeHexKey() {
        val place = ime.feedback.hexKeyPlace
        val left = place == HexKeyPlace.Left
        val between = place == HexKeyPlace.Between
        val hidden = place == HexKeyPlace.Hidden
        hexKeyLeft = left
        hexBetween = between
        if (between) {
            // The key sits exactly between ← and →, with room of its own either side; the pair's order in
            // Settings keeps it in the middle wherever the pair itself sits. The arrows themselves hidden,
            // there is no pair to sit inside of, so the key takes the line's end — once, and stays there.
            val besideRight = toolRight.parent === toolsRow
            val placed = hexKey.parent === toolsRow &&
                (!besideRight || toolsRow.indexOfChild(hexKey) == toolsRow.indexOfChild(toolRight) - 1)
            if (!placed) {
                (hexKey.parent as? ViewGroup)?.removeView(hexKey)
                val at = if (besideRight) toolsRow.indexOfChild(toolRight) else toolsRow.childCount
                toolsRow.addView(hexKey, at, LinearLayout.LayoutParams(hexWidth, -1).apply {
                    marginStart = dp(8); marginEnd = dp(8) })
            }
        } else if (hexKey.parent !== toolsLine) {
            (hexKey.parent as? ViewGroup)?.removeView(hexKey)
            toolsLine.addView(hexKey, toolsLine.childCount, LayoutParams(hexWidth, -1))
        }
        // Hidden, the key is gone while idle and comes back for the dictation itself, whose ✓ finishes it.
        hexKey.visibility = if (hidden && idle) GONE else VISIBLE
        val edge = if (left) Gravity.START else Gravity.END
        // The end the Hex key sits at takes its width off the idle row and the recording bar; between the
        // arrows it lives in the row's own line, and hidden while idle it takes none anywhere.
        val hexEnd = if (between || hidden && idle) 0 else hexWidth
        fun FrameLayout.LayoutParams.ends(hexSide: Int, otherSide: Int) = apply {
            marginStart = if (left) hexSide else otherSide; marginEnd = if (left) otherSide else hexSide
        }
        idleRow.layoutParams = (idleRow.layoutParams as LayoutParams).ends(side + hexEnd, side)
        val cancelStart = side + if (left) hexEnd else 0
        well.layoutParams = (well.layoutParams as LayoutParams).apply {
            marginStart = cancelStart + cancelWidth - (cancelWidth - pill) / 2 + dp(6)
            marginEnd = side + if (left || between) px(KeyboardMetrics.GAP / 2) else hexEnd + dp(6)
        }
        cancelKey.layoutParams = (cancelKey.layoutParams as LayoutParams).apply {
            gravity = Gravity.START
            marginStart = cancelStart
            marginEnd = 0
        }
        if (!between) hexKey.layoutParams = (hexKey.layoutParams as LayoutParams).apply { gravity = edge }.ends(side, 0)
        // Labs › Keyboard › Clipboard keys sit next to the Hex key: the idle row's end, or its start with the key on the left.
        val params = clipKeysRow.layoutParams
        idleRow.removeView(clipKeysRow)
        if (left) idleRow.addView(clipKeysRow, 0, params) else idleRow.addView(clipKeysRow, params)
        fitToolsLine(shownTools)
    }

    private fun hexTouch(v: View, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                host.flushRollover()
                held = false; tracking = true; originX = e.x; originY = e.y; v.isPressed = true
                if (!recording) postDelayed(hold, 350)
            }
            MotionEvent.ACTION_MOVE -> if (tracking) {
                if (recording) {
                    val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
                    if (e.x < -slop || e.x > v.width + slop || e.y < -slop || e.y > v.height + slop) {
                        tracking = false; v.isPressed = false
                    }
                } else if (!held && hypot(originX - e.x, originY - e.y) > slide) {
                    removeCallbacks(hold); host.openMenu()
                    tracking = false; v.isPressed = false
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(hold); v.isPressed = false
                if (held) ime.finishSpeech() else if (tracking) v.performClick()
                held = false; tracking = false
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                // A cancelled hold that discards plays Labs › Dictation sounds' cancel sound, as ✕ does: it is a discard.
                if (held) { if (DictationField.cancelledHoldFinishes(ime.isInputViewShown && isShown)) ime.finishSpeech() else ime.cancelSpeech() }
                held = false; tracking = false; v.isPressed = false
            }
        }
        return true
    }

    /** The slots left to right, as placed ([Suggestion.place], [SteadyStrip]): with what was typed among
     * them, typed in quotes on the left then the fix (in a chip) or the likeliest word in the middle;
     * otherwise the likeliest word in the middle and the next on the left, as Gboard and iPhone place
     * them. The emoji always keeps the last slot (Labs › Keyboard › Emoji suggestions). */
    fun suggestions(slots: List<Suggestion?>) {
        // Typing or swiping started: the suggestions (a swipe's word so far) matter more than the notice, which comes
        // back in the next field.
        if (slots.any { it?.kind == Suggestion.Kind.Typed } || ime.engine.swiping) notice = null
        val shown = List(Suggestion.SLOTS) { slots.getOrNull(it) }
        val next = Array(Suggestion.SLOTS) { shown[it]?.text }
        // New suggestions (a letter typed, a word picked, another field) bring them back from the tools key's swap.
        if (!next.contentEquals(offered)) toolsPinned = false
        offered = next
        var chip = -1
        for (i in 0..2) {
            val slot = shown[i]
            val s = slot?.text.orEmpty()
            val typed = slot?.kind == Suggestion.Kind.Typed
            val fix = slot?.kind == Suggestion.Kind.Fix
            val emoji = slot?.kind == Suggestion.Kind.Emoji
            if (fix) chip = i
            this.words[i].text = if (typed) context.getString(R.string.keyboard_literal, s) else s
            this.words[i].background = if (fix) shape(key, dp(15).toFloat()) else null
            slotViews[i].contentDescription = when {
                s.isEmpty() -> null
                typed -> context.getString(R.string.keyboard_keep, s)
                fix -> context.getString(R.string.keyboard_correction, s)
                emoji -> context.getString(R.string.keyboard_suggest_emoji, s)
                else -> context.getString(R.string.keyboard_suggest, s)
            }
            slotViews[i].isEnabled = s.isNotEmpty()
        }
        // A divider only between two filled slots, and never beside the chip.
        val filled = (0..2).map { words[it].text.isNotEmpty() }
        dividers[0].visibility = if (chip == 0 || chip == 1 || !filled[0] || !filled[1]) INVISIBLE else VISIBLE
        dividers[1].visibility = if (chip == 1 || chip == 2 || !filled[1] || !filled[2]) INVISIBLE else VISIBLE
        weigh()
        update()
    }
    /** Each slot's share of the row follows its word's width, so a short word leaves the room a long
     * one needs; a word still wider than its share shrinks ([Word]) before it is ellipsized. A slot
     * never falls below a tappable width. */
    private fun weigh() {
        for (i in 0..2) {
            val word = words[i]
            val params = slotViews[i].layoutParams as LinearLayout.LayoutParams
            val weight = if (word.text.isEmpty()) 0f else maxOf(
                naturalWidth(word) + word.paddingLeft + word.paddingRight, dp(56).toFloat())
            if (params.weight == weight) continue
            params.weight = weight; slotViews[i].layoutParams = params
        }
    }
    /** [word]'s width at the strip's own size, whatever size it shrank to for its last slot. */
    private fun naturalWidth(word: TextView): Float {
        measurePaint.set(word.paint)
        measurePaint.textSize = dpToPx(StripText.SIZE, resources.displayMetrics)
        return measurePaint.measureText(word.text, 0, word.text.length)
    }
    /** Undo dictation shows in the hint's place of the tools' line — with the suggestions' own line, under whatever
     * it offers — or goes. */
    fun undo(shown: Boolean) { undoing = shown; update() }
    /** The notice showing now, if any. */
    val shownNotice get() = notice
    /** Shows [notice] (or none) in the hint's place until typing starts, a tap or its ✕. */
    fun notice(notice: StripNotice?) {
        this.notice = notice
        noticeText.text = notice?.text; noticeText.contentDescription = notice?.text
        noticeClose.contentDescription = notice?.dismissLabel
        update()
    }
    /** The notice now showing, if any: so its owner can tell whether the line is still its own before
     * changing it (the model download keeps its percent current in the strip). */
    fun noticeShowing(): StripNotice? = notice
    /** Android's inline autofill suggestions in the slots' place: the service's own views, in its
     * order, which Hex lays out and never reads. [unpinned] scroll and [pinned] stay at their edge.
     * Two empty lists bring the slots and their words back; on the one line a note or notice still has
     * the line to itself and the chips return after it, on the suggestions' own they stay whatever the
     * line below shows. */
    fun inlineSuggestions(unpinned: List<View>, pinned: List<View>) {
        fillInline(inlineChips, unpinned)
        fillInline(inlinePinned, pinned)
        update()
    }
    /** A chip keeps the size Android inflated it at: InlineContentView has no onMeasure, so its
     * content would measure nothing if this row wrapped it. */
    private fun fillInline(row: LinearLayout, views: List<View>) {
        row.removeAllViews()
        for (view in views) {
            // The service hands its own views over already parented at times; a view is never added
            // where it still has one (a second parent once crashed the keyboard).
            (view.parent as? ViewGroup)?.removeView(view)
            val params = LinearLayout.LayoutParams(view.layoutParams
                ?: ViewGroup.LayoutParams(dp(56), dp(30)))
            params.marginEnd = dp(6)
            row.addView(view, params)
        }
    }
    /** What the strip shows just now, as [state] works it out. */
    private class Shown(val spoken: Boolean, val noted: Boolean, val undo: Boolean, val chips: Boolean, val show: Boolean,
                        /** The suggestions or the chips hold the tools' line itself — the one line only. */
                        val taken: Boolean,
                        /** The tools and the copy offer stand back for what the line shows instead. */
                        val busy: Boolean, val swap: Boolean, val pinned: Boolean) {
        /** A note that came with text ("Stopped at 1 minute") shares the line with Undo, which then takes only its width. */
        val shared get() = undo && spoken
    }

    /** The strip's state. A dictation's note wins over the notice (Hex Preview's update line), which returns with the
     * idle hint: after typing, a tap or the next dictation. The service's own chips take the slots' place while it has
     * any, and the strip shows nothing else beside them. All of that is the one line's rule: with the suggestions' own
     * line ([ownLine]) the slots and the chips stand there, and the note, the notice or Undo dictation in the line below
     * takes nothing from them, nor they from the tools. Labs › Keyboard › Keyboard tools between words is the one line's
     * too: with suggestions up, a key at its start swaps them for the tools and back — pointless once the tools are in
     * sight — and the tools stay until the suggestions change. */
    private fun state(): Shown {
        val spoken = idle && !choosing && noting
        val noted = idle && !choosing && notice != null && !spoken
        val undo = idle && !choosing && undoing && !noted
        val one = !ownLine
        val chips = idle && !choosing && (!one || !spoken && !noted && !undo) &&
            (inlineChips.childCount > 0 || inlinePinned.childCount > 0)
        val line = idle && !choosing && !chips && (!one || !undo && !noted) && offered.any { it != null }
        val swap = line && one && ime.feedback.keyboardTools && ime.feedback.toolsBetweenWords && !compact && !ime.engine.secure
        val pinned = swap && toolsPinned
        val show = line && !pinned
        val taken = one && (show || chips)
        return Shown(spoken, noted, undo, chips, show, taken, busy = !idle || choosing || taken || undo || noted || hint != holdHint,
            swap, pinned)
    }

    /** Whether the suggestions' line is up, for what the strip shows now ([state]): up the moment a slot or a service chip
     * has something in it, down again once all are empty — after [EMPTY_LINE_MS], for a word's letters pass through an empty
     * strip between two of its own, and the keyboard's top edge dropping for each would flicker it — and at once for a
     * dictation or the Hex menu, which take the strip ([show], [Shown.chips] are false there), as for another field or the
     * keyboard closing ([dropSuggestions]). */
    private fun lineFor(s: Shown) {
        if (!ownLine) return
        if (s.show || s.chips) { main.removeCallbacks(dropLine); dropPosted = false; setLine(true) }
        else if (!idle || choosing) dropSuggestions()
        else if (suggestUp && !dropPosted) { dropPosted = true; main.postDelayed(dropLine, EMPTY_LINE_MS) }
    }
    /** The suggestions' line goes now, whatever it showed and however lately: another field comes, the keyboard closes. */
    fun dropSuggestions() { main.removeCallbacks(dropLine); dropPosted = false; setLine(false) }
    /** The suggestions' line up or down: its row shows or goes, and the strip is a line taller or shorter at its top edge
     * ([stripHeight]), the keyboard taking the new height as everything in the tools' line stays where it is. */
    private fun setLine(up: Boolean) {
        if (up == suggestUp) return
        suggestUp = up
        suggestRow.visibility = if (up) VISIBLE else GONE
        layoutParams?.let { it.height = stripHeight; layoutParams = it }
    }

    fun update() {
        val s = state()
        lineFor(s)
        // Suggestions taking the tools' line (typing started) use up the copy it offered, as a tap or its ✕ does; on
        // their own line they leave it be.
        if (s.taken && s.show) copy?.let { ClipboardHistory.offered(it.copiedAt) }
        // Labs › Keyboard › Offer what I just copied: the chip takes the tools' place for its two minutes. The
        // tools themselves are Settings › Keyboard › Top row's, whose Keyboard tools switch says whether they show.
        val fresh = JustCopied.offer(enabled = ime.feedback.offerCopied, history = ime.feedback.clipboardHistory,
            tools = ime.feedback.keyboardTools, busy = s.busy, secure = { ime.engine.secure }, fresh = { ClipboardHistory.fresh(context) })
        showCopy(fresh)
        val tools = if (fresh != null) emptyList() else shownTools(s.busy)
        layTools()
        // Settings › Keyboard › Top row › Alignment: the empty place stretching between the buttons is the
        // alignment itself when it shows, so the choice is for the rows without it — the buttons sit at the
        // line's left end (what the row always was), its middle, or its right end.
        toolsRow.gravity = if (StripTool.Gap in tools) Gravity.START else when (ime.feedback.topRowAlign) {
            TopRowAlign.Center -> Gravity.CENTER
            TopRowAlign.End -> Gravity.END
            TopRowAlign.Start -> Gravity.START
        }
        // Labs › Keyboard › Clipboard keys: only beside the hint, suggestions or Undo dictation, never doubling Keyboard
        // tools or the copy chip, nor squeezing a note, a notice or the password manager's chips on the same line; the
        // strip without keys has none.
        val clipKeys = ClipboardKeys.keys(enabled = ime.feedback.clipboardKeys && !compact,
            free = idle && !choosing && !s.spoken && !s.noted && (ownLine || !s.chips) && tools.isEmpty() && fresh == null,
            secure = { ime.engine.secure }, history = { ime.feedback.clipboardHistory })
        clipKeysRow.visibility = if (clipKeys.isNotEmpty()) VISIBLE else GONE
        clipCopy.visibility = if (ClipKey.Copy in clipKeys) VISIBLE else GONE
        clipPaste.visibility = if (ClipKey.Paste in clipKeys) VISIBLE else GONE
        clipHistory.visibility = if (ClipKey.Clipboard in clipKeys) VISIBLE else GONE
        noticeRow.visibility = if (s.noted) VISIBLE else GONE
        showUndo(s.undo, s.shared)
        inlineArea.visibility = if (s.chips) VISIBLE else GONE
        toolsKey.visibility = if (s.swap) VISIBLE else GONE
        toolsKey.isActivated = s.pinned
        toolsKey.contentDescription = context.getString(if (s.pinned) R.string.keyboard_tools_hide else R.string.keyboard_tools_show)
        slotRow.visibility = if (s.show) VISIBLE else GONE
        // Between the arrows, the Hex key's line stays up for the dictation's own ✓ while it runs.
        toolsScroll.visibility = if (tools.isNotEmpty() || (!idle && hexBetween)) VISIBLE else GONE
        for ((tool, buttons) in toolButtons) buttons.forEach { it.visibility = if (tool in tools) VISIBLE else GONE }
        toolGap.visibility = if (StripTool.Gap in tools) VISIBLE else GONE
        statusText.visibility = if (idle && !s.taken && (!s.undo || s.spoken) && !s.noted && tools.isEmpty() && fresh == null) VISIBLE else GONE
        // Settings › Keyboard › Top row's Hex menu button: hidden (the hold of Enter opens the menu), or
        // the mark alone, or with its words. While the menu itself is open the key is its Done and stays.
        menuKey.visibility = if (menuShown()) VISIBLE else GONE
        // Whether the key's state is the one with the long words, which the mark alone can stand in for: the menu key
        // shrinks to ⋯ as it does beside suggestions, so a shared note isn't cut short.
        menuLong = !choosing && !s.taken && !s.shared && clipKeys.isEmpty()
        menuKey.text = context.getString(when {
            choosing -> R.string.keyboard_menu_done
            s.taken || s.shared || clipKeys.isNotEmpty() -> R.string.keyboard_menu_more
            else -> R.string.keyboard_menu_open
        })
        menuKey.contentDescription = context.getString(if (choosing) R.string.keyboard_menu_done else R.string.keyboard_menu)
        fitToolsLine(tools)
    }

    /** Settings › Keyboard › Top row's buttons showing now ([KeyboardTools.tools]), in its order. The strip without keys
     * has no page for the clipboard history (it opens the Hex menu's page). */
    private fun shownTools(busy: Boolean) = KeyboardTools.tools(
        enabled = ime.feedback.keyboardTools, busy = busy, secure = { ime.engine.secure },
        emoji = { !compact && ime.engine.emojiAvailable && ime.feedback.emojiKeyPlace.inStrip }, canUndo = { ime.engine.canUndoAutocorrection },
        clipboard = { ime.hasClipboard() }, history = { ime.feedback.clipboardHistory },
        order = ime.feedback.topRowOrder.filter { it !in ime.feedback.topRowHidden })
        // The strip without keys has no page for the clipboard history (it opens the Hex menu's page).
        .filter { !compact || it != StripTool.Clipboard }

    /** Undo dictation in the hint's place: its chip with its words, or its ↶ alone beside a note that came with text
     * ("Stopped at 1 minute"), which then shares the line and may take two lines ([undoLook]). The menu key shrinks to
     * ⋯ beside a shared note, so the note isn't cut short. */
    private fun showUndo(undo: Boolean, shared: Boolean) {
        undoBox.visibility = if (undo) VISIBLE else GONE
        (undoBox.layoutParams as LinearLayout.LayoutParams).apply {
            if ((weight == 0f) != shared) { width = if (shared) LinearLayout.LayoutParams.WRAP_CONTENT else 0; weight = if (shared) 0f else 1f; undoBox.layoutParams = this }
        }
        // Beside a note, Undo is its ↶ alone, named for TalkBack, so the note can be read whole (on two lines if it
        // needs them) at 360 dp and large text; once the note goes, the chip has its words again.
        val look = undoLook(shared)
        if (undoChip.text.isEmpty() == look.label) {
            undoChip.text = if (look.label) context.getString(R.string.keyboard_undo_dictation) else ""
            undoChip.contentDescription = if (look.label) null else context.getString(R.string.keyboard_undo_dictation)
            undoChip.compoundDrawablePadding = if (look.label) dp(6) else 0
            undoChip.setPadding(dp(if (look.label) 12 else 13), 0, dp(if (look.label) 14 else 13), 0)
        }
        if (statusText.maxLines != look.noteLines) {
            // Two lines of 14 dp fit the strip's 44 dp only set close together, and Chinese's taller lines only a little
            // smaller: the note shrinks, down to 10 dp, only as far as it must. In dp as the strip's other words.
            statusText.maxLines = look.noteLines
            statusText.includeFontPadding = look.noteLines == 1
            statusText.setLineSpacing(0f, if (look.noteLines == 1) 1f else 0.85f)
            if (look.noteLines == 1) {
                statusText.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE)
                statusText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            } else statusText.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, TypedValue.COMPLEX_UNIT_DIP)
        }
    }

    /** Whether the menu key takes a place in the row: the menu's own Done while choosing, else Settings ›
     * Keyboard › Top row's choice of the button — idle, for the row is the recording bar's while it runs; never
     * in the strip without keys. */
    private fun menuShown() = !compact && (choosing || idle && ime.feedback.topRowMenuKey)
    /** Whether the menu key's words are the long ones ("Hex menu ›"), which its mark may stand in for. */
    private var menuLong = false

    /** The strip's width arrived or changed: the buttons' fit is worked out again, their line's own
     * layout the same as it was. */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fitToolsLine(shownTools)
    }

    /** The buttons the strip last laid out, for fitting again when its width changes. */
    private var menuShrunk = false

    /** The line the tools sit on beside the menu key, every button whole: the key keeps its words
     * while the buttons fit beside them, gives them up for its Hex mark alone once they don't, and
     * the buttons take the whole line and scroll only while even that is not enough. A key hidden
     * by Settings takes no width at all, and a key asked to be its mark alone (Top row) never has
     * its words to give up. */
    private fun fitToolsLine(tools: List<StripTool>) {
        shownTools = tools
        val shown = menuShown()
        val buttons = tools.sumOf(StripTool::buttons)
        if (buttons == 0) { shrinkMenuKey(false); return }
        if (width <= 0) return
        // What the line has left after its own sides and the Hex key: its end when the key sits at one,
        // its width and both its margins when it is one of the line's own keys, nothing while it is hidden.
        val taken = when (ime.feedback.hexKeyPlace) {
            HexKeyPlace.Between -> hexWidth + 2 * dp(8)
            HexKeyPlace.Hidden -> if (idle) 0 else hexWidth
            else -> hexWidth
        }
        val words = (menuKey.paint.measureText(context.getString(R.string.keyboard_menu_open)) +
            menuKey.paddingLeft + menuKey.paddingRight) / density
        val fit = topRowFit(buttons, (width - paddingLeft - paddingRight - 2 * side - taken) / density,
            dp(40).toFloat(), if (shown) words else 0f, if (shown) dp(40).toFloat() else 0f)
        shrinkMenuKey(!fit.menuWords || shown && menuLong && !ime.feedback.topRowMenuLabel)
    }

    /** The menu key's own look: its words, or crowded out — or kept off by choice (Top row) — its Hex
     * mark alone. The words are set again on every update, so a key that stays shrunk has them taken
     * back off here too. */
    private fun shrinkMenuKey(shrink: Boolean) {
        if (shrink == menuShrunk && !(shrink && menuKey.text.isNotEmpty())) return
        menuShrunk = shrink
        if (!shrink) {
            menuKey.setCompoundDrawables(null, null, null, null)
            return
        }
        val mark = menuMark ?: context.getDrawable(R.drawable.hex_mark)?.mutate()?.apply {
            setTint(boardInk); setBounds(0, 0, dp(18), dp(18))
        }?.also { menuMark = it } ?: return
        menuKey.text = ""
        menuKey.setCompoundDrawables(mark, null, null, null)
    }
    private var menuMark: android.graphics.drawable.Drawable? = null
    /** The copy chip shows [fresh] (or goes), and goes by itself once the copy is 2 minutes old. */
    private fun showCopy(fresh: CopiedText?) {
        if (fresh != copy) {
            removeCallbacks(copyExpired)
            copy = fresh
            if (fresh != null) {
                val label = JustCopied.label(fresh.text)
                copyChip.text = label
                copyChip.contentDescription = context.getString(R.string.keyboard_paste_copied, label)
                postDelayed(copyExpired, (fresh.copiedAt + JustCopied.FRESH_MS - System.currentTimeMillis()).coerceAtLeast(0) + 1)
            }
        }
        copyRow.visibility = if (fresh != null) VISIBLE else GONE
    }
    /** The menu opened: the hint line shows its page's title and goes back a page when tapped. */
    fun menuOpened() { statusText.isClickable = true }
    fun menuClosed() { statusText.isClickable = false; menuKey.text = context.getString(R.string.keyboard_menu_open); statusText.text = hint }
    fun title(text: String) { statusText.text = text }

    /** Shows [phase]'s strip; [note] says [hint] is a dictation's note. The caller has already closed the menu if
     * dictation is running. */
    fun status(phase: SpeechPhase, hint: String, menuVisible: Boolean, note: Boolean = false) {
        this.hint = hint
        noting = note && phase == SpeechPhase.Idle
        // The strip's drawn look says what changed: not the phase's own [idle], which [prepare] has set to
        // the coming phase already, and not the idle row's visibility, which stays up while recording when
        // the Hex key sits between the arrows.
        val wasIdle = drawnIdle
        idle = phase == SpeechPhase.Idle
        val processing = phase == SpeechPhase.Transcribing
        if (!menuVisible) { statusText.isClickable = false; menuKey.text = context.getString(R.string.keyboard_menu_open); statusText.text = hint }
        if (idle != wasIdle) showIdle(idle)
        spinner.visibility = if (processing) VISIBLE else GONE
        check.visibility = if (!idle && !processing) VISIBLE else GONE
        hexKey.contentDescription = context.getString(when {
            idle -> R.string.keyboard_hex
            processing -> R.string.keyboard_transcribing
            else -> R.string.keyboard_finish_dictation
        })
        // Set just after the bar shows, so the live region announces it — from Listening, when the microphone is
        // really on: through a Bluetooth headset the bar waits in Opening for the link (MicCapture.record).
        listening = phase == SpeechPhase.Listening
        headsetMark.visibility = if (headset && listening) VISIBLE else GONE
        val state = context.getString(if (processing) R.string.keyboard_transcribing else R.string.keyboard_recording)
        if (idle || phase == SpeechPhase.Opening) scope.contentDescription = null
        else scope.postDelayed({ if (!this.idle && this.listening) scope.contentDescription = state }, 200)
        if (idle || phase == SpeechPhase.Opening) scope.clear()
        // The countdown ticks while the bar records, and only then.
        removeCallbacks(countRemaining)
        if (phase == SpeechPhase.Listening) {
            if (listeningSince == 0L) listeningSince = SystemClock.elapsedRealtime()
            post(countRemaining)
        } else { listeningSince = 0L; countdown.visibility = GONE }
    }
    /** When the bar began recording, to count what remains of the limit; 0 while it doesn't. */
    private var listeningSince = 0L

    /** Shows the recording's remaining time through its last [REMAINING_WARN_MS], a second at a time. */
    private val countRemaining = object : Runnable {
        override fun run() {
            if (listeningSince == 0L) { countdown.visibility = GONE; return }
            val limit = ime.preferences.dictationLimitMinutes * 60_000L
            val remain = limit - (SystemClock.elapsedRealtime() - listeningSince)
            if (remain > REMAINING_WARN_MS) { countdown.visibility = GONE; return }
            val seconds = ceil(remain / 1000.0).toInt().coerceAtLeast(0)
            countdown.text = "${seconds / 60}:${"%02d".format(seconds % 60)}"
            countdown.contentDescription = context.resources.getQuantityString(R.plurals.keyboard_note_remaining, seconds, seconds)
            countdown.visibility = VISIBLE
            postDelayed(this, 1_000)
        }
    }
    /** Before [status]: this phase's hint and whether it is idle, so the caller can close the menu first. */
    fun prepare(phase: SpeechPhase, hint: String) { this.hint = hint; idle = phase == SpeechPhase.Idle }
    fun setLevel(value: Float) = scope.push(value)
    /** Whether the recording really comes from a headset: its mark shows while it records, and goes otherwise. */
    fun setHeadset(on: Boolean) { headset = on; headsetMark.visibility = if (on && listening) VISIBLE else GONE }

    /** Idle: suggestions and the Hex mark. Dictating: the mark is ✓ and the well grows out of it, leftwards
     * (or rightwards with the Hex key at the left end, from the middle when it sits between the arrows); a
     * hidden key comes back for the dictation itself, its ✓ the only way to finish it there. */
    private fun showIdle(idle: Boolean) {
        drawnIdle = idle
        reveal?.cancel(); reveal = null
        // The Hex key's mark sits on the board while idle; while recording its face is a key of the
        // theme, so the mark, its ✓ and the spinner take that key's own ink.
        val tone = ColorStateList.valueOf(if (idle) boardInk else ink)
        mark.imageTintList = tone; check.imageTintList = tone; spinner.indeterminateTintList = tone
        // Between the arrows the key's own line stays up while recording, its ✓ in it; the rest of the idle
        // row has each of its lines hidden by [update] already, and the suggestions' line above goes with them
        // ([lineFor]): while recording the strip is the one line, the recording bar's.
        idleRow.visibility = if (idle || hexBetween) VISIBLE else GONE
        well.visibility = if (idle) GONE else VISIBLE
        cancelKey.visibility = if (idle) GONE else VISIBLE
        mark.visibility = if (idle) VISIBLE else GONE
        placeHexKey() // A key hidden while idle takes its place back for the recording itself.
        hexFace.background = if (idle) pressable(android.graphics.Color.TRANSPARENT) else pressable(key)
        well.clipBounds = null
        if (idle || !ValueAnimator.areAnimatorsEnabled()) return
        cancelKey.alpha = 0f
        reveal = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 240; interpolator = DecelerateInterpolator()
            addUpdateListener {
                val f = it.animatedValue as Float
                val w = well.width
                if (w > 0) well.clipBounds = when {
                    hexBetween -> Rect((w * (1 - f) / 2).roundToInt(), 0, (w * (1 + f) / 2).roundToInt(), well.height)
                    hexKeyLeft -> Rect(0, 0, (w * f).roundToInt(), well.height)
                    else -> Rect((w * (1 - f)).roundToInt(), 0, w, well.height)
                }
                cancelKey.alpha = f
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (reveal === animation) { well.clipBounds = null; cancelKey.alpha = 1f; reveal = null }
                }
            })
            start()
        }
    }

    fun cancelGestures() {
        removeCallbacks(hold)
        held = false; tracking = false
        hexKey.isPressed = false
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(copyExpired)
        main.removeCallbacks(dropLine); dropPosted = false
        cancelGestures()
        reveal?.cancel(); reveal = null; well.clipBounds = null
        super.onDetachedFromWindow()
    }

    /** A slot's word: [StripText.SIZE] when it fits, smaller (down to [StripText.MIN]) before the
     * strip ellipsizes it. The slot's width arrives as the measure spec, so nothing waits for layout. */
    private class Word(context: Context) : TextView(context) {
        private val measure = TextPaint()

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                val available = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
                measure.set(paint)
                val fitted = fitTextSize(available.toFloat(), StripText.SIZE, StripText.MIN) { sp ->
                    measure.textSize = dpToPx(sp, resources.displayMetrics)
                    ceil(measure.measureText(text, 0, text.length))
                }
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, fitted)
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    /** One of the strip's tools: its icon on the strip's line, with the cancel key's round press. */
    private fun toolButton(res: Int, label: Int, action: () -> Unit) = FrameLayout(context).apply {
        isFocusable = true; contentDescription = context.getString(label)
        addView(View(context).apply { isDuplicateParentStateEnabled = true; background = pressable(android.graphics.Color.TRANSPARENT) },
            LayoutParams(pill, pill, Gravity.CENTER))
        addView(icon(res), LayoutParams(dp(19), dp(19), Gravity.CENTER))
        setOnClickListener { host.flushRollover(); action() }
    }

    /** One of the strip's cursor arrows (Settings › Keyboard › Top row): the key press a tap, and
     * auto-repeat while it is held (the delete key's timing), so a held arrow runs the cursor along. */
    private fun arrowTool(code: Int, res: Int, label: Int) = toolButton(res, label) { ime.engine.arrow(code) }.also { button ->
        var repeating = false
        val again = object : Runnable {
            override fun run() {
                if (!button.isPressed) return
                repeating = true
                ime.engine.arrow(code)
                button.postDelayed(this, KeyboardMetrics.DELETE_REPEAT_EVERY)
            }
        }
        button.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { repeating = false; v.isPressed = true; v.postDelayed(again, KeyboardMetrics.DELETE_REPEAT_DELAY) }
                MotionEvent.ACTION_MOVE -> if (v.isPressed && (e.x < 0 || e.x > v.width || e.y < 0 || e.y > v.height)) {
                    v.removeCallbacks(again); v.isPressed = false
                }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(again); val pressed = v.isPressed; v.isPressed = false
                    if (pressed && !repeating) v.performClick()
                }
                MotionEvent.ACTION_CANCEL -> { v.removeCallbacks(again); v.isPressed = false; repeating = false }
            }
            true
        }
    }

    /** The tool buttons in Settings › Keyboard › Top row's order — the empty place among them, so the
     * buttons above it sit at the line's left end and those below at its right; laid again only when the
     * order changes, so a tap's focus never moves with an update. Laid anew, the line takes the Hex key
     * between the arrows back in, [placeHexKey] putting it in its place among the new children. */
    private var toolsLaid: List<StripTool>? = null
    private fun layTools() {
        val order = ime.feedback.topRowOrder
        if (order == toolsLaid) return
        toolsLaid = order
        toolsRow.removeAllViews()
        order.forEach { tool ->
            if (tool == StripTool.Gap) toolsRow.addView(toolGap, LinearLayout.LayoutParams(0, -1, 1f))
            else toolButtons[tool]?.forEach { toolsRow.addView(it, LinearLayout.LayoutParams(dp(40), -1)) }
        }
        if (hexBetween) placeHexKey()
    }
    private fun icon(res: Int, tint: Int = boardInk) = ImageView(context).apply { setImageResource(res); imageTintList = ColorStateList.valueOf(tint) }
    private fun shape(fill: Int, radius: Float) = GradientDrawable().apply { setColor(fill); cornerRadius = radius }
    private fun pressable(fill: Int) = android.graphics.drawable.StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(host.paints.pressed) })
        addState(intArrayOf(), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(fill) })
    }
}

/** [size] in dp as pixels. The strip's words are in dp, not sp: as Gboard's suggestions (Gboard 15.1, emulator),
 * they keep their size whatever the system font size, so a larger font never crowds the strip. */
private fun dpToPx(size: Float, metrics: DisplayMetrics): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, size, metrics)

/** How Undo dictation looks beside the hint line: while a dictation's note shares the line ([shared]) the chip is its
 * ↶ alone and the note may take two lines; otherwise the chip says "Undo dictation" and the line is one. */
internal data class UndoLook(val label: Boolean, val noteLines: Int)
internal fun undoLook(shared: Boolean) = if (shared) UndoLook(label = false, noteLines = 2) else UndoLook(label = true, noteLines = 1)

/** How long before the recording's limit the countdown in the well starts showing. */
internal const val REMAINING_WARN_MS = 30_000

/** How long the suggestions' own line stays up after its last suggestion and chip went ([StripView.lineFor]): the
 * letters of a word pass through an empty strip between two of its own, and the keyboard's top edge dropping for
 * each of those, to come back a key later, would flicker. */
internal const val EMPTY_LINE_MS = 300L
