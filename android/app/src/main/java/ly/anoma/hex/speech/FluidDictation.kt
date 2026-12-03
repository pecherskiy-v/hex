package ly.anoma.hex.speech

import android.content.Context

/** The notes a Fluid Speech Pro dictation fails with, as MicCapture's are: English sentences, shown in the
 * person's language by speechNote's map. The model's files not being on the phone is said plainly — never a
 * dictation that quietly comes back with nothing. */
internal const val MODEL_MISSING_NOTE = "The dictation model isn’t on this phone."
internal const val MODEL_FAILED_NOTE = "The dictation model didn’t load. Try again."
/** Fluid Speech Pro writes Russian and English; anything else needs the network server. */
internal const val LANGUAGE_NOTE = "This language needs the network server (Settings › Dictation)."

/** The local half of dictation: the model Settings › Dictation › Model on the phone chose (Fluid Speech Pro, GigaAM,
 * Whisper small or tiny, or the person's own), its files downloaded from Settings or pushed by hand to
 * Android/data/ru.pecherskiy_v.hex/files/models/. [speechRecognizer] puts [NetworkSpeech] in front of it; when the
 * server can't be reached, this is what answers. A dictation the model can't write (another language) or couldn't run
 * (its files missing, or a load that failed) says so in its note rather than falling silent. */
internal class FluidDictation(private val app: Context) : Recognizer {
    /** The model chosen in Settings › Dictation › Model on the phone, read per dictation so a change applies at once. */
    private val model: LocalRecognizer get() = LocalModel.read(app).recognizer

    override fun prepare(options: SpeechOptions): Boolean =
        model.let { if (it.applies(options) && it.present(app)) it.prepare(app) else false }

    override fun decode(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): Heard {
        val m = model
        if (!m.applies(options)) return Heard(null, LANGUAGE_NOTE)
        // Whether it can run is its files being there, checked before anything loads.
        if (!m.present(app)) return Heard(null, MODEL_MISSING_NOTE)
        return when (val run = m.decode(app, pcm, count, options, job)) {
            is OnnxRun.Text -> Heard(run.text)
            is OnnxRun.LoadFailed -> Heard(null, MODEL_FAILED_NOTE)
            is OnnxRun.Failed ->
                // A dictation the person discarded says nothing about the model; its empty result is not an error.
                if (m.abandoned(job)) Heard(null) else Heard(null, "Couldn’t transcribe. Try again.")
        }
    }

    override fun abort(job: Long) = model.abort(job)
    override fun spent(job: Long) = model.spent(job)
}

/** The model a dictation on the phone runs on: Fluid Speech Pro by default, GigaAM (Russian only), Whisper small or
 * tiny (every dictation language, ggml files from whisper.cpp), or a person's own model. Kept in the "speech"
 * preferences, which the keyboard and the app both read. */
internal enum class LocalModel(val key: String, val recognizer: LocalRecognizer) {
    Fluid("fluid", FluidSpeechPro), GigaAm("gigaam", ly.anoma.hex.speech.GigaAm),
    Whisper("whisper", ly.anoma.hex.speech.WhisperSmall), WhisperTiny("whisper-tiny", ly.anoma.hex.speech.WhisperTiny),
    Custom("custom", CustomTdt);

    companion object {
        const val PREF = "localModel"
        fun read(context: Context): LocalModel = context.applicationContext
            .getSharedPreferences("speech", Context.MODE_PRIVATE).getString(PREF, null)
            .let { key -> entries.firstOrNull { it.key == key } ?: Fluid }
        fun write(context: Context, model: LocalModel) {
            context.applicationContext.getSharedPreferences("speech", Context.MODE_PRIVATE)
                .edit().putString(PREF, model.key).apply()
        }
        /** The manifest address of a person's own model, as Settings › Dictation took it. */
        const val CUSTOM_URL = "customModelUrl"
        fun customUrl(context: Context): String = context.applicationContext
            .getSharedPreferences("speech", Context.MODE_PRIVATE).getString(CUSTOM_URL, null).orEmpty()
        fun setCustomUrl(context: Context, url: String) {
            context.applicationContext.getSharedPreferences("speech", Context.MODE_PRIVATE)
                .edit().putString(CUSTOM_URL, url.trim()).apply()
        }
    }
}
