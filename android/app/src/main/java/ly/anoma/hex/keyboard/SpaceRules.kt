package ly.anoma.hex.keyboard

/** Where spaces go, as Gboard puts them (black box, Pixel 8 emulator, API 36), and iPhone Hex where
 * Gboard differs for the worse. */
internal object SpaceRules {
    /** Two spaces this close together after a word become ". " (Gboard: 0.87 s did, 1.07 s didn't). */
    const val DOUBLE_SPACE_MS = 950L

    /** Which marks the space bar carries: the swipe's arrows flanking the language name and the hold's
     * mic at the corner. The name stays on every bar; the arrows flank it while the bar has the middle
     * for them; the mic outlives the arrows, for it sits in the bar's corner and takes none of the name's
     * room — a three-cell bar beside the language key keeps it, and it leaves only on the narrow bars of a
     * half keyboard. [width] 0 is a bar not laid out yet, which carries them all until it settles. */
    data class Marks(val arrows: Boolean, val mic: Boolean)

    /** A bar this wide still carries the mic (a three-cell bar beside the language key is about this). */
    const val MIC_MIN = 96f

    /** A bar this wide still carries the arrows flanking the language name. */
    const val ARROWS_MIN = 112f

    fun marks(width: Int, holdDictates: Boolean, swipeLanguage: Boolean, density: Float = 1f): Marks {
        val wide = width <= 0 || width >= MIC_MIN * density
        val middle = width <= 0 || width >= ARROWS_MIN * density
        return Marks(arrows = swipeLanguage && middle, mic = holdDictates && wide)
    }


    /** Marks that take the space a picked suggestion typed ("Hello" picked, then "," gives "Hello,"). */
    const val CLAUSE_MARKS = ",.!?;:)"

    /** What goes against the word before rather than after a space a pick held (iPhone Hex's joiners).
     * The closing typographic quote and apostrophe (Labs › Keyboard › Smart quotes) join as their
     * straight forms do; the opening forms never do, so a long-pressed “ keeps the space before it. */
    const val JOINERS = ",.!?;:)]}'-/\"»…’”"

    /** Whether [mark], typed right after a picked suggestion's space, takes that space: a clause mark anywhere, and
     * in a URL field any joiner too ("github" picked, then "." or "/" gives "github." or "github/"). */
    fun takesPickedSpace(mark: Char, url: Boolean) = mark in CLAUSE_MARKS || (url && mark in JOINERS)

    /** Whether ". " may replace the space that ends [before]: it follows a letter or a digit. */
    fun periodFits(before: String) = before.length >= 2 && before.last() == ' ' &&
        before[before.length - 2].let { it.isLetterOrDigit() }

    /** Whether the text after the cursor already separates the word before it from what follows: a
     * space (not a line break) or a closing mark. A picked word then holds its space (iPhone Hex
     * #2214): Gboard steps over the space instead, and a word typed next joins the one after it. */
    fun separates(after: String?): Boolean {
        val first = after?.firstOrNull() ?: return false
        if (first.isWhitespace()) return first != '\n'
        return first in ".,!?;:)]}\"'»…’”"
    }
}
