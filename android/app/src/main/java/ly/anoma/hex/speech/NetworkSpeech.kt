package ly.anoma.hex.speech

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.time.LocalDate
import java.util.UUID

/** Shown when the network server couldn't be reached and the phone's model answered instead; at most once a day,
 * as the low-memory note is. */
internal const val SERVER_UNREACHABLE_NOTE = "Server unreachable: used this phone’s model."
/** Shown instead of any model's answer when «Без запасной модели» is chosen (LocalModel.None) and the server
 * couldn't be reached — every dictation it happens, there being nothing to fall back to. */
internal const val SERVER_UNAVAILABLE_NOTE = "The server can’t be reached."
/** Shown when «Без запасной модели» is chosen and there is no server to ask either: the switch off, or its
 * address not one Hex can use (Settings says so there). */
internal const val NO_FALLBACK_NOTE = "No dictation model is chosen. Turn on the network server or pick one on this phone."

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
    /** The request in flight, so [abort] can drop it from the main thread: the http connection, or the
     * Wyoming socket. */
    @Volatile private var connection: HttpURLConnection? = null
    @Volatile private var socket: Socket? = null
    /** [abort] dropped the request in flight: its failure says nothing about the server, so it marks nothing. */
    @Volatile private var dropped = false
    /** The server's own decode times for Labs › Diagnostics (RanOn.Server); a local answer is [local]'s. */
    private var spent: Spent? = null

    /** The server as chosen while the switch is on and the choice passes the checks; null — and the phone's
     * model answers alone — while the switch is off, no host is set, or the choice can't be used (Settings
     * says so there). */
    private fun serverChoice(): ServerChoice? {
        if (!preferences.networkServer) return null
        val choice = preferences.networkChoice
        return choice.takeIf { it.host.isNotEmpty() && ServerAddress.problem(it.protocol, it.host, it.port) == null }
    }

    /** While the person speaks: /v1/models — the cheapest request the API has — says the server is there, so the
     * phone's model stays unloaded; it doesn't answer, and the model loads now as a dictation always would, ready
     * for the fallback. */
    override fun prepare(options: SpeechOptions): Boolean {
        val choice = serverChoice() ?: return local.prepare(options)
        if (!usesServer(choice.host, unreachableUntil, SystemClock.elapsedRealtime())) return local.prepare(options)
        val there = if (choice.protocol == ServerProtocol.Wyoming) WyomingAsr.describe(choice.host, choice.port) != null
        else probe(ServerAddress.url(choice))
        if (there) return false
        return local.prepare(options)
    }

    /** Live typing only where the phone's model answers from the start: with the server asked first, its words are the
     * dictation's, and none can show before they come. */
    override fun live(options: SpeechOptions, job: Long): LiveDictation? =
        if (serverChoice() != null) null else local.live(options, job)

    override fun decode(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): Heard {
        val choice = serverChoice()
        val now = SystemClock.elapsedRealtime()
        dropped = false
        val server = choice?.takeIf { usesServer(it.host, unreachableUntil, now) }
        if (server != null) {
            val started = System.nanoTime()
            val before = cpuMs()
            try {
                val text = if (server.protocol == ServerProtocol.Wyoming)
                    wyoming(server, pcm, count, options) else transcribe(ServerAddress.url(server), pcm, count, options)
                spent = Spent(job, started, System.nanoTime(), cpuMs(before), null, false, RanOn.Server, 0)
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
        return fellBack(pcm, count, options, job, saySo = choice != null)
    }

    /** [local]'s result for the same audio, with the unreachable note when [saySo] and none came with it. With no
     * model on the phone by choice there is nothing to decode: the server's absence is the answer itself — said
     * every dictation it happens ([SERVER_UNAVAILABLE_NOTE]), or, when there was no server to ask, the missing
     * choice is ([NO_FALLBACK_NOTE]). */
    private fun fellBack(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long, saySo: Boolean): Heard {
        if (local is NoLocalModel) return Heard(null, if (saySo) SERVER_UNAVAILABLE_NOTE else NO_FALLBACK_NOTE)
        val heard = local.decode(pcm, count, options, job)
        if (!saySo || heard.text == null || heard.note != null) return heard
        return Heard(heard.text, if (noteDue()) SERVER_UNREACHABLE_NOTE else null)
    }

    override fun abort(job: Long) {
        // The request in flight is dropped; the decode then fails and its result goes with the discarded dictation.
        dropped = true
        connection?.disconnect()
        runCatching { socket?.close() }
        local.abort(job)
    }

    /** Whose decode this was: the server's own times when it answered, else the local model's. */
    override fun spent(job: Long) = spent?.takeIf { it.job == job } ?: local.spent(job)

    /** Labs › Pick the English model for this phone times the phone's model alone: the server's answer is nothing to measure. */
    override fun timed(times: DictationTimes, options: SpeechOptions) { if (times.ran != RanOn.Server) local.timed(times, options) }

    private fun transcribe(url: String, pcm: ShortArray, count: Int, options: SpeechOptions): String {
        val boundary = "hex-" + UUID.randomUUID().toString().replace("-", "")
        val body = NetworkAsr.multipart(pcm, count, language(options), dictationPrompt(options.recognitionHints), boundary, options.translate)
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

    /** The transcription over Wyoming's socket; an answer with no text to use is the server failing, as an
     * empty http answer is. */
    private fun wyoming(server: ServerChoice, pcm: ShortArray, count: Int, options: SpeechOptions): String {
        val text = WyomingAsr.transcribe(server.host, server.port, pcm, count, language(options)) { socket = it }
        return text ?: throw IOException("no text")
    }

    private fun open(address: String) = URL(address).openConnection() as HttpURLConnection

    /** The language the request names: the one chosen in Settings. Automatic sends none, and the server listens
     * for it itself. A translated dictation (Settings › Dictation › Translate what I say) names the language heard —
     * Spanish, the only one the setting takes — and the request also asks for the translation (translate=true, as
     * whisper.cpp's server takes it; a server without it answers the Spanish it hears). */
    private fun language(options: SpeechOptions): String? = if (options.translate) options.spoken.code else preferences.language?.code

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

/** What Settings' Проверить button learned: the server answered, [model] naming the one it runs when it says
 * so itself. */
internal data class ServerAnswer(val model: String?)

/** Settings › Dictation › Network server's Проверить: whether the choice names a server that answers, and
 * which model it runs when it says. HTTP and https: /health, the page the OpenAI-compatible servers keep —
 * or, where the server has none, half a second of silence transcribed, the cheapest request that still says
 * the whole road works. Wyoming: describe, answered by the info event that names the server's programs. Runs
 * on the caller's thread, so Settings asks off the main one. */
internal object NetworkServerStatus {
    fun check(protocol: ServerProtocol, host: String, port: Int): ServerAnswer? = when (protocol) {
        ServerProtocol.Wyoming -> WyomingAsr.describe(host, port)?.let { info -> ServerAnswer(Wyoming.nameOf(info)) }
        else -> health(protocol, host, port) ?: silence(protocol, host, port)
    }

    /** /health's answer, its model field when the body carries one; null when there is no such page. */
    private fun health(protocol: ServerProtocol, host: String, port: Int): ServerAnswer? {
        val connection = try {
            URL(ServerAddress.url(ServerChoice(protocol, host, port)).trimEnd('/') + "/health").openConnection() as HttpURLConnection
        } catch (_: Exception) {
            return null
        }
        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = NetworkAsr.CONNECT_MS
            connection.readTimeout = NetworkAsr.CONNECT_MS
            connection.useCaches = false
            connection.instanceFollowRedirects = false
            if (connection.responseCode !in 200..299) return null
            val body = read(connection.inputStream).decodeToString()
            ServerAnswer((Wyoming.readObject(body)["model"] as? String)?.takeIf { it.isNotEmpty() })
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /** Half a second of silence, transcribed: the cheapest recording the whole road takes, so a server with no
     * health page is still asked something it exists to answer. */
    private fun silence(protocol: ServerProtocol, host: String, port: Int): ServerAnswer? {
        val quiet = ShortArray(8_000)
        return try {
            val url = ServerAddress.url(ServerChoice(protocol, host, port))
            val boundary = "hex-" + java.util.UUID.randomUUID().toString().replace("-", "")
            val body = NetworkAsr.multipart(quiet, quiet.size, null, null, boundary)
            val connection = open(url, body.size, boundary)
            try {
                connection.outputStream.use { it.write(body) }
                if (connection.responseCode !in 200..299) return null
                ServerAnswer(null)
            } finally {
                connection.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun open(address: String, length: Int, boundary: String): HttpURLConnection {
        val connection = URL(address.trimEnd('/') + "/v1/audio/transcriptions").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.connectTimeout = NetworkAsr.CONNECT_MS
        connection.readTimeout = NetworkAsr.CONNECT_MS
        connection.useCaches = false
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        connection.setRequestProperty("Accept", "application/json")
        connection.setFixedLengthStreamingMode(length)
        return connection
    }
}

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

private fun cpuMs() = runCatching { android.os.Process.getElapsedCpuTime() }.getOrDefault(-1L)

/** The processor time after [before] (-1: unreadable), for a decode's [Spent.cpuMs]. */
private fun cpuMs(before: Long): Long {
    val after = cpuMs()
    return if (before < 0 || after < 0) -1L else after - before
}
