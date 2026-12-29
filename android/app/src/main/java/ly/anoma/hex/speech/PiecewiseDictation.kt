package ly.anoma.hex.speech

import kotlin.math.sqrt

/** How long one piece of a long recording runs, that the phone's model transcribes at a time. */
internal const val PIECE_MS = 30_000

/** The voiced test's threshold: the RMS a 40 ms block clears to count as voice (−48 dBFS), the same one
 * recording runs. */
internal const val VOICED_RMS = .004

/** The pieces a recording of [count] samples is transcribed in, from [voiced], its voiced 40 ms blocks'
 * sample positions: each piece about [PIECE_MS] long, cut at the latest pause of [SPEECH_GAP_MS] or more
 * that falls inside it — never mid-word — and at [PIECE_MS] itself where no pause comes. Nothing after
 * the last voiced block: trailing silence transcribes nowhere. */
internal fun speechPieces(count: Int, voiced: List<Int>, rate: Int = 16_000): List<IntRange> {
    val block = rate / 25
    val last = voiced.lastOrNull()?.let { it + block } ?: return emptyList()
    if (count <= 0) return emptyList()
    val piece = rate * PIECE_MS / 1000
    val pause = rate * SPEECH_GAP_MS / 1000
    val pieces = ArrayList<IntRange>()
    var start = 0
    while (start < minOf(count, last)) {
        val horizon = minOf(start + piece, count, last)
        var end = horizon
        // A full window cuts at the latest pause inside it — speech either side keeps its share of the
        // quiet; a short one (the recording's end) runs whole.
        if (horizon - start >= piece) for (i in 1 until voiced.size) {
            val middle = (voiced[i - 1] + block + voiced[i]) / 2
            if (voiced[i] - voiced[i - 1] - block >= pause && middle in (start + 1)..horizon) end = middle
        }
        pieces.add(start until end)
        start = end
    }
    return pieces
}

/** The pieces' texts as one dictation: a single space where two meet, none before a piece that begins
 * with a closing mark or its own whitespace, and a line of a piece's own kept as it breaks. */
internal fun joinedSpeech(texts: List<String>): String {
    val joined = StringBuilder()
    for (text in texts) {
        if (text.isEmpty()) continue
        when {
            joined.isEmpty() -> joined.append(text.trimStart())
            joined.last() == '\n' -> joined.append(text.trimStart(' ', '\t'))
            text[0] == '\n' -> joined.append(text)
            joined.last() == ' ' -> joined.append(text.trimStart())
            text[0].isWhitespace() -> joined.append(' ').append(text.trimStart())
            text[0] in ".,;:!?…)%\"'" -> joined.append(text)
            else -> joined.append(' ').append(text)
        }
    }
    return joined.toString().trim()
}

/** A long dictation for the phone's model: the recording in pieces of about [PIECE_MS], cut at its pauses
 * so no word is cut in half, decoded one after another into the one buffer they all share — the memory
 * stays what a piece takes, whatever the recording ran — and the texts joined with the spaces between
 * them. The network server is apart: the whole recording reaches it in one go, its read timeout already
 * running long with the audio's length. */
internal class PiecewiseDictation(private val model: Recognizer) : Recognizer {
    /** The pieces' shared buffer, kept for the next dictation: one piece's samples and the zeros that pad
     * a short one out, never a copy of the whole recording. */
    private var buffer: ShortArray? = null

    override fun prepare(options: SpeechOptions) = model.prepare(options)

    /** Live typing passes through: the session hears the whole recording as it comes, whatever pieces a decode of it takes. */
    override fun live(options: SpeechOptions, job: Long) = model.live(options, job)

    override fun decode(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): Heard {
        val pieces = speechPieces(count, voicedAt(pcm, count))
        if (pieces.size <= 1) return model.decode(pcm, count, options, job)
        val texts = ArrayList<String>(pieces.size)
        // The first piece's language choice (Labs › Automatic listens for the language) is the dictation's: every piece
        // after the first is formatted in it too, as the one it was written in.
        var spoken: DictationLanguage? = null
        var spokenSet = false
        for (piece in pieces) {
            val kept = piece.last + 1 - piece.first
            // The model hears at least 1.1 s (zeros after it, as a short recording pads itself).
            val padded = maxOf(kept, 16_000 + 16_000 / 10)
            val reuse = buffer?.takeIf { it.size >= padded } ?: ShortArray(padded).also { buffer = it }
            pcm.copyInto(reuse, 0, piece.first, piece.last + 1)
            reuse.fill(0, kept, padded)
            val heard = model.decode(reuse, padded, options, job)
            // A failure that said why (the model's files missing, say) stops the pieces.
            val text = heard.text ?: return heard
            if (!spokenSet) { spoken = heard.spoken; spokenSet = true }
            texts.add(text)
        }
        return Heard(joinedSpeech(texts), spoken = spoken)
    }

    override fun abort(job: Long) = model.abort(job)

    override fun timed(times: DictationTimes, options: SpeechOptions) = model.timed(times, options)

    /** The voiced 40 ms blocks' sample positions, the test recording itself runs. */
    private fun voicedAt(pcm: ShortArray, count: Int): List<Int> {
        val block = 16_000 / 25
        val voiced = ArrayList<Int>()
        var at = 0
        while (at + block <= count) {
            var energy = 0.0
            for (i in at until at + block) energy += pcm[i].toDouble() * pcm[i]
            if (sqrt(energy / block) / 32768.0 > VOICED_RMS) voiced.add(at)
            at += block
        }
        return voiced
    }
}
