package ly.anoma.hex.speech

import android.content.Context

/** The dictation models Settings › Dictation › Dictation model offers: Hex's own ([Whisper], today's model), and the
 * two onnx-asr models that run fully offline through ONNX Runtime — [FluidSpeechPro] (Russian and English) and
 * [GigaAm] (Russian). Kept in the "speech" preferences, as the keyboard and the app both read them. */
internal enum class DictationModel(val label: String, val dir: String?) {
    Whisper("Whisper", null), FluidSpeechPro("Fluid Speech Pro", "fluid-speech-pro"), GigaAm("GigaAM", "gigaam");

    companion object {
        private const val KEY = "dictationModel"
        fun read(prefs: android.content.SharedPreferences): DictationModel =
            when (prefs.getString(KEY, null)) {
                "fluid" -> FluidSpeechPro
                "gigaam" -> GigaAm
                else -> Whisper
            }
    }
}

/** Reads and writes the Dictation model choice. */
internal class DictationModelStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("speech", Context.MODE_PRIVATE)
    var model: DictationModel
        get() = DictationModel.read(prefs)
        set(value) { prefs.edit().putString("dictationModel", when (value) {
            DictationModel.FluidSpeechPro -> "fluid"
            DictationModel.GigaAm -> "gigaam"
            DictationModel.Whisper -> "whisper"
        }).apply() }
}

/** The dictation a Recognizer runs on: Whisper's [LocalSpeech] as it always was, or one of the two onnx-asr models
 * when Settings chose it, it writes the dictation's language, and its files are on the phone (pushed to
 * Android/data/ly.anoma.hex/files/models). A model that can't run sends the dictation to Whisper, with a note in the
 * strip saying so; its text is then formatted exactly as Whisper's. The routing lives here, in new code, so the
 * network Recognizer on its own branch meets this as one call-site change. */
internal class OnnxDictation(private val app: Context) : Recognizer {
    private val whisper = LocalSpeech(app)

    /** The model a dictation runs on ([onnx] null for Whisper), and the note the strip shows when that isn't the one
     * asked for. */
    private class Route(val onnx: OnnxAsrRecognizer?, val note: String?)

    private fun route(options: SpeechOptions): Route {
        val selected = DictationModelStore(app).model
        val model = when (selected) {
            DictationModel.Whisper -> null
            DictationModel.FluidSpeechPro -> FluidSpeechPro
            DictationModel.GigaAm -> GigaAm
        }?.takeIf { it.applies(options) } ?: return Route(null, null)
        // It writes the language; whether it can is its files being there, checked before anything loads.
        if (!model.present(app)) return Route(null, "${selected.label} files are missing — used Whisper.")
        return Route(model, null)
    }

    /** Frees the other model's memory before this one loads, outside both models' locks. */
    private fun alone(model: OnnxAsrRecognizer) {
        if (model !== FluidSpeechPro) FluidSpeechPro.unload()
        if (model !== GigaAm) GigaAm.unload()
    }

    override fun prepare(options: SpeechOptions): Boolean {
        val model = route(options).onnx ?: return whisper.prepare(options)
        alone(model)
        return model.prepare(app)
    }

    override fun decode(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): Heard {
        val route = route(options)
        val model = route.onnx ?: return noted(whisper.decode(pcm, count, options, job), route.note)
        alone(model)
        return when (val run = model.decode(app, pcm, count, job)) {
            is OnnxRun.Text -> Heard(run.text)
            is OnnxRun.LoadFailed -> noted(whisper.decode(pcm, count, options, job),
                "The ${model.label} model didn't load — used Whisper.")
            is OnnxRun.Failed ->
                // A dictation the person discarded says nothing about the model, so it isn't sent to Whisper; anything
                // else that failed is, as today's model catches a failed faster-English decode.
                if (model.abandoned(job)) Heard(null) else whisper.decode(pcm, count, options, job)
        }
    }

    private fun noted(heard: Heard, note: String?): Heard =
        if (note == null || heard.text == null || heard.note != null) heard else Heard(heard.text, note, heard.spoken)

    override fun abort(job: Long) {
        whisper.abort(job)
        FluidSpeechPro.abort(job)
        GigaAm.abort(job)
    }

    override fun spent(job: Long): SpeechModel.Spent? =
        FluidSpeechPro.spent(job) ?: GigaAm.spent(job) ?: whisper.spent(job)

    override fun timed(times: DictationTimes, options: SpeechOptions) = whisper.timed(times, options)
}
