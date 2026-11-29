package ly.anoma.hex.speech

/** The models' <unk> token, where the vocabulary had no word for what was said. A pair of them standing
 * around a word or a phrase reads as a name worth quoting — «Ночь» where the words around are Cyrillic,
 * “Night” otherwise — and one that stands alone or closes nothing goes away, the words around it keeping
 * single spaces. Runs on the raw transcript, whatever wrote it: the phone's model or the network server. */
internal object UnknownTokens {
    /** The token as the vocabularies write it. */
    const val TOKEN = "<unk>"

    /** [raw] with its <unk> tokens read as quotes, line by line: each pair around what sits between them
     * in their order, an odd last one dropped, nothing but the quoted words inside the quotes. */
    fun quotes(raw: String): String {
        if (!raw.contains(TOKEN)) return raw
        return raw.split('\n').joinToString("\n") { line -> quoted(line, if (line.any(::cyrillic)) "«" to "»" else "“" to "”") }
    }

    private fun quoted(line: String, marks: Pair<String, String>): String {
        val (open, close) = marks
        // An odd count leaves the last one dropped before the pairs are read.
        var rest = line
        if (line.split(TOKEN).size % 2 == 0) {
            val last = line.lastIndexOf(TOKEN)
            rest = line.removeRange(last, last + TOKEN.length)
        }
        // The pairs as they come: the first opens, the next closes.
        val text = StringBuilder()
        var opening = true
        for ((index, part) in rest.split(TOKEN).withIndex()) {
            if (index > 0) { text.append(if (opening) open else close); opening = !opening }
            text.append(part)
        }
        // Nothing between a quote and what it quotes, and single spaces around the whole.
        return text.toString().replace("$open ", open).replace(" $close", close)
            .replace(" {2,}".toRegex(), " ").trim()
    }

    private fun cyrillic(c: Char) = c in 'Ѐ'..'ӿ'
}
