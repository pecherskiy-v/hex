package ly.anoma.hex.bubble

/** Where the button is on the screen, and why it is away when it is. The person's own hiding and the keyboard's
 * showing are kept apart, so the keyboard's coming and going never undoes the person's hiding, and «Показать»
 * clears only the person's word. Docking is a third state of its own: drawn, but as a translucent strip against
 * the edge instead of the circle. Plain data, unit-tested: the service only shows what this says. */
internal enum class BubbleMode { Visible, HiddenByUser, HiddenByIme, Docked }

internal data class BubblePresence(
    /** «Скрыть», the drag onto ✕, the tile: kept on the phone, and nothing else brings the button back. */
    val userHidden: Boolean = false,
    /** Hex's keyboard is on the screen: the button waits until it goes. */
    val imeHidden: Boolean = false,
    /** Left untouched for its while: a strip at the edge, until a touch. */
    val docked: Boolean = false,
) {
    /** The person's hiding wins over the keyboard's, and docking is only a way of being drawn. */
    val mode: BubbleMode get() = when {
        userHidden -> BubbleMode.HiddenByUser
        imeHidden -> BubbleMode.HiddenByIme
        docked -> BubbleMode.Docked
        else -> BubbleMode.Visible
    }

    /** Whether a window is on the screen at all: hidden for either reason, nothing is. */
    val drawn get() = !userHidden && !imeHidden
    /** The circle as itself, with room for its panel; docked is the strip instead. */
    val whole get() = drawn && !docked

    /** The keyboard came or went. It changes nothing while the person has the button hidden: the flag is kept
     * beside it, and when the person shows the button again the keyboard still has its say. */
    fun ime(shown: Boolean) = copy(imeHidden = shown)

    /** The person's own word: hidden is hidden whoever else hides it, shown clears theirs only. */
    fun user(hidden: Boolean) = copy(userHidden = hidden)

    /** Untouched for its while, or touched again. */
    fun docking(docked: Boolean) = copy(docked = docked)
}
