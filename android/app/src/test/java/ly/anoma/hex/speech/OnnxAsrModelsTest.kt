package ly.anoma.hex.speech

import ai.onnxruntime.OrtEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Fluid Speech Pro's decode path runs here against the real int8 files, when they are on this machine
 * (~/hex-models/fluid-speech-pro, with onnx-asr's preprocessor ONNX beside them) and big-223254-16k.wav is in
 * /private/tmp/claude-501: the text is what onnx-asr's Python wrote for the same clip, so the port is checked
 * end to end before a phone ever runs it. The three GigaAM v4 variants run against ~/hex-models/gigaam-onnx/{v4,
 * dev,dev10k} (what tools/gigaam-dev-onnx/convert.py builds) on the five clips in tests/fixtures/gigaam-dev, with
 * the bundled v4 preprocessor: the texts are what the int8 ONNX wrote beside the PyTorch model and the GGUF when
 * convert.py --validate ran them. Without the files the tests skip, as a checkout without them must still build
 * and pass. */
class OnnxAsrModelsTest {
    private fun models() = File(System.getProperty("user.home"), "hex-models")
    private fun wav(): Pair<ShortArray, Int>? {
        val file = File("/private/tmp/claude-501/big-223254-16k.wav")
        return if (file.isFile) pcm(file.readBytes()) else null
    }

    /** The data chunk only: a clip may carry metadata chunks before or after it, and reading them as samples would
     * shift the encoder. */
    private fun pcm(bytes: ByteArray): Pair<ShortArray, Int>? {
        fun le(at: Int) = (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or
            ((bytes[at + 2].toInt() and 0xff) shl 16) or ((bytes[at + 3].toInt() and 0xff) shl 24)
        if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        // Past "RIFF", its size and the "WAVE" form type: the chunks start at 12.
        var at = 12
        while (at + 8 <= bytes.size) {
            val id = String(bytes, at, 4, Charsets.US_ASCII)
            val length = le(at + 4)
            if (id != "data") { at += 8 + length + (length and 1); continue }
            val samples = ShortArray(length / 2)
            for (i in samples.indices) samples[i] = ((bytes[at + 8 + 2 * i].toInt() and 0xff) or (bytes[at + 8 + 2 * i + 1].toInt() shl 8)).toShort()
            return samples to samples.size
        }
        return null
    }

    private fun session(dir: File, name: String) =
        OrtEnvironment.getEnvironment().createSession(File(dir, name).absolutePath)

    @Test
    fun fluidSpeechProWritesWhatOnnxAsrWrote() {
        val dir = File(models(), "fluid-speech-pro")
        assumeTrue(dir.isDirectory)
        val (pcm, count) = wav() ?: return assumeTrue(false)
        val vocab = AsrVocab(File(dir, "vocab.txt").readText())
        val config = AsrConfig(File(dir, "config.json").readText())
        assertEquals(128, config.featuresSize)
        session(dir, "nemo128.onnx").use { preprocessor ->
        session(dir, "encoder-model.int8.onnx").use { encoder ->
        session(dir, "decoder_joint-model.int8.onnx").use { decoderJoint ->
            val text = OnnxAsrDecode.tdt(OrtEnvironment.getEnvironment(), preprocessor, encoder, decoderJoint, vocab, config,
                pcm, count, { _ -> false }, 0)
            assertEquals("Для модели, которые у нас поддерживает ASR режим, нам очень важно их отдельно еще раз проверить, " +
                "чтобы возможно выбрать. Ну, мне бы достаточно... сильно бы хотелось, чтобы была модель с таким режимом " +
                "лайф режимом, так его назовем. Но если они ни одна не справиться по качеству с Fluid Speech Pro, то это " +
                "провал, и я не знаю, что делать. Ну, возможно, попробовать самим решить этот вопрос. Мы же умеем и " +
                "квантование делать, и движки подготавливать, кучу раз на всяких действий умеем делать. И, наверное, мы бы " +
                "смогли переобучить или дообучить модель, чтобы она или поменять режим архитектурный, чтобы она " +
                "поддерживала вот этот режим АСР.", text)
        } } }
    }

    /** The GigaAM v4 RNN-T decode against the files tools/gigaam-dev-onnx/convert.py builds under
     * ~/hex-models/gigaam-onnx/<variant>, with the bundled v4 preprocessor, on the five clips in
     * tests/fixtures/gigaam-dev: the texts are what the int8 ONNX wrote when convert.py --validate ran the same
     * clips through the PyTorch model and the GGUF (transcribe-cli) beside it. Without the files the test skips. */
    private fun gigaAmWrites(dirName: String, expected: List<Pair<String, String>>) {
        val dir = File(models(), "gigaam-onnx/$dirName")
        assumeTrue(dir.isDirectory)
        val assets = File("src/main/assets/models")
        assumeTrue(File(assets, GigaAmModel.PREPROCESSOR_ASSET).isFile)
        val vocab = AsrVocab(File(dir, "vocab.txt").readText())
        val config = AsrConfig(File(dir, "config.json").readText())
        assertEquals(1025, vocab.tokens.size)
        assertEquals(1024, vocab.blank)
        assertEquals(64, config.featuresSize)
        assertEquals(10, config.maxTokensPerStep)
        session(assets, GigaAmModel.PREPROCESSOR_ASSET).use { preprocessor ->
        session(dir, "encoder.int8.onnx").use { encoder ->
        session(dir, "decoder.onnx").use { decoder ->
        session(dir, "joint.onnx").use { joint ->
            for ((name, text) in expected) {
                val bytes = requireNotNull(javaClass.classLoader!!.getResourceAsStream(name)) { "missing fixture $name" }.use { it.readBytes() }
                val (pcm, count) = requireNotNull(pcm(bytes)) { "no data chunk in $name" }
                val heard = OnnxAsrDecode.rnnt(OrtEnvironment.getEnvironment(), preprocessor, encoder, decoder, joint,
                    vocab, config, pcm, count, { _ -> false }, 0)
                assertEquals("$dirName/$name", text, heard)
            }
        } } } }
    }

    @Test
    fun gigaAmV4WritesWhatTheStockModelWrote() {
        // The stock v4: PyTorch, the int8 ONNX and the stock Q8_0 GGUF all wrote these (5/5).
        gigaAmWrites("v4", listOf(
            "test1.wav" to "Запусти докер-контейнер и собери проект через.",
            "test2.wav" to "Открой пул реквест в гитхабе и проверь сию пайплей.",
            "test3.wav" to "Модель ВиЭЛМ работает на ВЛМ, а токенизатор Сент.",
            "test4.wav" to "Claude Code пишет код на Kotlin, а GitHub Actions запускает тесты.",
            "test5.wav" to "Нужно дообучить трансформер на GPU и закоммитить изменения в репозиторий.",
        ))
    }

    @Test
    fun gigaAmDevWritesWhatTheGgufWrote() {
        // GigaAM-Dev: PyTorch with the fine-tuned tensors, the int8 ONNX and the Q8_0 GGUF all wrote these (5/5).
        gigaAmWrites("dev", listOf(
            "test1.wav" to "Запусти докер-контейнер и собери проект через Gre.",
            "test2.wav" to "Открой пул реквест в гитхабе и проверь сию пайплей.",
            "test3.wav" to "Модель VLM работает на VLLM.",
            "test4.wav" to "Claude Code пишет код на Kotlin, а GitHub Actions запускает тесты.",
            "test5.wav" to "Нужно дообучить трансформер на GPU и закоммитить изменения в репозиторий.",
        ))
    }

    @Test
    fun gigaAmDev10KWritesWhatTheInt8OnnxWrote() {
        // GigaAM-Dev 10K: 4/5 as the others. On test3 the int8 encoder stops at "vLLM." where PyTorch and the
        // Q8_0 GGUF go on to hallucinate "окенизатор Сент-Спис" over the clip's spelled-out letters; every int8
        // recipe tried did the same, so the phone's text is this one — the reference sentence, in fact.
        gigaAmWrites("dev10k", listOf(
            "test1.wav" to "Запусти докер-контейнер и собери проект через Gridle.",
            "test2.wav" to "Открой пул реквест в гитхабе и проверь сию пайплей.",
            "test3.wav" to "Модель ВЛМ работает на vLLM.",
            "test4.wav" to "Claude Code пишет код на Kotlin, а GitHub Actions запускает тесты.",
            "test5.wav" to "Нужно дообучить трансформер на GPU и закоммитить изменения в репозиторий.",
        ))
    }
}
