package ly.anoma.hex.bubble

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import ly.anoma.hex.R
import kotlin.math.roundToInt

/** The button over other apps, drawn with Views (no Compose in a service's window): a dark circle with the
 * microphone, red while it records and pulsing with the room's loudness, with a check or a turning arc meanwhile;
 * and a dark panel beside it, on the side that faces the screen's centre, carrying the clock, the wait, «Скопировано»
 * with the text's first words, a failure in one sentence, the menu, or the question «Остановить запись?». Docked, the
 * circle gives way to a translucent strip at the edge until a touch. The circle's view is a little larger than the
 * circle so the pulse stays inside the window: the window is never larger than its views, so no touch outside them
 * is taken from the app beneath. */
internal class BubbleView(context: Context) : LinearLayout(context) {
    val circle = Circle(context)
    /** The docked button: a strip at the edge, touchable as the circle is, which the touch makes whole again. */
    val strip = Strip(context)
    private val panel = LinearLayout(context)
    private val title = TextView(context)
    private val detail = TextView(context)
    private val menu = LinearLayout(context)
    private val hide = row(R.string.bubble_menu_hide)
    private val history = row(R.string.history_title)
    private val remove = row(R.string.bubble_menu_remove)
    /** «Остановить запись?»: the two rows under it, Stop and Cancel. */
    private val question = LinearLayout(context)
    private val stop = row(R.string.bubble_stop_confirm)
    private val keep = row(R.string.bubble_stop_cancel)
    var onHistory: (() -> Unit)? = null
    var onHide: (() -> Unit)? = null
    var onRemove: (() -> Unit)? = null
    var onStop: (() -> Unit)? = null
    var onKeep: (() -> Unit)? = null
    private var right = true
    private var docked = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        title.maxWidth = dp(212f); title.maxLines = 3; title.ellipsize = TextUtils.TruncateAt.END
        style(title, 15f, Color.WHITE, medium = true)
        detail.maxWidth = dp(212f); detail.maxLines = 3; detail.ellipsize = TextUtils.TruncateAt.END
        style(detail, 13f, 0xCCFFFFFF.toInt(), medium = false)
        menu.orientation = VERTICAL
        menu.visibility = GONE
        hide.setOnClickListener { onHide?.invoke() }
        history.setOnClickListener { onHistory?.invoke() }
        remove.setOnClickListener { onRemove?.invoke() }
        stop.setOnClickListener { onStop?.invoke() }
        keep.setOnClickListener { onKeep?.invoke() }
        panel.orientation = VERTICAL
        panel.setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
        panel.background = GradientDrawable().apply { cornerRadius = dp(14f).toFloat(); setColor(0xF2191C20.toInt()) }
        panel.visibility = GONE
        // The menu's and the question's rows sit inside the panel's own padding; each takes the panel's width.
        menu.orientation = VERTICAL; menu.visibility = GONE
        menu.addView(hide); menu.addView(history); menu.addView(remove)
        question.orientation = VERTICAL; question.visibility = GONE
        question.addView(stop); question.addView(keep)
        panel.addView(title); panel.addView(detail); panel.addView(menu); panel.addView(question)
        strip.visibility = GONE
        side(right = true)
    }

    private fun style(text: TextView, size: Float, color: Int, medium: Boolean) {
        text.textSize = size
        text.setTextColor(color)
        text.typeface = android.graphics.Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", android.graphics.Typeface.NORMAL)
        text.includeFontPadding = false
    }

    private fun row(name: Int): TextView = TextView(context).also {
        it.setText(name)
        style(it, 15f, Color.WHITE, medium = true)
        it.setPadding(dp(6f), dp(10f), dp(6f), dp(10f))
        // The ripple of the theme, where the service's context has it; plain rows otherwise. A theme that resolves
        // the attribute to something undrawable must not take the button down with it.
        val out = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)) try {
            it.background = ResourcesCompat.getDrawable(context.resources, out.resourceId, null)
        } catch (_: Exception) { /* a plain row */ }
    }

    private fun dp(x: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, x, resources.displayMetrics).roundToInt()

    /** Which edge the button is against: on the right the panel comes before the circle, on the left after it, so the
     * panel is always on the inside. All are already in this layout, so they are taken out first: nothing is added
     * with a parent. The strip goes last, hidden unless docked, where its place does not matter. */
    fun side(right: Boolean) {
        this.right = right
        removeAllViews()
        if (right) { addView(panel); addView(circle) } else { addView(circle); addView(panel) }
        addView(strip)
    }

    /** Docked: the strip stands in for the circle and the panel is away; a touch makes the circle whole again. The
     * strip stays in the layout either way, only hidden, so a finger that came down on it keeps its touch. */
    fun docked(on: Boolean) {
        if (docked == on) return
        docked = on
        strip.visibility = if (on) VISIBLE else GONE
        circle.visibility = if (on) GONE else VISIBLE
        if (on) panel.visibility = GONE
    }

    /** The panel with a line, and a second one under it where there is one; [name] alone for a menu. */
    private fun show(name: String, line: String?) {
        menu.visibility = GONE; question.visibility = GONE
        title.visibility = VISIBLE
        title.text = name
        detail.text = line
        detail.visibility = if (line.isNullOrEmpty()) GONE else VISIBLE
        panel.visibility = VISIBLE
    }

    fun hidePanel() { panel.visibility = GONE; question.visibility = GONE }

    fun clock(text: String) = show(text, null)
    fun busy(text: String) = show(text, null)
    /** «Скопировано», the text's first words under it, and MicCapture's note under those when one came. */
    fun copied(text: String, first: String, note: String?) = show(text, listOfNotNull(first, note).joinToString("\n"))
    fun failed(line: String) = show(line, null)

    /** The hold's menu: Hide, History, and turning the button off. */
    fun menu() {
        title.visibility = GONE; detail.visibility = GONE; question.visibility = GONE
        menu.visibility = VISIBLE
        panel.visibility = VISIBLE
    }

    /** A drag onto ✕ while recording: «Остановить запись?» with Stop and Cancel under it, and the menu away. */
    fun confirm() {
        title.text = context.getString(R.string.bubble_stop_title)
        title.visibility = VISIBLE; detail.visibility = GONE; menu.visibility = GONE
        question.visibility = VISIBLE
        panel.visibility = VISIBLE
    }

    fun idle() { circle.recording = false; circle.mark = Mark.Mic; circle.level = 0f; circle.invalidate() }
    fun recording() { circle.recording = true; circle.mark = Mark.Mic; circle.invalidate() }
    fun transcribing() { circle.recording = false; circle.mark = Mark.Busy; circle.level = 0f; circle.invalidate() }
    fun done() { circle.recording = false; circle.mark = Mark.Check; circle.level = 0f; circle.invalidate() }

    /** The microphone's level as the pulse's strength, 0 to 1; it falls on its own between readings. */
    fun level(value: Float) { circle.level = maxOf(circle.level, value); circle.invalidate() }
    fun fade() { circle.level *= 0.9f; if (circle.mark == Mark.Busy) circle.spin += 14f; circle.invalidate() }

    /** The docked button: a slim translucent bar the circle's height, so the kept height means the same place. */
    class Strip(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        init {
            layoutParams = LayoutParams(dp(6f), dp(72f))
            background = GradientDrawable().apply { cornerRadius = dp(3f).toFloat(); setColor(0x8C191C20.toInt()) }
            alpha = 0.7f
            contentDescription = context.getString(R.string.bubble_dictation)
        }
        private fun dp(x: Float) = (x * density).roundToInt()
    }

    enum class Mark { Mic, Busy, Check }

    class Circle(context: Context) : View(context) {
        var recording = false
        var level = 0f
        var mark = Mark.Mic
        var spin = 0f
        private val density = context.resources.displayMetrics.density
        private fun dp(x: Float) = x * density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1.5f); color = 0x40FFFFFF }
        private val pulse = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = RED }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2.5f); strokeCap = Paint.Cap.ROUND; color = Color.WHITE }
        private val oval = RectF()
        private val mic: Drawable = ResourcesCompat.getDrawable(context.resources, R.drawable.ic_mic, null)!!.mutate()
        private val check: Drawable = ResourcesCompat.getDrawable(context.resources, R.drawable.ic_check, null)!!.mutate().apply { setTint(Color.WHITE) }

        init { layoutParams = LayoutParams(dp(72f).roundToInt(), dp(72f).roundToInt()) }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val r = dp(26f)
            if (recording) {
                pulse.alpha = (0.55f * level * 255).roundToInt()
                canvas.drawCircle(cx, cy, r + dp(3f + 9f * level), pulse)
            }
            fill.color = if (recording) RED else 0xFF191C20.toInt()
            canvas.drawCircle(cx, cy, r, fill)
            canvas.drawCircle(cx, cy, r - dp(0.75f), outline)
            when (mark) {
                Mark.Mic -> draw(canvas, mic, dp(26f))
                Mark.Check -> draw(canvas, check, dp(24f))
                Mark.Busy -> {
                    mic.alpha = 140
                    draw(canvas, mic, dp(26f))
                    mic.alpha = 255
                    oval.set(cx - r + dp(6f), cy - r + dp(6f), cx + r - dp(6f), cy + r - dp(6f))
                    canvas.drawArc(oval, spin, 90f, false, arc)
                }
            }
        }

        private fun draw(canvas: Canvas, icon: Drawable, side: Float) {
            val left = (width - side) / 2f
            val top = (height - side) / 2f
            icon.setBounds(left.toInt(), top.toInt(), (left + side).roundToInt(), (top + side).roundToInt())
            icon.draw(canvas)
        }
    }

    companion object {
        /** The recording's red, the same over a light page or a dark one. */
        const val RED = 0xFFE5484D.toInt()
    }
}
