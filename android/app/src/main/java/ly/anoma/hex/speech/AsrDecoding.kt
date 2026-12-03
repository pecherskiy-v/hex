package ly.anoma.hex.speech

/** The pure parts of the onnx-asr ports (vocabularies, CTC collapsing, TDT greedy decoding and token-to-text), with
 * no Android or onnxruntime dependency, so they unit-test as they are. They follow the Python package onnx-asr
 * (onnx_asr/asr.py) exactly; where a behaviour looks odd (a space rule, a kept state) the Python code does it too,
 * and the models were converted for that code. */
internal class AsrVocab(text: String) {
    /** Token per id, SentencePiece's ▁ already turned into a space. */
    val tokens: List<String>
    /** The id onnx-asr treats as the blank ([for a transducer] the no-token a step emits): "<blk>" in these vocabularies. */
    val blank: Int

    init {
        val lines = text.split('\n').map { it.trimEnd('\r') }.filter { it.isNotEmpty() }
        val parsed = arrayOfNulls<String?>(lines.size)
        var blank = -1
        for (line in lines) {
            val id = line.substringAfterLast(' ').toIntOrNull() ?: continue
            val token = line.removeSuffix(" $id").replace('▁', ' ')
            if (id in parsed.indices) parsed[id] = token
            if (token == "<blk>") blank = id
        }
        tokens = parsed.map { it ?: "" }
        require(blank >= 0) { "no <blk> in vocabulary" }
        this.blank = blank
    }
}

/** onnx-asr's rule that joins decoded tokens into text (_AsrWithDecoding.DECODE_SPACE_PATTERN): a whitespace run
 * collapses to one space, a leading one goes, and one before a non-word character (punctuation) does too. A word
 * character is named as Unicode letters, digits and underscore, because Android's java.util.regex has no
 * Pattern.UNICODE_CHARACTER_CLASS — it throws "Unsupported flags: 256", which is what made every decode die on a
 * phone while the same code passed its JVM tests. Without those classes Java's \b knows no Cyrillic letter, and a
 * Russian space before a word would be taken for one before punctuation. */
private val decodeSpace = Regex("\\A\\s|\\s(?![\\p{L}\\p{N}_])|(\\s)(?=[\\p{L}\\p{N}_])")

internal fun asrText(tokens: List<String>): String =
    decodeSpace.replace(tokens.joinToString("")) { match -> if (match.groups[1] != null) " " else "" }

internal fun asrText(vocab: AsrVocab, ids: IntArray): String {
    val tokens = ArrayList<String>(ids.size)
    for (id in ids) tokens.add(vocab.tokens[id])
    return asrText(tokens)
}

/** CTC greedy collapsing (_AsrWithCtcDecoding._decoding): [logits] holds [rows] frames of [size] scores row-major;
 * each frame's best token, with blanks out and repeats collapsed (a repeat across a blank is kept, as in NumPy's
 * diff-with-blank-prepend). Returns the token ids. */
internal fun ctcTokens(logits: FloatArray, rows: Int, size: Int, blank: Int): IntArray {
    require(logits.size >= rows * size) { "logits too small" }
    val best = IntArray(rows) { r -> argmax(logits, r * size, size) }
    val tokens = IntArray(rows)
    var count = 0
    for (r in 0 until rows) {
        val token = best[r]
        if (token == blank) continue
        if (r > 0 && token == best[r - 1]) continue
        tokens[count++] = token
    }
    return tokens.copyOf(count)
}

/** One TDT decoder_joint output: the best of the first [size] scores is the token, the best of the rest the duration
 * (in encoder frames) it stands for (NemoConformerTdt._decode). */
internal class TdtDecision(val token: Int, val duration: Int)

internal fun tdtDecision(logits: FloatArray, size: Int): TdtDecision =
    TdtDecision(argmax(logits, 0, size), argmax(logits, size, logits.size - size))

/** TDT greedy decoding (_AsrWithTransducerDecoding._decoding) over [frames] encoder frames, [decode] running the
 * decoder_joint for the frame it is given (its output's logits). A blank step leaves the decoder state as it was
 * (onnx-asr keeps the previous one); a token step takes the new state and may repeat while the duration stays 0, at
 * most [maxTokensPerStep] times before the frame passes anyway. Returns the token ids; [decode] may return early
 * (a non-local return, which is why this is inline) when the dictation is discarded. */
internal inline fun tdtGreedy(frames: Int, blank: Int, maxTokensPerStep: Int, size: Int, decode: (frame: Int) -> FloatArray): IntArray {
    val tokens = IntArray(frames * maxTokensPerStep + 1)
    var count = 0
    var t = 0
    var emitted = 0
    while (t < frames) {
        val decision = tdtDecision(decode(t), size)
        if (decision.token != blank) {
            tokens[count++] = decision.token
            emitted++
        }
        if (decision.duration > 0) { t += decision.duration; emitted = 0 }
        else if (decision.token == blank || emitted >= maxTokensPerStep) { t++; emitted = 0 }
    }
    return tokens.copyOf(count)
}

/** The best score's index among [size] values of [array] from [at]; ties go to the first, as NumPy's argmax. */
internal fun argmax(array: FloatArray, at: Int, size: Int): Int {
    var best = at
    for (i in at + 1 until at + size) if (array[i] > array[best]) best = i
    return best - at
}

/** The numbers an onnx-asr model's config.json names, with the defaults onnx-asr uses when it doesn't. */
internal class AsrConfig(text: String) {
    val featuresSize = number(text, "features_size") ?: 80
    val subsamplingFactor = number(text, "subsampling_factor") ?: 8
    val maxTokensPerStep = number(text, "max_tokens_per_step") ?: 10

    private fun number(text: String, name: String) =
        Regex("\"$name\"\\s*:\\s*(-?\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()
}
