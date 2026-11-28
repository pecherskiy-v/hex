package ly.anoma.hex.speech

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/** The onnx-runtime Android session Fluid Speech Pro runs on: one environment for the process, and session options
 * as the requirements ask — [SpeechThreads.threads] intra-op threads (one per fast core the kernel rates, at most
 * four), XNNPACK where onnx-runtime has it, else the CPU provider. */
internal object OnnxAsr {
    private const val LOG_TAG = "HexSpeech"
    val environment: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }

    fun session(file: File, threads: Int): OrtSession = try {
        environment.createSession(file.absolutePath, options(threads, xnnpack = true))
    } catch (e: Exception) {
        // XNNPACK refused the graph, or this build lacks it: the CPU provider runs these models too.
        Log.w(LOG_TAG, "ONNX Runtime without XNNPACK for ${file.name}: ${e.javaClass.simpleName}")
        environment.createSession(file.absolutePath, options(threads, xnnpack = false))
    }

    private fun options(threads: Int, xnnpack: Boolean) = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setInterOpNumThreads(1)
        if (xnnpack) try {
            addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
        } catch (_: Exception) {}
    }
}

/** What a dictation on the onnx-asr model came to: it wrote [Text]'s text, or its load failed ([LoadFailed]; its
 * files not being there is known before, in FluidDictation's routing) or it ran and failed ([Failed]: an unusable
 * decode, or one the person discarded). */
internal sealed interface OnnxRun {
    data class Text(val text: String) : OnnxRun
    data object LoadFailed : OnnxRun
    data object Failed : OnnxRun
}

/** What Fluid Speech Pro is to FluidDictation's routing: whether its files are on the phone ([present]), whether a
 * dictation with these options is theirs to write ([applies]), and the Recognizer-like loading and decoding of one. */
internal interface OnnxAsrRecognizer {
    val label: String
    fun present(app: Context): Boolean
    fun applies(options: SpeechOptions): Boolean
    /** Loads the model if it isn't; whether it read one now. */
    fun prepare(app: Context): Boolean
    fun decode(app: Context, pcm: ShortArray, count: Int, job: Long): OnnxRun
    fun abort(job: Long)
    /** Whether [abort] stopped this job's decode (so its failure says nothing about the model). */
    fun abandoned(job: Long): Boolean
    fun spent(job: Long): Spent?
    fun unload()
}

/** Where the model's files live: the app's own external files dir (Android/data/ly.anoma.hex/files/models), pushed
 * there with adb rather than bundled in the APK. The model is present once every file it needs is. */
internal object OnnxModelFiles {
    fun dir(app: Context, name: String): File = File(app.getExternalFilesDir(null), "models/$name")
    fun present(dir: File, files: List<String>) = files.all { File(dir, it).length() > 0 }
    /** The files' combined size, for Settings' and setup's line about them. */
    fun footprint(dir: File, files: List<String>): Long = files.sumOf { File(dir, it).length() }
}

private fun cpuMs() = runCatching { android.os.Process.getElapsedCpuTime() }.getOrDefault(-1L)

/** Fluid Speech Pro (FluidVoice-Labs/fluid-speech-pro-onnx, int8): a NeMo Conformer TDT in onnx-asr's format,
 * Russian and English, ported from onnx-asr's NemoConformerTdt. Loads lazily once, on the transcription thread, and
 * stays loaded for the process — its ~750 MB is read one time, not per dictation; only Android asking for memory
 * (onTrimMemory, the keyboard still up) or the input method going away frees it ([releaseSoon]). Load and decode are
 * timed and logged apart, so a slow first dictation says which it was. */
internal object FluidSpeechPro : OnnxAsrRecognizer {
    override val label = "Fluid Speech Pro"
    const val DIR = "fluid-speech-pro"
    private val files = listOf("nemo128.onnx", "encoder-model.int8.onnx", "encoder-model.int8.onnx.data",
        "decoder_joint-model.int8.onnx", "decoder_joint-model.int8.onnx.data", "vocab.txt", "config.json")

    override fun present(app: Context) = OnnxModelFiles.present(OnnxModelFiles.dir(app, DIR), files)

    /** Its files for Settings' and setup's line: whether they are all there, and their combined size. */
    fun status(app: Context) =
        OnnxModelFiles.dir(app, DIR).let { Status(OnnxModelFiles.present(it, files), OnnxModelFiles.footprint(it, files)) }
    class Status(val present: Boolean, val bytes: Long)

    /** It writes Russian and English, the only languages it knows. */
    override fun applies(options: SpeechOptions) = options.spoken in LANGUAGES
    private val LANGUAGES = setOf(DictationLanguage.Russian, DictationLanguage.English)

    private class Model(dir: File, threads: Int) {
        val vocab = AsrVocab(File(dir, "vocab.txt").readText())
        val config = AsrConfig(File(dir, "config.json").readText())
        private val preprocessor = OnnxAsr.session(File(dir, "nemo128.onnx"), threads)
        private val encoder = OnnxAsr.session(File(dir, "encoder-model.int8.onnx"), threads)
        private val decoderJoint = OnnxAsr.session(File(dir, "decoder_joint-model.int8.onnx"), threads)

        fun close() { preprocessor.close(); encoder.close(); decoderJoint.close() }

        fun decode(pcm: ShortArray, count: Int, job: Long, abandoned: (Long) -> Boolean): String? =
            OnnxAsrDecode.tdt(OnnxAsr.environment, preprocessor, encoder, decoderJoint, vocab, config, pcm, count, abandoned, job)
    }

    private var model: Model? = null
    private var failed = false
    @Volatile private var discarded = 0L
    private var spent: Spent? = null
    private val release = Executors.newSingleThreadExecutor { Thread(it, "Hex fluid release").apply { isDaemon = true } }

    /** Reads the model if it isn't loaded (FluidDictation checked the files are there); whether it loaded one now. A
     * load that failed isn't retried in this process — every dictation would otherwise pay its wait again. */
    @Synchronized override fun prepare(app: Context): Boolean {
        if (model != null || failed) return false
        return try {
            model = Model(OnnxModelFiles.dir(app, DIR), SpeechThreads.threads.coerceAtLeast(1))
            true
        } catch (e: Exception) {
            Log.w("HexSpeech", "Fluid Speech Pro didn't load: ${e.javaClass.simpleName}: ${e.message}")
            failed = true
            false
        }
    }

    /** Under the model's lock, so [releaseSoon]'s freeing of it waits for a decode in flight rather than pulling its
     * sessions away mid-run. The load, when this decode had to read the model itself, is timed apart from the decode
     * and both are logged, as the bench is. */
    @Synchronized override fun decode(app: Context, pcm: ShortArray, count: Int, job: Long): OnnxRun {
        val started = System.nanoTime()
        val loaded = prepare(app)
        val readyAt = System.nanoTime()
        val before = cpuMs()
        val text = model?.let { runCatching { it.decode(pcm, count, job) { job -> discarded == job } }.getOrNull() }
        val after = cpuMs()
        val ended = System.nanoTime()
        Log.i("HexSpeech", "$label: ${if (loaded) "loaded in ${(readyAt - started) / 1_000_000} ms, " else "already loaded, "}" +
            "decoded in ${(ended - readyAt) / 1_000_000} ms")
        spent = Spent(job, started, ended, if (before < 0 || after < 0) -1L else after - before, loaded,
            RanOn.Fluid, SpeechThreads.threads)
        return when {
            model == null -> OnnxRun.LoadFailed
            text == null -> OnnxRun.Failed
            else -> OnnxRun.Text(text)
        }
    }

    override fun abort(job: Long) { discarded = job }
    override fun abandoned(job: Long) = discarded == job
    override fun spent(job: Long) = spent?.takeIf { it.job == job }

    /** Frees the model off the caller's thread, waiting for a decode in flight under the model's lock. */
    fun releaseSoon() { release.execute(::unload) }

    @Synchronized override fun unload() { model?.close(); model = null; failed = false }
}
