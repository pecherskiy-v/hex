package ly.anoma.hex.keyboard

import android.os.VibrationEffect
import ly.anoma.hex.R

/** Settings › Оформление's sliders as the keys draw them. Each keeps its own number in the preferences — whole
 * dp, or whole percents of the thing it scales — and is drawn within these bounds, so a value an older Hex or
 * another page left can never make the keys unreadable or the taps unfelt. */
internal object KeyLooks {
    /** Corner rounding: square keys at 0 to fully rounded at 16 dp, Gboard's 7 by default
     * ([KeyboardMetrics.CORNER]). */
    const val CORNER_MIN = 0
    const val CORNER_MAX = 16
    fun corner(of: Int) = of.coerceIn(CORNER_MIN, CORNER_MAX)

    /** Letter size: the letters' drawn size between these percents of its own, 100 theirs. */
    const val LETTER_MIN = 70
    const val LETTER_MAX = 130
    fun letterScale(of: Int) = of.coerceIn(LETTER_MIN, LETTER_MAX) / 100f

    /** Sound volume: the key click's share of its own volume, 0 to 100 whole. */
    fun volume(of: Int) = of.coerceIn(0, 100) / 100f

    /** Vibration strength: at 100 the phone's own effects play as they always did; under it, the fallback pulse
     * plays at this amplitude (1–255), the predefined effects having no strength of their own. */
    fun amplitude(of: Int) =
        if (of >= 100) VibrationEffect.DEFAULT_AMPLITUDE else ((of.coerceIn(0, 100) * 255) / 100).coerceIn(1, 255)
}

/** Settings › Оформление › One-handed keyboard: the keys narrow to a share of the screen and hug one side, for a
 * thumb's reach. An arrow button on the empty side gives the keyboard its width back. Off in landscape, where the
 * screen is short enough already; saved by [key]. */
internal enum class OneHand(val key: String, val label: Int) {
    Off("off", R.string.one_hand_off),
    Left("left", R.string.one_hand_left),
    Right("right", R.string.one_hand_right);

    /** The share of the keyboard's width the keys keep: about four fifths, as Gboard's one-handed keyboard takes. */
    val share get() = if (this == Off) 1f else SHARE

    companion object {
        const val SHARE = 0.8f
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Off
    }
}
