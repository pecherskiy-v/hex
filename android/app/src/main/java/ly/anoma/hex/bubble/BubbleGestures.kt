package ly.anoma.hex.bubble

import kotlin.math.hypot

/** What a touch on the bubble turned out to be. [DragTo] carries the finger's way from where the drag began. */
internal sealed class BubbleGesture {
    object Tap : BubbleGesture()
    object DoubleTap : BubbleGesture()
    object LongPress : BubbleGesture()
    object DragStart : BubbleGesture()
    data class DragTo(val dx: Float, val dy: Float) : BubbleGesture()
    object DragEnd : BubbleGesture()
}

/** The bubble's touch, decided from downs, moves and ups with their times — no View, no clock of its own, so a
 * test can run it. A finger that stays within [slop] and lets go is a tap, told once [DOUBLE_TAP_MS] passed with no
 * second one, as a second makes a double tap (the first tap is never told on its own when it doubles). One that
 * stays down [LONG_PRESS_MS] without leaving [slop] is a long press, and its going up is nothing more. One that
 * leaves [slop] drags the bubble and is neither. What waits is told by [fire], which the service posts for [due]. */
internal class BubbleGestures(private val slop: Float) {
    companion object {
        const val DOUBLE_TAP_MS = 300L
        const val LONG_PRESS_MS = 500L
    }

    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var pressed = false
    /** A finger is down on the button now: not a moment to dock it. */
    val isPressed get() = pressed
    private var moved = false
    private var held = false
    private var dragging = false
    /** Where the drag began: [BubbleGesture.DragTo] counts from here, so the bubble doesn't jump by the slop. */
    private var dragX = 0f
    private var dragY = 0f
    /** A tap that may still double: when it went up. */
    private var tapAt = 0L
    private var tapWaiting = false

    fun down(x: Float, y: Float, t: Long): List<BubbleGesture> {
        // A wait whose time came and was not yet told (the post was late) is told before this touch begins.
        val out = fire(t).toMutableList()
        downX = x; downY = y; downAt = t; pressed = true; moved = false; held = false
        return out
    }

    fun move(x: Float, y: Float): List<BubbleGesture> {
        if (!pressed) return emptyList()
        val out = ArrayList<BubbleGesture>(2)
        if (!moved && hypot(x - downX, y - downY) > slop) { moved = true; dragging = true; dragX = x; dragY = y; out += BubbleGesture.DragStart }
        if (dragging) out += BubbleGesture.DragTo(x - dragX, y - dragY)
        return out
    }

    fun up(t: Long): List<BubbleGesture> {
        if (!pressed) return emptyList()
        val out = fire(t).toMutableList()
        pressed = false
        if (dragging) { dragging = false; out += BubbleGesture.DragEnd; return out }
        if (held) return out
        if (tapWaiting && t - tapAt <= DOUBLE_TAP_MS) { tapWaiting = false; out += BubbleGesture.DoubleTap; return out }
        tapWaiting = true; tapAt = t
        return out
    }

    /** Android took the touch away (the bubble moved under it, a parent intercepted it): the drag ends, nothing taps. */
    fun cancel(): List<BubbleGesture> {
        val end = if (dragging) listOf(BubbleGesture.DragEnd) else emptyList()
        pressed = false; dragging = false; tapWaiting = false
        return end
    }

    /** When something is to be told: the long press while the finger is down, the lone tap once it let go. */
    fun due(): Long? = listOfNotNull(
        if (pressed && !moved && !held) downAt + LONG_PRESS_MS else null,
        if (tapWaiting) tapAt + DOUBLE_TAP_MS else null).minOrNull()

    /** What its time has come for at [t]: a long press, a tap that stayed single. */
    fun fire(t: Long): List<BubbleGesture> = when {
        pressed && !moved && !held && t >= downAt + LONG_PRESS_MS -> { held = true; listOf(BubbleGesture.LongPress) }
        tapWaiting && t >= tapAt + DOUBLE_TAP_MS -> { tapWaiting = false; listOf(BubbleGesture.Tap) }
        else -> emptyList()
    }
}
