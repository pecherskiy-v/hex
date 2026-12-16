package ly.anoma.hex.speech

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import ly.anoma.hex.BuildConfig
import ly.anoma.hex.typing.TypingModel
import java.io.File
import java.util.concurrent.Executors

/** Android's available memory below which an English dictation keeps the chosen model, when that is the one loaded,
 * rather than load another: loading is what gets the keyboard's process killed. */
private const val SHORT_OF_MEMORY = 300_000_000L

/** One run of Labs › Diagnostics' speed test: [wallMs] and [cpuMs] (the whole process's processor time) cover the decode
 * alone; [timings] are whisper.cpp's (empty for the faster model, which gives no split); [downloaded] said of the model. */
internal class Measured(val downloaded: Boolean, val wallMs: Long, val cpuMs: Long, val timings: LongArray, val text: String)

/** Faster English dictation's model (Labs): NVIDIA's Parakeet TDT-CTC 110M through transcribe.cpp, in libhexenglish.so,
 * which is loaded the first time this is used, so never while the model isn't chosen or the lab off. One file in
 * models/parakeet, downloaded from the model list (its manifest is inside the APK, pinned by SHA-256), run by
 * [Parakeet]. English only: it writes the English it hears, translates nothing and chooses no language, so a dictation
 * it can't write is the chosen model's ([applies]). Loads lazily once, on the transcription thread, and stays loaded for
 * the process; Android asking for memory (onTrimMemory) or the input method going away frees it ([releaseSoon]). */
internal object ParakeetModel : LocalRecognizer {
    override val label = "Parakeet TDT-CTC 110M"
    const val DIR = "parakeet"
    /** The download's manifest, inside the APK: Settings' model list reads the model's size from it without the network. */
    const val MANIFEST_ASSET = "models/parakeet-manifest.json"
    const val FILE = "parakeet-tdt_ctc-110m-Q8_0.gguf"
    private const val LOG_TAG = "HexSpeech"
    private val files = listOf(FILE)

    override fun present(app: Context) = OnnxModelFiles.present(OnnxModelFiles.dir(app, DIR), files)

    /** Its file for Settings' line: whether it is there, and its size. */
    fun status(app: Context) =
        OnnxModelFiles.dir(app, DIR).let { FluidSpeechPro.Status(OnnxModelFiles.present(it, files), OnnxModelFiles.footprint(it, files)) }

    /** English, neither translated nor chosen among languages: the faster model only writes the English it hears. */
    override fun applies(options: SpeechOptions) =
        options.spoken == DictationLanguage.English && !options.translate && options.candidates.size <= 1

    private var handle = 0L
    private var failed = false
    @Volatile private var discarded = 0L
    private var spent: Spent? = null
    private val release = Executors.newSingleThreadExecutor { Thread(it, "Hex $DIR release").apply { isDaemon = true } }
    /** Whether libhexenglish.so has been loaded in this process: until then nothing touches [Parakeet]. */
    @Volatile private var used = false

    /** Reads the model if it isn't loaded (FluidDictation checked the file is there); whether it loaded one now. A load
     * that failed isn't retried in this process — every dictation would otherwise pay its wait again. */
    @Synchronized override fun prepare(app: Context): Boolean {
        if (handle != 0L || failed) return false
        if (shortOfMemory(app)) return false
        return try {
            handle = Parakeet.load(File(OnnxModelFiles.dir(app, DIR), FILE).absolutePath, SpeechThreads.threads.coerceAtLeast(1))
            used = true
            if (handle == 0L) { Log.w(LOG_TAG, "$label didn't load"); failed = true }
            handle != 0L
        } catch (t: Throwable) {
            // UnsatisfiedLinkError too: a build without libhexenglish.so says so once, and every dictation goes to the
            // chosen model instead.
            Log.w(LOG_TAG, "$label didn't load", t)
            failed = true
            false
        }
    }

    /** The model's text for [pcm], as Faster English dictation writes it: the model's words with their sentence ends
     * restored ([SentenceEnds]) and their numbers as digits, or null when it failed or was abandoned. */
    private fun englishText(app: Context, pcm: ShortArray, count: Int, vocabulary: List<String>, job: Long): String? {
        val decoded = try {
            if (!used) return null
            Parakeet.decode(handle, pcm, count, vocabulary.takeIf { it.isNotEmpty() }?.toTypedArray(), job)
        } catch (t: Throwable) {
            Log.w(LOG_TAG, "$label decode failed", t); null
        }?.decodeToString() ?: return null
        // A formatting step never costs a dictation: if it fails, the model's text goes out as it came.
        val text = try {
            SentenceEnds.restore(decoded, pcm, count) { word -> lowercaseEnglish(app, word) }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "sentence ends skipped: ${e.javaClass.simpleName}")
            decoded.substringBefore('\n')
        }
        return try {
            SpokenNumbers.digits(text, vocabulary)
        } catch (e: Exception) {
            Log.w(LOG_TAG, "numbers as digits skipped: ${e.javaClass.simpleName}")
            text
        }.trim()
    }

    /** English's typing model, shared with the keyboard when both run in the same process, for [SentenceEnds]. */
    private fun lowercaseEnglish(app: Context, word: String): Boolean {
        val model = TypingModel.sharedAsset(app.assets, "en")
        return model.index(word) >= 0 && (model.capitals?.percent(word) ?: -1) < 0 && model.spellings?.of(word) == null
    }

    @Synchronized override fun decode(app: Context, pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): OnnxRun {
        val started = System.nanoTime()
        val loaded = prepare(app)
        val before = cpuMs()
        val text = if (handle != 0L) englishText(app, pcm, count, options.recognitionHints, job) else null
        val after = cpuMs()
        spent = Spent(job, started, System.nanoTime(), if (before < 0 || after < 0) -1L else after - before, null, loaded,
            RanOn.Parakeet, SpeechThreads.threads)
        return when {
            handle == 0L -> OnnxRun.LoadFailed
            text == null -> OnnxRun.Failed
            else -> OnnxRun.Text(text)
        }
    }

    /** Labs › Diagnostics' speed test with this model, as an English dictation with Faster English dictation on runs it
     * (its own thread count, SentenceEnds included): null when the model isn't downloaded or failed. The timing starts
     * once it is open. */
    @Synchronized fun measure(app: Context, pcm: ShortArray, job: Long): Measured? {
        if (!present(app)) return null
        prepare(app)
        if (handle == 0L) return null
        val cpu = cpuMs()
        val started = System.nanoTime()
        val text = englishText(app, pcm, pcm.size, emptyList(), job)
        val wall = (System.nanoTime() - started) / 1_000_000
        val processor = cpuMs().let { if (it < 0 || cpu < 0) -1L else it - cpu }
        return text?.let { Measured(true, wall, processor, LongArray(0), it) }
    }

    override fun abort(job: Long) { discarded = job; if (used) runCatching { Parakeet.abort(job) } }
    override fun abandoned(job: Long) = discarded == job
    override fun spent(job: Long) = spent?.takeIf { it.job == job }
    @Synchronized override fun unload() { if (handle != 0L) runCatching { Parakeet.free(handle) }; handle = 0L; failed = false }
    override fun releaseSoon() { release.execute(::unload) }

    /** What FluidDictation's Faster English route asks: the model's text, or why it can't run. A model not loaded yet
     * is loaded here, as a dictation's decode would ([prepare]), under the same lock. */
    @Synchronized fun english(app: Context, pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): EnglishResult {
        if (handle == 0L) {
            if (!present(app)) return EnglishResult.Unavailable(Unready.NoFile)
            if (failed) return EnglishResult.Unavailable(Unready.LoadFailed)
            if (shortOfMemory(app)) return EnglishResult.Unavailable(Unready.LowMemory)
            prepare(app)
            if (handle == 0L) return EnglishResult.Unavailable(Unready.LoadFailed)
        }
        val text = englishText(app, pcm, count, options.recognitionHints, job)
        return if (text == null) EnglishResult.Failed else EnglishResult.Text(text)
    }

    private fun shortOfMemory(app: Context): Boolean {
        // Debug builds only: "adb shell setprop log.tag.HexLowMemory DEBUG" acts out a shortage, to see the fallback.
        if (BuildConfig.DEBUG && Log.isLoggable("HexLowMemory", Log.DEBUG)) return true
        val info = ActivityManager.MemoryInfo()
        app.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info) ?: return false
        return info.lowMemory || info.availMem < SHORT_OF_MEMORY
    }
}

private fun cpuMs() = runCatching { android.os.Process.getElapsedCpuTime() }.getOrDefault(-1L)
