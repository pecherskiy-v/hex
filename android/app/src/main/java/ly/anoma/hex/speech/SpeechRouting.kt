package ly.anoma.hex.speech

import android.content.Context

/** The recognizer every dictation runs on, whichever made it (the keyboard, Home, the Quick Settings sheet): with
 * Settings › Dictation › Network server switched on, that server while it answers, and whenever it doesn't the
 * phone's own model — the one Settings › Dictation › Model on the phone chose (LocalModel), a long recording reaching it in pieces cut at its
 * pauses. The switch is read as each dictation starts, so turning it changes the next one without restarting the
 * keyboard. None is the person's choice to have no model at all («Без запасной модели»): [NoLocalModel] answers
 * instead, so an unreachable server is said, not worked around. */
internal fun speechRecognizer(app: Context): Recognizer {
    val local: Recognizer = if (LocalModel.read(app) == LocalModel.None) NoLocalModel
        else PiecewiseDictation(FluidDictation(app))
    return NetworkSpeech(app, local)
}

/** No model on the phone, by choice: it is never really asked for text ([speechRecognizer] answers None itself),
 * but it keeps both shapes — the [Recognizer] [NetworkSpeech] falls back to, whose decode names the missing
 * choice, and the [LocalRecognizer] a FluidDictation built before the choice finds through its per-decode read,
 * where nothing is present and the missing-model note is the truth. */
internal object NoLocalModel : LocalRecognizer, Recognizer {
    override val label = "None"
    // As LocalRecognizer, to FluidDictation's routing:
    override fun present(app: Context) = false
    override fun applies(options: SpeechOptions) = true
    override fun prepare(app: Context) = false
    override fun decode(app: Context, pcm: ShortArray, count: Int, options: SpeechOptions, job: Long) = OnnxRun.LoadFailed
    override fun abandoned(job: Long) = false
    override fun unload() {}
    // As Recognizer, to NetworkSpeech's fallback (the server off, or its address unusable):
    override fun decode(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long) = Heard(null, NO_FALLBACK_NOTE)
    // Shared by both:
    override fun abort(job: Long) {}
    override fun spent(job: Long): Spent? = null
}

/** The model that wrote a dictation, for Labs › Diagnostics' last dictation: the network server, one of the models on
 * the phone (TinyASR too, whether its live session wrote it while the person spoke or its file API decoded the
 * recording after), Labs › Faster English dictation's own ([Parakeet], when it is the chosen model), or — after the
 * faster model couldn't run or failed and the chosen model wrote it instead — why ([NoFile], [LowMemory], [LoadFailed],
 * [FasterFailed]). */
internal enum class RanOn {
    Server, Fluid, GigaAmV4, GigaAmDev, GigaAmDev10K, Whisper, Parakeet, TinyAsr,
    /** Faster English dictation's model is missing or failed its check: the chosen model wrote it. */
    NoFile,
    /** The phone was short of memory for the faster model: the chosen model wrote it. */
    LowMemory,
    /** The faster model didn't load: the chosen model wrote it. */
    LoadFailed,
    /** The faster model ran and failed: the chosen model wrote it, after its try. */
    FasterFailed;

    /** Whether the chosen model (standard dictation) wrote this one — the models Labs › Pick the English model for
     * this phone times, and what a fallback's words name. */
    val standard get() = this == Fluid || this == GigaAmV4 || this == GigaAmDev || this == GigaAmDev10K || this == Whisper ||
        this == TinyAsr || this == NoFile || this == LowMemory || this == LoadFailed || this == FasterFailed
    /** A fallback: the chosen model wrote it, after the faster one couldn't. */
    val fallback get() = this == NoFile || this == LowMemory || this == LoadFailed || this == FasterFailed
}

/** Custom vocabulary as the recognizers' prompt: the terms themselves, as the network server's request takes them. */
internal fun dictationPrompt(vocabulary: List<String>) = vocabulary.takeIf { it.isNotEmpty() }?.joinToString(", ")

/** A dictation shows one note. The 1-minute stop ([recording]) explains words that are missing, so it wins. */
internal fun dictationNote(recording: String?, other: String?) = recording ?: other

// Labs › Faster English dictation --------------------------------------------------------------------------------------

/** The model a dictation runs on: the one chosen in Settings ([Standard]) or Labs › Faster English dictation's ([English]). */
internal enum class Engine { Standard, English }

/** Faster English dictation takes English, and only English, decided from the options captured when the dictation
 * started, so changing the language before it finishes doesn't move it. Paste in English (translating Spanish) stays
 * with the chosen model: the faster one only writes the English it hears. So does Automatic choosing among several
 * languages (Labs › Automatic listens for the language): which one was spoken is known only once the chosen model heard it. */
internal fun engineFor(options: SpeechOptions): Engine =
    if (options.fastEnglish && options.spoken == DictationLanguage.English && !options.translate && options.candidates.size <= 1)
        Engine.English else Engine.Standard

/** Why the faster model couldn't run: no verified file (missing, or failing its SHA-256), Android short of memory for
 * it (before loading it, or its load ran out), or a load that failed otherwise. */
internal enum class Unready { NoFile, LowMemory, LoadFailed }

/** What the faster model did with a dictation. */
internal sealed interface EnglishResult {
    data class Text(val text: String) : EnglishResult
    data class Unavailable(val why: Unready) : EnglishResult
    /** It ran and failed, or the person discarded the dictation while it ran. */
    data object Failed : EnglishResult
}

/** What Labs › Automatic listens for the language chose for a dictation among [candidates] (the keyboard's language first):
 * the one it was written in ([chosen], an index), each candidate's probability among them and the choice's microseconds.
 * [probabilities] is null when there was one candidate, so nothing was chosen. */
internal class LanguageChoice(val candidates: List<DictationLanguage>, val chosen: Int, val probabilities: List<Double>?,
                              val micros: Long = 0) {
    val language get() = candidates[chosen]
}

/** A dictation's text (null when it failed), the model that wrote it and, with Labs › Automatic listens for the language,
 * what it chose. */
internal data class Decoded(val text: String?, val ran: RanOn = RanOn.Fluid, val choice: LanguageChoice? = null) {
    /** A shortage of memory sent it to the chosen model. */
    val lowMemory get() = ran == RanOn.LowMemory
}

/** Runs the faster model on [pcm] when [engine] says so. When it can't, or it fails, the same audio goes to the chosen
 * model, so nothing said is lost; only a dictation the person discarded ([abandoned]) is not tried again. */
internal fun transcribe(engine: Engine, pcm: ShortArray, count: Int, abandoned: () -> Boolean,
                        english: (ShortArray, Int) -> EnglishResult, standard: (ShortArray, Int) -> String?): Decoded {
    if (engine == Engine.Standard) return Decoded(standard(pcm, count))
    return when (val result = english(pcm, count)) {
        is EnglishResult.Text -> Decoded(result.text, RanOn.Parakeet)
        is EnglishResult.Unavailable -> Decoded(standard(pcm, count), when (result.why) {
            Unready.NoFile -> RanOn.NoFile
            Unready.LowMemory -> RanOn.LowMemory
            Unready.LoadFailed -> RanOn.LoadFailed
        })
        EnglishResult.Failed -> if (abandoned()) Decoded(null, RanOn.Parakeet) else Decoded(standard(pcm, count), RanOn.FasterFailed)
    }
}

/** Custom vocabulary for the chosen model: Whisper's initial prompt, as it has always been. The faster model takes the
 * terms themselves. */
internal fun whisperPrompt(vocabulary: List<String>) = dictationPrompt(vocabulary)
