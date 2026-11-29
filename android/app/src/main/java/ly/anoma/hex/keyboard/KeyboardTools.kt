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

/** Which tools the strip shows: none in a password field, while it has suggestions, Undo dictation, a
 * notice, the menu or a dictation to show instead, or with the lab off. Emoji needs the letters page,
 * where the keys' own emoji key is; Paste needs a clip, Clipboard Labs › Keyboard › Clipboard history, and Undo an
 * autocorrection still to revert. The arrows ask for nothing. The buttons come in [order], which Settings ›
 * Keyboard › Top row keeps; the field, the page, the clipboard and the editor are asked only once the lab is on
 * and the strip is free, so off, nothing but the setting is read. */
internal object KeyboardTools {
    fun tools(enabled: Boolean, busy: Boolean, secure: () -> Boolean, emoji: () -> Boolean,
              canUndo: () -> Boolean, clipboard: () -> Boolean, history: () -> Boolean,
              order: List<StripTool> = StripTool.entries.toList()): List<StripTool> {
        if (!enabled || busy || secure()) return emptyList()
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
     * otherwise offer: the lab is on and the field has no text before the cursor or after it. The
     * text after the cursor is read only once the lab is on and nothing comes before. */
    fun showsInEmptyField(enabled: Boolean, before: String, after: () -> String?): Boolean =
        enabled && before.isEmpty() && after().isNullOrEmpty()
}
