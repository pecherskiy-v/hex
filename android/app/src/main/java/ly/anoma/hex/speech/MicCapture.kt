package ly.anoma.hex.speech

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow

internal enum class SpeechPhase { Idle, Opening, Listening, Transcribing }

private const val LOG_TAG = "HexSpeech"

/** Audio the recognizer hears before the first voiced 40 ms block and after the last. A word's soft edges (an
 * initial "h" or "f", a final "s" or "t", a quiet speaker's last syllable) can sit under the voiced test's
 * −48 dBFS for a few hundred milliseconds. The 40 benchmark clips and 15 long ones kept the same text with
 * 0.3, 0.4 and 0.5 s after the speech; the longer end costs nothing measurable, so it gets 0.5 s. */
internal const val SPEECH_LEAD_MS = 300
internal const val SPEECH_TAIL_MS = 500

/** The part of a recording the recognizer transcribes: from [SPEECH_LEAD_MS] before the speech ([first], -1 for
 * none: all of it) to [SPEECH_TAIL_MS] after it ([last], where it ends), within the [count] samples recorded
 * ([SpeechEdges]). Quiet around the speech only slows the model (3 s of speech in a 60 s recording took 8.5× as
 * long) and invites stray words ("you", a repeated sentence); pauses between words stay. */
internal fun speechSpan(first: Int, last: Int, count: Int, rate: Int = 16_000): IntRange =
    if (first < 0) 0 until count
    else maxOf(0, first - rate * SPEECH_LEAD_MS / 1000) until minOf(count, last + rate * SPEECH_TAIL_MS / 1000)

/** Voiced 40 ms blocks less than SPEECH_GAP_MS apart form a stretch, which is speech once it holds SPEECH_MIN_MS of
 * voice. A click, a knock or the tap on ✓ (one or two loud blocks) away from the speech never is, so it doesn't stretch
 * what the model hears; any word is longer. */
internal const val SPEECH_GAP_MS = 300
internal const val SPEECH_MIN_MS = 120

/** Where speech starts ([first], -1 for none yet) and ends ([last]) in a recording, fed its blocks in order. */
internal class SpeechEdges(private val rate: Int = 16_000) {
    var first = -1
        private set
    var last = 0
        private set
    private var start = -1
    private var end = 0
    private var voice = 0
    fun block(at: Int, n: Int, voiced: Boolean) {
        if (!voiced) return
        if (start < 0 || at - end > rate * SPEECH_GAP_MS / 1000) { start = at; voice = 0 }
        voice += n; end = at + n
        if (voice >= rate * SPEECH_MIN_MS / 1000) { if (first < 0) first = start; last = end }
    }
}

/** Labs › Dictation › Speech recognizer for apps: a recording nobody stops with ✓ ends by itself [quietMs] after
 * the speech ([SpeechEdges]) ends, or [waitMs] in when no speech came by then. */
internal class SpeechEnd(private val quietMs: Int, private val waitMs: Int, private val rate: Int = 16_000) {
    /** Whether a recording [count] samples long, its speech where [edges] puts it, has ended. */
    fun reached(edges: SpeechEdges, count: Int) =
        if (edges.first < 0) count >= rate.toLong() * waitMs / 1000
        else count - edges.last >= rate.toLong() * quietMs / 1000
}

/** A microphone's own noise never reads exactly 0, so this long a run of nothing but zero samples, before any other,
 * means the phone muted the capture (Samsung's Modes and Routines when Hex isn't allowed, Android's microphone access
 * switch): the recorder starts and reports recording, but every buffer is silence. */
internal const val SILENCED_MS = 1000

/** Said instead of "No speech heard" when [Silenced] ends a dictation. */
internal const val MIC_MUTED_NOTE = "The phone muted the microphone"

/** Whether a recording has so far read only exact zeros for [SILENCED_MS], fed its samples in order (leaving out the
 * head Labs › Dictation sounds zeroes itself). Once one sample isn't 0 it never is. */
internal class Silenced(private val rate: Int = 16_000) {
    private var zeros = 0
    private var live = false
    fun block(pcm: ShortArray, from: Int, to: Int): Boolean {
        if (live) return false
        for (i in from until to) if (pcm[i].toInt() != 0) { live = true; return false }
        zeros += to - from
        return zeros >= rate * SILENCED_MS / 1000
    }
}

/** Names a dictation's decode to its recognizer, in this process (Home and the keyboard share the model). */
private val jobs = AtomicLong()

/** Where a dictation was made, for Labs › Diagnostics' last dictation. */
internal enum class DictationPlace { Keyboard, Home, QuickSettings, Bubble, SpeechRequest, Recognizer }

/** The speech model when ✓ was tapped: loaded before the dictation, loaded while the person spoke, still loading
 * (ready [DictationTimes.modelReadyMs] after ✓), loaded by the decode itself after ✓, or not known. */
internal enum class ModelAtTick { Loaded, LoadedWhileSpeaking, Loading, LoadedAfter, Unknown }

/** [ModelAtTick] from the times (System.nanoTime) of ✓ ([tick]) and of the model's load ahead of the dictation
 * ([prepared], 0 when it never finished), whether that load read the model ([prepareLoaded]), and whether the
 * decode had to load it ([decodeLoaded]). */
internal fun modelAtTick(tick: Long, prepared: Long, prepareLoaded: Boolean, decodeLoaded: Boolean) = when {
    decodeLoaded -> ModelAtTick.LoadedAfter
    prepared == 0L -> ModelAtTick.Unknown
    prepareLoaded && tick != 0L && prepared > tick -> ModelAtTick.Loading
    prepareLoaded -> ModelAtTick.LoadedWhileSpeaking
    else -> ModelAtTick.Loaded
}

/** The last dictation that reached a recognizer, for Labs › Diagnostics: durations only, never what was said or typed.
 * Times are ms after ✓ (after recording stopped when it stopped at its limit, [tick] false); [insertedMs] is null
 * when no text went in. [cpuMs] is the process's processor time during the decode (-1: unreadable), [timings] are
 * whisper.cpp's (Whisper.timings; null when Whisper didn't run, as the other models give no split), [ran] the model
 * that wrote the text, [threads] the threads it ran on (0: not known) and [choice] the language Labs › Automatic
 * listens for the language chose (null with the lab off). [live]: the text came from the live session while the
 * recording ran, not from a decode after it. */
internal class DictationTimes(val place: DictationPlace, val recordedMs: Long, val keptMs: Long, val model: ModelAtTick,
                              val modelReadyMs: Long, val tick: Boolean, val stoppedMs: Long, val decodeStartedMs: Long,
                              val decodeEndedMs: Long, val insertedMs: Long?, val cpuMs: Long, val timings: LongArray?,
                              val ran: RanOn = RanOn.Fluid, val threads: Int = 0, val choice: LanguageChoice? = null,
                              /** The text came from the live session's words while the recording ran (Settings › Dictation ›
                               * Live typing), not from a decode of the whole recording; the decode's times are its finish's. */
                              val live: Boolean = false)

/** Held in memory only, so it goes when Hex's process ends; Home and the keyboard share the process. */
internal val lastDictation = MutableStateFlow<DictationTimes?>(null)

// The IME calls start/finish/cancel on the main thread. One worker records, another transcribes,
// so a dictation can start while the one before is still transcribing (as desktop Hex queues
// them); results are inserted in the order they were spoken. Every posted result belongs to its
// original ticket, including failures.
internal class MicCapture(
    /** Reads Labs › Dictation sounds at each start. */
    private val context: Context,
    private val recognizer: Recognizer,
    private val place: DictationPlace,
    private val update: (SpeechPhase, String?) -> Unit,
    private val meter: (Float) -> Unit,
    /** The text, what was heard, the options it was written with and the field number [start] was given. */
    private val insert: (String, String, SpeechOptions, Int) -> Unit,
    /** Speech began in a recording started with a [SpeechEnd] (Labs › Dictation › Speech recognizer for apps). */
    private val speaking: () -> Unit = {},
    /** Settings › Dictation › Live typing (the keyboard only): read as each dictation starts, so the switch applies to
     * the next one; on, the recognizer's live session hears the recording as it comes ([Recognizer.live]) and its words
     * reach [liveText]; its final goes through [insertLive]. Null anywhere: exactly the dictation it always was. */
    private val liveTyping: (() -> Boolean)? = null,
    /** The dictation [job]'s words so far, spoken in field [field] ([DictationField]'s number, as [insert] gets it),
     * on the main thread; null: it shows none from now on (✕, a failure, no speech, the field going away, or its final
     * going in through [insertLive]). */
    private val liveText: ((Long, Int, String?) -> Unit)? = null,
    /** The final of a dictation that showed its words: as [insert], by its job number — the keyboard replaces the
     * composing text with it. Null: [insert] takes it, as for any other dictation. */
    private val insertLive: ((Long, String, String, SpeechOptions, Int) -> Unit)? = null,
    /** Whether the recording really comes from a headset — a Bluetooth, USB or wired one, as AudioRecord's own route
     * says and says again whenever it changes — or from the phone's microphone: on the main thread, for the keyboard's
     * recording bar to show its mark. Null where nothing shows it. */
    private val headset: ((Boolean) -> Unit)? = null,
) {
    /** One dictation from ✓ to its text going in. Internal for the tests, which walk one through its live session's finish
     * and its text's way in ([LiveTicketTest]) without a microphone. */
    internal class Ticket(val options: SpeechOptions, val field: Int, val end: SpeechEnd?, val audio: Context?,
                          /** How its live text reaches the main thread and the field. */
                          post: (Runnable) -> Unit, show: (Long, Int, String) -> Unit) {
        val job = jobs.incrementAndGet()
        @Volatile var finish = false
        @Volatile var cancelled = false
        /** The keyboard's field went away: its notes aren't shown in the next one. */
        var left = false
        var done = false
        var note: String? = null
        var text: String? = null
        /** What the model heard, before formatting: Labs › Learn from my fixes follows the raw words. */
        var heard: String? = null
        /** [options] in the language Labs › Automatic listens for the language chose for it, once decoded. */
        var written: SpeechOptions? = null
        // Labs › Diagnostics' last dictation: System.nanoTime of each step (0: not reached) and sample counts.
        @Volatile var tickAt = 0L
        var preparedAt = 0L
        var prepareLoaded = false
        var stoppedAt = 0L
        var recorded = 0
        var kept = 0
        var spent: Spent? = null
        // Labs › Dictation sounds, as it was when the dictation started: whether it plays them, the start sound's length
        // plus START_GUARD_EXTRA_MS, whether the start sound is still to play or be dropped, when the zeroed head of the
        // recording ends (uptime ms: when the start sound played plus that guard; 0: nothing to zero), whether the start
        // sound played, when the stop sound played (uptime ms, 0: not) and whether the dictation failed (the error sound).
        var sounds = false
        var guardMs = 0L
        @Volatile var startPending = false
        @Volatile var muteEndsAt = 0L
        @Volatile var startSounded = false
        var stopSoundAt = 0L
        var failed = false
        /** Live typing: the session hearing the recording as it comes (on the live thread; null once it is over, and
         * [liveWanted] says whether one was ever made — the session is gone by the time the text goes in, so that is what
         * [land] reads), its words on their way to the main thread, and its answer for the transcription once it finished —
         * or null, once the dictation was discarded first. */
        @Volatile var live: LiveDictation? = null
        @Volatile var liveWanted = false
        val liveOutcome = LiveOutcome()
        val livePosts = LivePosts(post) { text -> show(job, field, text) }
        /** The voiced 40 ms blocks' sample positions, for the coverage rule at the stop; whether the live words were used. */
        var voiced: IntArray = IntArray(0)
        var liveUsed = false

        /** The live thread's work at the stop: everything pushed is final now, the session is released, and the transcription
         * thread, which waits on [liveOutcome], gets its answer. [live] is gone after this; [liveWanted] stays and says at the
         * stop that the dictation once had a session. */
        fun finishLive(feed: LiveDictation) {
            val result = try { feed.finish() } catch (t: Throwable) { Log.w(LOG_TAG, "live typing failed: ${t.javaClass.simpleName}"); null }
            live = null
            liveOutcome.set(result)
        }

        /** The dictation's raw text: the live session's words when they cover the recording (Settings › Dictation › Live
         * typing) — finished now on the live thread, after every block it was given — else the recognizer's decode of the whole
         * recording. Either way the same formatting follows, and a session that failed, wrote nothing or left speech outside
         * its words (a sentence it never committed, [liveCovers]) sends the recording to the decode as if nothing showed. The
         * HexSpeech log says which, with numbers only. [spent] is the decode's times either way: the finish's, for the session. */
        fun rawText(recognizer: Recognizer, pcm: ShortArray, count: Int): Heard {
            val result = if (liveWanted) liveOutcome.await() else null
            val covers = liveCovers(result?.firstStart, result?.lastEnd, voiced, 16_000 / 25)
            // The session's words are the text when they cover the recording's speech.
            val session = result?.takeIf { it.text.isNotBlank() && covers }
            liveUsed = session != null
            // Which way the text came, with numbers only — never the words: the path, the audio, the words' count and span.
            if (liveWanted) Log.i(LOG_TAG, "live typing: ${if (result == null) "no session text, decoded whole" else if (session != null) "session text" else "session text uncovered, decoded whole"}; " +
                "$count samples, ${voiced.size} voiced blocks, ${result?.words ?: 0} words" +
                (result?.let { r -> " from ${r.firstStart} to ${r.lastEnd} s" } ?: ""))
            if (session != null) { spent = session.spent; return Heard(session.text) }
            val decoded = recognizer.decode(pcm, count, options, job)
            spent = recognizer.spent(job)
            return decoded
        }

        /** The dictation's text goes in, as [complete] left it ([text], what the model [heard], the [written] options or the
         * dictation's own): through [insertLive] with the job number when the dictation once had a live session and the
         * keyboard takes it that way — it replaces the composing text with the final, or puts the final in as today where
         * none shows — else through [insert], as any dictation's. [liveWanted], not [live]: the session finished on the live
         * thread before the transcription read its answer, so [live] is null for exactly the dictation whose words show, and a
         * final that went in as any dictation's has the keyboard take it for an earlier dictation's: the words would show
         * again after the final, only for the end that follows to take them away. */
        fun land(insert: (String, String, SpeechOptions, Int) -> Unit, insertLive: ((Long, String, String, SpeechOptions, Int) -> Unit)?) {
            val text = text ?: return
            val raw = heard ?: text
            val writtenIn = written ?: options
            if (liveWanted && insertLive != null) insertLive(job, text, raw, writtenIn, field) else insert(text, raw, writtenIn, field)
        }
    }
    private val main = Handler(Looper.getMainLooper())
    private val recorder = Executors.newSingleThreadExecutor { Thread(it, "Hex dictation") }
    private val transcriber = Executors.newSingleThreadExecutor { Thread(it, "Hex transcription") }
    /** Live typing's own thread: the recorder hands it each block it reads and never waits for it, and an earlier
     * dictation's decode on the transcription thread holds nothing back from it. */
    private val liveThread = Executors.newSingleThreadExecutor { Thread(it, "Hex live typing") }
    /** The dictation holding the microphone. */
    private var active: Ticket? = null
    /** Dictations that stopped recording, oldest first, until their text is inserted. */
    private val queue = ArrayDeque<Ticket>()
    /** The dictation the recognizer is decoding, so discarding it stops the decode. */
    @Volatile private var decoding: Ticket? = null
    var phase = SpeechPhase.Idle
        private set
    /** Whether a new dictation can start: nothing holds the microphone. */
    val canStart get() = active == null

    /** [field]: the keyboard's number for the field it is spoken in, handed back with the text. [end]: the recording
     * also stops by itself once the speech ends (null: only ✓ or the recording limit ends it). [audio]: the context the
     * microphone is opened with, so Android counts it for the app that asked (null: Hex's own). */
    fun start(options: SpeechOptions, field: Int = 0, end: SpeechEnd? = null, audio: Context? = null) {
        if (active != null) return
        val ticket = Ticket(options, field, end, audio, { main.post(it) }) { job, spokenIn, text -> liveText?.invoke(job, spokenIn, text) }
        DictationSounds.prepare(context)?.let { ticket.sounds = true; ticket.guardMs = it; ticket.startPending = true }
        // Live typing: decided here, for this dictation (the recognizer's answer is cheap and loads nothing); the session
        // loads the model and hears the first block on the live thread.
        if (liveTyping?.invoke() == true && liveText != null) ticket.live = recognizer.live(options, ticket.job)
        ticket.liveWanted = ticket.live != null
        active = ticket
        publish(SpeechPhase.Opening)
        // The model loads while the person speaks, not after they let go.
        transcriber.execute {
            try {
                if (!ticket.cancelled) { ticket.prepareLoaded = recognizer.prepare(ticket.options); ticket.preparedAt = System.nanoTime() }
            } catch (_: Throwable) {}
        }
        recorder.execute {
            try {
                record(ticket)
            } catch (_: SecurityException) {
                complete(ticket, "Allow the microphone in Hex", failed = true)
            } catch (_: Exception) {
                complete(ticket, "Microphone unavailable. Try again.", failed = true)
            }
        }
    }

    /** ✓, a hold's release, or the keyboard hiding with its field still there: the microphone stops now and what
     * was heard is transcribed. */
    fun finish() {
        val ticket = active ?: return
        if (ticket.tickAt == 0L) ticket.tickAt = System.nanoTime()
        ticket.finish = true
        publish(SpeechPhase.Transcribing)
    }

    /** The ✕: discards the dictation recording now, else the ones still transcribing. Earlier
     * dictations still arrive when a later one is discarded while it records. */
    fun cancelLatest() {
        val ticket = active
        if (ticket != null) {
            // Like the stop sound, only once the start sound has played.
            if (ticket.sounds && ticket.startSounded) DictationSounds.play(SoundCue.Cancel)
            ticket.cancelled = true
            active = null
            endLive(ticket)
            publish(current())
        } else cancel(sound = true)
    }

    /** The keyboard's field went away: a recording stops as with ✓ and is still transcribed, and nothing of it is shown
     * in the next field; [insert] gets each text with its old field number, so the keyboard keeps it rather than type it. */
    fun leave() {
        queue.forEach { it.left = true }
        // Its live text is over too: none of this dictation shows in the next field.
        active?.let { it.left = true; endLive(it); finish() }
    }

    /** Nothing recording or transcribing goes in: Next keyboard, Home or the Quick Settings sheet closing. A decode in progress stops too, or the next dictation's load and decode would wait for it. */
    fun cancel(sound: Boolean = false) {
        // Labs › Dictation sounds: the cancel sound only when the person discards a dictation (✕, Cancel, Home's pages)
        // and something was discarded; Hex closing, the screen going off or a field going away discard silently.
        // A recording counts once its start sound played, like the stop sound; a transcribing one already sounded both.
        val discarded = active?.takeIf { it.startSounded } ?: queue.firstOrNull()
        if (sound && discarded?.sounds == true) DictationSounds.play(SoundCue.Cancel)
        active?.cancelled = true
        queue.forEach { it.cancelled = true }
        active?.let(::endLive)
        queue.forEach(::endLive)
        active = null
        queue.clear()
        decoding?.takeIf { it.cancelled }?.let { recognizer.abort(it.job) }
        publish(SpeechPhase.Idle)
    }

    /** The dictation's live text is over (✕, Cancel, its final going in): the field shows none of it from now, what is
     * queued to the live thread is skipped, and the session is released there once what it is doing is done — the model
     * is never freed under it. [LiveDictation.finish] releases it itself when the recording ended. */
    private fun endLive(ticket: Ticket) {
        ticket.livePosts.clear()
        ticket.live?.let { feed -> feed.stop(); ticket.live = null; onLiveThread(feed::close) }
        // A transcription waiting on the session's answer gets "none" now rather than after its wait.
        ticket.liveOutcome.set(null)
        liveText?.invoke(ticket.job, ticket.field, null)
    }

    /** [work] on the live thread. Once it is shut down ([close]) the executor refuses it: the recorder, still reading its last
     * block, or the main thread ending a dictation after that must not have the refusal thrown into their own cleanup, which
     * goes on — the work is dropped with it, as [endLive] asks of what is queued. */
    private fun onLiveThread(work: Runnable) { try { liveThread.execute(work) } catch (_: RejectedExecutionException) {} }

    fun close() { cancel(); recorder.shutdownNow(); transcriber.shutdownNow(); liveThread.shutdown() }

    private fun current() = when {
        active != null -> phase.takeIf { it == SpeechPhase.Opening || it == SpeechPhase.Listening } ?: SpeechPhase.Listening
        queue.isNotEmpty() -> SpeechPhase.Transcribing
        else -> SpeechPhase.Idle
    }

    private fun publish(value: SpeechPhase, note: String? = null) {
        phase = value
        update(value, note)
    }

    /** A dictation ends: recording stopped with nothing to transcribe, or its text is ready. */
    private fun complete(ticket: Ticket, note: String? = null, text: String? = null, heard: String? = null,
                         written: SpeechOptions? = null, failed: Boolean = false) = main.post {
        if (active === ticket) active = null
        if (ticket.cancelled) { publish(current()); return@post }
        ticket.done = true; ticket.note = note; ticket.text = text; ticket.heard = heard; ticket.written = written
        ticket.failed = failed
        if (ticket !in queue) queue.addLast(ticket)
        var shown: String? = null
        while (queue.firstOrNull()?.done == true) {
            val next = queue.removeFirst()
            if (!next.left) shown = next.note ?: shown
            // A dictation that showed its words has its own way in: the keyboard replaces the composing text with the final.
            next.land(insert, insertLive)
            endLive(next)
            sound(next)
            next.spent?.let {
                val times = durations(next, it, if (next.text != null) System.nanoTime() else 0L)
                lastDictation.value = times
                // Labs › Pick the English model for this phone: numbers only, and never at a dictation's cost.
                try { recognizer.timed(times, next.options) } catch (_: Exception) {}
            }
        }
        publish(current(), shown)
    }

    /** Labs › Dictation sounds once [ticket]'s outcome is shown: the error sound for a failure, and done for text that
     * went in [DONE_AFTER_STOP_MS] or more after the stop sound. Neither plays while another dictation records, which
     * would hear it. */
    private fun sound(ticket: Ticket) {
        if (!ticket.sounds || active != null) return
        when {
            ticket.failed -> DictationSounds.play(SoundCue.Error)
            ticket.text != null && ticket.stopSoundAt != 0L &&
                SystemClock.uptimeMillis() - ticket.stopSoundAt >= DONE_AFTER_STOP_MS -> DictationSounds.play(SoundCue.Done)
        }
    }

    /** The start sound played at [at] (uptime ms), or never (null): the recorder zeroes up to its end and the guard, and
     * stops zeroing everything it reads. */
    private fun startPlayed(ticket: Ticket, at: Long?) {
        if (at != null) { ticket.muteEndsAt = at + ticket.guardMs; ticket.startSounded = true }
        ticket.startPending = false
    }

    /** [ticket]'s durations once its text went in at [inserted] (0: no text). Arithmetic only. */
    private fun durations(ticket: Ticket, spent: Spent, inserted: Long): DictationTimes {
        val base = if (ticket.tickAt != 0L) ticket.tickAt else ticket.stoppedAt
        fun ms(at: Long) = (at - base) / 1_000_000
        return DictationTimes(place, ticket.recorded * 1000L / 16_000, ticket.kept * 1000L / 16_000,
            modelAtTick(ticket.tickAt, ticket.preparedAt, ticket.prepareLoaded, spent.loaded),
            if (ticket.preparedAt != 0L) ms(ticket.preparedAt) else 0,
            ticket.tickAt != 0L, ms(ticket.stoppedAt), ms(spent.startedAt), ms(spent.endedAt),
            if (inserted != 0L) ms(inserted) else null, spent.cpuMs, spent.timings, spent.ran, spent.threads, spent.choice,
            ticket.liveUsed)
    }

    /** Recording stopped with audio to transcribe: queue it behind earlier dictations. [note] goes with its text. */
    private fun transcribe(ticket: Ticket, pcm: ShortArray, count: Int, note: String?) = main.post {
        if (active === ticket) active = null
        if (ticket.cancelled) { publish(current()); return@post }
        queue.addLast(ticket)
        publish(current())
        transcriber.execute {
            // Set before the check: cancel() either sees it and stops the decode, or this sees the ticket cancelled.
            decoding = ticket
            try {
                if (ticket.cancelled) return@execute
                val heard = ticket.rawText(recognizer, pcm, count)
                if (ticket.cancelled) return@execute
                // Labs › Automatic listens for the language: formatted and inserted in the language it was written in.
                val options = heard.spoken?.let(ticket.options::writtenIn) ?: ticket.options
                when (val text = heard.text?.let { SpokenText.format(UnknownTokens.quotes(it), options) }) {
                    // A failure that said why (the model's files missing, say) is never left silent.
                    null -> complete(ticket, heard.note ?: "Couldn’t transcribe. Try again.", failed = true)
                    "" -> complete(ticket, "No speech heard")
                    else -> complete(ticket, dictationNote(note, heard.note), text, heard.text, options)
                }
            } catch (_: UnsatisfiedLinkError) {
                complete(ticket, "Speech model unavailable", failed = true)
            } catch (_: Exception) {
                complete(ticket, "Couldn’t transcribe. Try again.", failed = true)
            } finally {
                decoding = null
            }
        }
    }

    /** The live thread's work for one block: the session hears it, and the shown text, if it changed, goes to the main thread
     * — the newest only ([LivePosts]). Nothing here waits on the recorder: it posted and moved on. */
    private fun feedLive(ticket: Ticket, feed: LiveDictation, block: ShortArray, count: Int) {
        if (ticket.live !== feed) return
        val text = try { feed.push(block, count) } catch (t: Throwable) { Log.w(LOG_TAG, "live typing failed: ${t.javaClass.simpleName}"); null } ?: return
        if (ticket.live === feed && !ticket.cancelled) ticket.livePosts.offer(text)
    }

    /** Settings › Диктовка › Микрофон as this dictation starts, so the choice applies to the next one; the phone's own
     * microphone when the preferences can't be read. */
    private fun microphone() = runCatching { SpeechPreferences(context).microphone }.getOrDefault(Microphone.Phone)

    /** The headset mark's word, as AudioRecord's route says it: the recording comes from a headset or not. */
    private fun fromHeadset(device: AudioDeviceInfo?) {
        val say = headset ?: return
        val on = device != null && headsetKind(device.type) != HeadsetKind.None
        main.post { say(on) }
    }

    // Transient exclusive audio focus pauses/ducks media while listening, VOICE_RECOGNITION selects Android's
    // speech input path, and API 31 setCommunicationDevice routes connected Bluetooth HFP/BLE headsets when the
    // microphone setting asks for one (MicRoute). Capture dies before inference starts. No audio or transcript is
    // written to storage.
    @SuppressLint("MissingPermission")
    private fun record(ticket: Ticket) {
        if (ticket.cancelled) return
        val rate = 16_000
        val block = rate / 25
        val minBuffer = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minBuffer > 0)
        // The recording grows as it runs, a minute at a time, rather than taking its whole limit up front;
        // Maximum recording length (Settings › Dictation) says where it stops.
        val limit = rate * 60 * ticket.options.limitMinutes
        var pcm = ShortArray(minOf(rate * 10, limit))
        val audioManager = context.getSystemService(AudioManager::class.java)
        val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build())
            .setOnAudioFocusChangeListener {}
            .build()
        var hasFocus = false
        val record = AudioRecord.Builder()
            .apply { ticket.audio?.let { setContext(it) } }
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            // Two seconds, so the reader can fall behind while an earlier dictation transcribes.
            .setBufferSizeInBytes(maxOf(minBuffer, rate * 2 * 2)).build()
        // Which microphone, asked of Android for this dictation, and the Bluetooth link's wait; the communication
        // device is taken back in the finally, exactly when it was set, however the recording ends.
        val route = MicRoute(PhoneRoute(audioManager, record), LinkWait(now = SystemClock::uptimeMillis, sleep = { ms ->
            // close() interrupts the recorder once the dictation is cancelled: the wait sees that at its next poll.
            try { Thread.sleep(ms) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }))
        // The recording's real route, followed: the headset mark comes from where the audio actually is.
        val routing = AudioRecord.OnRoutingChangedListener { recorder -> fromHeadset(runCatching { recorder.routedDevice }.getOrNull()) }
        var count = 0
        var voiced = 0
        // Live typing: the voiced blocks' positions, for the coverage rule at the stop.
        var voicedAt = IntArray(1024)
        var voicedCount = 0
        val edges = SpeechEdges(rate)
        var lastUpdate = 0L
        var recordingStarted = 0L
        val silence = Silenced(rate)
        var silenced = false
        var spoke = false
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED)
            if (!ticket.cancelled && !ticket.finish) {
                hasFocus = runCatching {
                    audioManager?.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                }.getOrDefault(false)
                val setting = microphone()
                val plan = route.apply(setting)
                record.startRecording()
                check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                runCatching { record.addOnRoutingChangedListener(routing, main) }
                fromHeadset(runCatching { record.routedDevice }.getOrNull())
                // Through a Bluetooth headset the link takes a moment to come up, and the recording was counted as
                // started before it did — the first word could go unheard. So it counts as started (Listening, the
                // start sound, the clock) only once the headset really is the microphone, at most LINK_WAIT_MS and then
                // with what there is; what the wrong microphone read meanwhile is dropped. ✓ and ✕ end the wait as
                // they end a recording: nothing waits on the main thread, [stopped] is simply asked at every poll.
                val waitedAt = SystemClock.uptimeMillis()
                val link = route.awaitLink(plan, stopped = { ticket.finish || ticket.cancelled }, each = {
                    runCatching { record.read(pcm, 0, block, AudioRecord.READ_NON_BLOCKING) }
                })
                if (plan.waitsLink) Log.i(LOG_TAG, "microphone $setting: link $link after ${SystemClock.uptimeMillis() - waitedAt} ms, " +
                    "routed ${runCatching { record.routedDevice?.type }.getOrNull()}")
                recordingStarted = SystemClock.uptimeMillis()
                main.post {
                    if (active === ticket && !ticket.finish) {
                        publish(SpeechPhase.Listening)
                        // Labs › Dictation sounds: the microphone is open. What it hears of this is zeroed below.
                        // A start sound still waiting for its set is dropped once the dictation stopped or was discarded,
                        // so it never plays after the microphone closed.
                        if (ticket.sounds) DictationSounds.play(SoundCue.Start,
                            wanted = { active === ticket && !ticket.finish && !ticket.cancelled }) { at -> startPlayed(ticket, at) }
                    } else ticket.startPending = false
                }
            }
            var emptyReads = 0
            while (!ticket.finish && !ticket.cancelled && !silenced && count < limit) {
                if (count == pcm.size) pcm = pcm.copyOf(minOf(pcm.size + rate * 60, limit))
                // A record that died (its headset gone, the phone taking the microphone back) keeps what was heard.
                val n = runCatching { record.read(pcm, count, minOf(block, pcm.size - count), AudioRecord.READ_BLOCKING) }
                    .getOrDefault(Int.MIN_VALUE)
                if (n == 0) {
                    if (++emptyReads <= 10) continue
                    if (count > 0) break
                    error("AudioRecord returned 0")
                }
                if (n < 0) {
                    if (count > 0) break
                    error("AudioRecord read error: $n")
                }
                emptyReads = 0
                // The start sound and START_GUARD_EXTRA_MS after it are silence to Whisper (0 with the lab off).
                val muted = startMuteSamples(ticket.startPending, ticket.muteEndsAt, recordingStarted, rate)
                if (count < muted) pcm.fill(0, count, minOf(count + n, muted))
                val heardFrom = maxOf(count, muted)
                if (heardFrom < count + n && silence.block(pcm, heardFrom, count + n)) silenced = true
                var energy = 0.0
                for (i in count until count + n) energy += pcm[i].toDouble() * pcm[i]
                val rms = sqrt(energy / n) / 32768.0
                if (rms > VOICED_RMS) {
                    voiced += n
                    if (voicedCount == voicedAt.size) voicedAt = voicedAt.copyOf(voicedAt.size * 2)
                    voicedAt[voicedCount++] = count
                }
                edges.block(count, n, rms > VOICED_RMS)
                // Live typing: this block, as it is now that the start sound is zeroed, to the live thread; the recorder goes on.
                ticket.live?.let { feed -> val block = pcm.copyOfRange(count, count + n); onLiveThread { feedLive(ticket, feed, block, n) } }
                count += n
                val end = ticket.end
                if (end != null) {
                    if (!spoke && edges.first >= 0) {
                        spoke = true
                        main.post { if (active === ticket && !ticket.cancelled) speaking() }
                    }
                    // The speech ended: stopped as with ✓, which Diagnostics' last dictation counts it as.
                    if (end.reached(edges, count)) { if (ticket.tickAt == 0L) ticket.tickAt = System.nanoTime(); break }
                }
                val now = SystemClock.elapsedRealtime()
                if (now - lastUpdate >= 75) {
                    lastUpdate = now
                    main.post { if (active === ticket && phase == SpeechPhase.Listening) meter(rms.toFloat()) }
                }
            }
        } finally {
            runCatching { record.removeOnRoutingChangedListener(routing) }
            try {
                runCatching { if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop() }
            } finally {
                try { runCatching { record.release() } } finally {
                    route.close()
                    if (hasFocus) runCatching { audioManager?.abandonAudioFocusRequest(focusRequest) }
                }
            }
        }
        ticket.stoppedAt = System.nanoTime()
        // Labs › Dictation sounds: the stop sound once the microphone is closed, so the recording never holds it; a
        // dictation whose start sound never played (stopped before the microphone opened) stays silent.
        if (ticket.sounds && !ticket.cancelled) main.post {
            if (ticket.startSounded && !ticket.cancelled) { ticket.stopSoundAt = SystemClock.uptimeMillis(); DictationSounds.play(SoundCue.Stop) }
        }
        ticket.recorded = count
        ticket.voiced = voicedAt.copyOf(voicedCount)
        // Live typing: the recording ended, so the session finishes after the last block it was given.
        ticket.live?.let { feed -> onLiveThread { ticket.finishLive(feed) } }
        val span = speechSpan(edges.first, edges.last, count, rate)
        // Only with "setprop log.tag.HexSpeech DEBUG": how much audio arrived, never the audio or its words.
        if (Log.isLoggable(LOG_TAG, Log.DEBUG)) Log.d(LOG_TAG, "captured $count samples, $voiced voiced, kept ${span.first}..${span.last + 1}")
        if (ticket.cancelled) return
        // A muted capture stops at once with its own note, rather than listening on and reading as a quiet room.
        if (silenced) {
            complete(ticket, MIC_MUTED_NOTE, failed = true)
            return
        }
        if (voiced < rate / 10 || count < rate / 4) {
            complete(ticket, "No speech heard")
            return
        }
        // The model hears the speech and its margins, at least 1.1 s (zeros after it, as before).
        val kept = span.last + 1 - span.first
        ticket.kept = kept
        val padded = maxOf(kept, rate + rate / 10)
        if (span.first > 0) pcm.copyInto(pcm, 0, span.first, span.last + 1)
        pcm.fill(0, kept, padded)
        // The limit's own note, as speechNote reads it back in the phone's language.
        val minutes = ticket.options.limitMinutes
        val stopped = if (count >= limit) "Stopped at $minutes ${if (minutes == 1) "minute" else "minutes"}" else null
        transcribe(ticket, pcm, padded, stopped)
    }
}

/** [RouteAudio] over the phone's AudioManager and the recording's own AudioRecord: the devices as Android lists them
 * when each is asked for, found again by type and id when one is to be set or preferred. Nothing here throws to the
 * recorder: what Android refuses answers false or null, and the recording goes on with what there is. */
private class PhoneRoute(private val audio: AudioManager?, private val record: AudioRecord) : RouteAudio {
    private fun inputInfos(): List<AudioDeviceInfo> =
        runCatching { audio?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.toList().orEmpty() }.getOrDefault(emptyList())
    private fun communicationInfos(): List<AudioDeviceInfo> =
        runCatching { audio?.availableCommunicationDevices.orEmpty() }.getOrDefault(emptyList())
    override fun inputs() = inputInfos().map { MicDevice(it.type, it.id) }
    override fun communication() = communicationInfos().map { MicDevice(it.type, it.id) }
    private fun List<AudioDeviceInfo>.named(device: MicDevice) = firstOrNull { it.id == device.id && it.type == device.type }
    override fun setCommunication(device: MicDevice) = runCatching {
        communicationInfos().named(device)?.let { audio?.setCommunicationDevice(it) == true } == true
    }.getOrDefault(false)
    override fun clearCommunication() { audio?.clearCommunicationDevice() }
    override fun communicationNow() = runCatching { audio?.communicationDevice }.getOrNull()?.let { MicDevice(it.type, it.id) }
    override fun prefer(device: MicDevice) { runCatching { inputInfos().named(device)?.let(record::setPreferredDevice) } }
    override fun routed() = runCatching { record.routedDevice }.getOrNull()?.let { MicDevice(it.type, it.id) }
}
