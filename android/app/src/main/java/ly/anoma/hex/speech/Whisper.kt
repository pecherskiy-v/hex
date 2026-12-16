package ly.anoma.hex.speech

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/** whisper.cpp's JNI, as libhexspeech.so exports it: the build (src/main/cpp/CMakeLists.txt) pins whisper.cpp at a
 * fixed commit and patches ggml so a keyboard's process never forks, and ships for arm64 only. One handle per loaded
 * model; load, threadPool, decode and free are called under the model's own lock ([WhisperModel]). */
internal object Whisper {
    init { System.loadLibrary("hexspeech") }
    /** The ggml model at [file], read whole (a null file: the bundled whisper-tiny.bin, which this build doesn't ship —
     * every caller names a file); 0 when it wouldn't load. */
    external fun load(assets: AssetManager, file: String?): Long
    external fun free(handle: Long)
    /** Transcribes [count] 16 kHz mono samples: [small] encodes only the speech and a margin (the pinned small
     * model, where that was measured), [language] names the language ("en") or the candidates Labs › Automatic listens
     * for the language chooses among, comma-separated, [translate] asks for English of whatever was heard,
     * [prompt] the custom vocabulary as the decode's initial prompt, [job] the dictation a cancel names. The text, or
     * null when the decode failed or was abandoned. */
    external fun decode(handle: Long, small: Boolean, pcm: ShortArray, count: Int, threads: Int,
                        language: String, translate: Boolean, prompt: String?, job: Long): ByteArray?
    /** Stops [job]'s decode between whisper.cpp's own checks (after an encoder pass or a token). */
    external fun abort(job: Long)
    /** The last decode's timings, for Labs › Diagnostics (hexspeech.cpp says what each is). */
    external fun timings(): LongArray?
    /** What the last decode chose among the languages it was given (hexspeech.cpp says what each value is). */
    external fun language(): LongArray?
    /** Keeps [threads] worker threads ready with the model [handle] for its decodes, or none (0, ggml's default: new
     * threads for every graph), on the cores [fastCores] has a bit for (0: no restriction, and also what a mask leaves
     * fewer cores than [threads] of). The pool is freed with the model. */
    external fun threadPool(handle: Long, threads: Int, fastCores: Long): Boolean
    /** The file this library loaded from, for Labs › Diagnostics. */
    external fun library(): String?
    /** The cores of [fast] a pool of [threads] would be kept on from this thread: 0 (any core) when fewer than [threads]
     * are usable or the kernel refuses to pin to them. */
    external fun usableCores(fast: Long, threads: Int): Long
    /** The cores model [handle]'s pool is kept on: -1 for no pool, 0 for any core. */
    external fun poolCores(handle: Long): Long
}

/** Whisper on the phone (OpenAI's models as whisper.cpp's ggml q5_1 conversions): one downloaded file, run by
 * libhexspeech. Every language Hex dictates is one whisper.cpp knows, and it translates Spanish to English when
 * Settings › Dictation › Translate what I say asks (whisper-language-choice.patch), and listens for the language
 * among Labs › Automatic's candidates. Loads lazily once, on the transcription thread,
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
            handle = Whisper.load(app.assets, File(OnnxModelFiles.dir(app, dir), file).absolutePath)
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

    /** Where this model's threads are kept, for Labs › Diagnostics: its pool (-1 for none, 0 for any core, else a bit
     * per core), or, before it loads, where its pool would be (the same check, the kernel asked). */
    @Synchronized fun dictationCores(): Long =
        (if (handle != 0L) Whisper.poolCores(handle) else -1L).takeIf { it >= 0 }
            ?: Whisper.usableCores(SpeechThreads.poolMask, SpeechThreads.threads)

    /** Dictation's pool, made on the calling thread (the transcription thread) when the model has none, as after the
     * speed test, which leaves none of its own behind. A no-op when it is already there. */
    private fun ensurePool() { if (handle != 0L) Whisper.threadPool(handle, SpeechThreads.threads.coerceAtLeast(1), SpeechThreads.poolMask) }

    /** What Labs › Automatic listens for the language chose this decode, read from hexspeech.cpp: null with the lab off
     * (no candidates), or when the model didn't run or chose nothing (it failed first); one candidate is no choice. */
    private fun languageChoice(candidates: List<DictationLanguage>): LanguageChoice? {
        if (candidates.size <= 1) return candidates.firstOrNull()?.let { LanguageChoice(candidates, 0, null) }
        val made = runCatching { Whisper.language() }.getOrNull() ?: return null
        val chosen = made.takeIf { it.size >= 2 + candidates.size }?.get(0)?.toInt() ?: return null
        if (chosen !in candidates.indices) return null
        return LanguageChoice(candidates, chosen, candidates.indices.map { made[2 + it] / 1e6 }, made[1])
    }

    /** Under the model's lock, so [releaseSoon]'s freeing of it waits for a decode in flight rather than pulling its
     * handle away mid-run. The load, when this decode had to read the model itself, is timed apart from the decode. */
    @Synchronized override fun decode(app: Context, pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): OnnxRun {
        val started = System.nanoTime()
        val loaded = prepare(app)
        ensurePool()
        val before = cpuMs()
        // null is both a failed decode and an abandoned one; FluidDictation asks [abandoned] which it was.
        val text = if (handle != 0L) try {
            Whisper.decode(handle, shortWindow, pcm, count, SpeechThreads.threads.coerceAtLeast(1),
                options.languages.joinToString(",") { it.code }, options.translate, dictationPrompt(options.recognitionHints), job)
        } catch (t: Throwable) {
            Log.w(LOG_TAG, "$label decode failed", t); null
        } else null
        val after = cpuMs()
        val timings = if (handle != 0L) runCatching { Whisper.timings() }.getOrNull() else null
        val choice = languageChoice(options.candidates)
        spent = Spent(job, started, System.nanoTime(), if (before < 0 || after < 0) -1L else after - before, timings, loaded,
            RanOn.Whisper, SpeechThreads.threads, choice)
        return when {
            handle == 0L -> OnnxRun.LoadFailed
            text == null -> OnnxRun.Failed
            else -> OnnxRun.Text(String(text, Charsets.UTF_8).trim(), choice?.takeIf { it.probabilities != null }?.language)
        }
    }

    /** Labs › Diagnostics' speed test: decodes [pcm] as English on [threads] threads, as a dictation does, the model
     * already loaded, and returns the text and whisper.cpp's timings, or null when it failed. [pool] threads are kept
     * ready with the model for this decode, on the cores [mask] names (0: any core), or none (0 threads: new ones for
     * every graph, ggml's default). Each run makes its own pool on the calling thread (the test's), so its workers take
     * that thread's name, which is how the core sampler finds them, and frees it afterwards: no worker the test made,
     * pinned or not, outlives the run, and dictation makes its own pool again when it next starts ([ensurePool]). */
    @Synchronized fun measure(app: Context, pcm: ShortArray, threads: Int, pool: Int, mask: Long, job: Long): Measured? {
        prepare(app)
        if (handle == 0L) return null
        try {
            Whisper.threadPool(handle, 0, 0)
            if (pool > 0 && !Whisper.threadPool(handle, pool, mask)) return null
            val cpu = cpuMs()
            val started = System.nanoTime()
            val bytes = Whisper.decode(handle, shortWindow, pcm, pcm.size, threads, "en", false, null, job)
            val wall = (System.nanoTime() - started) / 1_000_000
            val processor = cpuMs().let { if (it < 0 || cpu < 0) -1L else it - cpu }
            val timings = Whisper.timings()
            return if (bytes == null || timings == null) null
                else Measured(true, wall, processor, timings, bytes.decodeToString().trim())
        } finally {
            // This run's pool goes, whatever the decode did: its workers exit (they were pinned on a fast-cores run), and the
            // thread that measured had its own affinity put back by decode. Dictation's next start makes its pool again.
            Whisper.threadPool(handle, 0, 0)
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
