package ly.anoma.hex.speech

/** Labs › Signature: the one line added to the end of a keyboard dictation before it goes in. */
internal object Signature {
    /** The default Hex has always written, until the Russian edition gave it its own: kept so a signature left
     * at that old default moves to the new one, while anything of a person's own stays as it is. */
    const val OLD_DEFAULT_TEXT = "Sent from Hex"

    /** The longest signature a person may save, in characters. */
    const val MAX_CHARS = 200

    /** Why a saved signature is refused, if it is. Empty is allowed and appends nothing. */
    enum class Problem { Line, Length }

    /** The text with [signature] on its own line at the end, or null when there is nothing to append: the lab
     * is off, the text is empty after trimming, the signature is empty after trimming, or the text already ends
     * with it on a line of its own. The saved signature is trimmed, so its own edges never add blank lines. */
    fun append(text: String, signature: String, enabled: Boolean, sameLine: Boolean = false): String? {
        if (!enabled || text.isBlank()) return null
        val line = signature.trim()
        if (line.isEmpty() || alreadySigned(text.trim(), line, sameLine)) return null
        return if (sameLine) "$text $line" else "$text\n$line"
    }

    /** Whether the text already carries the signature where the lab would put it: it is only the signature; the
     * signature follows a line break with nothing but spaces or tabs in between; or, on the same line, it follows
     * a space. A signature that merely ends a line of prose, such as "Hex" in "I love Hex", does not make the line
     * signed on its own line, though it does read as signed at the end of the same line. */
    private fun alreadySigned(text: String, signature: String, sameLine: Boolean): Boolean {
        if (text == signature) return true
        if (!text.endsWith(signature)) return false
        val before = text.dropLast(signature.length)
        val end = before.trimEnd(' ', '\t').lastOrNull()
        val lineBreak = end == '\n' || end == '\r'
        if (!sameLine) return lineBreak
        return before.endsWith(' ') || before.endsWith('\t') || lineBreak
    }

    /** The signature a person's edits kept, read against [fresh], the default in the interface's own words:
     * [fresh] where none was kept, and where the old default was kept — anything of one's own stays. */
    fun carried(saved: String?, fresh: String): String =
        if (saved == null || saved == OLD_DEFAULT_TEXT) fresh else saved

    /** Why a saved signature is refused, if it is: it is one line of at most [MAX_CHARS] characters. */
    fun textProblem(text: String): Problem? {
        val trimmed = text.trim()
        if (trimmed.any { Character.isISOControl(it) || it == '\u2028' || it == '\u2029' }) return Problem.Line
        if (trimmed.codePointCount(0, trimmed.length) > MAX_CHARS) return Problem.Length
        return null
    }
}
