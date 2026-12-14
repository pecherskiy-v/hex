package ly.anoma.hex.speech

import ai.onnxruntime.OrtEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Fluid Speech Pro's decode path runs here against the real int8 files, when they are on this machine
 * (~/hex-models/fluid-speech-pro, with onnx-asr's preprocessor ONNX beside them) and big-223254-16k.wav is in
 * /private/tmp/claude-501: the text is what onnx-asr's Python wrote for the same clip, so the port is checked
 * end to end before a phone ever runs it. GigaAM-Dev's runs against ~/hex-models/gigaam-dev-onnx (what
 * tools/gigaam-dev-onnx/convert.py builds) on the five clips in tests/fixtures/gigaam-dev, with the bundled v4
 * preprocessor: the texts are what the Q8_0 GGUF and the PyTorch model wrote for the same clips. Without the
 * files the tests skip, as a checkout without them must still build and pass. */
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

    @Test
    fun gigaAmDevWritesWhatTheGgufWrote() {
        val dir = File(models(), "gigaam-dev-onnx")
        assumeTrue(dir.isDirectory)
        val assets = File("src/main/assets/models")
        assumeTrue(File(assets, "gigaam_v4.onnx").isFile)
        val vocab = AsrVocab(File(dir, "vocab.txt").readText())
        val config = AsrConfig(File(dir, "config.json").readText())
        assertEquals(1025, vocab.tokens.size)
        assertEquals(1024, vocab.blank)
        assertEquals(64, config.featuresSize)
        assertEquals(10, config.maxTokensPerStep)
        val expected = listOf(
            "test1.wav" to "Запусти докер-контейнер и собери проект через Gre.",
            "test2.wav" to "Открой пул реквест в гитхабе и проверь сию пайплей.",
            "test3.wav" to "Модель VLM работает на VLLM.",
            "test4.wav" to "Claude Code пишет код на Kotlin, а GitHub Actions запускает тесты.",
            "test5.wav" to "Нужно дообучить трансформер на GPU и закоммитить изменения в репозиторий.",
        )
        session(assets, "gigaam_v4.onnx").use { preprocessor ->
        session(dir, "encoder.int8.onnx").use { encoder ->
        session(dir, "decoder.onnx").use { decoder ->
        session(dir, "joint.onnx").use { joint ->
            for ((name, text) in expected) {
                val bytes = requireNotNull(javaClass.classLoader!!.getResourceAsStream(name)) { "missing fixture $name" }.use { it.readBytes() }
                val (pcm, count) = requireNotNull(pcm(bytes)) { "no data chunk in $name" }
                val heard = OnnxAsrDecode.rnnt(OrtEnvironment.getEnvironment(), preprocessor, encoder, decoder, joint,
                    vocab, config, pcm, count, { _ -> false }, 0)
                assertEquals(name, text, heard)
            }
        } } } }
    }
}
