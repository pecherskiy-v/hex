package ly.anoma.hex.speech

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import ly.anoma.hex.R

/** Deleting a model on the phone: what Settings asks first, what it says after, and what dictation switches to when
 * the model was the one chosen. The words come from the facts alone ([question], [deleted], [replaced]), so the page
 * and the tests read the same ones; [delete] does the deed, and [say] shows the message as the app's one short
 * notice — a Toast, from the keyboard's process as from the app's, where GigaAM v3's retirement tells of itself. */
internal object ModelDeletion {
    private val main = Handler(Looper.getMainLooper())

    /** The bytes the question names: the row's own footprint when the model's files are whole ([ModelSizes]), else
     * whatever is there of it, a download's parts included. */
    fun bytes(app: Context, model: LocalModel, status: FluidSpeechPro.Status?): Long =
        (ModelSizes.of(app, model, status) as? ModelSize.OnPhone)?.bytes
            ?: model.folder(app)?.let { FluidModelDownload.footprint(app, it) } ?: 0L

    /** The question's text: the model, its size on the phone and what getting it back takes — and, when it was the
     * model chosen for dictation ([chosen]), what dictation switches to ([fallback]). */
    fun question(app: Context, model: LocalModel, bytes: Long, chosen: Boolean, fallback: LocalModel?): String {
        val base = app.getString(R.string.dictation_model_delete_text, model.title(app), ModelSizes.wholeMb(bytes))
        if (!chosen || fallback == null) return base
        return base + " " + (if (fallback == LocalModel.None) app.getString(R.string.dictation_model_delete_none)
            else app.getString(R.string.dictation_model_delete_switch, fallback.title(app)))
    }

    /** The message once the files are gone. */
    fun deleted(app: Context, model: LocalModel): String =
        if (model == LocalModel.Custom && LocalModel.customWhisperFile(LocalModel.customUrl(app)) == null)
            app.getString(R.string.dictation_model_deleted_own)
        else app.getString(R.string.dictation_model_deleted, model.title(app))

    /** What dictation switches to when the chosen [model] is deleted: Fluid Speech Pro while its files are on the
     * phone, else the first other model in the list that is, else no model at all — dictation then only while the
     * server answers, as «Без запасной модели» says. Parakeet writes English only ([ParakeetModel]), so it never
     * stands in for a model of every language. */
    fun fallback(app: Context, model: LocalModel): LocalModel {
        if (model != LocalModel.Fluid && LocalModel.Fluid.recognizer.present(app)) return LocalModel.Fluid
        return LocalModel.entries.firstOrNull { it != model && it != LocalModel.None && it != LocalModel.Parakeet &&
            it.resolver(app).present(app) } ?: LocalModel.None
    }

    /** Удалить, after the question was answered so: the files and any parts go, the model is let out of memory, and
     * when it was the one chosen the choice moves to [fallback] — the one the question named. The message follows
     * as a Toast. Parakeet's files are also what Labs › Faster English dictation runs on: gone, its switch goes off
     * for good, as its own switch would have it ([ModelChoice.offByHandWhenFasterEnglishTurned]). */
    fun delete(app: Context, model: LocalModel, fallback: LocalModel = fallback(app, model)) {
        val chosen = LocalModel.read(app) == model
        model.folder(app)?.let { FluidModelDownload.delete(app, it) }
        model.resolver(app).releaseSoon()
        if (chosen) LocalModel.write(app, fallback)
        if (model == LocalModel.Parakeet) SpeechPreferences(app).let { s ->
            s.fastEnglish = false
            s.fastEnglishOffByHand = ModelChoice.offByHandWhenFasterEnglishTurned(on = false, offByHand = s.fastEnglishOffByHand)
        }
        say(app, deleted(app, model))
    }

    /** GigaAM v3's retirement, once per phone ([LocalModel.read] rewrites the choice to v4 and calls this): v3's
     * files — models/gigaam, which nothing reads any more — go on a thread of their own, and the person is told in
     * one message what became of them. */
    fun retireV3(app: Context) {
        Thread({
            val removed = FluidModelDownload.delete(app, LocalModel.RETIRED_V3_KEY)
            say(app, replaced(app, removed))
        }, "Hex GigaAM v3 cleanup").start()
    }

    /** The one message of the move from v3 to v4: the old files gone, when there were any. */
    fun replaced(app: Context, filesRemoved: Boolean): String = app.getString(
        if (filesRemoved) R.string.dictation_model_v3_replaced_files else R.string.dictation_model_v3_replaced)

    /** The app's short message — a Toast on the main thread, from whichever thread the deed was done on. */
    fun say(app: Context, text: String) { main.post { Toast.makeText(app, text, Toast.LENGTH_SHORT).show() } }
}
