package ly.anoma.hex.keyboard

/** A button the strip shows in its empty line (Labs › Keyboard › Keyboard tools), left to right.
 * [key] is its name as Settings › Keyboard › Top row keeps it. */
internal enum class StripTool(val key: String) {
    Emoji("emoji"), Paste("paste"), Clipboard("clipboard"), Settings("settings"), Undo("undo"),
    Left("left"), Right("right"), Up("up"), Down("down");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
}

/** Settings › Keyboard › Emoji key: where the emoji key shows. [Both] is what the keyboard always had —
 * the key in the layout, and the strip's Emoji button with its tool row. */
internal enum class EmojiKeyPlace(val key: String) {
    Layout("layout"), Strip("strip"), Both("both");

    /** Whether the bottom row keeps its emoji key (off the symbol pages, where that key is the number pad's). */
    val inLayout get() = this != Strip
    /** Whether the strip's tool row may show its Emoji button. */
    val inStrip get() = this != Layout

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Both }
}

/** Settings › Keyboard › Top row: the strip's tool buttons, which of them show and in what order, kept
 * as their comma-separated names. The arrows are hidden until shown; a saved list never loses a button:
 * names it doesn't know are dropped and ones missing from it are appended at the end. */
internal object TopRowTools {
    /** The buttons hidden until the person shows them: the cursor arrows. */
    val hiddenByDefault: Set<StripTool> = setOf(StripTool.Left, StripTool.Right, StripTool.Up, StripTool.Down)

    fun order(saved: String?): List<StripTool> {
        val known = saved?.split(',')?.mapNotNull(StripTool::of)?.distinct() ?: emptyList()
        return known + StripTool.entries.filter { it !in known }
    }

    fun hidden(saved: String?): Set<StripTool> =
        saved?.split(',')?.mapNotNull(StripTool::of)?.toSet() ?: hiddenByDefault

    /** The saved form of [tools], in the order they are given. */
    fun kept(tools: Iterable<StripTool>) = tools.joinToString(",") { it.key }

    /** [tool] one place up (or down): the order as it was when it already sits at that end. */
    fun moved(order: List<StripTool>, tool: StripTool, up: Boolean): List<StripTool> {
        val at = order.indexOf(tool)
        val to = if (up) at - 1 else at + 1
        if (at < 0 || to < 0 || to >= order.size) return order
        return order.toMutableList().also { it[at] = it[to]; it[to] = tool }
    }
}

/** How the strip's free line lays its tool buttons beside the menu key, so every button always fits
 * whole: the key keeps its words while the buttons fit beside them, gives the words up for its Hex
 * mark alone once they don't, and only while even that is not enough do the buttons take the line
 * and scroll. All widths in dp: [button] one button, [menuWords] the key with its words,
 * [menuMark] the key as its mark alone, [free] the line's own width. */
internal fun topRowFit(buttons: Int, free: Float, button: Float, menuWords: Float, menuMark: Float): TopRowFit {
    if (buttons <= 0) return TopRowFit(menuWords = true, scrolls = false)
    val line = buttons * button
    return TopRowFit(menuWords = line + menuWords <= free, scrolls = line + menuMark > free)
}

/** The menu key's look and the buttons' scrolling [topRowFit] chose for a line. */
internal class TopRowFit(internal val menuWords: Boolean, internal val scrolls: Boolean)

/** Which tools the strip shows: none in a password field, while it has suggestions, Undo dictation, a
 * notice, the menu or a dictation to show instead. Emoji needs the letters page, where the keys' own
 * emoji key is; Paste needs a clip, Clipboard Labs › Keyboard › Clipboard history, and Undo an
 * autocorrection still to revert. The arrows ask for nothing. The buttons come in [order], which Settings ›
 * Keyboard › Top row keeps; the field, the page, the clipboard and the editor are asked only once the
 * strip is free. */
internal object KeyboardTools {
    fun tools(busy: Boolean, secure: () -> Boolean, emoji: () -> Boolean,
              canUndo: () -> Boolean, clipboard: () -> Boolean, history: () -> Boolean,
              order: List<StripTool> = StripTool.entries.toList()): List<StripTool> {
        if (busy || secure()) return emptyList()
        val letters = emoji()
        val clip = clipboard()
        val kept = history()
        val undo = canUndo()
        return order.filter {
            (it != StripTool.Emoji || letters) && (it != StripTool.Paste || clip) && (it != StripTool.Clipboard || kept) &&
                (it != StripTool.Undo || undo)
        }
    }

    /** Whether an empty field's line goes to the tools instead of the sentence starters it would
     * otherwise offer: the field has no text before the cursor or after it. The text after the
     * cursor is read only once nothing comes before. */
    fun showsInEmptyField(before: String, after: () -> String?): Boolean =
        before.isEmpty() && after().isNullOrEmpty()
}
