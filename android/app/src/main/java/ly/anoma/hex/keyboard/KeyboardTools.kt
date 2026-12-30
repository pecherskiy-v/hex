package ly.anoma.hex.keyboard

import ly.anoma.hex.typing.TypingWord

/** A button the strip shows in its empty line (Labs › Keyboard › Keyboard tools), left to right.
 * [key] is its name as Settings › Keyboard › Top row keeps it. The four cursor arrows are kept as the two
 * pairs that screen shows them in — [ArrowsSide] lays ← and →, [ArrowsUpDown] ↑ and ↓ — and [Gap] is the
 * empty place: no button of its own, the stretch of the row between the buttons above it (its left end) and
 * those below (its right). */
internal enum class StripTool(val key: String) {
    Emoji("emoji"), Paste("paste"), Clipboard("clipboard"), Settings("settings"), Undo("undo"),
    ArrowsSide("arrowsSide"), ArrowsUpDown("arrowsUpDown"), Gap("gap"),
    /** Translator mode on or off (its bar shows above the strip while on); last, so older saves gain it at the end. */
    Translate("translate");

    /** How many buttons the tool lays in the strip's line. */
    val buttons get() = when (this) { ArrowsSide, ArrowsUpDown -> 2; Gap -> 0; else -> 1 }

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

/** Settings › Keyboard › Top row › Alignment: where the row's buttons sit in their line — left (what the
 * row always was), centred, or right. The empty place between them is the alignment itself when it shows:
 * it stretches to fill what's left, so the buttons then keep their left and right groups whatever this is. */
internal enum class TopRowAlign(val key: String) {
    Start("start"), Center("center"), End("end");

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Start }
}

/** Settings › Keyboard › Top row › Hex button: where the strip's Hex key sits — its usual place at the
 * strip's right end, the same end at the left for the other hand, exactly between the arrows ← and →, or
 * nowhere at all (dictation then starts from the space bar's hold or Enter's menu, as Settings notes). */
internal enum class HexKeyPlace(val key: String) {
    Right("right"), Left("left"), Between("between"), Hidden("hidden");

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Right }
}

/** What [TopRowTools.carried] read out of an older save: the row's order and its hidden buttons now. */
internal data class Carried(val order: List<StripTool>, val hidden: Set<StripTool>)

/** Settings › Keyboard › Top row: the strip's tool buttons, which of them show and in what order, kept
 * as their comma-separated names. The arrows and the empty place are hidden until shown; a saved list never
 * loses a button: names it doesn't know are dropped and ones missing from it are appended at the end. */
internal object TopRowTools {
    /** The buttons hidden until the person shows them: the cursor arrows and the empty place. */
    val hiddenByDefault: Set<StripTool> = setOf(StripTool.ArrowsSide, StripTool.ArrowsUpDown, StripTool.Gap)

    fun order(saved: String?): List<StripTool> {
        val known = saved?.split(',')?.mapNotNull(StripTool::of)?.distinct() ?: emptyList()
        return known + StripTool.entries.filter { it !in known }
    }

    fun hidden(saved: String?): Set<StripTool> =
        saved?.split(',')?.mapNotNull(StripTool::of)?.toSet() ?: hiddenByDefault

    /** The saved form of [tools], in the order they are given. */
    fun kept(tools: Iterable<StripTool>) = tools.joinToString(",") { it.key }

    /** [order] with [from] and [to] traded places: what a drag passing one row does. Either missing, or
     * one and the same, changes nothing. */
    fun moved(order: List<StripTool>, from: StripTool, to: StripTool): List<StripTool> {
        if (from == to || from !in order || to !in order) return order
        return order.toMutableList().also { list ->
            val fromAt = list.indexOf(from)
            val toAt = list.indexOf(to)
            list[fromAt] = to; list[toAt] = from
        }
    }

    /** An older install's save, carried into what the row is now: its four arrow buttons became the two
     * pairs — a pair taking the place of its first button, shown when either of its buttons was — and its
     * Alignment became the empty place, Right the place at the row's head (everything after it at its right
     * end), Left the place at its end. Null where the save names nothing of the row's old kind. */
    fun carried(order: String?, hidden: String?, right: Boolean?): Carried? {
        val names = order.orEmpty().split(',').map(String::trim)
        val kept = hidden?.split(',')?.map(String::trim)?.toSet()
        if (names.none { it in ARROWS } && kept.orEmpty().none { it in ARROWS } && right == null) return null
        val row = ArrayList<StripTool>()
        names.forEach { name -> when (name) {
            "left", "right" -> if (StripTool.ArrowsSide !in row) row.add(StripTool.ArrowsSide)
            "up", "down" -> if (StripTool.ArrowsUpDown !in row) row.add(StripTool.ArrowsUpDown)
            else -> StripTool.of(name)?.takeIf { it != StripTool.Gap && it !in row }?.let(row::add)
        } }
        StripTool.entries.forEach { if (it != StripTool.Gap && it !in row) row.add(it) }
        if (right == true) row.add(0, StripTool.Gap) else row.add(StripTool.Gap)
        // The old default hid all four arrows; a pair hides now only where both of its buttons did, or its
        // own name already says so. The empty place hides until Alignment's Right asked for it.
        val wasHidden = kept ?: ARROWS.toSet()
        return Carried(row, buildSet {
            kept?.let { saved -> StripTool.entries.forEach { if (it.key in saved) add(it) } }
            if ("left" in wasHidden && "right" in wasHidden) add(StripTool.ArrowsSide)
            if ("up" in wasHidden && "down" in wasHidden) add(StripTool.ArrowsUpDown)
            if (right == null) add(StripTool.Gap)
        })
    }

    /** The names the four arrow buttons were kept as, before they became the two pairs. */
    private val ARROWS = setOf("left", "right", "up", "down")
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

/** Which tools the strip shows: none with Keyboard tools off ([enabled], the master switch of Settings › Keyboard ›
 * Top row), in a password field, while its own line has suggestions (one line only: with their own, [busy] leaves
 * them out), Undo dictation, a
 * notice, the menu or a dictation to show instead. Emoji needs the letters page, where the keys' own
 * emoji key is; Paste needs a clip, Clipboard Labs › Keyboard › Clipboard history, and Undo an
 * autocorrection still to revert. The arrows ask for nothing. The buttons come in [order], which Settings ›
 * Keyboard › Top row keeps; the field, the page, the clipboard and the editor are asked only once the
 * strip is free. */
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
     * otherwise offer: the field has no text before the cursor or after it (Top row's buttons
     * always show, no lab of their own). The text after the cursor is read only once nothing comes before. */
    fun showsInEmptyField(before: String, after: () -> String?): Boolean =
        before.isEmpty() && after().isNullOrEmpty()

    /** Whether the line after a sentence's end (". ", "! ", "? " or a new line, quotes and brackets allowed before the
     * space) goes to the tools instead of sentence starters (Labs › Keyboard › Keyboard tools between words, #3235).
     * [enabled] is that lab, on; an empty field is [showsInEmptyField]'s, with no lab of its own. */
    fun showsAfterSentence(enabled: Boolean, before: String): Boolean =
        enabled && before.isNotEmpty() && TypingWord.startsSentence(before)

    /** Whether the next words give way to the tools: an empty field's with Keyboard tools on ([tools]), a sentence's end
     * with Keyboard tools between words on ([between]) — only while the suggestions and the tools share the strip's one
     * line. With the suggestions on their own ([ownLine]) they never do: the next words show above, the tools keep
     * their line, whatever the field holds. The text after the cursor is read only for an empty field. */
    fun nextWordsYield(ownLine: Boolean, tools: Boolean, between: Boolean, before: String, after: () -> String?): Boolean =
        !ownLine && ((tools && showsInEmptyField(before, after)) || showsAfterSentence(between, before))
}

/** Settings › Keyboard › Top row › Suggestions on their own line: whether the strip is built able to put a line above its
 * own for the word suggestions. [setting] is that choice; [tools] Keyboard tools on, for the line is what keeps its buttons
 * in sight while a word is typed, so with them off there is nothing it is for; [words] Word suggestions on in a field
 * that may show them ([WordSuggestions.allowed]). Never turned ([landscape]), whose screen is short enough already, nor
 * in the strip without keys ([compact]), which has the one line. Decided as a field starts or a setting changes, never
 * while a word is typed; whether the line is up at any moment is then the strip's own, by whether it has anything to
 * show there ([StripView]). */
internal fun suggestionsOwnLine(setting: Boolean, tools: Boolean, words: Boolean, landscape: Boolean, compact: Boolean): Boolean =
    setting && tools && words && !landscape && !compact
