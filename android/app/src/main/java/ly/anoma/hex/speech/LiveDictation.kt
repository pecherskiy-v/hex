package ly.anoma.hex.speech

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A dictation's words while it records (Settings › Dictation › Live typing): fed the recording in order on one thread
 * (MicCapture's live thread, never its recorder) and finished at its end. The recognizer that can show them makes one
 * per dictation ([Recognizer.live]); null from start to finish means nothing shows, and the dictation decodes as it
 * always did. */
internal interface LiveDictation {
    /** [count] more samples of the recording, in order, as the recorder read them after the start sound's zeroing: the
     * text to show now, or null when it didn't change. Null once [stop]ped. */
    fun push(pcm: ShortArray, count: Int): String?
    /** The recording ended after everything pushed: everything final. Null when the session failed or shows nothing —
     * the dictation then decodes whole, as with no live text. */
    fun finish(): LiveResult?
    /** No more audio matters (the person discarded the dictation): what is queued is skipped; the session is still
     * released by [finish] or [close]. */
    fun stop() {}
    /** Releases the session on the thread that fed it, when the dictation ended without a [finish]. */
    fun close() {}
}

/** A live session's final text: the model's words as it wrote them (raw, before formatting), where the speech they
 * cover lies in the recording (seconds, for [liveCovers]) and the decode's times for Diagnostics. */
internal class LiveResult(val text: String, val words: Int, val firstStart: Float?, val lastEnd: Float?, val spent: Spent?)

/** The live thread's answer for one dictation, which the transcription thread waits for once the recording ended. */
internal class LiveOutcome {
    private val done = CountDownLatch(1)
    private var answered = false
    @Volatile var result: LiveResult? = null
        private set
    /** The answer, once: a discard's "none" never overwrites a finish that already answered, nor the other way round, whichever
     * thread comes first. Until the first answer the transcription waits; the latch opens with it. */
    fun set(result: LiveResult?) {
        synchronized(done) {
            if (answered) return
            answered = true
            this.result = result
        }
        done.countDown()
    }
    /** The result once the live thread finished; null when the session failed or [seconds] passed with no answer. */
    fun await(seconds: Long = AWAIT_S): LiveResult? { done.await(seconds, TimeUnit.SECONDS); return result }
    companion object { const val AWAIT_S = 10L }
}

/** Voiced audio outside the live session's words that sends the dictation to a whole decode: this much of it (the
 * recording's own voiced test, [VOICED_RMS]) lying this far after the last word's end or before the first word's start
 * means words the session dropped (a sentence it never committed, a word clipped at the start). */
internal const val LIVE_EDGE_MS = 400
internal const val LIVE_VOICED_MS = 320

/** Whether the session's words cover the recording's speech: false when [voiced] (the voiced 40 ms blocks' sample
 * positions, [block] samples each) holds [LIVE_VOICED_MS] or more of voice more than [LIVE_EDGE_MS] after [lastEnd] or
 * before [firstStart], and when no word says where the speech is. Pure arithmetic, for the tests. */
internal fun liveCovers(firstStart: Float?, lastEnd: Float?, voiced: IntArray, block: Int = 16_000 / 25, rate: Int = 16_000): Boolean {
    if (firstStart == null || lastEnd == null || lastEnd < firstStart) return false
    val edge = rate * LIVE_EDGE_MS / 1000
    val need = rate * LIVE_VOICED_MS / 1000
    var before = 0L
    var after = 0L
    for (at in voiced) {
        if (at + block < firstStart * rate - edge) before += block
        if (at > lastEnd * rate + edge) after += block
    }
    return before < need && after < need
}

/** The live text on its way to the main thread: only the newest goes — a post already on its way is not queued behind,
 * it shows whatever is newest when it runs. Pure bookkeeping over a [post], for the tests. */
internal class LivePosts(private val post: (Runnable) -> Unit, private val show: (String) -> Unit) {
    @Volatile private var pending: String? = null
    @Volatile private var posting = false

    /** The text to show now; the main thread gets the newest of them. */
    fun offer(text: String) {
        pending = text
        if (posting) return
        posting = true
        post(Runnable {
            posting = false
            val text = pending ?: return@Runnable
            pending = null
            show(text)
        })
    }

    /** The dictation is over: a post still waiting shows nothing. */
    fun clear() { pending = null }
}
