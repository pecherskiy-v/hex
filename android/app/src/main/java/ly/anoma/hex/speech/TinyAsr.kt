package ly.anoma.hex.speech

/** tinyasr's C API (crates/tinyasr/include/tinyasr.h) as libhextiny.so exports it (src/main/cpp/hextiny.cpp): the crate
 * built by Gradle with cargo as a static library for the phone, linked into a library of its own, which is loaded the
 * first time this is used — so never while TinyASR isn't the model chosen in Settings. Every handle is tinyasr's own,
 * kept under [TinyAsrModel]'s lock: a model is freed only once no session uses it. */
internal object TinyAsr {
    init { System.loadLibrary("hextiny") }
    /** The library's version (its API and the model files it reads): 10 for the crate Hex keeps. */
    external fun version(): Int
    /** The models from two files on disk — the recognizer (.tzf, unpacked) and Silero VAD (.onnx) — read one tensor at
     * a time, so no raw copy of the archive sits in memory beside the packed model. [threads] (1..4) is how many
     * threads the bigger steps run on, set right after the load, before any session, as the header asks. 0 when it
     * wouldn't load. */
    external fun load(asr: String, vad: String, threads: Int): Long
    external fun free(handle: Long)
    /** A live session in [lang] (one language, the model's own code), biased toward [context] — the person's terms, a
     * line each; null: none. 0 when the model has no such language or the session failed. */
    external fun sessionNew(handle: Long, lang: String, context: String?): Long
    /** [count] 16 kHz samples of the recording so far: the events since, as the JSON array tinyasr.h describes (UTF-8),
     * or null when the session is gone. The calling thread is kept to the big cores meanwhile ([pin]), as it is for every
     * session call: tinyasr starts its extra threads from its first parallel step, a push. */
    external fun sessionPush(session: Long, pcm: ShortArray, count: Int): ByteArray?
    /** The end of the audio: the last events, everything final. */
    external fun sessionFinish(session: Long): ByteArray?
    external fun sessionFree(session: Long)
    /** A whole recording through the file API in [lang], biased toward [context]: each decoded piece's words as a JSON
     * array (tinyasr.h) on a line of their own, UTF-8, or null when it failed or [abort] stopped [job] between pieces. */
    external fun transcribe(handle: Long, lang: String, pcm: ShortArray, count: Int, context: String?, job: Long): ByteArray?
    /** Stops [job]'s transcription between its pieces: the person discarded the dictation. */
    external fun abort(job: Long)
    /** Keeps the calling thread to the cores [mask] names (a bit per core, as [SpeechThreads.poolMask]); the mask the
     * thread had before, for [unpin], or -1 when nothing was pinned (the main thread is never touched, a kernel that
     * refused). The threads tinyasr starts from this thread inherit the cores. */
    external fun pin(mask: Long): Long
    /** Puts the calling thread back where [pin] found it; nothing when [previous] is -1. */
    external fun unpin(previous: Long)
}
