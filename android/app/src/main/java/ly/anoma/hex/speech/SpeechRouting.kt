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

/** The model that wrote a dictation, for Labs › Diagnostics' last dictation. */
internal enum class RanOn { Server, Fluid, GigaAmV4, GigaAmDev, GigaAmDev10K, Whisper }

/** Custom vocabulary as the recognizers' prompt: the terms themselves, as the network server's request takes them. */
internal fun dictationPrompt(vocabulary: List<String>) = vocabulary.takeIf { it.isNotEmpty() }?.joinToString(", ")

/** A dictation shows one note. The 1-minute stop ([recording]) explains words that are missing, so it wins. */
internal fun dictationNote(recording: String?, other: String?) = recording ?: other
