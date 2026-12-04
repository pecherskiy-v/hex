package ly.anoma.hex.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import ly.anoma.hex.R
import kotlin.math.roundToInt

/** Translator mode's line above the strip, shown while the mode is on: the pair (tap — next target language, hold —
 * swap), the source text last translated with where its translation came from, Translate (the text typed since
 * the last translation becomes its translation) and × to turn the mode off. */
@SuppressLint("ViewConstructor")
internal class TranslatorBar(context: Context, private val ink: Int, key: Int,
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
    private val translate = chip(context.getString(R.string.translator_translate), key).apply { setOnClickListener { onTranslate() } }
    private val close = chip("×", 0).apply {
        contentDescription = context.getString(R.string.translator_off); setOnClickListener { onClose() }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), dp(4), dp(6), dp(2))
        fun place(view: TextView, params: LayoutParams) { (view.parent as? android.view.ViewGroup)?.removeView(view); addView(view, params) }
        place(pairView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        place(source, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        place(translate, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        place(close, LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
        show(null)
    }

    val barHeight get() = dp(40)

    fun pair(pair: TranslatePair) { pairView.text = pair.label; pairView.contentDescription = context.getString(R.string.translator_pair, pair.label) }

    /** The line's text: the source and where its translation came from, a message, or the hint while nothing is translated. */
    fun show(text: String?) { source.text = text ?: context.getString(R.string.translator_hint) }

    fun busy(busy: Boolean) { translate.isEnabled = !busy; translate.alpha = if (busy) 0.5f else 1f }
}
