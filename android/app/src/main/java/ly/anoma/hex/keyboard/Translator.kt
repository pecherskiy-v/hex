package ly.anoma.hex.keyboard

import com.google.mlkit.nl.translate.TranslateLanguage
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Collator
import java.util.Locale

/** A language the translator offers: its code as ML Kit names it (and Ollama's prompt takes), its English name
 * for the server's prompt, the short tag the bar shows, and its name in the keyboard's own language. */
internal data class TranslateLang(val code: String) {
    /** English, capitalized as the home server's prompt reads it: "Russian", "Norwegian". */
    val english: String = Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).titlecase(Locale.ENGLISH)
    /** The short tag the bar and the recent pairs show: "RU". */
    val tag: String get() = code.uppercase(Locale.ROOT)
    /** The language's name as the keyboard's interface speaks it: "Русский", "Japanese". */
    fun name(locale: Locale): String = Locale.forLanguageTag(code).getDisplayLanguage(locale).titlecase(locale)

    companion object {
        val Ru = TranslateLang("ru")
        val En = TranslateLang("en")
        val Uk = TranslateLang("uk")
        val De = TranslateLang("de")
        val Es = TranslateLang("es")
        val Fr = TranslateLang("fr")
        val It = TranslateLang("it")
        val Zh = TranslateLang("zh")
    }
}

private fun String.titlecase(locale: Locale): String = replaceFirstChar { it.titlecase(locale) }

/** Every language ML Kit translates: taken from [TranslateLanguage.getAllLanguages], so a newer ML Kit's language
 * is here without a change, each named in the keyboard's interface language ([Locale.getDisplayLanguage]) and
 * sorted by that name. */
internal object TranslateLanguages {
    private var cache: Pair<Locale, List<TranslateLang>>? = null

    /** Every language ML Kit translates, by its name in [locale]. */
    fun all(locale: Locale): List<TranslateLang> {
        cache?.let { (kept, list) -> if (kept == locale) return list }
        val sorted = TranslateLanguage.getAllLanguages().map(::TranslateLang)
            .sortedWith { a, b -> Collator.getInstance(locale).compare(a.name(locale), b.name(locale)) }
        cache = locale to sorted
        return sorted
    }

    /** The language [code] names, when ML Kit has it. */
    fun of(code: String?): TranslateLang? =
        code?.takeIf { TranslateLanguage.getAllLanguages().contains(it) }?.let(::TranslateLang)
}

/** Translator mode's pair: what the person writes or says ([from]) and what goes into the field ([to]). */
internal data class TranslatePair(val from: TranslateLang, val to: TranslateLang) {
    /** "RU → EN": the direction, always on the bar. */
    val label get() = "${from.tag} → ${to.tag}"
    /** The pair the other way round. */
    fun swapped() = TranslatePair(to, from)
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
