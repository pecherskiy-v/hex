package ly.anoma.hex.speech

/** A dictation's text (null when it failed) and the note that goes with it, if any. */
internal class Heard(val text: String?, val note: String? = null)

/** What decodes a dictation: today the network server ([NetworkSpeech]) over Fluid Speech Pro
 * ([FluidDictation]), each falling back to the other as SpeechRouting says. */
internal interface Recognizer {
    /** Loads the model [options] dictate with ahead of a dictation, while it records (on the transcription thread).
     * Returns whether it read a model, false when the one it needs was already loaded. */
    fun prepare(options: SpeechOptions): Boolean = false
    /** [job] names this decode, so [abort] can stop it. */
    fun decode(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long = 0): Heard
    /** Stops [job]'s decode, from any thread, if it is running: the person discarded it. */
    fun abort(job: Long) {}
    /** [job]'s decode times for Labs › Diagnostics, once it has run; null for another or none. */
    fun spent(job: Long): Spent? = null
}

/** One decode's times for Labs › Diagnostics' last dictation: its start and end (System.nanoTime), the process's
 * processor time over it (-1: unreadable), whether it had to read the model itself ([loaded]), what ran it and the
 * threads it ran on (0: not known). */
internal class Spent(val job: Long, val startedAt: Long, val endedAt: Long, val cpuMs: Long, val loaded: Boolean,
                     val ran: RanOn = RanOn.Fluid, val threads: Int = 0)
