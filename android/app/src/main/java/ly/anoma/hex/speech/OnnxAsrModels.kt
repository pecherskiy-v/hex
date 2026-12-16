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
    /** [spoken]: the language Labs › Automatic listens for the language chose, when it chose one. */
    data class Text(val text: String, val spoken: DictationLanguage? = null) : OnnxRun
    data object LoadFailed : OnnxRun
    data object Failed : OnnxRun
}

/** What a model on the phone is to FluidDictation's routing: whether its files are on the phone ([present]), whether a
 * dictation with these options is theirs to write ([applies]), and the Recognizer-like loading and decoding of one.
 * The onnx-asr models ([NemoTdtModel], [GigaAmModel]) and whisper.cpp's ([WhisperModel]) all answer to it. */
internal interface LocalRecognizer {
    val label: String
    fun present(app: Context): Boolean
    fun applies(options: SpeechOptions): Boolean
    /** Loads the model if it isn't; whether it read one now. */
    fun prepare(app: Context): Boolean
    /** [options] carry the language and the custom vocabulary, for the models that take them ([WhisperModel]). */
    fun decode(app: Context, pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): OnnxRun
    fun abort(job: Long)
    /** Whether [abort] stopped this job's decode (so its failure says nothing about the model). */
    fun abandoned(job: Long): Boolean
    fun spent(job: Long): Spent?
    fun unload()
    /** Frees the model off the caller's thread when Android asks for memory (HexKeyboard's onTrimMemory); a model
     * that isn't loaded, or whose freeing waits for a decode in flight, says nothing back. */
    fun releaseSoon() {}
}

/** Where the model's files live: the app's own external files dir (Android/data/ru.pecherskiy_v.hex/files/models),
 * downloaded from Settings or pushed there with adb, never bundled in the APK. The model is present once every
 * file it needs is. */
internal object OnnxModelFiles {
    fun dir(app: Context, name: String): File = File(app.getExternalFilesDir(null), "models/$name")
    fun present(dir: File, files: List<String>) = missing(dir, files).isEmpty()
    /** The files a model is missing — empty length or unreadable — named, so a failure says which file it was. */
    fun missing(dir: File, files: List<String>) = files.filter { File(dir, it).length() <= 0 }
    /** The files' combined size, for Settings' and setup's line about them. */
    fun footprint(dir: File, files: List<String>): Long = files.sumOf { File(dir, it).length() }
}

private fun cpuMs() = runCatching { android.os.Process.getElapsedCpuTime() }.getOrDefault(-1L)

/** Fluid Speech Pro (FluidVoice-Labs/fluid-speech-pro-onnx, int8): a NeMo Conformer TDT in onnx-asr's format,
 * Russian and English, ported from onnx-asr's NemoConformerTdt. Loads lazily once, on the transcription thread, and
 * stays loaded for the process — its ~750 MB is read one time, not per dictation; only Android asking for memory
 * (onTrimMemory, the keyboard still up) or the input method going away frees it ([releaseSoon]). Load and decode are
 * timed and logged apart, so a slow first dictation says which it was. */
internal open class NemoTdtModel(override val label: String, val dir: String) : LocalRecognizer {
    private val LOG_TAG = "HexSpeech"
    private val files = listOf("nemo128.onnx", "encoder-model.int8.onnx", "encoder-model.int8.onnx.data",
        "decoder_joint-model.int8.onnx", "decoder_joint-model.int8.onnx.data", "vocab.txt", "config.json")

    override fun present(app: Context) = OnnxModelFiles.present(OnnxModelFiles.dir(app, dir), files)

    /** The files the phone doesn't have, named; for the bench's line when they are not all there. */
    fun missing(app: Context): List<String> = OnnxModelFiles.missing(OnnxModelFiles.dir(app, dir), files)

    /** Its files for Settings' and setup's line: whether they are all there, and their combined size. */
    fun status(app: Context) =
        OnnxModelFiles.dir(app, dir).let { FluidSpeechPro.Status(OnnxModelFiles.present(it, files), OnnxModelFiles.footprint(it, files)) }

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
    private val release = Executors.newSingleThreadExecutor { Thread(it, "Hex $dir release").apply { isDaemon = true } }

    /** Why the last load or decode failed — the throwable itself, for the bench and the log; null when the last one
     * worked, nothing has run yet, or the failure left no throwable (a transcript that came back empty). */
    @Volatile var failure: Throwable? = null
        private set

    /** Reads the model if it isn't loaded (FluidDictation checked the files are there); whether it loaded one now. A
     * load that failed isn't retried in this process — every dictation would otherwise pay its wait again. */
    @Synchronized override fun prepare(app: Context): Boolean {
        if (model != null || failed) return false
        return try {
            model = Model(OnnxModelFiles.dir(app, dir), SpeechThreads.threads.coerceAtLeast(1))
            failure = null
            true
        } catch (t: Throwable) {
            // Everything a load can die of is logged whole — class, message and frames — where Huawei's EMUI keeps
            // Log.i but shows Log.w, and Bench writes the same to bench.txt.
            Log.w(LOG_TAG, "$label didn't load", t)
            failure = t
            failed = true
            false
        }
    }

    /** Under the model's lock, so [releaseSoon]'s freeing of it waits for a decode in flight rather than pulling its
     * sessions away mid-run. The load, when this decode had to read the model itself, is timed apart from the decode
     * and both are logged, as the bench is. */
    @Synchronized override fun decode(app: Context, pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): OnnxRun {
        val started = System.nanoTime()
        val loaded = prepare(app)
        val readyAt = System.nanoTime()
        val before = cpuMs()
        var text: String? = null
        var error: Throwable? = null
        model?.let { loaded ->
            try {
                text = loaded.decode(pcm, count, job) { job -> discarded == job }
            } catch (t: Throwable) {
                // A decode that dies says why it dies — logged whole, and kept for the bench to write; only a
                // dictation the person discarded (FluidDictation's [abandoned]) is nobody's failure.
                error = t
            }
        }
        val after = cpuMs()
        val ended = System.nanoTime()
        error?.let { Log.w(LOG_TAG, "$label decode failed", it) }
        failure = error
        Log.i(LOG_TAG, "$label: ${if (loaded) "loaded in ${(readyAt - started) / 1_000_000} ms, " else "already loaded, "}" +
            "decoded in ${(ended - readyAt) / 1_000_000} ms")
        spent = Spent(job, started, ended, if (before < 0 || after < 0) -1L else after - before, null, loaded,
            RanOn.Fluid, SpeechThreads.threads)
        val heard = text
        return when {
            model == null -> OnnxRun.LoadFailed
            heard == null -> OnnxRun.Failed
            else -> OnnxRun.Text(heard)
        }
    }

    override fun abort(job: Long) { discarded = job }
    override fun abandoned(job: Long) = discarded == job
    override fun spent(job: Long) = spent?.takeIf { it.job == job }

    /** Frees the model off the caller's thread, waiting for a decode in flight under the model's lock. */
    override fun releaseSoon() { release.execute(::unload) }

    @Synchronized override fun unload() { model?.close(); model = null; failed = false }
}

/** Fluid Speech Pro (FluidVoice-Labs/fluid-speech-pro, packaged as Valeriy-P/fluid-speech-pro-onnx): the default model. */
internal object FluidSpeechPro : NemoTdtModel("Fluid Speech Pro", "fluid-speech-pro") {
    const val DIR = "fluid-speech-pro"
    /** The default source's manifest, inside the APK — Settings' model list reads the model's size from it
     * without the network; the download itself still asks the source Settings names. */
    const val MANIFEST_ASSET = "models/fluid-speech-pro-manifest.json"
    class Status(val present: Boolean, val bytes: Long)
}

/** A person's own NeMo Conformer TDT model in onnx-asr's layout (the same files as Fluid Speech Pro's), downloaded
 * from the manifest address they gave in Settings into models/custom. */
internal object CustomTdt : NemoTdtModel("Своя модель", "custom") {
    const val DIR = "custom"
}

/** Shared lifecycle for the three GigaAM v4 E2E RNN-T models ([GigaAmV4], the stock model, [GigaAmDev] and
 * [GigaAmDev10K], alesha-pro's fine-tunes of its head): Russian only, one encoder and one bundled 44 KB v4 feature
 * preprocessor copied beside the downloaded weights, loaded lazily once and kept warm until Android asks for memory
 * or another model is chosen. The decode is onnx-asr's GigaamV2Rnnt, ported in [OnnxAsrDecode.rnnt]. */
internal abstract class GigaAmModel(
    override val label: String,
    val dir: String,
    private val ranOn: RanOn,
) : LocalRecognizer {
    private val LOG_TAG = "HexSpeech"

    companion object {
        /** onnx-asr's v4 preprocessor (MIT, Ilya Stupakov), bundled in the APK and copied beside each model's
         * weights: all three variants take the same features. */
        const val PREPROCESSOR_ASSET = "gigaam_v4.onnx"
        /** What each of the three downloads: the encoder is one file in all three manifests (byte-identical), the
         * decoder and joint are the variant's own. */
        val FILES = listOf("encoder.int8.onnx", "decoder.onnx", "joint.onnx", "vocab.txt", "config.json")
    }

    private class Model(dir: File, features: File, threads: Int) {
        private val vocab = AsrVocab(File(dir, "vocab.txt").readText())
        private val config = AsrConfig(File(dir, "config.json").readText())
        private val preprocessor = OnnxAsr.session(features, threads)
        private val encoder = OnnxAsr.session(File(dir, "encoder.int8.onnx"), threads)
        private val decoder = OnnxAsr.session(File(dir, "decoder.onnx"), threads)
        private val joint = OnnxAsr.session(File(dir, "joint.onnx"), threads)

        fun close() { preprocessor.close(); encoder.close(); decoder.close(); joint.close() }
        fun decode(pcm: ShortArray, count: Int, job: Long, abandoned: (Long) -> Boolean): String? =
            OnnxAsrDecode.rnnt(OnnxAsr.environment, preprocessor, encoder, decoder, joint, vocab, config, pcm, count, abandoned, job)
    }

    override fun present(app: Context) = OnnxModelFiles.present(OnnxModelFiles.dir(app, dir), FILES)

    /** Puts the bundled preprocessor beside the downloaded weights, once. */
    private fun preprocessor(app: Context): File {
        val target = File(OnnxModelFiles.dir(app, dir), PREPROCESSOR_ASSET)
        if (target.length() <= 0) app.assets.open("models/$PREPROCESSOR_ASSET").use { input -> target.outputStream().use(input::copyTo) }
        return target
    }

    /** Its files for Settings' line: whether they are all there, and their combined size. */
    fun status(app: Context) =
        OnnxModelFiles.dir(app, dir).let { FluidSpeechPro.Status(OnnxModelFiles.present(it, FILES), OnnxModelFiles.footprint(it, FILES)) }

    /** Russian is all it writes. */
    override fun applies(options: SpeechOptions) = options.spoken == DictationLanguage.Russian

    private var model: Model? = null
    private var failed = false
    @Volatile private var discarded = 0L
    private var spent: Spent? = null
    private val release = Executors.newSingleThreadExecutor { Thread(it, "Hex $dir release").apply { isDaemon = true } }

    @Synchronized override fun prepare(app: Context): Boolean {
        if (model != null || failed) return false
        return try {
            model = Model(OnnxModelFiles.dir(app, dir), preprocessor(app), SpeechThreads.threads.coerceAtLeast(1))
            true
        } catch (t: Throwable) {
            Log.w(LOG_TAG, "$label didn't load", t)
            failed = true
            false
        }
    }

    @Synchronized override fun decode(app: Context, pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): OnnxRun {
        val started = System.nanoTime()
        val loaded = prepare(app)
        val before = cpuMs()
        val text = model?.let { m ->
            try { m.decode(pcm, count, job) { j -> discarded == j } } catch (t: Throwable) { Log.w(LOG_TAG, "$label decode failed", t); null }
        }?.takeIf { discarded != job }
        val after = cpuMs()
        spent = Spent(job, started, System.nanoTime(), if (before < 0 || after < 0) -1L else after - before, null, loaded,
            ranOn, SpeechThreads.threads)
        return when {
            model == null -> OnnxRun.LoadFailed
            text == null -> OnnxRun.Failed
            else -> OnnxRun.Text(text)
        }
    }

    override fun abort(job: Long) { discarded = job }
    override fun abandoned(job: Long) = discarded == job
    override fun spent(job: Long) = spent?.takeIf { it.job == job }
    @Synchronized override fun unload() { model?.close(); model = null; failed = false }
    override fun releaseSoon() { release.execute(::unload) }
}

/** GigaAM v4 (ai-sage/GigaAM-v4, E2E RNN-T, int8 encoder + fp32 head): the stock model, Russian with capital
 * letters and punctuation. Hex converts it to ONNX itself (tools/gigaam-dev-onnx/convert.py --variant v4). */
internal object GigaAmV4 : GigaAmModel(label = "GigaAM v4", dir = "gigaam-v4", ranOn = RanOn.GigaAmV4) {
    const val DIR = "gigaam-v4"
    /** The download's manifest, inside the APK: the files come from Valeriy-P/gigaam-v4-onnx on Hugging Face. */
    const val MANIFEST_ASSET = "models/gigaam-v4-manifest.json"
}

/** GigaAM-Dev (alesha-pro/GigaAM-Dev-GGUF, fine-tuned ai-sage/GigaAM-v4 E2E RNN-T, int8 encoder + fp32 head):
 * Russian with developer terminology in Latin script. */
internal object GigaAmDev : GigaAmModel(label = "GigaAM-Dev", dir = "gigaam-dev", ranOn = RanOn.GigaAmDev) {
    const val DIR = "gigaam-dev"
    /** The download's manifest, inside the APK: the files come from Valeriy-P/gigaam-dev-onnx on Hugging Face. */
    const val MANIFEST_ASSET = "models/gigaam-dev-manifest.json"
}

/** GigaAM-Dev 10K (alesha-pro/GigaAM-Dev-GGUF, GigaAM-Dev-10K-Q8_0.gguf: the same fine-tune with 10,000 more
 * terms): experimental — more terminology recalled, and more Latin script on ordinary speech. */
internal object GigaAmDev10K : GigaAmModel(label = "GigaAM-Dev 10K", dir = "gigaam-dev-10k", ranOn = RanOn.GigaAmDev10K) {
    const val DIR = "gigaam-dev-10k"
    /** The download's manifest, inside the APK: the files come from Valeriy-P/gigaam-dev-10k-onnx on Hugging Face. */
    const val MANIFEST_ASSET = "models/gigaam-dev-10k-manifest.json"
}
