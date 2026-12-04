package ly.anoma.hex.keyboard

import android.content.Context
import android.net.ConnectivityManager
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

/** The phone's own translator (ML Kit): offline once each language's pack (~30 MB) is downloaded, which happens
 * when translator mode is turned on or a language is chosen. */
internal class PhoneTranslator : TranslateEngine {
    private var current: Pair<TranslatePair, Translator>? = null
    /** Settings › Keyboard › Translation languages › Download over Wi-Fi only: the packs wait for Wi-Fi, or don't. */
    var wifiOnly = true

    private fun conditions() = if (wifiOnly) DownloadConditions.Builder().requireWifi().build() else DownloadConditions.Builder().build()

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
        runCatching { translatorFor(pair)?.downloadModelIfNeeded(conditions()) }
    }

    override fun translate(text: String, pair: TranslatePair): String? {
        val translator = translatorFor(pair) ?: return null
        Tasks.await(translator.downloadModelIfNeeded(conditions()), 30, TimeUnit.SECONDS)
        return Tasks.await(translator.translate(text), 10, TimeUnit.SECONDS)
    }

    fun close() { current?.second?.close(); current = null }
}

/** Translator mode's state for the keyboard: on or off and the pair, kept in its own preferences file, the
 * language packs' state, and the translations themselves, run one at a time off the main thread and answered
 * on it. */
internal class TranslatorMode(private val context: Context, private val models: TranslateModels = MlKitModels(context)) {
    private val options = TranslatorOptions(context)
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "hex-translate").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val phone = PhoneTranslator().apply { wifiOnly = options.wifiOnly }

    var on: Boolean
        get() = options.on
        set(value) { options.on = value; if (value) prepare() }

    var pair: TranslatePair
        get() = options.pair
        set(value) { options.pair = value; if (on) prepare() }

    /** Settings › Keyboard › Translation languages › Download over Wi-Fi only, on by default. */
    var wifiOnly: Boolean
        get() = options.wifiOnly
        set(value) { options.wifiOnly = value; phone.wifiOnly = value }

    /** The pairs used lately, newest first. */
    val recent get() = options.recent

    /** Every language pack's state as the panel last heard it; the panel watches for changes. */
    private val states = mutableMapOf<String, ModelStatus>()
    private var watching: ((Map<String, ModelStatus>) -> Unit)? = null

    private fun publish() { val shown = states.toMap(); main.post { watching?.invoke(shown) } }

    /** The panel opens: it gets the states now, and every change while it watches. */
    fun watch(listener: (Map<String, ModelStatus>) -> Unit) {
        watching = listener
        listener(states.toMap())
        refreshModels()
    }

    /** The panel closed. */
    fun unwatch() { watching = null }

    /** Reads the store again, off the main thread: the states of every language ML Kit translates. */
    fun refreshModels() {
        worker.execute {
            val there = models.downloaded()
            for (code in TranslateLanguage.getAllLanguages())
                states[code] = if (states[code] is ModelStatus.Downloading) states.getValue(code)
                    else if (code in there) ModelStatus.Downloaded else ModelStatus.Missing
            publish()
        }
    }

    /** A person asked for [code]'s pack: [overMobileData] is their answer to the panel's question when the
     * Wi-Fi switch is on and there is no Wi-Fi. */
    fun download(code: String, overMobileData: Boolean = false) {
        if (states[code] is ModelStatus.Downloading) return
        states[code] = ModelStatus.Downloading(0)
        publish()
        models.download(code, options.wifiOnly && !overMobileData, { percent ->
            states[code] = ModelStatus.Downloading(percent); publish()
        }, { ok ->
            states[code] = if (ok) ModelStatus.Downloaded else ModelStatus.Missing; publish()
        })
    }

    /** Whether the phone is on Wi-Fi (or another unmetered network). */
    fun onWifi(): Boolean =
        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false

    /** Whether the person has chosen a pair at all: false while the keyboard still starts with its own RU→EN, which
     * the text-selection menu (ProcessText) reads as "into Russian, or into English from Russian". */
    val pairChosen get() = options.pairChosen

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
        phone.wifiOnly = options.wifiOnly
        // Over mobile data with the switch on, the packs wait for Wi-Fi: only a person's own request may ask.
        val packs = DownloadRules.automatic(options.wifiOnly, onWifi())
        worker.execute {
            runCatching { server()?.warm() }
            if (packs) runCatching { phone.prepare(pair) }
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
