package ly.anoma.hex.keyboard

import android.content.res.Resources

/** Settings › Оформление › Height, a slider of whole percents of Normal, as Gboard's Resize is one (its heights
 * were steps before it). Each percent is the rows' step as a share of Normal's, the screen's own ([KeyRows]); the
 * gaps between rows stay, so only the keys grow or shrink, as Gboard's Resize does (Gboard 15.1, emulator: from
 * 0.69 to 1.62 of the step, its gaps always 12 dp). The strip, the keys' widths and the space under the bottom row
 * never change. The seven steps an older Hex kept read as their own percents, so a choice survives the slider. */
internal data class KeyboardHeight(val percent: Int) {
    val share get() = percent / 100f

    /** [rows] at this height: the step scaled, the gap under the keys kept. */
    fun of(rows: RowSize): RowSize {
        val pitch = rows.pitch * share
        return RowSize(pitch, pitch - rows.gap)
    }

    companion object {
        val Normal = KeyboardHeight(100)
        /** The slider's ends: Gboard's Resize reaches about this far either way of its default. */
        const val MIN = 70
        const val MAX = 130
        fun of(percent: Int) = KeyboardHeight(percent.coerceIn(MIN, MAX))
        /** An older Hex's step keys, as the percents its slider stands at for them. */
        fun of(key: String?) = of(when (key) {
            "extra_short" -> 75; "short" -> 83; "mid_short" -> 92; "mid_tall" -> 108; "tall" -> 117; "extra_tall" -> 125
            else -> 100
        })
    }
}

/** The rows one keyboard view was built with: this screen's ([KeyRows]) at [height]. */
internal class KeySize private constructor(val height: KeyboardHeight, val rows: RowSize) {
    companion object {
        fun of(resources: Resources, height: KeyboardHeight) = KeySize(height, height.of(KeyRows.of(resources)))
    }
}
