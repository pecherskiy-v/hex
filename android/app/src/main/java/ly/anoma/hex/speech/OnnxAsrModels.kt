package ly.anoma.hex.speech

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.io.File

/** The onnx-runtime Android sessions the two extra dictation models run on: one environment for the process, and
 * session options as the requirements ask — [SpeechModel.threads] intra-op threads (one per fast core the kernel
 * rates, at most four), XNNPACK where onnx-runtime has it, else the CPU provider. */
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

/** What a dictation on one of the two onnx-asr models came to: it wrote [Text]'s text, or its load failed
 * ([LoadFailed]; its files not being there is known before, in OnnxDictation's routing) or it ran and failed
 * ([Failed]: an unusable decode, or one the person discarded). Mirrors SpeechRouting's EnglishResult. */
internal sealed interface OnnxRun {
    data class Text(val text: String) : OnnxRun
    data object LoadFailed : OnnxRun
    data object Failed : OnnxRun
}

/** What the two onnx-asr models are to OnnxDictation's routing: whether their files are on the phone
 * ([present]), whether a dictation with these options is theirs to write ([applies]), and the Recognizer-like
 * loading and decoding of one, kept warm between dictations. */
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
    fun spent(job: Long): SpeechModel.Spent?
    fun unload()
}

/** A dictation's times for Labs › Diagnostics, kept the way SpeechModel keeps them: only the last decode's, keyed by
 * its job. whisper.cpp's split doesn't exist here, so timings are null; [loaded] says whether this decode had to read
 * the model itself; ran is RanOn.Onnx, so Labs › Pick the English model for this phone never measures it. */
internal class OnnxSpent(job: Long, startedAt: Long, endedAt: Long, cpuMs: Long, loaded: Boolean, threads: Int) {
    val spent = SpeechModel.Spent(job, startedAt, endedAt, cpuMs, null, loaded, RanOn.Onnx, threads)
}

/** Where the two models' files live: the app's own external files dir (Android/data/ly.anoma.hex/files/models),
 * pushed there with adb rather than bundled in the APK. A model is present once every file it needs is. */
internal object OnnxModelFiles {
    fun dir(app: Context, name: String): File = File(app.getExternalFilesDir(null), "models/$name")
    fun present(dir: File, files: List<String>) = files.all { File(dir, it).length() > 0 }
}

private fun cpuMs() = runCatching { android.os.Process.getElapsedCpuTime() }.getOrDefault(-1L)

/** Fluid Speech Pro (FluidVoice-Labs/fluid-speech-pro-onnx, int8): a NeMo Conformer TDT in onnx-asr's format,
 * Russian and English, ported from onnx-asr's NemoConformerTdt. Loads lazily once, on the transcription thread, and
 * stays warm; OnnxDictation frees it when another model is dictated with. */
internal object FluidSpeechPro : OnnxAsrRecognizer {
    override val label = "Fluid Speech Pro"
    const val DIR = "fluid-speech-pro"
    private val files = listOf("nemo128.onnx", "encoder-model.int8.onnx", "encoder-model.int8.onnx.data",
        "decoder_joint-model.int8.onnx", "decoder_joint-model.int8.onnx.data", "vocab.txt", "config.json")

    override fun present(app: Context) = OnnxModelFiles.present(OnnxModelFiles.dir(app, DIR), files)

    /** It writes Russian and English, the only languages it knows: one language asked for by name (it can't choose
     * among Automatic's candidates), and nothing translated. */
    override fun applies(options: SpeechOptions) = !options.translate && options.candidates.size <= 1 &&
        options.spoken in LANGUAGES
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
    private var spent: SpeechModel.Spent? = null

    /** Reads the model if it isn't loaded (OnnxDictation checked the files are there); whether it loaded one now. A
     * load that failed isn't retried in this process — every dictation would otherwise pay its wait again. */
    @Synchronized override fun prepare(app: Context): Boolean {
        if (model != null || failed) return false
        return try {
            model = Model(OnnxModelFiles.dir(app, DIR), SpeechModel.threads.coerceAtLeast(1))
            true
        } catch (e: Exception) {
            Log.w("HexSpeech", "Fluid Speech Pro didn't load: ${e.javaClass.simpleName}: ${e.message}")
            failed = true
            false
        }
    }

    /** Under the model's lock, so OnnxDictation's switch to the other model (which frees this one) waits for a
     * decode in flight rather than pulling its sessions away mid-run. */
    @Synchronized override fun decode(app: Context, pcm: ShortArray, count: Int, job: Long): OnnxRun {
        val started = System.nanoTime()
        val loaded = prepare(app)
        val before = cpuMs()
        val text = model?.let { runCatching { it.decode(pcm, count, job) { job -> discarded == job } }.getOrNull() }
        val after = cpuMs()
        spent = OnnxSpent(job, started, System.nanoTime(), if (before < 0 || after < 0) -1L else after - before, loaded,
            SpeechModel.threads).spent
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
}

/** GigaAM v3 CTC (istupakov/gigaam-v3-onnx, int8): Russian only, the fast fallback, ported from onnx-asr's
 * GigaamV2Ctc. Loads lazily once, on the transcription thread, and stays warm. */
internal object GigaAm : OnnxAsrRecognizer {
    override val label = "GigaAM"
    const val DIR = "gigaam"
    private val files = listOf("gigaam_v3.onnx", "v3_ctc.int8.onnx", "v3_vocab.txt", "config.json")

    override fun present(app: Context) = OnnxModelFiles.present(OnnxModelFiles.dir(app, DIR), files)

    /** Russian is all it writes: it runs for a Russian dictation asked for by name, not among Automatic's candidates,
     * and never for a translated one. */
    override fun applies(options: SpeechOptions) = !options.translate && options.candidates.size <= 1 &&
        options.spoken == DictationLanguage.Russian

    private class Model(dir: File, threads: Int) {
        val vocab = AsrVocab(File(dir, "v3_vocab.txt").readText())
        private val config = AsrConfig(File(dir, "config.json").readText())
        private val preprocessor = OnnxAsr.session(File(dir, "gigaam_v3.onnx"), threads)
        private val model = OnnxAsr.session(File(dir, "v3_ctc.int8.onnx"), threads)

        fun close() { preprocessor.close(); model.close() }

        fun decode(pcm: ShortArray, count: Int): String? =
            OnnxAsrDecode.ctc(OnnxAsr.environment, preprocessor, model, vocab, config, pcm, count)
    }

    private var model: Model? = null
    private var failed = false
    @Volatile private var discarded = 0L
    private var spent: SpeechModel.Spent? = null

    @Synchronized override fun prepare(app: Context): Boolean {
        if (model != null || failed) return false
        return try {
            model = Model(OnnxModelFiles.dir(app, DIR), SpeechModel.threads.coerceAtLeast(1))
            true
        } catch (e: Exception) {
            Log.w("HexSpeech", "GigaAM didn't load: ${e.javaClass.simpleName}: ${e.message}")
            failed = true
            false
        }
    }

    /** Under the model's lock, as Fluid Speech Pro's is: a switch to the other model waits for this decode. */
    @Synchronized override fun decode(app: Context, pcm: ShortArray, count: Int, job: Long): OnnxRun {
        val started = System.nanoTime()
        val loaded = prepare(app)
        val before = cpuMs()
        val text = model?.let { runCatching { it.decode(pcm, count) }.getOrNull() }
            // One encoder run can't stop halfway; a job aborted while it ran is simply not delivered.
            ?.takeIf { discarded != job }
        val after = cpuMs()
        spent = OnnxSpent(job, started, System.nanoTime(), if (before < 0 || after < 0) -1L else after - before, loaded,
            SpeechModel.threads).spent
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
}
