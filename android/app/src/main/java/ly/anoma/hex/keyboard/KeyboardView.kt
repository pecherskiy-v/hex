package ly.anoma.hex.keyboard

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.children
import androidx.core.view.doOnPreDraw
import ly.anoma.hex.R
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.typing.Suggestion
import kotlin.math.roundToInt

/** The keyboard's root view: the strip, then the keys or the Hex menu in their place, all on one board —
 * full width until Settings › Оформление › One-handed narrows it to a side, the arrow that gives it its
 * width back beside it. [compact] is Labs › Keyboard › Hardware keyboard: the strip alone, the keys left out,
 * while a Bluetooth or USB keyboard is attached. */
internal class KeyboardView(context: Context, private val ime: HexKeyboard, val compact: Boolean = false) : FrameLayout(context),
    KeyboardSurface, TranslatorHost {
    /** Settings › Оформление › Theme as these keys were built: a whole-board theme. Another choice builds a new view. */
    private val theme = ime.feedback.theme
    /** Settings › Оформление › Keyboard background as these keys were built: the theme's own board, a colour of
     * one's own, or this phone's picture — the picture choice falling back to the theme's board until a
     * picture is kept. Another choice builds a new view. */
    private val background = ime.feedback.background.takeIf { it != KeyboardBackground.Photo || KeyboardPhoto.file(context).isFile }
        ?: KeyboardBackground.None
    /** The background's own dim and blur of the photo, and the revision a newly kept picture bumps. */
    private val painted = Boarding(ime.feedback.keyColor, theme, background, backdropOf(background),
        ime.feedback.photoDim, ime.feedback.photoBlur, ime.feedback.photoRevision)
    /** Settings › Оформление › Key constructor's choices, as these keys were built. */
    private val designs = KeyDesigns(context)
    /** Key colors, corner and borders as these keys were built: another choice builds a new view. */
    val paints = KeyPaints(context, ime.feedback.keyColor, ime.feedback.keyCorner, ime.feedback.keyBorders, theme, designs, painted.backdrop)
    private val feedback = LetterFeedback(this, paints)
    /** The rows' height these keys were built at (Settings › Оформление › Height on this screen). */
    private val size = KeySize.of(resources, ime.feedback.shownHeight)
    /** The rest of Оформление these keys were built with: borders, corner, letter size, corner hints and the Key
     * constructor's choices, each needing a new view. */
    private val look = Look(ime.feedback.letterSize, ime.feedback.digitSize, ime.feedback.keyHints,
        ime.feedback.keyCorner, ime.feedback.keyBorders, designs.text())
    private val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    /** Whether the strip has the suggestions' own line above the tools' (Settings › Keyboard › Top row › Suggestions on
     * their own line), as these keys were built: the setting, Keyboard tools, Word suggestions in this field, never
     * turned or without keys ([suggestionsOwnLine]). Fixed for the view's life — the field's own, read as it starts —
     * another answer builds a new view; whether the line is up at any moment is the strip's own, by what it has to show. */
    val ownLine = suggestionsOwnLine(ime.feedback.suggestionsOwnLine, ime.feedback.keyboardTools, ime.engine.suggestsWords, landscape, compact)
    private val strip = StripView(context, ime, this, compact, ownLine)
    private val keys = KeyPlaneView(context, ime, this, feedback, size)
    private val menu: SpeechMenu
    private var phase = SpeechPhase.Idle
    /** Where the key held for More characters was, so TalkBack's focus can go back to it. */
    private var heldAt: IntArray? = null
    /** The strip, the keys and the menu, narrower and hugging one side while One-handed is on, and at the keyboard's
     * bottom: the window is anchored there, so when the suggestions' line moves the keyboard's top edge ([StripView.stripHeight])
     * nothing in the board moves on the screen. */
    private val board = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
    }
    /** One-handed's arrow, on the side the keys leave empty: a tap gives the keyboard its width back. */
    private val arrow = ImageView(context).apply {
        imageTintList = ColorStateList.valueOf(paints.ink)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(paints.modifier) }
        contentDescription = context.getString(R.string.one_hand_restore)
        setOnClickListener { ime.feedback.oneHand = OneHand.Off }
        visibility = GONE
    }
    /** Own photo's picture and the dim veil over it, when the theme keeps one. */
    private var photo: ImageView? = null
    private var dim: View? = null

    init {
        // An edge-to-edge IME window (targetSdk 35) is drawn under the system's own navigation bar: a
        // three-button phone's ◁ ○ □ land over the space bar and the whole bottom row unless the keys
        // keep space for them, a gesture phone's handle over the keys' foot. The window tells what it
        // draws in its insets — and a phone may leave the buttons out of systemBars yet report them in
        // navigationBars, tappableElement or the gestures — so the keys keep the tallest report clear
        // ([keyInset]): the buttons' 48 dp, the handle's own height where the window reports it whole,
        // and 0 where the window already ends above the bars (Android 12). The board and its keys sit
        // above it; the board's own colour and Keyboard background's photo still run under the bar.
        setOnApplyWindowInsetsListener { _, insets ->
            fun reported(types: Int) = insets.getInsets(types)
            val bars = reported(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val navigationBars = reported(WindowInsets.Type.navigationBars())
            val tappable = reported(WindowInsets.Type.tappableElement())
            val gestures = reported(WindowInsets.Type.systemGestures() or WindowInsets.Type.mandatorySystemGestures())
            val cutout = reported(WindowInsets.Type.displayCutout())
            val left = keyInset(bars.left, navigationBars.left, tappable.left, gestures.left, cutout.left)
            val right = keyInset(bars.right, navigationBars.right, tappable.right, gestures.right, cutout.right)
            val bottom = keyInset(bars.bottom, navigationBars.bottom, tappable.bottom, gestures.bottom, cutout.bottom)
            if (paddingLeft != left || paddingRight != right || paddingBottom != bottom) {
                setPadding(left, 0, right, bottom)
                // Insets can arrive inside the layout pass that sized the window without them (a new view after
                // a rotation or a rebuild at another height): measure again after it, or the window keeps that
                // height and clips the bottom row.
                post { requestLayout() }
            }
            insets
        }
        setBackgroundColor(paints.board ?: context.getColor(R.color.keyboard))
        // Keyboard background › Своё фото: the picture under everything, behind its dim veil. It sits at the
        // keyboard's own size, which the board above it settles ([onMeasure]'s exact sizes), its bottom the keyboard's.
        if (background == KeyboardBackground.Photo) KeyboardPhoto.read(context)?.let { picture ->
            val radius = KeyboardPhoto.blurRadius(ime.feedback.photoBlur, resources.displayMetrics.density)
            photo = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) picture else KeyboardPhoto.blurred(picture, radius))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                    setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
            }
            addView(photo, LayoutParams(LayoutParams.MATCH_PARENT, 0))
            dim = View(context).apply { setBackgroundColor(KeyboardPhoto.dimAlpha(ime.feedback.photoDim) shl 24) }
            addView(dim, LayoutParams(LayoutParams.MATCH_PARENT, 0))
        }
        addView(board, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        board.addView(strip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, strip.stripHeight))
        ime.translator.attach(board, paints, this)
        board.addView(keys, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        if (compact) keys.visibility = GONE
        menu = SpeechMenu(context, ime, paints, strip::title, ::closeMenu).apply { visibility = GONE }
        board.addView(menu, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, keys.menuHeight))
        addView(arrow, LayoutParams(44 * resources.displayMetrics.density.roundToInt(), 44 * resources.displayMetrics.density.roundToInt()))
        status(SpeechPhase.Idle, if (compact) ime.feedback.hardwareShortcut.hint(context)
            else context.getString(R.string.keyboard_hint_hold))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        placeBoard()
    }

    /** The photo and its veil are laid at the keyboard's own size, which the board sets: measured to nothing
     * (so they never stretch the window), then measured and placed exactly, under the board, their bottoms the
     * keyboard's. The picture is as tall as the keyboard is with the suggestions' line up ([StripView.suggestLineDown]),
     * so the line coming and going, which moves the keyboard's top edge, never shifts its crop under the keys. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val width = View.MeasureSpec.makeMeasureSpec(measuredWidth, View.MeasureSpec.EXACTLY)
        photo?.measure(width, View.MeasureSpec.makeMeasureSpec(measuredHeight + strip.suggestLineDown, View.MeasureSpec.EXACTLY))
        dim?.measure(width, View.MeasureSpec.makeMeasureSpec(measuredHeight, View.MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        dim?.layout(0, 0, r - l, b - t)
        photo?.let { it.layout(0, b - t - it.measuredHeight, r - l, b - t) }
        // One-handed's arrow is centred on the board below the suggestions' line — the keys' part, which never moves
        // ([placeBoard] sets its side): centred on the board itself, it would move by half that line each time it came
        // or went; on the keyboard's middle, by as much again.
        val under = if (strip.visibility == GONE) 0 else strip.height
        val top = board.top + under + (board.height - under - arrow.height) / 2
        if (arrow.visibility != GONE && board.height > 0 && top != arrow.top) arrow.layout(arrow.left, top, arrow.right, top + arrow.height)
    }

    /** Settings › Оформление › One-handed: the board keeps a share of the keyboard's width and hugs the left
     * or right of it, the arrow beside it on the empty side. Landscape keeps the full keyboard, its screen
     * short enough already. */
    private fun placeBoard() {
        if (width == 0) return
        val one = if (landscape) OneHand.Off else ime.feedback.oneHand
        val p = board.layoutParams as FrameLayout.LayoutParams
        p.width = if (one == OneHand.Off) LayoutParams.MATCH_PARENT
        else ((width - paddingLeft - paddingRight) * one.share).roundToInt()
        p.gravity = Gravity.BOTTOM or (if (one == OneHand.Left) Gravity.LEFT else Gravity.RIGHT)
        board.layoutParams = p
        arrow.visibility = if (one == OneHand.Off) GONE else VISIBLE
        if (one == OneHand.Off) return
        // The arrow points the way the keyboard grows back, set just beside the board; [onLayout] centres it on the board.
        arrow.setImageResource(if (one == OneHand.Left) R.drawable.ic_arrow_right else R.drawable.ic_arrow_left)
        val a = arrow.layoutParams as FrameLayout.LayoutParams
        a.gravity = if (one == OneHand.Left) Gravity.LEFT else Gravity.RIGHT
        val beside = p.width + (6 * resources.displayMetrics.density).roundToInt()
        a.leftMargin = if (one == OneHand.Left) beside else 0
        a.rightMargin = if (one == OneHand.Left) 0 else beside
        arrow.layoutParams = a
    }

    /** Whether these keys are still the size Settings asks for: a new height needs a new view. */
    fun sized(height: KeyboardHeight) = size.height == height
    /** The background as one colour: the choice's own, or the picture's average — the board the inks read
     * against, and what the Key constructor's translucent keys land on. */
    private fun backdropOf(background: KeyboardBackground): Int? = when (background) {
        KeyboardBackground.None -> null
        KeyboardBackground.Color -> ime.feedback.backgroundColor
        KeyboardBackground.Photo -> KeyboardPhoto.average(context, ime.feedback.photoDim)
    }
    /** Whether these keys are still the colours Settings asks for — the Key colors choice, the theme, the
     * background, its own colour and its photo's dim, blur and picture: another of any needs a new view. */
    fun colored(color: KeyColor, background: KeyboardBackground, dim: Int, blur: Int, revision: Int): Boolean {
        val now = background.takeIf { it != KeyboardBackground.Photo || KeyboardPhoto.file(context).isFile }
            ?: KeyboardBackground.None
        return painted == Boarding(color, ime.feedback.theme, now, backdropOf(now), dim, blur, revision)
    }
    fun styled(letters: Int, digits: Int, hints: Boolean, corner: Int, borders: Boolean, designs: String?) =
        look == Look(letters, digits, hints, corner, borders, designs)
    /** Whether the board still hugs the side Settings asks for: another one-handed choice needs a new view.
     * A landscape keeps the full keyboard whatever the choice, so there it is always placed. */
    fun placed(oneHand: OneHand) = landscape || oneHand == side

    /** The one-handed side these keys were built at, Off in a landscape that keeps the full keyboard. */
    private val side = if (landscape) OneHand.Off else ime.feedback.oneHand

    override fun showPage(page: KeyboardPage) {
        keys.showPage(page)
        resizeMenu()
        // What TalkBack names the keyboard as it appears, as Gboard's "English (US) (QWERTY)".
        val title = context.getString(R.string.keyboard_pane, page.language.label)
        if (accessibilityPaneTitle != title) accessibilityPaneTitle = title
    }
    override fun shown(slots: List<Suggestion?>) = strip.suggestions(slots)
    override fun undoDictation(shown: Boolean) = strip.undo(shown)
    override fun toolsChanged() = strip.update()
    /** Settings › Keyboard › Top row's Hex menu button changed — shown, hidden, or its mark alone: the strip
     * lays its line again, and Enter's little gear comes or goes with whether the hold of Enter is what
     * opens the menu. */
    fun menuKeyChanged() { strip.update(); keys.menuKeyChanged() }
    /** Settings › Keyboard's space bar changed — its hold's mic or its swipe's arrows: the bar draws
     * itself again. */
    fun spaceChanged() = keys.refreshSpace()
    /** Settings › Оформление › Own hold symbols changed: the keys draw their own options again, in the
     * corner and first in the hold menu. */
    fun holdsChanged() = keys.holdsChanged()
    fun notice(notice: StripNotice?) = strip.notice(notice)
    fun noticeShowing(): StripNotice? = strip.noticeShowing()
    /** The strip's notice showing now, if any. */
    val shownNotice get() = strip.shownNotice
    /** Android's inline autofill suggestions (the service's own views) in the strip's word slots. */
    fun inlineSuggestions(unpinned: List<View>, pinned: List<View>) =
        strip.inlineSuggestions(unpinned, pinned)

    /** Emoji in place of the strip and the keys, the window's height unchanged (Gboard's panel
     * replaces its toolbar too); ABC brings both back — the strip as tall as it is by then, its suggestions' line
     * gone with the word the panel cleared. Never in the strip without keys, which has no page for it. */
    fun openEmoji() {
        if (compact || strip.recording) return
        closeMenu(); ime.engine.clearForDictation()
        strip.visibility = GONE; keys.openEmoji(strip.stripHeight)
    }
    /** Labs › Keyboard › Emoji search is open: Back leaves it. */
    val searchingEmoji get() = keys.emojiOpen && keys.searching
    fun closeEmoji() {
        if (!keys.emojiOpen) return
        keys.closeEmoji(); strip.visibility = VISIBLE; strip.update()
    }
    /** The menu takes the keys' height for the page, the number row included: opening it never resizes. */
    private fun resizeMenu() {
        val params = menu.layoutParams ?: return
        if (params.height == keys.menuHeight) return
        params.height = keys.menuHeight
        menu.layoutParams = params
    }
    fun openMenu() {
        if (compact || strip.recording) return
        closeEmoji()
        resizeMenu()
        keys.visibility = GONE; menu.visibility = VISIBLE
        strip.choosing = true; strip.menuOpened(); menu.home(); strip.update()
    }
    /** A held Enter's small menu: keyboard settings, the dictation language, the next keyboard. False: a
     * dictation is recording and no menu opened, so the Enter key stays its pressed self. */
    fun openMoreMenu(): Boolean { openMenu(); val opened = menu.visibility == VISIBLE; if (opened) menu.more(); return opened }
    /** The strip's Clipboard tool: the menu's Clipboard page, which going back closes. */
    fun openClipboard() { openMenu(); if (menu.visibility == VISIBLE) menu.clipboardPage(direct = true) }
    /** The space bar's still hold with Labs › Keyboard › Hold space on Change language: the menu's Language page. */
    fun openLanguageMenu() { openMenu(); menu.language() }
    /** Translator mode's language panel: in the whole keyboard's place — the strip, the translator's bar and
     * the keys gone, at the height they had, as the emoji panel keeps the window's height. */
    override fun openTranslatorPanel() {
        if (strip.recording) return
        val panel = ime.translator.languagesPanel ?: return
        closeEmoji(); closeMenu()
        ime.engine.clearForDictation()
        val params = panel.layoutParams as LinearLayout.LayoutParams
        params.height = if (board.height > 0) board.height else strip.stripHeight + keys.menuHeight + ime.translator.barHeight()
        panel.layoutParams = params
        strip.visibility = GONE; keys.visibility = GONE; menu.visibility = GONE
        ime.translator.barShown(false)
        panel.visibility = VISIBLE
        panel.opened()
    }
    /** «Готово» on the panel: the keys and the strip come back. */
    override fun closeTranslatorPanel() {
        val panel = ime.translator.languagesPanel ?: return
        if (panel.visibility != VISIBLE) return
        panel.visibility = GONE
        panel.closed()
        strip.visibility = VISIBLE; keys.visibility = VISIBLE
        ime.translator.barShown(true)
        strip.choosing = false
        ime.engine.configureTyping(keepWord = true)
        strip.update()
    }
    fun openAccents(accents: List<String>, from: View) {
        openMenu(); if (menu.visibility != VISIBLE) return
        heldAt = IntArray(2).also(from::getLocationInWindow).let { intArrayOf(it[0] + from.width / 2, it[1] + from.height / 2) }
        menu.accents(accents) { accent -> closeMenu(); ime.engine.type(accent) }
    }
    fun backInMenu() { if (menu.visibility == VISIBLE) menu.back() }
    /** System Back while the language panel takes the keyboard's place: the panel closes and the keys come back, as
     * «Готово» does. False when the panel isn't shown, and Back goes on to Android, which hides the keyboard. */
    fun backFromTranslatorPanel(): Boolean {
        val panel = ime.translator.languagesPanel ?: return false
        if (panel.visibility != VISIBLE) return false
        closeTranslatorPanel()
        return true
    }
    /** [configure] false: the caller sets typing up next (a new field), so the keys are drawn once. */
    fun closeMenu(configure: Boolean = true) {
        if (menu.visibility != VISIBLE) return
        menu.visibility = GONE; keys.visibility = VISIBLE
        // The Microphone page's device callback goes with the menu, hidden or not yet on a window.
        menu.closed()
        strip.choosing = false; strip.menuClosed(); keys.refreshSpace()
        if (configure) ime.engine.configureTyping(keepWord = true)
        strip.update()
        // TalkBack's focus goes back to the key that was held, as on Gboard, not to the first suggestion.
        // By place: typing on a symbol page draws its keys again.
        val at = heldAt ?: return
        heldAt = null
        keys.doOnPreDraw {
            fun find(v: View): View? = if (v is KeyCap && v.isShown && Rect().also { v.getGlobalVisibleRect(it) }.contains(at[0], at[1])) v
                else (v as? ViewGroup)?.children?.firstNotNullOfOrNull(::find)
            find(keys)?.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        }
    }
    /** [note]: [hint] is a dictation's note, not the idle hint. */
    fun status(phase: SpeechPhase, hint: String, note: Boolean = false) {
        cue(this.phase, phase); this.phase = phase
        val idle = phase == SpeechPhase.Idle
        strip.prepare(phase, hint)
        if (!idle) { heldAt = null; closeMenu() }
        strip.status(phase, hint, menu.visibility == VISIBLE, note)
        // Keep the snapshotted paste language visible until this dictation has finished.
        if (idle) keys.refreshSpace()
        strip.update()
    }
    /** iPhone Hex's light tap as dictation starts; as the microphone closes (done, cancelled or failed), a
     * lighter tick that iPhone Hex doesn't have, so someone using TalkBack, which is quiet while Hex records,
     * feels both ends: a click and a tick, as Android's own pair for a gesture's start and end. The start is
     * Listening, not Opening: through a Bluetooth headset the bar waits there for the link (MicCapture.record), and
     * the microphone is not on yet. */
    private fun cue(from: SpeechPhase, to: SpeechPhase) {
        fun recording(p: SpeechPhase) = p == SpeechPhase.Listening
        val cue = when {
            !recording(from) && recording(to) -> Tap.Start
            recording(from) && !recording(to) -> Tap.End
            else -> return
        }
        tap(context, ime.feedback.hapticLevel, cue)
    }
    /** Labs › Keyboard › Hex key on the left changed: the strip moves its Hex key to that end. */
    fun hexKeySideChanged() = strip.placeHexKey()
    fun setLevel(value: Float) = strip.setLevel(value)
    /** The recording comes from a headset (MicCapture follows AudioRecord's route): the strip's mark while it records. */
    fun setHeadset(on: Boolean) = strip.setHeadset(on)
    fun flushRollover() = keys.flushRollover()
    fun cancelGestures() { strip.cancelGestures(); keys.cancelGestures() }
    /** The suggestions' line goes now, whatever it showed: another field comes, or the keyboard closes. */
    fun dropSuggestions() = strip.dropSuggestions()
    /** The editor went away: the next one starts on the letters, and with the one strip line, whatever was offered. */
    fun reset() { heldAt = null; closeMenu(); closeEmoji(); closeTranslatorPanel(); strip.dropSuggestions() }
}

/** The parts of Settings › Оформление's look that draw no colour of their own: the letters' size, the keys'
 * corner hints, the corner rounding, the borders and the Key constructor's choices, kept as the keys were
 * built to tell a change needing a new view. The digits have a size of their own (the 1–0 row and the
 * phone and PIN pads), everything else following the letters'. */
private data class Look(val letters: Int, val digits: Int, val hints: Boolean, val corner: Int,
                        val borders: Boolean, val designs: String?)

/** The board's colours as the keys were built — the Key colors choice, the theme, the background, its
 * own colour and the photo's dim, blur and picture — kept the same way, to tell a change needing a new view. */
private data class Boarding(val color: KeyColor, val theme: KeyboardTheme, val background: KeyboardBackground,
                            val backdrop: Int?, val dim: Int, val blur: Int, val revision: Int)

/** The space, in px, the keyboard's keys keep for the system's own drawing over its window, from the
 * window's reports of each of its parts: [systemBars] (Android 14+ carries the caption bar there),
 * [navigationBars] and [tappable] (the navigation bar's buttons, or its gesture handle — a phone may
 * report either alone), [gestures] (the system's own and its mandatory ones), and [cutout] (the
 * cutout's chin). The tallest of them: any one report may be the whole truth on a phone that leaves the
 * buttons out of the rest, and none may be — where the window already ends above the bars — keeping
 * the keys no space at all. */
internal fun keyInset(systemBars: Int, navigationBars: Int, tappable: Int, gestures: Int, cutout: Int): Int =
    maxOf(systemBars, navigationBars, tappable, gestures, cutout).coerceAtLeast(0)
