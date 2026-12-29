package ly.anoma.hex.speech

/** A dictation's text (null when it failed), the note that goes with it, if any, and the language Labs › Automatic listens
 * for the language chose for it among several ([spoken]; null when it chose none). */
internal class Heard(val text: String?, val note: String? = null, val spoken: DictationLanguage? = null)

/** What decodes a dictation: today the network server ([NetworkSpeech]) over the model chosen in Settings › Dictation ›
 * Model on the phone ([FluidDictation], Fluid Speech Pro by default), each falling back to the other as SpeechRouting says. */
internal interface Recognizer {
    /** Loads the model [options] dictate with ahead of a dictation, while it records (on the transcription thread).
     * Returns whether it read a model, false when the one it needs was already loaded. */
    fun prepare(options: SpeechOptions): Boolean = false
    /** Settings › Dictation › Live typing: the session whose words show in the field while a dictation with [options]
     * records ([LiveDictation]), or null — nothing shows, and the dictation decodes as it always did. [job] names the
     * dictation. Asked as each one starts, on the main thread: cheap, with nothing loaded. */
    fun live(options: SpeechOptions, job: Long): LiveDictation? = null
    /** [job] names this decode, so [abort] can stop it. */
    fun decode(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long = 0): Heard
    /** Stops [job]'s decode, from any thread, if it is running: the person discarded it. */
    fun abort(job: Long) {}
    /** [job]'s decode times for Labs › Diagnostics, once it has run; null for another or none. */
    fun spent(job: Long): Spent? = null
    /** A dictation's durations once it went in, with the options it started with (Labs › Pick the English model for this
     * phone). */
    fun timed(times: DictationTimes, options: SpeechOptions) {}
}

/** Shown when a shortage of memory sent an English dictation to the chosen model; at most once a day. */
internal const val LOW_MEMORY_NOTE = "Low on memory: used standard dictation."

/** One decode's times for Labs › Diagnostics' last dictation: its start and end (System.nanoTime), the process's
 * processor time over it (-1: unreadable), whisper.cpp's own timings when Whisper ran (null for the other models),
 * whether it had to read the model itself ([loaded]), what ran it, the threads it ran on (0: not known) and the
 * language Labs › Automatic listens for the language chose (null with the lab off). A live session's ([LiveResult.spent])
 * times its finish alone, the session having run for as long as the recording. */
internal class Spent(val job: Long, val startedAt: Long, val endedAt: Long, val cpuMs: Long,
                     val timings: LongArray? = null, val loaded: Boolean,
                     val ran: RanOn = RanOn.Fluid, val threads: Int = 0, val choice: LanguageChoice? = null)
