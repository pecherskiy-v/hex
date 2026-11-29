package ly.anoma.hex.keyboard

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import ly.anoma.hex.R

/** Settings › Оформление › Kids' style: the keys become figures — circles, clouds, stars or hearts, one
 * kind or the four taking turns — in bright colours, with bigger letters. A figure is only what is drawn:
 * a tap lands anywhere in the key's rectangle, as it always did (KeyRowLayout's targets), never mind the
 * shape's edges. */
internal enum class KidStyle(val key: String, val label: Int) {
    Off("off", R.string.kid_style_off),
    Circle("circle", R.string.kid_style_circle),
    Cloud("cloud", R.string.kid_style_cloud),
    Star("star", R.string.kid_style_star),
    Heart("heart", R.string.kid_style_heart),
    /** The four figures taking turns along the keys. */
    Alternate("alternate", R.string.kid_style_alternate);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Off
    }
}

/** One of the figures a kids' key is drawn as. */
internal enum class KidFigure { Circle, Cloud, Star, Heart }

/** The figures and colours Kids' style draws. */
internal object KidKeys {
    /** Eight bright colours, white letters on every one of them. */
    internal val palette = intArrayOf(0xDC2626, 0xEA580C, 0xD97706, 0x16A34A, 0x0D9488, 0x2563EB, 0x7C3AED, 0xDB2777)

    /** The figure the [at]th key from the last build takes: the chosen one, or the four in turn. */
    fun figure(at: Int, style: KidStyle): KidFigure = when (style) {
        KidStyle.Off -> KidFigure.Circle
        KidStyle.Circle -> KidFigure.Circle
        KidStyle.Cloud -> KidFigure.Cloud
        KidStyle.Star -> KidFigure.Star
        KidStyle.Heart -> KidFigure.Heart
        KidStyle.Alternate -> KidFigure.entries[at.mod(KidFigure.entries.size)]
    }

    /** The colour the [at]th key takes: the palette walking round, so neighbours never match. */
    fun color(at: Int): Int = opaque(palette[at.mod(palette.size)])

    /** A pressed figure's colour: its own, in shadow. */
    fun pressed(color: Int): Int = 0xFF000000.toInt() or
        (((color ushr 16 and 0xFF) * 78 / 100) shl 16) or (((color ushr 8 and 0xFF) * 78 / 100) shl 8) or ((color and 0xFF) * 78 / 100)

    /** Kids' letters, this much bigger than their own size. */
    const val LETTER_SCALE = 1.2f

    /** How big a letter each figure holds, of that up-sized letter: a circle swallows a whole one, while a
     * star's or a heart's edges close in on a smaller letter — one that sits whole inside the shape, never
     * half over it onto the board behind. */
    fun letterScale(figure: KidFigure): Float = when (figure) {
        KidFigure.Circle -> 1f
        KidFigure.Cloud -> 0.85f
        KidFigure.Star -> 0.78f
        KidFigure.Heart -> 0.78f
    }

    /** A five-point star's ten points as x, y pairs, centred at (0, 0) with [outer] its reach: a tip first
     * (straight up), an inner radius about 0.55 of it between the tips — plump, or a letter drawn over the
     * star spills out between its arms. */
    fun starPoints(outer: Float): FloatArray {
        val inner = outer * 0.55f
        return FloatArray(20) { i ->
            val point = i / 2
            val reach = if (point % 2 == 0) outer else inner
            val angle = Math.PI / 2 + point * Math.PI / 5
            if (i % 2 == 0) (reach * kotlin.math.cos(angle)).toFloat() else (reach * kotlin.math.sin(angle)).toFloat()
        }
    }

    private fun opaque(rgb: Int) = 0xFF000000.toInt() or rgb
}

/** A key drawn as one of the figures, filled one colour. */
internal class FigureDrawable(private val figure: KidFigure, color: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val path = Path()

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        path.reset()
        val w = bounds.width().toFloat(); val h = bounds.height().toFloat()
        when (figure) {
            KidFigure.Circle -> path.addCircle(w / 2, h / 2, minOf(w, h) / 2, Path.Direction.CW)
            KidFigure.Cloud -> {
                path.moveTo(.26f * w, .84f * h)
                path.cubicTo(.04f * w, .84f * h, .04f * w, .50f * h, .24f * w, .48f * h)
                path.cubicTo(.26f * w, .18f * h, .62f * w, .16f * h, .68f * w, .44f * h)
                path.cubicTo(.96f * w, .42f * h, .98f * w, .84f * h, .72f * w, .84f * h)
                path.close()
            }
            KidFigure.Star -> {
                val points = KidKeys.starPoints(minOf(w, h) / 2 * 0.98f)
                path.moveTo(w / 2 + points[0], h / 2 - points[1])
                for (i in 1 until 10) path.lineTo(w / 2 + points[i * 2], h / 2 - points[i * 2 + 1])
                path.close()
            }
            KidFigure.Heart -> {
                path.moveTo(.5f * w, .92f * h)
                path.cubicTo(.02f * w, .60f * h, .10f * w, .10f * h, .5f * w, .32f * h)
                path.cubicTo(.90f * w, .10f * h, .98f * w, .60f * h, .5f * w, .92f * h)
                path.close()
            }
        }
    }

    override fun draw(canvas: Canvas) = canvas.drawPath(path, paint)
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** A keycap's figure look: the figure itself, and its own colour in shadow while pressed. */
internal fun kidFace(figure: KidFigure, at: Int): StateListDrawable = StateListDrawable().apply {
    addState(intArrayOf(android.R.attr.state_pressed), FigureDrawable(figure, KidKeys.pressed(KidKeys.color(at))))
    addState(intArrayOf(), FigureDrawable(figure, KidKeys.color(at)))
}

/** A kids' service key — space, enter, ?123, shift, delete — drawn as the rounded rectangle a key that
 * acts, not one a child reads, takes: its own turn's bright colour, the corner every keycap rounds. */
internal fun kidPlain(at: Int, corner: Float): StateListDrawable {
    fun shape(color: Int) = GradientDrawable().apply { cornerRadius = corner; setColor(color) }
    return StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), shape(KidKeys.pressed(KidKeys.color(at))))
        addState(intArrayOf(), shape(KidKeys.color(at)))
    }
}
