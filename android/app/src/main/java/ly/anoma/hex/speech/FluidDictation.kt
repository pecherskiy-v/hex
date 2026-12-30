package ly.anoma.hex.speech

import android.content.Context
import java.time.LocalDate
import ly.anoma.hex.R

/** The notes a Fluid Speech Pro dictation fails with, as MicCapture's are: English sentences, shown in the
 * person's language by speechNote's map. The model's files not being on the phone is said plainly — never a
 * dictation that quietly comes back with nothing. */
internal const val MODEL_MISSING_NOTE = "The dictation model isn’t on this phone."
internal const val MODEL_FAILED_NOTE = "The dictation model didn’t load. Try again."
/** Fluid Speech Pro writes Russian and English; GigaAM Russian; anything else a model can't write needs another
 * model, or the network server. */
internal const val LANGUAGE_NOTE = "This language needs the network server (Settings › Dictation)."

/** The local half of dictation: the model Settings › Dictation › Model on the phone chose (Fluid Speech Pro, GigaAM
 * v4 or one of its fine-tunes, Whisper small or tiny, Parakeet for English, or the person's own), its files downloaded
 * from Settings or pushed by hand to Android/data/ru.pecherskiy_v.hex/files/models/. [speechRecognizer] puts
 * [NetworkSpeech] in front of it; when the server can't be reached, this is what answers. A dictation the model can't
 * write (another language) or couldn't run (its files missing, or a load that failed) says so in its note rather than
 * falling silent.
 *
 * Labs › Faster English dictation rides in front of the chosen model ([engineFor]): an English dictation takes Parakeet
 * when its file is there, whichever model is chosen for the rest; when it can't run, or fails, the same audio goes to
 * the chosen model and the note says why ([LOW_MEMORY_NOTE]). The network server stays the first asked, as
 * [NetworkSpeech] has it. */
internal class FluidDictation(private val app: Context) : Recognizer {
    /** The model chosen in Settings › Dictation › Model on the phone, read per dictation so a change applies at once. */
    private val model: LocalRecognizer get() = LocalModel.recognizer(app)

    /** The chosen model's decode times for the last decode, and — when the faster model couldn't run — why it went to
     * the chosen model instead, for Labs › Diagnostics. */
    private var decodedWith: LocalRecognizer? = null
    private var fallback: RanOn? = null

    override fun prepare(options: SpeechOptions): Boolean {
        val m = model
        // Labs › Faster English dictation: with its model ready, the chosen model stays unloaded (loading is what gets
        // the keyboard's process killed); without it, the dictation will be the chosen model's, so that loads now.
        if (engineFor(options) == Engine.English && m !== ParakeetModel && ParakeetModel.present(app)) return ParakeetModel.prepare(app)
        return m.let { if (it.applies(options) && it.present(app)) it.prepare(app) else false }
    }

    /** The chosen model's answer, as [decode] always ran it: its text, its note and the language Automatic chose. */
    private class Standard(val text: String?, val note: String?, val spoken: DictationLanguage?)

    private fun standard(m: LocalRecognizer, pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): Standard {
        decodedWith = m
        if (!m.applies(options)) return Standard(null, LANGUAGE_NOTE, null)
        // Whether it can run is its files being there, checked before anything loads.
        if (!m.present(app)) return Standard(null, MODEL_MISSING_NOTE, null)
        return when (val run = m.decode(app, pcm, count, options, job)) {
            is OnnxRun.Text -> Standard(run.text, null, run.spoken)
            is OnnxRun.LoadFailed -> Standard(null, MODEL_FAILED_NOTE, null)
            is OnnxRun.Failed ->
                // A dictation the person discarded says nothing about the model; its empty result is not an error.
                Standard(null, if (m.abandoned(job)) null else "Couldn’t transcribe. Try again.", null)
        }
    }

    override fun decode(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): Heard {
        val m = model
        decodedWith = m; fallback = null
        if (engineFor(options) != Engine.English || m === ParakeetModel) return standard(m, pcm, count, options, job).let { Heard(it.text, it.note, it.spoken) }
        // The chosen model's own note when it wrote the dictation after the faster model couldn't, and wrote nothing:
        // its files missing, or a load that failed, is said as it is, not as a generic failure.
        var standardNote: String? = null
        val decoded = transcribe(Engine.English, pcm, count, { m.abandoned(job) || ParakeetModel.abandoned(job) },
            english = { audio, n -> ParakeetModel.english(app, audio, n, options, job) },
            standard = { audio, n -> standard(m, audio, n, options, job).let { standardNote = it.note; it.text } })
        fallback = decoded.ran.takeIf { it.fallback }
        val note = when {
            decoded.lowMemory && lowMemoryNoteDue() -> LOW_MEMORY_NOTE
            decoded.text == null -> standardNote
            else -> null
        }
        return Heard(decoded.text, note, decoded.choice?.language)
    }

    override fun abort(job: Long) { model.abort(job); ParakeetModel.abort(job) }

    /** Settings › Dictation › Live typing: the chosen model's session when it is TinyASR and this dictation is its to write
     * — Russian or English in one language ([TinyAsrModel.applies] refuses Automatic's choice among several), not
     * translated, and not one Labs › Faster English dictation gives its model instead, whose words would then be the final's. */
    override fun live(options: SpeechOptions, job: Long): LiveDictation? {
        if (model !== TinyAsrModel || engineFor(options) == Engine.English) return null
        return TinyAsrModel.live(app, options, job)
    }

    /** The chosen model's times for the decode, named as the fallback's when the faster model couldn't run. */
    override fun spent(job: Long): Spent? {
        val s = decodedWith?.spent(job) ?: return null
        val why = fallback ?: return s
        return Spent(s.job, s.startedAt, s.endedAt, s.cpuMs, s.timings, s.loaded, why, s.threads, s.choice)
    }

    /** Labs › Pick the English model for this phone: the dictation's durations, with the options it started with. */
    override fun timed(times: DictationTimes, options: SpeechOptions) = ModelChoiceStore(app).dictated(times, options)

    private fun lowMemoryNoteDue(): Boolean {
        val prefs = app.getSharedPreferences("speech", Context.MODE_PRIVATE)
        val today = LocalDate.now().toEpochDay()
        if (prefs.getLong("lowMemoryNoteDay", -1) == today) return false
        prefs.edit().putLong("lowMemoryNoteDay", today).apply()
        return true
    }
}

/** The model a dictation on the phone runs on: Fluid Speech Pro by default, GigaAM v4 (Russian with punctuation),
 * GigaAM-Dev or GigaAM-Dev 10K (Russian with developer terminology; the 10K one experimental), Whisper small or
 * tiny (every dictation language, ggml files from whisper.cpp), Parakeet (English only, upstream Hex's faster model,
 * the one Labs › Faster English dictation uses), TinyASR (Russian and English, the one model that shows its words while
 * the person speaks: Settings › Dictation › Live typing), a person's own model, or none at all — the choice
 * to dictate only while the network server answers ([NoLocalModel]). Kept in the "speech" preferences, which the
 * keyboard and the app both read. [dir] is the models/ folder a model's files live in (the person's own depends
 * on its link, so it has none here); [manifestAsset] names the download manifest bundled in the APK, which
 * Settings' model list reads the model's size from without the network — null for the person's own and none. */
internal enum class LocalModel(val key: String, val recognizer: LocalRecognizer,
                               val dir: String? = null, val manifestAsset: String? = null) {
    Fluid("fluid", FluidSpeechPro, FluidSpeechPro.DIR, FluidSpeechPro.MANIFEST_ASSET),
    GigaAmV4("gigaam-v4", ly.anoma.hex.speech.GigaAmV4, ly.anoma.hex.speech.GigaAmV4.DIR, ly.anoma.hex.speech.GigaAmV4.MANIFEST_ASSET),
    GigaAmDev("gigaam-dev", ly.anoma.hex.speech.GigaAmDev, ly.anoma.hex.speech.GigaAmDev.DIR, ly.anoma.hex.speech.GigaAmDev.MANIFEST_ASSET),
    GigaAmDev10K("gigaam-dev-10k", ly.anoma.hex.speech.GigaAmDev10K, ly.anoma.hex.speech.GigaAmDev10K.DIR,
        ly.anoma.hex.speech.GigaAmDev10K.MANIFEST_ASSET),
    Whisper("whisper", ly.anoma.hex.speech.WhisperSmall, ly.anoma.hex.speech.WhisperSmall.DIR, ly.anoma.hex.speech.WhisperSmall.MANIFEST_ASSET),
    WhisperTiny("whisper-tiny", ly.anoma.hex.speech.WhisperTiny, ly.anoma.hex.speech.WhisperTiny.DIR,
        ly.anoma.hex.speech.WhisperTiny.MANIFEST_ASSET),
    Parakeet("parakeet", ParakeetModel, ParakeetModel.DIR, ParakeetModel.MANIFEST_ASSET),
    TinyAsr("tinyasr", TinyAsrModel, TinyAsrModel.DIR, TinyAsrModel.MANIFEST_ASSET),
    Custom("custom", CustomTdt), None("none", NoLocalModel);

    /** The recognizer a dictation on the phone runs this model with: the entry's own — except the person's own
     * model, whose address says whether it is a manifest of a NeMo Conformer TDT or a direct link to a Whisper
     * ggml file ([CustomTdt] or [OwnWhisper.model]). */
    fun resolver(context: Context): LocalRecognizer = if (this == Custom) customRecognizer(context) else recognizer

    /** The models/ folder whose files this model's deletion takes: [dir], or for the person's own model the one
     * its link names — a Whisper file's own, else the NeMo layout's. Null for no model at all. */
    fun folder(context: Context): String? = when (this) {
        Custom -> if (customWhisperFile(customUrl(context)) != null) OwnWhisper.DIR else CustomTdt.DIR
        None -> null
        else -> dir
    }

    /** The model's name as Settings' list shows it: the recognizer's own label — the person's own Whisper model
     * named by its file — or, for a model of the person's own in the NeMo layout and for no model at all, the
     * list's own words. */
    fun title(context: Context): String = when (this) {
        Custom -> if (customWhisperFile(customUrl(context)) != null) resolver(context).label
            else context.getString(R.string.dictation_local_custom_name)
        None -> context.getString(R.string.dictation_local_none)
        Parakeet -> context.getString(R.string.dictation_local_parakeet_name)
        else -> recognizer.label
    }

    companion object {
        const val PREF = "localModel"
        /** GigaAM v3 CTC's key, from before v4 took its place in the list: a phone still holding it gets v4 — the
         * choice rewritten once, and v3's files (models/gigaam, which nothing reads any more) freed on a thread of
         * their own, as Delete would, with one message saying so ([ModelDeletion.retireV3]). */
        const val RETIRED_V3_KEY = "gigaam"
        fun read(context: Context): LocalModel {
            val prefs = context.applicationContext.getSharedPreferences("speech", Context.MODE_PRIVATE)
            val key = prefs.getString(PREF, null)
            if (key == RETIRED_V3_KEY) {
                write(context, GigaAmV4)
                ModelDeletion.retireV3(context.applicationContext)
                return GigaAmV4
            }
            return entries.firstOrNull { it.key == key } ?: Fluid
        }
        fun write(context: Context, model: LocalModel) {
            context.applicationContext.getSharedPreferences("speech", Context.MODE_PRIVATE)
                .edit().putString(PREF, model.key).apply()
        }
        /** The manifest address of a person's own model, as Settings › Dictation took it. */
        const val CUSTOM_URL = "customModelUrl"
        fun customUrl(context: Context): String = context.applicationContext
            .getSharedPreferences("speech", MODE).getString(CUSTOM_URL, null).orEmpty()
        fun setCustomUrl(context: Context, url: String) {
            context.applicationContext.getSharedPreferences("speech", MODE).edit().putString(CUSTOM_URL, url.trim()).apply()
        }
        /** The model a dictation on the phone runs on: the entry's own — except the person's own model, whose
         * address says whether it is a manifest of a NeMo Conformer TDT or a direct link to a Whisper ggml file. */
        fun recognizer(context: Context): LocalRecognizer = read(context).resolver(context)
        fun customRecognizer(context: Context): LocalRecognizer {
            val file = customWhisperFile(customUrl(context)) ?: return CustomTdt
            return OwnWhisper.model(file)
        }

        /** The ggml file a direct link to the person's own Whisper model names, or null when the address isn't
         * one: an http(s) address whose path's last segment is a plain file name ending in .bin — that name
         * alone becomes the downloaded file's name, and a manifest link never has it. */
        fun customWhisperFile(url: String): String? {
            val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return null
            if (uri.scheme?.lowercase() !in listOf("http", "https")) return null
            val name = (uri.path ?: "").substringAfterLast('/')
            return name.takeIf { it.endsWith(".bin", ignoreCase = true) && it.length <= 255 &&
                it.none { c -> !c.isLetterOrDigit() && c !in "._-" } }
        }

        private const val MODE = Context.MODE_PRIVATE
    }
}
