package ly.anoma.hex.speech

import java.io.ByteArrayOutputStream
import java.net.URI

/** Dictation through a network server, as desktop Hex's Labs › Network server (src/transcription/network_asr.rs):
 * an OpenAI-compatible transcriber the person runs themselves, asked first while it answers, with the phone's own
 * model taking the same audio whenever it doesn't. Plain Kotlin, no Android imports, so the address checks, the
 * request body and the answer's parsing run in unit tests; [NetworkSpeech] does the I/O. */
internal object NetworkAsr {
    /** The model the request names when the server doesn't care, as desktop Hex's default does. */
    const val MODEL = "whisper-1"
    /** How long connecting to the server may take, the wait the strip's spinner sits through at worst. */
    const val CONNECT_MS = 1_500
    /** An answer is never read past this, so a broken server cannot fill the phone's memory. */
    const val MAX_RESPONSE = 1024 * 1024

    /** Why [urlProblem] refuses an address. */
    enum class UrlProblem { NotHttp, Password, Query, NoHost, NotPrivate }

    /** What stops [url] naming a server dictations may be sent to: null when it does, and when it is empty (the
     * switch simply waiting for an address, as desktop Hex saves one). Plain http must name a host on the phone's
     * own network — cleartext audio over the internet is refused in code — while https may name any, the request
     * being encrypted; no passwords, queries or fragments, which no ASR server's address has. */
    fun urlProblem(url: String): UrlProblem? {
        if (url.isEmpty()) return null
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return UrlProblem.NotHttp
        val host = uri.host ?: return UrlProblem.NoHost
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return UrlProblem.NotHttp
        if (uri.rawUserInfo != null || uri.rawAuthority?.contains('@') == true) return UrlProblem.Password
        if (uri.rawQuery != null || uri.rawFragment != null || url.contains('#')) return UrlProblem.Query
        if (scheme == "http" && !hostIsPrivate(host)) return UrlProblem.NotPrivate
        return null
    }

    /** Whether [host] names a machine on the phone's own network, where plain http can be allowed: a private
     * IPv4 address (RFC 1918), loopback, link-local, an IPv6 literal from the ranges a LAN uses, or a local name
     * (localhost, .lan, .local). Android's network security config cannot scope cleartext by address, so this
     * check is what keeps it on the LAN. */
    fun hostIsPrivate(host: String): Boolean {
        val name = host.removePrefix("[").removeSuffix("]").lowercase()
        if (name == "localhost" || name.endsWith(".lan") || name.endsWith(".local")) return true
        val parts = name.split('.')
        if (parts.size == 4 && parts.all { it.isNotEmpty() && it.length <= 3 && it.all(Char::isDigit) && it.toInt() < 256 }) {
            val first = parts[0].toInt(); val second = parts[1].toInt()
            return first == 10 || first == 127 || first == 172 && second in 16..31 ||
                first == 192 && second == 168 || first == 169 && second == 254
        }
        // An IPv6 literal: loopback, link-local (fe80::/10) or unique-local (fc00::/7), the ranges on a LAN.
        return ':' in name && (name == "::1" || name.startsWith("fe8") || name.startsWith("fe9") ||
            name.startsWith("fea") || name.startsWith("feb") || name.startsWith("fc") || name.startsWith("fd"))
    }

    /** How long a decode's whole request may take to answer: the connect wait, then a second for every started
     * five seconds of audio, never less than one, so a long dictation's upload and decode fit while a dead
     * server still fails fast (the rule desktop Hex's timeout uses). */
    fun readTimeoutMs(count: Int): Int = CONNECT_MS + 1000 * (((count + 79_999) / 80_000).coerceAtLeast(1))

    /** The request body for one dictation: multipart/form-data with the audio as a WAV file, the fields the
     * OpenAI-compatible API takes (model, the language when one is chosen, the custom terms as the prompt,
     * response_format json). [language] null — Automatic — is left out, so the server listens for it itself. */
    fun multipart(pcm: ShortArray, count: Int, language: String?, prompt: String?, boundary: String, translate: Boolean = false): ByteArray =
        ByteArrayOutputStream(64 + 2 * count).apply {
            fun field(name: String, value: String) {
                write(("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n").toByteArray())
            }
            field("model", MODEL)
            language?.let { field("language", it) }
            // Settings › Dictation › Translate what I say: whisper.cpp's server's flag; a server without it transcribes.
            if (translate) field("translate", "true")
            prompt?.takeIf { it.isNotEmpty() }?.let { field("prompt", it) }
            field("response_format", "json")
            write(("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n" +
                "Content-Type: audio/wav\r\n\r\n").toByteArray())
            write(wav(pcm, count))
            write("\r\n--$boundary--\r\n".toByteArray())
        }.toByteArray()

    /** The dictation's audio as the server takes it: a WAV file, mono 16 kHz PCM16, the format it recorded in. */
    fun wav(pcm: ShortArray, count: Int): ByteArray {
        val out = ByteArray(44 + 2 * count)
        fun text(at: Int, s: String) { for (i in s.indices) out[at + i] = s[i].code.toByte() }
        fun int(at: Int, value: Int) { for (i in 0 until 4) out[at + i] = (value ushr 8 * i).toByte() }
        fun short(at: Int, value: Int) { for (i in 0 until 2) out[at + i] = (value ushr 8 * i).toByte() }
        text(0, "RIFF"); int(4, 36 + 2 * count); text(8, "WAVE"); text(12, "fmt ")
        int(16, 16); short(20, 1); short(22, 1); int(24, 16_000); int(28, 32_000); short(32, 2); short(34, 16)
        text(36, "data"); int(40, 2 * count)
        for (i in 0 until count) { out[44 + 2 * i] = pcm[i].toByte(); out[45 + 2 * i] = (pcm[i].toInt() shr 8).toByte() }
        return out
    }

    /** The transcription in the server's answer: the text field of its JSON (what response_format json sends), or
     * the whole body when it answered text/plain, as OpenAI-compatible servers also do. Null when there is no text
     * to use — unreadable, or empty — and the phone's model then answers with the same audio. */
    fun readTranscription(body: String, plain: Boolean): String? {
        val text = if (plain) body
        else Regex("\"text\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(body)?.groupValues?.get(1)?.let(::unescape)
            ?: return null
        return text.trim().takeIf { it.isNotEmpty() }
    }

    /** The escapes a JSON string can carry, written back as themselves. */
    private fun unescape(json: String): String = buildString {
        var i = 0
        while (i < json.length) {
            val c = json[i++]
            if (c != '\\' || i >= json.length) { append(c); continue }
            when (val next = json[i++]) {
                'n' -> append('\n'); 'r' -> append('\r'); 't' -> append('\t'); 'b' -> append('\b'); 'f' -> append('\u000C')
                'u' -> if (i + 4 <= json.length) { append(json.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: next); i += 4 } else append(next)
                else -> append(next)
            }
        }
    }
}

/** Whether a dictation goes to the network server rather than the phone's model: [url] names one (Settings'
 * switch on and the address passing [NetworkAsr.urlProblem]; null when it doesn't), and the server wasn't
 * unreachable lately ([now] before [unreachableUntil], the wait kept after a failure). */
internal fun usesServer(url: String?, unreachableUntil: Long, now: Long): Boolean =
    url != null && now >= unreachableUntil
