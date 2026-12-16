package ly.anoma.hex.keyboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.Rect
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import ly.anoma.hex.useInter
import kotlin.math.roundToInt

/** One key. The whole view is its touch target; its padding places the drawn keycap (KeyRowLayout sets it). */
internal class KeyCap(context: Context, fill: Int, private val paints: KeyPaints, description: String,
                      private val hapticLevel: () -> Int, private val soundVolume: () -> Float?, click: () -> Unit,
                      private val sound: ClickSound = ClickSound.Letter) : FrameLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    var label: TextView? = null
    /** The label's size in dp at Gboard's letter keycap; the drawn size follows this key's keycap ([KeyLabels]). */
    var labelSize = 26f
        set(value) { if (field != value) { field = value; requestLayout() } }
    /** The keycap height, in dp, this screen's keys are drawn for ([KeyRows.labelBase]). */
    var labelBase = KeyLabels.REF_HEIGHT
    val face = FrameLayout(context)
    private var hint: TextView? = null
    /** TalkBack types a text entry key as the finger lifts from it (its Typing preference, as for Gboard's
     * keys); switches and enter take a double tap. */
    var textEntry = true
    /** What TalkBack names the key's long press, when it has one. */
    var longClickLabel: String? = null
    /** The Key constructor's own look for this key, when it has one: its shape, colour and label ink.
     * Set before the key is laid out; a later [fill] keeps it, whatever colours are asked — even an
     * action field's, the person's choice of key standing over the theme's choice of action colour. */
    var drawn: DrawnKey? = null
        set(value) { field = value; fill(drawnFill, drawnPressed) }
    private var drawnFill = Color.TRANSPARENT
    private var drawnPressed = paints.pressed
    private var downAt = 0L
    private var liftAt = 0L
    private companion object { const val ICON_SCALE = 1.15f }
    init {
        contentDescription = description
        // The key click below replaces View's own, which would sound again as performClick runs on lifting.
        isFocusable = true; isSoundEffectsEnabled = false; setOnClickListener { click() }
        face.isDuplicateParentStateEnabled = true
        face.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        fill(fill)
        addView(face, LayoutParams(-1, -1))
    }
    /** The keycap's colour, and its colour pressed: enter takes a theme's action colour in an action field. With
     * Settings › Оформление › Key borders on, each shape carries a hair of the rim the pop-up's edge takes.
     * The Key constructor's own look ([drawn]) wins over the colours asked — its shape in its fill, its own
     * colour in shadow pressed, a plain shape the keycap as it always was in its own colour — except over
     * the symbol pad's transparent operators, which stay as they were over their pill. */
    fun fill(fill: Int, pressed: Int = paints.pressed) {
        drawnFill = fill; drawnPressed = pressed
        val own = drawn?.takeIf { fill != Color.TRANSPARENT }
        fun shape(c: Int) = GradientDrawable().apply {
            cornerRadius = paints.corner; setColor(c)
            if (paints.borders) setStroke((resources.displayMetrics.density).roundToInt(), paints.popupRim)
        }
        fun plain(cFill: Int, cPressed: Int) = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(cPressed))
            addState(intArrayOf(), shape(cFill))
        }
        face.background = when {
            own == null -> plain(fill, pressed)
            own.shape == KeyShape.Plain -> plain(own.fill, own.pressed)
            else -> shapeFace(own)
        }
    }
    // A tap as each key goes down, as on Gboard. The click is Hex's own (KeyClicks): the system's
    // playSoundEffect stays silent while the phone's Touch sounds are off, so nothing of the setting
    // gates it but Оформление's Sound switch and volume, at null while the switch is off. Each key its
    // own sound of the set: the letters', space's, delete's or enter's.
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            downAt = event.eventTime
            tap(context, hapticLevel(), Tap.Press)
            val volume = soundVolume()
            if (volume != null) KeyClicks.play(context, volume, sound)
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_POINTER_UP) liftAt = event.eventTime
        return super.dispatchTouchEvent(event)
    }
    /** A key that acts as it lifts lifted: Gboard's second, lighter tick, only after a press of
     * [KeyboardMetrics.RELEASE_TICK_MS] or more (Gboard: none at 190 ms, one at 200 ms). */
    fun typedOnLift() {
        if (liftAt - downAt >= KeyboardMetrics.RELEASE_TICK_MS) tap(context, hapticLevel(), Tap.Release)
    }
    /** Row 1's digit, small in the corner, quiet enough that the key still reads as its letter. */
    fun hint(text: String?) {
        if (text == null) { if (hint?.visibility == VISIBLE) { hint?.visibility = GONE; requestLayout() }; return }
        val h = hint ?: TextView(context).apply {
            useInter(500); includeFontPadding = false; setTextColor(paints.quiet)
            face.addView(this, LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        }.also { hint = it }
        if (h.text != text || h.visibility != VISIBLE) requestLayout()
        h.text = text; h.visibility = VISIBLE
    }

    private var hintImage: ImageView? = null
    /** A small icon in the corner where [hint]'s text goes, in the same quiet colour (SwiftKey layout's microphone on
     * the comma), or none for null. */
    fun hintIcon(res: Int?) {
        if (res == null) { if (hintImage?.visibility == VISIBLE) { hintImage?.visibility = GONE; requestLayout() }; return }
        val image = hintImage ?: ImageView(context).apply {
            imageTintList = ColorStateList.valueOf(paints.quiet)
            face.addView(this, LayoutParams(0, 0, Gravity.TOP or Gravity.END))
        }.also { hintImage = it }
        image.setImageResource(res)
        if (image.visibility != VISIBLE) { image.visibility = VISIBLE; requestLayout() }
    }

    // The label and hint are sized for the keycap here, before they are measured: KeyRowLayout has set the
    // padding that places the keycap inside the touch target.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        fit(MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight, MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
    private val probe = TextPaint()
    private fun shape(view: TextView, text: String): TextShape {
        probe.set(view.paint); probe.textSize = 1000f
        val metrics = probe.fontMetrics
        val bounds = Rect().also { probe.getTextBounds("H", 0, 1, it) }
        val advance = if (text.isEmpty()) 0f else maxOf(probe.measureText(text.uppercase()), probe.measureText(text.lowercase()))
        return TextShape(advance / 1000f, -metrics.ascent / 1000f, metrics.descent / 1000f, bounds.height() / 1000f)
    }
    private fun fit(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val label = label
        val shown = hint?.takeIf { it.visibility == VISIBLE }
        val sizes = KeyLabels.sizes(width.toFloat(), height.toFloat(), resources.displayMetrics.density, labelBase, labelSize,
            label?.let { shape(it, it.text?.toString().orEmpty()) }, shown?.let { shape(it, it.text?.toString().orEmpty()) })
        if (label != null && label.textSize != sizes.label) label.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizes.label)
        shown?.let { h ->
            if (h.textSize != sizes.hint) h.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizes.hint)
            val params = h.layoutParams as LayoutParams
            val top = sizes.hintTop.roundToInt(); val end = sizes.hintEnd.roundToInt()
            if (params.topMargin != top || params.marginEnd != end) { params.topMargin = top; params.marginEnd = end; h.layoutParams = params }
        }
        hintImage?.takeIf { it.visibility == VISIBLE }?.let { image ->
            // As tall as a hint's capitals would stand, a little more so its outline reads.
            val side = (sizes.hint * ICON_SCALE).roundToInt()
            val top = sizes.hintTop.roundToInt(); val end = sizes.hintEnd.roundToInt()
            val params = image.layoutParams as LayoutParams
            if (params.width != side || params.topMargin != top || params.marginEnd != end) {
                params.width = side; params.height = side; params.topMargin = top; params.marginEnd = end; image.layoutParams = params
            }
        }
    }
    // View normally posts its click after UP. Letter gestures commit on UP itself;
    // posting space or shift behind the next letter can reorder fast input.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> isPressed = true
            MotionEvent.ACTION_MOVE -> if (event.x < -slop || event.x > width + slop ||
                event.y < -slop || event.y > height + slop) isPressed = false
            MotionEvent.ACTION_UP -> { val click = isPressed; isPressed = false; if (click) performClick() }
            MotionEvent.ACTION_CANCEL -> isPressed = false
        }
        return true
    }
    // No "Button" after every key, as Gboard's keys say nothing but their names.
    override fun getAccessibilityClassName(): CharSequence = View::class.java.name
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isTextEntryKey = textEntry
        val label = longClickLabel
        if (label != null && isLongClickable) info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, label))
    }
}

/** Builds keys with the keyboard's colours, haptics and sound, and Оформление's letter and digit sizes. */
internal class KeyCaps(private val context: Context, val paints: KeyPaints, private val labelBase: Float,
                       private val hapticLevel: () -> Int, private val soundVolume: () -> Float?, letters: Int,
                       digits: Int = letters) {
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
    /** Settings › Оформление › Letter size, as a share of the letters' own size. */
    private val letters = KeyLooks.letterScale(letters)
    /** Settings › Оформление › Digit size, the same share of the digits' own: the 1–0 row above the letters
     * and the phone and PIN pads' digits. Everything else — the letters, the symbols on ?123 and =\<, the
     * service keys' words, the corner hints — follows the letters'. */
    private val digitScale = KeyLooks.letterScale(digits)
    val ink = paints.ink
    val key = paints.key
    val modifier = paints.modifier

    /** Letters are Gboard's size (19.4 dp capitals) on its Pixel 8 keycap; labels such as ?123 are smaller. [size]
     * is in dp at that keycap: the drawn size follows each key's own ([KeyLabels]). The letter size scales the
     * keys' own characters — letters and digits at 26 dp — and never the ?123, ABC and enter labels; the digits
     * among them follow the digit size instead. A shape of the Key constructor holds a smaller label still
     * ([KeyShape.letterScale]), one that sits whole inside it; the Plain shape is the keycap as it always
     * was and keeps its size. */
    fun cap(s: String, desc: String, fill: Int = key, size: Float = 26f, group: KeyGroup = KeyGroup.Letters,
            id: String? = null, sound: ClickSound = ClickSound.Letter, click: () -> Unit): KeyCap {
        val c = KeyCap(context, fill, paints, desc, hapticLevel, soundVolume, click, sound)
        val own = paints.drawn(group, id ?: s)
        c.drawn = own
        c.labelSize = size * (if (group == KeyGroup.Digits) digitScale else letters) *
            (own?.takeIf { it.shape != KeyShape.Plain }?.shape?.letterScale ?: 1f)
        c.labelBase = labelBase
        c.label = TextView(context).apply {
            text = s; useInter(if (size >= 20f) 400 else 500)
            gravity = Gravity.CENTER; includeFontPadding = false
            maxLines = 1; setTextColor(own?.ink ?: ink)
            c.face.addView(this, FrameLayout.LayoutParams(-1, -1))
        }
        return c
    }
    fun icon(res: Int, desc: String, fill: Int, click: () -> Unit, tint: Int = ink, size: Int = 24,
             group: KeyGroup = KeyGroup.Letters, id: String? = null, sound: ClickSound = ClickSound.Letter): KeyCap {
        val c = KeyCap(context, fill, paints, desc, hapticLevel, soundVolume, click, sound)
        val own = paints.drawn(group, id)
        c.drawn = own
        val image = ImageView(context).apply {
            setImageResource(res); imageTintList = ColorStateList.valueOf(own?.ink ?: tint)
        }
        c.face.addView(image, FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER))
        return c
    }
}
