package ly.anoma.hex.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation as MlTranslation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import ly.anoma.hex.speech.NetworkAsr
import ly.anoma.hex.speech.ServerAddress
import ly.anoma.hex.speech.ServerProtocol
import ly.anoma.hex.speech.SpeechPreferences
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The phone's own translator (ML Kit): offline once the pair's language packs (~30 MB each) are downloaded, which
 * happens when translator mode is turned on. */
internal class PhoneTranslator : TranslateEngine {
    private var current: Pair<TranslatePair, Translator>? = null

    private fun translatorFor(pair: TranslatePair): Translator? {
        current?.takeIf { it.first == pair }?.let { return it.second }
        val from = TranslateLanguage.fromLanguageTag(pair.from.code) ?: return null
        val to = TranslateLanguage.fromLanguageTag(pair.to.code) ?: return null
        current?.second?.close()
        val made = MlTranslation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
        current = pair to made
        return made
    }

    /** Starts the pair's language packs downloading; quiet when they are there already. */
    fun prepare(pair: TranslatePair) {
        runCatching { translatorFor(pair)?.downloadModelIfNeeded(DownloadConditions.Builder().build()) }
    }

    override fun translate(text: String, pair: TranslatePair): String? {
        val translator = translatorFor(pair) ?: return null
        Tasks.await(translator.downloadModelIfNeeded(DownloadConditions.Builder().build()), 60, TimeUnit.SECONDS)
        return Tasks.await(translator.translate(text), 10, TimeUnit.SECONDS)
    }

    fun close() { current?.second?.close(); current = null }
}

/** Translator mode's state for the keyboard: on or off and the pair, kept in its own preferences file, and the
 * translations themselves, run one at a time off the main thread and answered on it. */
internal class TranslatorMode(private val context: Context) {
    private val prefs = context.getSharedPreferences("translator", Context.MODE_PRIVATE)
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "hex-translate").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val phone = PhoneTranslator()

    var on: Boolean
        get() = prefs.getBoolean("on", false)
        set(value) { prefs.edit().putBoolean("on", value).apply(); if (value) prepare() }

    var pair: TranslatePair
        get() = TranslatePair(TranslateLang.of(prefs.getString("from", null)) ?: TranslateLang.Ru,
            TranslateLang.of(prefs.getString("to", null)) ?: TranslateLang.En)
        set(value) {
            prefs.edit().putString("from", value.from.code).putString("to", value.to.code).apply()
            if (on) prepare()
        }

    /** Whether the person has chosen a pair at all: false while the keyboard still starts with its own RU→EN, which
     * the text-selection menu (ProcessText) reads as "into Russian, or into English from Russian". */
    val pairChosen get() = prefs.contains("to")

    /** The dictation server's host, when it is set and on the phone's own network: its Ollama translates. */
    private fun server(): OllamaTranslator? {
        val speech = SpeechPreferences(context)
        if (!speech.networkServer) return null // Network server off: nothing leaves the phone.
        val choice = speech.networkChoice
        val host = choice.host.trim()
        // Ollama speaks plain http, so only a server chosen as http or Wyoming on the phone's own network.
        if (host.isEmpty() || choice.protocol == ServerProtocol.Https ||
            ServerAddress.problem(choice.protocol, host, choice.port) != null ||
            !NetworkAsr.hostIsPrivate(host.removePrefix("[").removeSuffix("]"))) return null
        return OllamaTranslator(host)
    }

    /** Warms the server's model and downloads the phone's packs for the pair, both in the background. */
    private fun prepare() {
        val pair = pair
        worker.execute {
            runCatching { server()?.warm() }
            runCatching { phone.prepare(pair) }
        }
    }

    /** Translates [text] with the current pair, or the one given (the text-selection menu picks its own direction);
     * [done] gets the translation, or null when neither side could. */
    fun translate(text: String, pair: TranslatePair = this.pair, done: (Translation?) -> Unit) {
        worker.execute {
            val result = runCatching { ChainTranslator(server(), phone).translate(text, pair) }.getOrNull()
            main.post { done(result) }
        }
    }

    fun close() { worker.execute { phone.close() }; worker.shutdown() }
}
