package ly.anoma.hex.bubble

/** Where the bubble sits on the screen: against the left or the right edge, at a height the person dragged it to.
 * The height is kept as a part of the room it has (0..1000), so a turned or other-sized screen keeps it in
 * proportion; plain arithmetic, unit-tested. */
internal object BubbleGeometry {
    const val WHOLE = 1000

    /** The x that puts a bubble [width] wide flush against the edge its centre [x] is nearer to. */
    fun snap(x: Int, width: Int, screenWidth: Int): Int =
        if (x + width / 2f < screenWidth / 2f) 0 else screenWidth - width

    /** True when the bubble at [x] is on the right edge: flush right, and not also flush left (a screen narrower than it). */
    fun right(x: Int, width: Int, screenWidth: Int) = x > 0 && x >= screenWidth - width

    /** The bubble kept whole on the screen: never above the top edge, never below the bottom one. */
    fun keepY(y: Int, height: Int, screenHeight: Int): Int = y.coerceIn(0, (screenHeight - height).coerceAtLeast(0))

    /** The height as a part of the room below the top edge the bubble has. */
    fun part(y: Int, height: Int, screenHeight: Int): Int {
        val room = (screenHeight - height).coerceAtLeast(0)
        return if (room == 0) 0 else (y * WHOLE / room).coerceIn(0, WHOLE)
    }

    /** The height back from its part. */
    fun y(part: Int, height: Int, screenHeight: Int): Int = keepY(part * (screenHeight - height) / WHOLE, height, screenHeight)

    /** Whether a button whose centre is at ([cx], [cy]) was let go over the ✕ zone at ([zx], [zy]): within its
     * [radius], which the service makes generous — a finger that gets near means it. */
    fun overZone(cx: Float, cy: Float, zx: Float, zy: Float, radius: Float): Boolean =
        kotlin.math.hypot(cx - zx, cy - zy) <= radius

    /** The ✕ zone's centre on a screen [width] by [height]: the bottom centre, [margin] above the bottom edge. */
    fun zoneCentre(width: Int, height: Int, margin: Float) = width / 2f to (height - margin).coerceAtLeast(0f)
}
