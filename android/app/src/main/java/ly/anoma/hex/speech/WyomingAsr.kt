package ly.anoma.hex.speech

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/** Wyoming's own client ([Wyoming] says how its events are framed): one transcription per connection — the
 * audio as an audio-start / audio-chunk / audio-stop run, the transcript event's text the answer — and
 * describe, which a server answers with the info event naming its programs (what Проверить asks, and what the
 * strip's probe asks while the person speaks). Runs on the caller's thread, so Settings and the recognizer
 * ask off the main one. */
internal object WyomingAsr {

    /** The transcription in the server's answer; null when it never answered one to use. [opened] hears the
     * socket, so a dictation being dropped can close it. */
    fun transcribe(host: String, port: Int, pcm: ShortArray, count: Int, language: String?,
                   opened: (Socket) -> Unit): String? {
        val socket = Socket()
        return try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), NetworkAsr.CONNECT_MS)
            socket.soTimeout = NetworkAsr.readTimeoutMs(count)
            opened(socket)
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())
            write(output, Wyoming.Event("transcribe", if (language == null) emptyMap() else mapOf("language" to language)))
            write(output, Wyoming.Event("audio-start", mapOf("rate" to RATE, "width" to 2, "channels" to 1)))
            var at = 0
            while (at < count) {
                val end = minOf(at + CHUNK, count)
                write(output, Wyoming.Event("audio-chunk", mapOf("rate" to RATE, "width" to 2, "channels" to 1),
                    bytes(pcm, at, end)))
                at = end
            }
            write(output, Wyoming.Event("audio-stop"))
            output.flush()
            // The events the run wakes on the way (audio-started and the like) pass by unheard.
            var event = read(input)
            while (event != null && event.type != "transcript") event = read(input)
            event?.let(Wyoming::textOf)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { socket.close() }
        }
    }

    /** describe's answer, the info event naming the server's programs; null when nothing answered. */
    fun describe(host: String, port: Int): Wyoming.Event? {
        val socket = Socket()
        return try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), NetworkAsr.CONNECT_MS)
            socket.soTimeout = NetworkAsr.CONNECT_MS
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())
            write(output, Wyoming.Event("describe"))
            output.flush()
            read(input)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { socket.close() }
        }
    }

    /** One event off the wire: its framed JSON header, and the payload the header says follows. */
    private fun read(input: InputStream): Wyoming.Event? {
        fun frame(): ByteArray? {
            val size = length(input) ?: return null
            val bytes = ByteArray(size)
            return if (fill(input, bytes)) bytes else null
        }
        val header = frame()?.toString(Charsets.UTF_8) ?: return null
        val carries = (Wyoming.readObject(header)["data"] as? Map<*, *>)?.get("payload") == true
        return Wyoming.parse(header, if (carries) frame() else null)
    }

    /** A frame's length line; null when the socket ends or names no sane length. */
    private fun length(input: InputStream): Int? {
        val digits = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return null
            if (c == '\n'.code) break
            digits.append(c.toChar())
        }
        return digits.toString().trim().toIntOrNull()?.takeIf { it in 0..NetworkAsr.MAX_RESPONSE }
    }

    private fun fill(input: InputStream, into: ByteArray): Boolean {
        var at = 0
        while (at < into.size) {
            val read = input.read(into, at, into.size - at)
            if (read < 0) return false
            at += read
        }
        return true
    }

    private fun write(output: OutputStream, event: Wyoming.Event) = output.write(Wyoming.encode(event))

    /** The samples [from] until [to] as the wire carries them: little-endian PCM16, the format recorded in. */
    private fun bytes(pcm: ShortArray, from: Int, to: Int): ByteArray {
        val out = ByteArray(2 * (to - from))
        for (i in from until to) {
            out[2 * (i - from)] = pcm[i].toByte()
            out[2 * (i - from) + 1] = (pcm[i].toInt() shr 8).toByte()
        }
        return out
    }

    private const val RATE = 16_000
    /** Samples to a chunk: a sixtieth of a second, small enough to flow while the audio is written. */
    private const val CHUNK = 1000
}
