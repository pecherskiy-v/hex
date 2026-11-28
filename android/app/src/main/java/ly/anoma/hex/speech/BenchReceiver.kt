package ly.anoma.hex.speech

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import ly.anoma.hex.BuildConfig
import java.io.File
import java.io.RandomAccessFile

/** Debug builds' dictation benchmark, reached from adb rather than Hex's own screens:
 * `adb shell am broadcast -a ly.anoma.hex.BENCH --es model fluid --es path /path/to/clip.wav`
 * (also "gigaam" and "whisper"; the WAV is 16 kHz mono PCM). It transcribes the file on the model asked for and
 * logs the text with its wall time and the audio's length, to tag HexBench — measuring the phone, not a person
 * speaking. Registered in the debug manifest only, and it does nothing outside debug and preview builds. */
internal class BenchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!BuildConfig.DIAGNOSTICS) return
        val app = context.applicationContext
        val model = intent.getStringExtra("model") ?: "fluid"
        val path = intent.getStringExtra("path") ?: return
        val pending = goAsync()
        Thread({
            try {
                val pcm = readWav(path) ?: run { Log.i(TAG, "$model: not a 16 kHz mono PCM WAV: $path"); return@Thread }
                Log.i(TAG, "$model: ${pcm.second / 16_000.0}s of audio, ${pcm.first.size} samples, from $path")
                val job = System.nanoTime()
                val started = System.nanoTime()
                val text = when (model) {
                    "fluid" -> bench(app, FluidSpeechPro, pcm.first, pcm.second, job)
                    "gigaam" -> bench(app, GigaAm, pcm.first, pcm.second, job)
                    "whisper" -> LocalSpeech(app).decode(pcm.first, pcm.second, SpeechPreferences(app).options(null), job).text
                    else -> null.also { Log.i(TAG, "unknown model $model (fluid, gigaam or whisper)") }
                }
                val ms = (System.nanoTime() - started) / 1_000_000
                if (text != null) {
                    Log.i(TAG, "$model: $ms ms wall, ${String.format(java.util.Locale.ROOT, "%.2f", ms / (pcm.second / 16_000.0))}× real time")
                    text.ifBlank { "(nothing recognized)" }.lines().forEach { Log.i(TAG, "$model: $it") }
                } else Log.i(TAG, "$model: no text (see HexSpeech for why)")
            } catch (e: Exception) {
                Log.i(TAG, "$model: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                pending.finish()
            }
        }, "Hex bench").start()
    }

    /** Loads the model (timed on its own), then decodes, as a dictation would. */
    private fun bench(app: Context, model: OnnxAsrRecognizer, pcm: ShortArray, count: Int, job: Long): String? {
        val loadStarted = System.nanoTime()
        val loaded = model.prepare(app)
        val loadMs = (System.nanoTime() - loadStarted) / 1_000_000
        Log.i(TAG, "${model.label}: ${if (loaded) "loaded in $loadMs ms" else "already loaded"}, ${SpeechModel.threads} intra-op threads")
        return when (val run = model.decode(app, pcm, count, job)) {
            is OnnxRun.Text -> run.text
            else -> null
        }
    }

    /** A 16 kHz mono 16-bit WAV, as a dictation's samples; null for anything else. */
    private fun readWav(path: String): Pair<ShortArray, Int>? = try {
        RandomAccessFile(File(path), "r").use { file ->
            fun le(b: ByteArray, at: Int) = (b[at].toInt() and 0xff) or ((b[at + 1].toInt() and 0xff) shl 8) or
                ((b[at + 2].toInt() and 0xff) shl 16) or ((b[at + 3].toInt() and 0xff) shl 24)
            val header = ByteArray(8)
            fun chunk(): Pair<String, Int> {
                file.readFully(header)
                return String(header, 0, 4, Charsets.US_ASCII) to le(header, 4)
            }
            if (chunk().first != "RIFF") return null
            file.skipBytes(4) // "WAVE"
            var rate = -1; var channels = -1; var bits = -1; var data: ByteArray? = null
            while (file.filePointer + 8 <= file.length()) {
                val (id, length) = chunk()
                when (id) {
                    "fmt " -> {
                        val fmt = ByteArray(length)
                        file.readFully(fmt)
                        channels = fmt[2].toInt() and 0xff
                        rate = le(fmt, 4)
                        bits = fmt[14].toInt() and 0xff
                    }
                    "data" -> {
                        val bytes = ByteArray(length.coerceAtMost((file.length() - file.filePointer).toInt()))
                        file.readFully(bytes)
                        data = bytes
                    }
                    else -> file.skipBytes(length + (length and 1))
                }
            }
            val bytes = data ?: return null
            if (channels != 1 || rate != 16_000 || bits != 16) return null
            val samples = ShortArray(bytes.size / 2)
            for (i in samples.indices) samples[i] = ((bytes[2 * i].toInt() and 0xff) or (bytes[2 * i + 1].toInt() shl 8)).toShort()
            samples to samples.size
        }
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val TAG = "HexBench"
    }
}
