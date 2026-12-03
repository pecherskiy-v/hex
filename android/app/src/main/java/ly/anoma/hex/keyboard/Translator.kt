package ly.anoma.hex.keyboard

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** A language the translator offers: its code (ISO 639-1, what ML Kit and Ollama's prompt both take), its English
 * name for the server's prompt, and the short label the keyboard's bar shows. */
internal enum class TranslateLang(val code: String, val english: String, val label: String) {
    Ru("ru", "Russian", "RU"), En("en", "English", "EN"), Uk("uk", "Ukrainian", "UK"), De("de", "German", "DE"),
    Es("es", "Spanish", "ES"), Fr("fr", "French", "FR"), It("it", "Italian", "IT"), Zh("zh", "Chinese", "ZH");

    companion object { fun of(code: String?) = entries.firstOrNull { it.code == code } }
}

/** Translator mode's pair: what the person writes or says ([from]) and what goes into the field ([to]). */
internal data class TranslatePair(val from: TranslateLang, val to: TranslateLang) {
    val label get() = "${from.label}→${to.label}"
    /** The pair the other way round. */
    fun swapped() = TranslatePair(to, from)
    /** The next target language, skipping the source. */
    fun nextTarget(): TranslatePair {
        val all = TranslateLang.entries
        var i = all.indexOf(to)
        do { i = (i + 1) % all.size } while (all[i] == from)
        return TranslatePair(from, all[i])
    }
}

/** Where a translation came from: the home server's Ollama or the phone's own translator. */
internal enum class TranslatedBy { Server, Phone }

internal data class Translation(val text: String, val by: TranslatedBy)

/** One way to translate; blocking, called off the main thread. Null when it couldn't (unreachable, no model). */
internal fun interface TranslateEngine {
    fun translate(text: String, pair: TranslatePair): String?
}

/** The owner's choice: the home server first, the phone's translator when the server doesn't answer. */
internal class ChainTranslator(private val server: TranslateEngine?, private val phone: TranslateEngine?) {
    fun translate(text: String, pair: TranslatePair): Translation? {
        if (text.isBlank()) return null
        if (pair.from == pair.to) return Translation(text, TranslatedBy.Phone)
        server?.let { s -> runCatching { s.translate(text, pair) }.getOrNull()?.takeIf { it.isNotBlank() }
            ?.let { return Translation(it, TranslatedBy.Server) } }
        phone?.let { p -> runCatching { p.translate(text, pair) }.getOrNull()?.takeIf { it.isNotBlank() }
            ?.let { return Translation(it, TranslatedBy.Phone) } }
        return null
    }
}

/** The home server's Ollama (`/api/chat`): plain Kotlin and org.json, so the request and the answer's cleanup are
 * unit-tested. Only ever a host on the phone's own network, like the dictation server. */
internal class OllamaTranslator(private val host: String, private val port: Int = PORT, private val model: String = MODEL,
                                private val timeoutMs: Int = TIMEOUT_MS) : TranslateEngine {

    override fun translate(text: String, pair: TranslatePair): String? = post(request(text, pair, model).toString())
        ?.let { JSONObject(it).optJSONObject("message")?.optString("content") }?.let(::clean)

    /** A tiny request that loads the model, so the first real translation doesn't wait for it. */
    fun warm() { post(JSONObject().put("model", model).put("keep_alive", KEEP_ALIVE).toString(), "/api/generate") }

    private fun post(body: String, path: String = "/api/chat"): String? {
        val bracketed = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        val connection = URL("http://$bracketed:$port$path").openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = minOf(timeoutMs, 1500)
            connection.readTimeout = timeoutMs
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toByteArray()) }
            if (connection.responseCode !in 200..299) null else connection.inputStream.bufferedReader().use { it.readText() }
        } finally { connection.disconnect() }
    }

    companion object {
        const val PORT = 11434
        const val MODEL = "ministral-3:3b"
        const val TIMEOUT_MS = 5000
        const val KEEP_ALIVE = "30m"

        fun request(text: String, pair: TranslatePair, model: String = MODEL): JSONObject = JSONObject()
            .put("model", model).put("stream", false).put("keep_alive", KEEP_ALIVE)
            .put("options", JSONObject().put("temperature", 0))
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content",
                    "Translate the user's text from ${pair.from.english} to ${pair.to.english}. " +
                        "Output only the translation: no quotes, no markdown, no notes. Keep the tone and punctuation."))
                .put(JSONObject().put("role", "user").put("content", text)))

        /** The model's answer as text for the field: markdown emphasis, wrapping quotes and blank edges removed. */
        fun clean(reply: String): String {
            var t = reply.trim().replace("**", "").replace("__", "")
            val quotes = listOf("\"" to "\"", "«" to "»", "“" to "”")
            for ((open, close) in quotes) if (t.length >= 2 && t.startsWith(open) && t.endsWith(close)) t = t.substring(open.length, t.length - close.length).trim()
            return t
        }
    }
}
