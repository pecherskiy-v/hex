package ly.anoma.hex.speech

import ai.onnxruntime.OrtEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

/** The two models' decode paths run here against the real int8 files, when they are on this machine
 * (~/hex-models/fluid-speech-pro and ~/hex-models/gigaam, with onnx-asr's preprocessor ONNX beside them) and
 * big-223254-16k.wav is in /private/tmp/claude-501: the text is what onnx-asr's Python wrote for the same clip, so
 * the port is checked end to end before a phone ever runs it. Without the files the tests skip, as a checkout
 * without them must still build and pass. */
class OnnxAsrModelsTest {
    private fun models() = File(System.getProperty("user.home"), "hex-models")
    private fun wav(): Pair<ShortArray, Int>? {
        val file = File("/private/tmp/claude-501/big-223254-16k.wav")
        if (!file.isFile) return null
        // The data chunk only: the clip carries metadata after it, and reading it as samples would shift the encoder.
        return RandomAccessFile(file, "r").use { audio ->
            fun le(b: ByteArray, at: Int) = (b[at].toInt() and 0xff) or ((b[at + 1].toInt() and 0xff) shl 8) or
                ((b[at + 2].toInt() and 0xff) shl 16) or ((b[at + 3].toInt() and 0xff) shl 24)
            val header = ByteArray(8)
            fun chunk(): Pair<String, Int> {
                audio.readFully(header)
                return String(header, 0, 4, Charsets.US_ASCII) to le(header, 4)
            }
            if (chunk().first != "RIFF") return null
            audio.skipBytes(4)
            while (audio.filePointer + 8 <= audio.length()) {
                val (id, length) = chunk()
                if (id != "data") { audio.skipBytes(length + (length and 1)); continue }
                val bytes = ByteArray(length)
                audio.readFully(bytes)
                val samples = ShortArray(bytes.size / 2)
                for (i in samples.indices) samples[i] = ((bytes[2 * i].toInt() and 0xff) or (bytes[2 * i + 1].toInt() shl 8)).toShort()
                return samples to samples.size
            }
            null
        }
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
    fun gigaAmWritesWhatOnnxAsrWrote() {
        val dir = File(models(), "gigaam")
        assumeTrue(dir.isDirectory)
        val (pcm, count) = wav() ?: return assumeTrue(false)
        val vocab = AsrVocab(File(dir, "v3_vocab.txt").readText())
        val config = AsrConfig(File(dir, "config.json").readText())
        session(dir, "gigaam_v3.onnx").use { preprocessor ->
        session(dir, "v3_ctc.int8.onnx").use { model ->
            val text = OnnxAsrDecode.ctc(OrtEnvironment.getEnvironment(), preprocessor, model, vocab, config, pcm, count)
            assertEquals("для моделей которые у нас поддерживают йср режим нам очень важно их отдельно еще раз проверить " +
                "чтобы возможно выбрать ну мне бы доста сильно бы хотелось чтобы была модель с таким режимом лайф режимом " +
                "так его назовем но если ни не одна не справится по качеству с флюи пич про то это провал и я не знаю че " +
                "делать ну возможно попробовать самим решить этот вопрос мы же умеем квантование делать и движки " +
                "подготавливать кучу разно всяких действий умеем делать и наверно мы бы смогли да переобучить или до " +
                "обучить модель чтобы она или поменять режим архитектурный чтобы она поддерживала вот этот режим аср", text)
        } }
    }
}
