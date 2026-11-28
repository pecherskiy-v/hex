package ly.anoma.hex.speech

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.UUID

/** Shown when the network server couldn't be reached and the phone's model answered instead; at most once a day,
 * as the low-memory note is. */
internal const val SERVER_UNREACHABLE_NOTE = "Server unreachable: used this phone’s model."

/** Dictation through Settings › Dictation › Network server: each recording goes to the person's own
 * OpenAI-compatible server ([NetworkAsr] says what it is asked and how its address is checked) while it answers,
 * and to [local] — Fluid Speech Pro, the phone's own model — whenever it doesn't (no network, a timeout, an HTTP
 * error, an empty answer). The text comes back through the same [Heard] either way, so everything after the
 * recognizer — the style, the cleanup, the formatting — applies to the server's words exactly as to the phone
 * model's. */
internal class NetworkSpeech(private val app: Context, private val local: Recognizer) : Recognizer {
    private val preferences = SpeechPreferences(app)
    /** Dictations go straight to the phone's model until this time (SystemClock.elapsedRealtime) after the server
     * couldn't be reached, as desktop Hex keeps its fallback: no every-dictation wait for a dead server. */
    @Volatile private var unreachableUntil = 0L
    /** The request in flight, so [abort] can drop it from the main thread. */
    @Volatile private var connection: HttpURLConnection? = null
    /** [abort] dropped the request in flight: its failure says nothing about the server, so it marks nothing. */
    @Volatile private var dropped = false
    /** The server's own decode times for Labs › Diagnostics (RanOn.Server); a local answer is [local]'s. */
    private var spent: Spent? = null

    /** The server's address while the switch is on and it passes the checks; null — and the phone's model answers
     * alone — while the switch is off, no address is set, or the address can't be used (Settings says so there). */
    private fun serverUrl(): String? {
        if (!preferences.networkServer) return null
        val url = preferences.networkUrl
        return url.takeIf { it.isNotEmpty() && NetworkAsr.urlProblem(it) == null }
    }

    /** While the person speaks: /v1/models — the cheapest request the API has — says the server is there, so the
     * phone's model stays unloaded; it doesn't answer, and the model loads now as a dictation always would, ready
     * for the fallback. */
    override fun prepare(options: SpeechOptions): Boolean {
        val url = serverUrl() ?: return local.prepare(options)
        if (!usesServer(url, unreachableUntil, SystemClock.elapsedRealtime())) return local.prepare(options)
        if (probe(url)) return false
        return local.prepare(options)
    }

    override fun decode(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): Heard {
        val url = serverUrl()
        val now = SystemClock.elapsedRealtime()
        dropped = false
        val address = url?.takeIf { usesServer(it, unreachableUntil, now) }
        if (address != null) {
            val started = System.nanoTime()
            val before = cpuMs()
            try {
                val text = transcribe(address, pcm, count, options)
                spent = Spent(job, started, System.nanoTime(), cpuMs(before), false, RanOn.Server, 0)
                return Heard(text)
            } catch (error: Exception) {
                // Never the address, the answer or the words: the failure's shape alone.
                Log.w(LOG_TAG, "network server unreachable: ${error.javaClass.simpleName}")
                if (!dropped) unreachableUntil = now + UNREACHABLE_MS
            }
        }
        // The same audio on the phone's model. The note says the server couldn't be reached whenever that is why
        // (just now, or in the wait kept from the last failure); the switch off or its address unusable simply
        // dictates on the phone, as Settings already says.
        return fellBack(pcm, count, options, job, saySo = url != null)
    }

    /** [local]'s result for the same audio, with the unreachable note when [saySo] and none came with it. */
    private fun fellBack(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long, saySo: Boolean): Heard {
        val heard = local.decode(pcm, count, options, job)
        if (!saySo || heard.text == null || heard.note != null) return heard
        return Heard(heard.text, if (noteDue()) SERVER_UNREACHABLE_NOTE else null)
    }

    override fun abort(job: Long) {
        // The request in flight is dropped; the decode then fails and its result goes with the discarded dictation.
        dropped = true
        connection?.disconnect()
        local.abort(job)
    }

    /** Whose decode this was: the server's own times when it answered, else the local model's. */
    override fun spent(job: Long) = spent?.takeIf { it.job == job } ?: local.spent(job)

    private fun transcribe(url: String, pcm: ShortArray, count: Int, options: SpeechOptions): String {
        val boundary = "hex-" + UUID.randomUUID().toString().replace("-", "")
        val body = NetworkAsr.multipart(pcm, count, language(), dictationPrompt(options.recognitionHints), boundary)
        val connection = open(url.trimEnd('/') + "/v1/audio/transcriptions")
        this.connection = connection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.connectTimeout = NetworkAsr.CONNECT_MS
            connection.readTimeout = NetworkAsr.readTimeoutMs(count)
            connection.useCaches = false
            // The audio and its text stay on the server the address names; a redirect is never followed.
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            connection.setRequestProperty("Accept", "application/json")
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("HTTP $status")
            val plain = connection.getHeaderField("Content-Type")?.substringBefore(';')?.trim()
                ?.equals("text/plain", ignoreCase = true) == true
            val answer = read(connection.inputStream).decodeToString()
            return NetworkAsr.readTranscription(answer, plain) ?: throw IOException("no text")
        } finally {
            this.connection = null
            connection.disconnect()
        }
    }

    /** Whether the server answers within the connect wait; on failure the next [UNREACHABLE_MS] go straight to
     * the phone's model. */
    private fun probe(url: String): Boolean {
        val connection = open(url.trimEnd('/') + "/v1/models")
        this.connection = connection
        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = NetworkAsr.CONNECT_MS
            connection.readTimeout = NetworkAsr.CONNECT_MS
            connection.useCaches = false
            connection.instanceFollowRedirects = false
            val ok = connection.responseCode in 200..299
            if (!ok) missed()
            ok
        } catch (error: Exception) {
            Log.w(LOG_TAG, "network server probe failed: ${error.javaClass.simpleName}")
            missed()
            false
        } finally {
            this.connection = null
            connection.disconnect()
        }
    }

    private fun missed() { unreachableUntil = SystemClock.elapsedRealtime() + UNREACHABLE_MS }

    private fun open(address: String) = URL(address).openConnection() as HttpURLConnection

    /** [stream] read to its end, at most [NetworkAsr.MAX_RESPONSE] bytes: a longer answer is an error, not a
     * full memory. */
    private fun read(stream: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            if (out.size() + n > NetworkAsr.MAX_RESPONSE) throw IOException("answer too long")
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    /** The language the request names: the one chosen in Settings. Automatic sends none, and the server listens
     * for it itself. */
    private fun language(): String? = preferences.language?.code

    private fun noteDue(): Boolean {
        val prefs = app.getSharedPreferences("speech", Context.MODE_PRIVATE)
        val today = LocalDate.now().toEpochDay()
        if (prefs.getLong("serverNoteDay", -1) == today) return false
        prefs.edit().putLong("serverNoteDay", today).apply()
        return true
    }

    private companion object {
        const val LOG_TAG = "HexSpeech"
        /** How long the phone's model answers alone after the server couldn't be reached. */
        const val UNREACHABLE_MS = 30_000L
    }
}

/** Settings › Dictation › Network server's status line: whether the address answers /v1/models, the cheapest
 * request the API has, as [NetworkSpeech]'s own probe asks it while the person speaks. Runs on the caller's
 * thread, so Settings asks off the main one. */
internal object NetworkServerStatus {
    fun reachable(url: String): Boolean {
        val connection = try {
            URL(url.trimEnd('/') + "/v1/models").openConnection() as HttpURLConnection
        } catch (_: Exception) {
            return false
        }
        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = NetworkAsr.CONNECT_MS
            connection.readTimeout = NetworkAsr.CONNECT_MS
            connection.useCaches = false
            connection.instanceFollowRedirects = false
            connection.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            connection.disconnect()
        }
    }
}

private fun cpuMs() = runCatching { android.os.Process.getElapsedCpuTime() }.getOrDefault(-1L)

/** The processor time after [before] (-1: unreadable), for a decode's [Spent.cpuMs]. */
private fun cpuMs(before: Long): Long {
    val after = cpuMs()
    return if (before < 0 || after < 0) -1L else after - before
}
