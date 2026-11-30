package ly.anoma.hex.speech

import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.os.Build
import java.util.Locale

internal enum class Style { Polished, Casual, Notes, Verbatim }
/** A keyboard layout's language: its keys, accents and typing model. Dictation languages are
 * [DictationLanguage]; a language can be dictated without a layout of its own. */
internal enum class Spoken(val code: String, val label: String, val model: Boolean = true) {
    English("en", "English"), Spanish("es", "Español"), German("de", "Deutsch"), Norwegian("no", "Norsk"),
    French("fr", "Français"), Italian("it", "Italiano"), Portuguese("pt", "Português"),
    // Russian's ЙЦУКЕН keys, which the language key beside space switches to (RussianLayout). No typing model
    // ships for them: no next words, autocorrections or swipe typing, and English's word list only stands in
    // for the keys' geometry and your own words, as for a language with no layout of its own.
    Russian("ru", "Русский", model = false);

    // The dictation languages keep the codes the server's API asks for, where Bokmål is "no"; the keyboard and its
    // model use BCP 47 "nb".
    val layoutCode get() = if (this == Norwegian) "nb" else code
    companion object {
        fun matching(code: String?): Spoken? = when (code) {
            "no", "nb", "nn" -> Norwegian
            else -> entries.firstOrNull { it.code == code }
        }
    }
}

/** What the recognizers are asked to transcribe ([code], the server API's name for it) and the layout the
 * keyboard follows while it is the dictation language, when there is one. */
internal enum class DictationLanguage(val code: String, val label: String, val layout: Spoken?) {
    English("en", "English", Spoken.English), Spanish("es", "Español", Spoken.Spanish),
    German("de", "Deutsch", Spoken.German), Norwegian("no", "Norsk", Spoken.Norwegian),
    French("fr", "Français", Spoken.French), Italian("it", "Italiano", Spoken.Italian), Dutch("nl", "Nederlands", null),
    // One entry for Brazil and Portugal: the server's API has a single "pt", and Hex has no regional rules. Its typing
    // model is Brazil's, with Portugal's spellings among its real words (benchmark/typing/README.md).
    Portuguese("pt", "Português", Spoken.Portuguese),
    // No layouts of their own yet: Polish's letters are held on the English keys. Russian has Cyrillic
    // keys, but its layout is the language key's own choice (RussianLayout) rather than one dictation
    // follows, so dictating in Russian leaves whatever keys are showing.
    Polish("pl", "Polski", null), Russian("ru", "Русский", null);

    companion object {
        fun matching(code: String?): DictationLanguage? = when (code) {
            "no", "nb", "nn" -> Norwegian
            else -> entries.firstOrNull { it.code == code }
        }
        /** Automatic: the keyboard's layout when one is chosen there, as iPhone dictation follows the
         * keyboard's language, else the first of the phone's languages Hex dictates, else English. */
        fun automatic(keyboard: Spoken?, system: List<String>): DictationLanguage =
            entries.firstOrNull { keyboard != null && it.layout == keyboard }
                ?: system.firstNotNullOfOrNull(::matching) ?: English
    }
}

/** What setup says about the dictation language: [spoken], the phone's first language in its own name when Hex can't
 * dictate it ([unsupported]), and the phone's other languages Hex dictates, a hold of the space bar away ([others]).
 * A language chosen in Settings or a pinned layout is the reason itself ([automatic] false), so neither carries the rest. */
internal data class PhoneLanguage(val spoken: DictationLanguage, val unsupported: String? = null,
                                  val others: List<DictationLanguage> = emptyList(), val automatic: Boolean = true)

/** The phone's languages, in the person's order: Android's system list, never Hex's own App language. From Android 13
 * an app language is folded into the process's configuration, Resources.getSystem()'s included, so only
 * LocaleManager still has the system's own list. */
internal fun systemLocales(context: Context): List<Locale> {
    val locales = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        context.getSystemService(LocaleManager::class.java)?.systemLocales else null) ?: Resources.getSystem().configuration.locales
    return (0 until locales.size()).map { locales[it] }
}

internal fun phoneLanguage(chosen: DictationLanguage?, pinned: Spoken?, system: List<Locale>): PhoneLanguage {
    val spoken = chosen ?: DictationLanguage.automatic(pinned, system.map { it.language })
    if (chosen != null || pinned != null) return PhoneLanguage(spoken, automatic = false)
    val unsupported = system.firstOrNull()?.takeIf { DictationLanguage.matching(it.language) == null }
        ?.let { it.getDisplayLanguage(it).replaceFirstChar { c -> c.titlecase(it) } }?.takeIf { it.isNotEmpty() }
    if (unsupported != null) return PhoneLanguage(spoken, unsupported)
    return PhoneLanguage(spoken, others = system.mapNotNull { DictationLanguage.matching(it.language) }.distinct() - spoken)
}

/** The layout whose typing model the keyboard reads: the one pinned in Keyboard › Keyboard layout, else the
 * dictation language's own. Null when the keys are only English's stand-in for a language with no layout
 * (Nederlands, Polski) or one whose layout has no model of its own (Русский): English's next words and
 * autocorrections are not that language's. */
internal fun typingLayout(pinned: Spoken?, spoken: DictationLanguage): Spoken? = (pinned ?: spoken.layout)?.takeIf { it.model }

/** The dictation language a swipe can't be read in, named in the strip's note: no layout pinned and none of its own,
 * so English's word list only stands in for the keys and swipes stay off. Null where swipes read a typing model. */
internal fun swipeUnreadableIn(pinned: Spoken?, spoken: DictationLanguage): DictationLanguage? =
    spoken.takeIf { typingLayout(pinned, spoken) == null }

internal data class SpeechOptions(val style: Style, val spoken: DictationLanguage, val clean: Boolean,
                                   val lowercase: Boolean = false, val endWithPeriod: Boolean = true,
                                   val formatLists: Boolean = false, val spokenPunctuation: Boolean = false,
                                   /** Custom terms plus any learned fixed word with a capital: formatting forces
                                    * exactly these spellings, never the plain learned words. */
                                   val vocabulary: List<String> = emptyList(),
                                   /** Labs › Learn from my fixes' active fixes, applied to the raw transcript. */
                                   val fixes: List<DictationFix> = emptyList(),
                                   /** Whether the lab was on when the dictation started; its tracking is keyboard-only. */
                                   val learnFixes: Boolean = false,
                                   /** What the recognizers hear: [vocabulary] unless the lab adds learned words.
                                    * Never used as forced spellings. */
                                   val hints: List<String> = emptyList(),
                                   /** Custom vocabulary's Word replacements, applied before learned fixes. */
                                   val replacements: List<WordReplacement> = emptyList(),
                                   /** Settings › Dictation › Maximum recording length, in minutes: a recording stops
                                    * itself there and transcribes what it heard. */
                                   val limitMinutes: Int = 10) {
    /** The recognizer's hints: the custom terms, with the lab on, plus the learned spellings. */
    val recognitionHints get() = if (!learnFixes) vocabulary else hints
}

/** The recognizers' hints: the custom terms alone unless the lab is on, then the terms and the learned spellings,
 * deduplicated and capped. */
internal fun recognitionHints(terms: List<String>, learned: List<DictationFix>, learning: Boolean) =
    if (learning) DictationFixes.hints(terms, learned) else terms

/** The spellings formatting forces: the custom terms, and only learned words that carry a capital. A plain
 * learned word ("there") is a hint, never a spelling, so it cannot rewrite another word that sounds the same. */
internal fun forcedSpellings(terms: List<String>, learned: List<DictationFix>, learning: Boolean) =
    if (!learning) terms else terms + DictationFixes.spellings(learned)
internal class SpeechPreferences(private val context: Context) {
    private val prefs = context.getSharedPreferences("speech", Context.MODE_PRIVATE)
    private val fixes by lazy { DictationFixStore(context) }
    var style: Style
        get() = Style.entries.firstOrNull { it.name == prefs.getString("style", null) } ?: Style.Polished
        set(value) { prefs.edit().putString("style", value.name).apply() }
    // Null means Automatic; never save the resolved locale over that choice.
    var language: DictationLanguage?
        get() = DictationLanguage.matching(prefs.getString("spoken", null))
        set(value) { prefs.edit().putString("spoken", value?.code).apply() }
    // Keyboard › Keyboard layout when chosen there (null while the layout follows dictation).
    private val typing = context.getSharedPreferences("typing", Context.MODE_PRIVATE)
    private fun phoneLanguages() = systemLocales(context).map { it.language }
    /** The language Automatic dictates in: the keyboard's layout's, else the phone's. */
    val automaticLanguage: DictationLanguage
        get() = DictationLanguage.automatic(Spoken.matching(typing.getString("layout", null)), phoneLanguages())
    val spoken: DictationLanguage
        get() = language ?: automaticLanguage
    /** What setup's Language row says: what Automatic dictates in and why, from the same languages. */
    val phoneLanguage: PhoneLanguage
        get() = phoneLanguage(language, Spoken.matching(typing.getString("layout", null)), systemLocales(context))
    var clean: Boolean
        get() = prefs.getBoolean("clean", false)
        set(value) { prefs.edit().putBoolean("clean", value).apply() }
    // Settings › Dictation › Lowercase: everything dictation writes, after the style.
    var lowercase: Boolean
        get() = prefs.getBoolean("lowercase", false)
        set(value) { prefs.edit().putBoolean("lowercase", value).apply() }
    // Off, no line ends with a full stop; "?" and "!" stay.
    var endWithPeriod: Boolean
        get() = prefs.getBoolean("endWithPeriod", true)
        set(value) { prefs.edit().putBoolean("endWithPeriod", value).apply() }
    // Say "first, second" or "bullet" for a list (English and Spanish).
    var formatLists: Boolean
        get() = prefs.getBoolean("formatLists", true)
        set(value) { prefs.edit().putBoolean("formatLists", value).apply() }
    // Say "comma" or "question mark" for the mark.
    var spokenPunctuation: Boolean
        get() = prefs.getBoolean("spokenPunctuation", true)
        set(value) { prefs.edit().putBoolean("spokenPunctuation", value).apply() }
    // Custom vocabulary: names and terms spelled your way, kept even while the switch is off.
    var customVocabulary: Boolean
        get() = prefs.getBoolean("customVocabulary", false)
        set(value) { prefs.edit().putBoolean("customVocabulary", value).apply() }
    var vocabularyTerms: List<String>
        get() = prefs.getString("vocabularyTerms", null)?.split('\n').orEmpty().filter(String::isNotEmpty)
        set(value) { prefs.edit().putString("vocabularyTerms", VocabularySpelling.sanitize(value).joinToString("\n")).apply() }
    // Custom vocabulary › Word replacements, kept even while the switch is off.
    var wordReplacements: List<WordReplacement>
        get() = WordReplacements.decode(prefs.getString("wordReplacements", null).orEmpty())
        set(value) { prefs.edit().putString("wordReplacements", WordReplacements.encode(WordReplacements.valid(value))).apply() }
    // Labs › Learn from my fixes: learn from dictation edits and apply what was learned, off by default.
    var learnFixes: Boolean
        get() = prefs.getBoolean("learnFixes", false)
        set(value) { prefs.edit().putBoolean("learnFixes", value).apply() }
    // Settings › Dictation › Network server, off by default: dictations go first to this server of the person's
    // own — over the protocol chosen, HTTP the OpenAI-compatible transcriber or Wyoming, Home Assistant's — and
    // to the phone's model when it can't be reached. The choice is kept while the switch is off, and an older
    // install's saved url is carried into it whole on the first read.
    var networkServer: Boolean
        get() = prefs.getBoolean("networkServer", false)
        set(value) { prefs.edit().putBoolean("networkServer", value).apply() }
    var networkChoice: ServerChoice
        get() {
            val carried = prefs.getString("networkUrl", null)?.let(ServerAddress::carried)
            if (carried != null && !prefs.contains("networkHost")) { networkChoice = carried; return carried }
            val protocol = prefs.getString("networkProtocol", null)
                ?.let { stored -> ServerProtocol.entries.firstOrNull { it.name == stored } } ?: ServerProtocol.Http
            return ServerChoice(protocol, prefs.getString("networkHost", null).orEmpty().trim(),
                prefs.getInt("networkPort", protocol.defaultPort))
        }
        set(value) {
            prefs.edit().putString("networkProtocol", value.protocol.name)
                .putString("networkHost", value.host.trim()).putInt("networkPort", value.port).apply()
        }
    // Settings › Dictation › Fluid Speech Pro: where its files download from — a manifest address checked as it is
    // typed by the same rules as the server's, empty for the default (Hugging Face) — and whether the download
    // waits for an unmetered network, on by default. The address is kept while empty.
    var modelSource: String
        get() = prefs.getString("modelSource", null).orEmpty().trim()
        set(value) { prefs.edit().putString("modelSource", value.trim()).apply() }
    val modelManifestUrl get() = modelSource.ifEmpty { FluidModelManifest.DEFAULT_URL }
    var modelWifiOnly: Boolean
        get() = prefs.getBoolean("modelWifiOnly", true)
        set(value) { prefs.edit().putBoolean("modelWifiOnly", value).apply() }
    // Settings › Dictation › Maximum recording length: how long one dictation records before it stops itself
    // and transcribes what it heard.
    var dictationLimitMinutes: Int
        get() = LIMIT_MINUTES.firstOrNull { it == prefs.getInt("dictationLimit", DEFAULT_LIMIT_MINUTES) } ?: DEFAULT_LIMIT_MINUTES
        set(value) { prefs.edit().putInt("dictationLimit", value).apply() }
    // Labs › Signature: the line added to each keyboard dictation, off by default.
    var signature: Boolean
        get() = prefs.getBoolean("signature", false)
        set(value) { prefs.edit().putBoolean("signature", value).apply() }
    var signatureText: String
        get() {
            val fresh = context.getString(ly.anoma.hex.R.string.signature_default)
            val kept = prefs.getString("signatureText", null)?.takeIf { Signature.textProblem(it) == null }?.trim()
            val text = Signature.carried(kept, fresh)
            // The old default, saved by an edit that kept it, is rewritten to the new one rather than left behind.
            if (kept != null && text != kept) prefs.edit().putString("signatureText", text).apply()
            return text
        }
        set(value) { prefs.edit().putString("signatureText", value).apply() }
    fun options(): SpeechOptions {
        val learned = if (learnFixes) fixes.active() else emptyList()
        val terms = if (customVocabulary) vocabularyTerms else emptyList()
        // Formatting forces the spellings in vocabulary. Learned words join it only when they carry a capital,
        // as iOS's spellings do; their other words are recognition hints alone.
        val vocabulary = forcedSpellings(terms, learned, learnFixes)
        return SpeechOptions(style, spoken, clean, lowercase, endWithPeriod, formatLists, spokenPunctuation,
            vocabulary, learned, learnFixes, recognitionHints(terms, learned, learnFixes),
            if (customVocabulary) wordReplacements else emptyList(), dictationLimitMinutes)
    }

    companion object {
        /** The maximum recording length a new install starts with, in minutes. */
        const val DEFAULT_LIMIT_MINUTES = 10
        /** The choices Maximum recording length offers, in minutes. */
        val LIMIT_MINUTES = listOf(1, 2, 5, 10, 20, 30)
    }
}
