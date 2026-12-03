package ly.anoma.hex.speech

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/** whisper.cpp's JNI, as libhexspeech.so exports it: the build (src/main/cpp/CMakeLists.txt) pins whisper.cpp at a
 * fixed commit and patches ggml so a keyboard's process never forks, and ships for arm64 only. One handle per loaded
 * model; load, threadPool, decode and free are called under the model's own lock ([WhisperModel]). */
internal object Whisper {
    init { System.loadLibrary("hexspeech") }
    /** The ggml model at [file], read whole; 0 when it wouldn't load. */
    external fun load(file: String): Long
    external fun free(handle: Long)
    /** Transcribes [count] 16 kHz mono samples: [shortWindow] encodes only the speech and a margin (the pinned small
     * model, where that was measured), [language] names the language ("en"), [prompt] the custom vocabulary as the
     * decode's initial prompt, [job] the dictation a cancel names. The text, or null when the decode failed or was
     * abandoned. */
    external fun decode(handle: Long, shortWindow: Boolean, pcm: ShortArray, count: Int, threads: Int,
                        language: String, prompt: String?, job: Long): ByteArray?
    /** Stops [job]'s decode between whisper.cpp's own checks (after an encoder pass or a token). */
    external fun abort(job: Long)
    /** Keeps [threads] worker threads ready with the model for its decodes, on the cores [fastCores] has a bit for
     * (0: any core); false, and ggml's own threads run it, when the kernel won't have the pool. */
    external fun threadPool(handle: Long, threads: Int, fastCores: Long): Boolean
}

/** Whisper on the phone (OpenAI's models as whisper.cpp's ggml q5_1 conversions): one downloaded file, run by
 * libhexspeech. Every language Hex dictates is one whisper.cpp knows. Loads lazily once, on the transcription thread,
 * and stays loaded for the process — Android asking for memory (onTrimMemory) or the input method going away frees it
 * ([releaseSoon]); the file is hashed against its manifest's SHA-256 by the download, so a corrupt one never loads. */
internal open class WhisperModel(override val label: String, val dir: String, val file: String,
                                 private val shortWindow: Boolean) : LocalRecognizer {
    private val LOG_TAG = "HexSpeech"
    private val files = listOf(file)

    override fun present(app: Context) = OnnxModelFiles.present(OnnxModelFiles.dir(app, dir), files)

    /** Its files for Settings' line: whether they are all there, and their combined size. */
    fun status(app: Context) =
        OnnxModelFiles.dir(app, dir).let { FluidSpeechPro.Status(OnnxModelFiles.present(it, files), OnnxModelFiles.footprint(it, files)) }

    /** Every language Hex dictates is one Whisper writes. */
    override fun applies(options: SpeechOptions) = true

    private var handle = 0L
    private var failed = false
    @Volatile private var discarded = 0L
    private var spent: Spent? = null
    private val release = Executors.newSingleThreadExecutor { Thread(it, "Hex $dir release").apply { isDaemon = true } }

    /** Reads the model if it isn't loaded (FluidDictation checked the files are there); whether it loaded one now.
     * A load that failed isn't retried in this process — every dictation would otherwise pay its wait again. */
    @Synchronized override fun prepare(app: Context): Boolean {
        if (handle != 0L || failed) return false
        return try {
            handle = Whisper.load(File(OnnxModelFiles.dir(app, dir), file).absolutePath)
            // The pool is a want, not a must: without one ggml starts and joins its own threads per graph.
            if (handle != 0L) Whisper.threadPool(handle, SpeechThreads.threads.coerceAtLeast(1), SpeechThreads.poolMask)
            if (handle == 0L) Log.w(LOG_TAG, "$label didn't load from models/$dir/$file")
            handle != 0L
        } catch (t: Throwable) {
            // A load that dies says why it dies — logged whole, where Huawei's EMUI keeps Log.i but shows Log.w.
            Log.w(LOG_TAG, "$label didn't load", t)
            failed = true
            false
        }
    }

    /** Under the model's lock, so [releaseSoon]'s freeing of it waits for a decode in flight rather than pulling its
     * handle away mid-run. The load, when this decode had to read the model itself, is timed apart from the decode. */
    @Synchronized override fun decode(app: Context, pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): OnnxRun {
        val started = System.nanoTime()
        val loaded = prepare(app)
        val before = cpuMs()
        // null is both a failed decode and an abandoned one; FluidDictation asks [abandoned] which it was.
        val text = if (handle != 0L) try {
            Whisper.decode(handle, shortWindow, pcm, count, SpeechThreads.threads.coerceAtLeast(1),
                options.spoken.code, dictationPrompt(options.recognitionHints), job)
        } catch (t: Throwable) {
            Log.w(LOG_TAG, "$label decode failed", t); null
        } else null
        val after = cpuMs()
        spent = Spent(job, started, System.nanoTime(), if (before < 0 || after < 0) -1L else after - before, loaded,
            RanOn.Whisper, SpeechThreads.threads)
        return when {
            handle == 0L -> OnnxRun.LoadFailed
            text == null -> OnnxRun.Failed
            else -> OnnxRun.Text(String(text, Charsets.UTF_8).trim())
        }
    }

    override fun abort(job: Long) { discarded = job; Whisper.abort(job) }
    override fun abandoned(job: Long) = discarded == job
    override fun spent(job: Long) = spent?.takeIf { it.job == job }
    @Synchronized override fun unload() { if (handle != 0L) Whisper.free(handle); handle = 0L; failed = false }
    override fun releaseSoon() { release.execute(::unload) }
}

private fun cpuMs() = runCatching { android.os.Process.getElapsedCpuTime() }.getOrDefault(-1L)

/** Whisper small: every dictation language, about 190 MB, the download's manifest inside the APK. */
internal object WhisperSmall : WhisperModel("Whisper small", "whisper-small", "ggml-small-q5_1.bin", shortWindow = true) {
    const val DIR = "whisper-small"
    const val MANIFEST_ASSET = "models/whisper-small-manifest.json"
    const val FILE = "ggml-small-q5_1.bin"
}

/** Whisper tiny: every dictation language, about 32 MB, the quickest and the least exact of the two. */
internal object WhisperTiny : WhisperModel("Whisper tiny", "whisper-tiny", "ggml-tiny-q5_1.bin", shortWindow = false) {
    const val DIR = "whisper-tiny"
    const val MANIFEST_ASSET = "models/whisper-tiny-manifest.json"
    const val FILE = "ggml-tiny-q5_1.bin"
}

/** The person's own Whisper model: a direct link to a ggml-*.bin file the person gave in Settings, downloaded to its
 * own folder. Every [LocalModel.customWhisperFile] has a model of its own here, kept loaded per file — a change of
 * address frees the previous one when the keyboard's memory is trimmed ([releaseSoon]), not mid-dictation. Nothing
 * pins the download (no manifest, no SHA-256): the file is only ever run as Whisper, and a corrupt or foreign one
 * fails to load, saying so once. */
internal object OwnWhisper {
    const val DIR = "custom-whisper"

    private val models = java.util.concurrent.ConcurrentHashMap<String, WhisperModel>()
    fun model(file: String): WhisperModel = models.computeIfAbsent(file) {
        WhisperModel("Whisper: $it", DIR, it, shortWindow = false)
    }
    /** A file name with no model behind it any more is dropped, and its model freed as the keyboard asks for memory. */
    fun forget(file: String) = models.remove(file)?.releaseSoon()

    /** The download's manifest built from a direct link: one file, its name the link's last segment, its size as
     * the server said, no checksum — the file is only ever run as Whisper, and a bad one fails to load. */
    fun manifest(file: String, size: Long, source: String) =
        FluidModelManifest.Manifest(file, listOf(FluidModelManifest.File(file, size, "", source)))
}
