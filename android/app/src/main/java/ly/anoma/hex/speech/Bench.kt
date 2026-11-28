package ly.anoma.hex.speech

import android.content.Context
import android.os.Build
import android.os.Debug
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import java.util.Locale

/** The debug bench's one run: the lines the log gets (BenchReceiver), the screen shows (debug's
 * BenchActivity) and bench.txt keeps ([append]). Nothing here throws; a problem is a line like the rest. */
internal object Bench {
    /** What a run said and measured. [lines] are the log's lines, [label] the recognizer's own name,
     * [realtime] the wall time as a multiple of the audio's length, and [memory] the process's memory
     * once it finished, each null where the run never got that far. */
    class Run(val lines: List<String>, val model: String, val label: String?, val loadMs: Long?,
                       val wallMs: Long?, val realtime: Double?, val text: String?, val memory: String?)

    /** Transcribes the 16 kHz mono PCM WAV at [path] with [model] ("fluid", "gigaam" or "whisper"),
     * loading the model first and timing that on its own, as a dictation would. */
    fun run(app: Context, model: String, path: String): Run {
        val lines = ArrayList<String>()
        var label: String? = null
        var loadMs: Long? = null
        var wallMs: Long? = null
        var realtime: Double? = null
        var text: String? = null
        try {
            val pcm = readWav(path)
            if (pcm == null) {
                lines += "$model: not a 16 kHz mono PCM WAV: $path"
                return Run(lines, model, label, loadMs, wallMs, realtime, text, memory())
            }
            val seconds = pcm.second / 16_000.0
            lines += "$model: ${seconds}s of audio, ${pcm.first.size} samples, from $path"
            val job = System.nanoTime()
            val started = System.nanoTime()
            when (model) {
                "fluid", "gigaam" -> {
                    val recognizer = if (model == "fluid") FluidSpeechPro else GigaAm
                    label = recognizer.label
                    val loadStarted = System.nanoTime()
                    val loaded = recognizer.prepare(app)
                    loadMs = (System.nanoTime() - loadStarted) / 1_000_000
                    lines += "${recognizer.label}: ${if (loaded) "loaded in $loadMs ms" else "already loaded"}, ${SpeechModel.threads} intra-op threads"
                    text = (recognizer.decode(app, pcm.first, pcm.second, job) as? OnnxRun.Text)?.text
                }
                "whisper" -> {
                    label = "Whisper"
                    text = LocalSpeech(app).decode(pcm.first, pcm.second, SpeechPreferences(app).options(null), job).text
                }
                else -> lines += "unknown model $model (fluid, gigaam or whisper)"
            }
            wallMs = (System.nanoTime() - started) / 1_000_000
            if (text != null) {
                realtime = wallMs / 1000.0 / seconds
                lines += "$model: $wallMs ms wall, ${String.format(Locale.ROOT, "%.2f", realtime)}× real time"
                text.ifBlank { "(nothing recognized)" }.lines().forEach { lines += "$model: $it" }
            } else if (label != null) lines += "$model: $wallMs ms wall, no text (see HexSpeech for why)"
        } catch (e: Exception) {
            lines += "$model: ${e.javaClass.simpleName}: ${e.message}"
        }
        return Run(lines, model, label, loadMs, wallMs, realtime, text, memory())
    }

    /** Appends a run to bench.txt in Hex's own external files dir (Android/data/ly.anoma.hex/files, no
     * permission to ask for): the time, the phone, the model with its load and wall times, the real time
     * the audio ran, the process's memory and the text under it. Huawei's EMUI drops the log's own lines
     * and stops background broadcasts reaching the receiver, so the file is what a run leaves behind
     * either way; adb pull the file, or read it in any file manager that shows Android/data. */
    fun append(context: Context, run: Run) {
        val line = listOfNotNull(
            Instant.now().toString(),
            "${Build.BRAND} ${Build.MODEL}".trim(),
            run.model + (run.label?.let { " ($it)" } ?: ""),
            run.loadMs?.let { "load $it ms" },
            run.wallMs?.let { "wall $it ms" },
            run.realtime?.let { String.format(Locale.ROOT, "%.2f× real time", it) },
            run.memory,
        ).joinToString(", ")
        val text = (run.text?.ifBlank { "(nothing recognized)" } ?: "no text").lines().joinToString("\n") { "  $it" }
        try {
            File(context.getExternalFilesDir(null), "bench.txt").appendText("$line\n$text\n")
        } catch (_: Exception) {
            // Nothing to fall back to but the log, which is what this file is for.
        }
    }

    /** The process's memory after a run, in MB: the PSS Android's own tools read ([Debug.getMemoryInfo],
     * what ActivityManager.getProcessMemoryInfo answers with too) and the kernel's high-water mark for
     * resident memory, the peak RSS the run reached. */
    private fun memory(): String? = try {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        val peak = File("/proc/self/status").readLines().firstOrNull { it.startsWith("VmHWM:") }
            ?.split(Regex("\\s+"))?.getOrNull(1)?.toLong()?.div(1024.0)
        "pss ${String.format(Locale.ROOT, "%.0f", info.totalPss / 1024.0)} MB" +
            (peak?.let { ", peak rss ${String.format(Locale.ROOT, "%.0f", it)} MB" } ?: "")
    } catch (_: Exception) {
        null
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
}
