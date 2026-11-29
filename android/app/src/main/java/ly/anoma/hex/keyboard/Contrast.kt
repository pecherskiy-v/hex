package ly.anoma.hex.keyboard

/** The two inks the keyboard writes with — the labels on its keys, and the words that sit on its
 * board — each picked to stand at least [ENOUGH] from what it is written on (WCAG's AA for text),
 * never one mistaken for the other: dark keys with white labels sit on a board whose own ink is
 * chosen for the board alone. Pure code, so the tests can hold it to it. */
internal object Contrast {
    /** The least a text and its background may stand apart: WCAG's AA for text of this size. */
    const val ENOUGH = 4.5

    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    /** A colour's relative luminance, the WCAG way. */
    fun luminance(color: Int): Double {
        fun channel(c: Int): Double { val f = (c and 0xFF) / 255.0; return if (f <= 0.03928) f / 12.92 else Math.pow((f + 0.055) / 1.055, 2.4) }
        return 0.2126 * channel(color ushr 16) + 0.7152 * channel(color ushr 8) + 0.0722 * channel(color)
    }

    /** How [text] stands from its [fill]: 1 when they match, 21 at the extremes. */
    fun ratio(text: Int, fill: Int): Double {
        val a = luminance(text); val b = luminance(fill)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    /** Black or white, whichever reads on [fill]; where neither one reaches [ENOUGH] (a mid grey),
     * the nearer extreme is walked to until it does. */
    fun inkOn(fill: Int): Int {
        val better = if (ratio(BLACK, fill) >= ratio(WHITE, fill)) BLACK else WHITE
        if (ratio(better, fill) >= ENOUGH) return better
        // Toward the extreme that already reads better, a step of green at a time.
        var grey = if (better == BLACK) 0 else 255
        val step = if (better == BLACK) 1 else -1
        while (grey in 0..255 && ratio(0xFF000000.toInt() or (grey shl 16) or (grey shl 8) or grey, fill) < ENOUGH) grey += step
        return 0xFF000000.toInt() or (grey shl 16) or (grey shl 8) or grey
    }

    /** A translucent [fill] at [alpha] (0 clear to [SOLID] solid) as it lands on [under]: the colour
     * the letters on it really sit on. */
    fun blended(fill: Int, alpha: Int, under: Int): Int {
        val share = alpha.coerceIn(0, SOLID) / SOLID.toFloat()
        fun channel(c: Int) = ((c and 0xFF) * share + (under and 0xFF) * (1 - share)).toInt().coerceIn(0, 255)
        return 0xFF000000.toInt() or (channel(fill ushr 16) shl 16) or (channel(fill ushr 8) shl 8) or channel(fill)
    }

    /** A translucent fill's whole alpha, as a colour's own byte. */
    const val SOLID = 255
}
