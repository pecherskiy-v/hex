package ly.anoma.hex.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import ly.anoma.hex.R
import kotlin.math.roundToInt

/** Translator mode's line above the strip, shown while the mode is on: the direction ("RU → EN"; a tap opens
 * the language panel, a hold swaps), the source text last translated with where its translation came from,
 * Translate (the text typed since the last translation becomes its translation; "Перевести с помощью Google"
 * on the chip where the row has room for it, Google's full name to screen readers always) and × to turn the
 * mode off. Under them, Google's attribution: the official "powered by Google Translate" badge, as Google
 * made it — white on a dark keyboard, in Google's colours on a light one — the whole badge, or Google's name
 * alone where the keyboard is too narrow for it. */
@SuppressLint("ViewConstructor")
internal class TranslatorBar(context: Context, private val ink: Int, key: Int, private val dark: Boolean,
                             private val onPair: () -> Unit, private val onSwap: () -> Unit,
                             private val onTranslate: () -> Unit, private val onClose: () -> Unit) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).roundToInt()
    private fun chip(text: String, color: Int) = TextView(context).apply {
        this.text = text; gravity = Gravity.CENTER; setTextColor(ink); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        setPadding(dp(10), 0, dp(10), 0); isFocusable = true
        background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(color) }
    }

    private val pairView = chip("", key).apply {
        setOnClickListener { onPair() }
        setOnLongClickListener { onSwap(); true }
    }
    private val source = TextView(context).apply {
        setTextColor(ink); alpha = 0.75f; setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
        maxLines = 1; ellipsize = TextUtils.TruncateAt.START; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(8), 0)
    }
    private val translate = chip(context.getString(R.string.translator_translate), key).apply {
        contentDescription = context.getString(R.string.translator_button_google)
        setOnClickListener { onTranslate() }
    }
    private val close = chip("×", 0).apply {
        contentDescription = context.getString(R.string.translator_off); setOnClickListener { onClose() }
    }
    private val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    /** Google's attribution under the result: the official badge at its own size, 16 dp tall, its whole width
     * kept ([fit] chooses the badge for the width). Never tinted, scaled otherwise or drawn over. */
    private val badge = ImageView(context).apply {
        contentDescription = context.getString(R.string.translator_attribution_full)
        scaleType = ImageView.ScaleType.FIT_END; adjustViewBounds = true
    }
    private val attributionLine = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.END }

    init {
        orientation = VERTICAL
        setPadding(dp(6), dp(4), dp(6), dp(2))
        fun place(parent: LinearLayout, view: TextView, params: LayoutParams) {
            (view.parent as? ViewGroup)?.removeView(view)
            parent.addView(view, params)
        }
        place(row, pairView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        place(row, source, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        place(row, translate, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        place(row, close, LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
        (row.parent as? ViewGroup)?.removeView(row)
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        (badge.parent as? ViewGroup)?.removeView(badge)
        attributionLine.addView(badge, LayoutParams(LayoutParams.WRAP_CONTENT, dp(BADGE_HEIGHT)).apply { marginEnd = dp(10) })
        (attributionLine.parent as? ViewGroup)?.removeView(attributionLine)
        addView(attributionLine, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
        fit(0)
        show(null)
    }

    /** The badge and Translate's name for the keyboard's [width]: the full badge while the line has room for
     * it, Google's name alone on a keyboard too narrow for it (one-handed on a small phone); "Перевести с
     * помощью Google" on the chip where the row has room for it beside the pair, the result and ×, the short
     * "Перевести" where it has not. Nothing measured yet: the full badge and the short name. */
    private fun fit(width: Int) {
        val room = width - paddingLeft - paddingRight - dp(10)
        val short = width > 0 && room < dp(BADGE_WIDTH)
        badge.setImageResource(if (dark) {
            if (short) R.drawable.google_translate_white_short else R.drawable.google_translate_white_regular
        } else if (short) R.drawable.google_translate_color_short else R.drawable.google_translate_color_regular)
        label(width)
    }

    /** Translate's visible text: Google's full name where it fits with the result's line kept readable (120 dp),
     * the short word elsewhere; the full name is the chip's contentDescription either way. */
    private fun label(width: Int) {
        val full = context.getString(R.string.translator_button_google)
        val taken = pairView.paint.measureText(pairView.text.toString()) + dp(20) + dp(40) + dp(120)
        val room = width - paddingLeft - paddingRight - taken
        translate.text = if (width > 0 && translate.paint.measureText(full) + dp(20) <= room) full
            else context.getString(R.string.translator_translate)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fit(w)
    }

    /** The line's own height: the row of chips with Google's badge under it. */
    val barHeight get() = dp(62)

    fun pair(pair: TranslatePair) {
        pairView.text = pair.label
        pairView.contentDescription = context.getString(R.string.translator_pair, pair.label)
        if (width > 0) label(width)
    }

    /** The line's text: the source and where its translation came from, a message, or the hint while nothing is translated. */
    fun show(text: String?) { source.text = text ?: context.getString(R.string.translator_hint) }

    fun busy(busy: Boolean) { translate.isEnabled = !busy; translate.alpha = if (busy) 0.5f else 1f }

    private companion object {
        /** The official badge's size in dp: 176 × 16, Google's name alone 122 × 16. */
        const val BADGE_WIDTH = 176
        const val BADGE_HEIGHT = 16
    }
}
