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
 * with the text's first words, a failure in one sentence, or the menu. The circle's view is a little larger than the
 * circle so the pulse stays inside the window: the window is never larger than its views, so no touch outside them
 * is taken from the app beneath. */
internal class BubbleView(context: Context) : LinearLayout(context) {
    val circle = Circle(context)
    private val panel = LinearLayout(context)
    private val title = TextView(context)
    private val detail = TextView(context)
    private val menu = LinearLayout(context)
    private val history = row(R.string.history_title)
    private val remove = row(R.string.bubble_menu_remove)
    var onHistory: (() -> Unit)? = null
    var onRemove: (() -> Unit)? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        title.maxWidth = dp(212f); title.maxLines = 3; title.ellipsize = TextUtils.TruncateAt.END
        style(title, 15f, Color.WHITE, medium = true)
        detail.maxWidth = dp(212f); detail.maxLines = 3; detail.ellipsize = TextUtils.TruncateAt.END
        style(detail, 13f, 0xCCFFFFFF.toInt(), medium = false)
        menu.orientation = VERTICAL
        menu.visibility = GONE
        history.setOnClickListener { onHistory?.invoke() }
        remove.setOnClickListener { onRemove?.invoke() }
        panel.orientation = VERTICAL
        panel.setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
        panel.background = GradientDrawable().apply { cornerRadius = dp(14f).toFloat(); setColor(0xF2191C20.toInt()) }
        panel.visibility = GONE
        panel.addView(title); panel.addView(detail); panel.addView(menu)
        // The menu rows sit inside the panel's own padding; each takes the panel's width.
        menu.addView(history); menu.addView(remove)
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
     * panel is always on the inside. Both are already in this layout, so they are taken out first: nothing is added
     * with a parent. */
    fun side(right: Boolean) {
        removeAllViews()
        if (right) { addView(panel); addView(circle) } else { addView(circle); addView(panel) }
    }

    /** The panel with a line, and a second one under it where there is one; [name] alone for a menu. */
    private fun show(name: String, line: String?) {
        menu.visibility = GONE
        title.visibility = VISIBLE
        title.text = name
        detail.text = line
        detail.visibility = if (line.isNullOrEmpty()) GONE else VISIBLE
        panel.visibility = VISIBLE
    }

    fun hidePanel() { panel.visibility = GONE }

    fun clock(text: String) = show(text, null)
    fun busy(text: String) = show(text, null)
    /** «Скопировано», the text's first words under it, and MicCapture's note under those when one came. */
    fun copied(text: String, first: String, note: String?) = show(text, listOfNotNull(first, note).joinToString("\n"))
    fun failed(line: String) = show(line, null)

    /** The hold's menu: History, and removing the button. */
    fun menu() {
        title.visibility = GONE; detail.visibility = GONE
        menu.visibility = VISIBLE
        panel.visibility = VISIBLE
    }

    fun idle() { circle.recording = false; circle.mark = Mark.Mic; circle.level = 0f; circle.invalidate() }
    fun recording() { circle.recording = true; circle.mark = Mark.Mic; circle.invalidate() }
    fun transcribing() { circle.recording = false; circle.mark = Mark.Busy; circle.level = 0f; circle.invalidate() }
    fun done() { circle.recording = false; circle.mark = Mark.Check; circle.level = 0f; circle.invalidate() }

    /** The microphone's level as the pulse's strength, 0 to 1; it falls on its own between readings. */
    fun level(value: Float) { circle.level = maxOf(circle.level, value); circle.invalidate() }
    fun fade() { circle.level *= 0.9f; if (circle.mark == Mark.Busy) circle.spin += 14f; circle.invalidate() }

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
