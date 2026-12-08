package ly.anoma.hex.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** A language pack's state on the phone. Packs are one per language, never per pair. */
internal sealed interface ModelStatus {
    /** The pack is on the phone. */
    data object Downloaded : ModelStatus
    /** The pack is missing; downloading it takes about 30 MB. */
    data object Missing : ModelStatus
    /** The pack is downloading, [percent] of its about 30 MB. */
    data class Downloading(val percent: Int) : ModelStatus
}

/** What the translator needs from ML Kit's model store. Blocking calls run off the main thread; [download] and
 * [delete] answer on it. A fake stands in for the store in tests. */
internal interface TranslateModels {
    /** Every language whose pack is on the phone. */
    fun downloaded(): Set<String>
    /** Downloads [code]'s pack, over Wi-Fi only when [wifiOnly]; [progress] is 0–99 and [done] whether it arrived. */
    fun download(code: String, wifiOnly: Boolean, progress: (Int) -> Unit, done: (Boolean) -> Unit)
    /** Deletes [code]'s pack from the phone. */
    fun delete(code: String, done: (Boolean) -> Unit)
    /** The pack's size in bytes as it was measured when it downloaded, or null when it was never measured. */
    fun size(code: String): Long?
}

/** Google ML Kit's own model store (RemoteModelManager), one pack per language. A pack's progress and size are
 * not in the API: both are measured as the app's own storage grows while the pack downloads. */
internal class MlKitModels(private val context: Context,
                           private val prefs: SharedPreferences = context.getSharedPreferences(TranslatorOptions.FILE, Context.MODE_PRIVATE)) : TranslateModels {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadScheduledExecutor { Thread(it, "hex-models").apply { isDaemon = true } }

    override fun downloaded(): Set<String> = runCatching {
        Tasks.await(RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java))
            .map { it.language }.toSet()
    }.getOrDefault(emptySet())

    override fun download(code: String, wifiOnly: Boolean, progress: (Int) -> Unit, done: (Boolean) -> Unit) {
        val conditions = if (wifiOnly) DownloadConditions.Builder().requireWifi().build() else DownloadConditions.Builder().build()
        val before = footprint()
        val task = runCatching {
            RemoteModelManager.getInstance().download(TranslateRemoteModel.Builder(code).build(), conditions)
        }.getOrElse { main.post { done(false) }; return }
        // The pack's percent: the app's storage grows as it downloads, against the about 30 MB a pack takes.
        val tick = io.scheduleWithFixedDelay({
            val percent = (((footprint() - before) * 100) / ABOUT).toInt().coerceIn(0, 99)
            main.post { progress(percent) }
        }, TICK, TICK, TimeUnit.MILLISECONDS)
        task.addOnCompleteListener { finished ->
            tick.cancel(false)
            val ok = finished.isSuccessful
            if (ok) prefs.edit().putLong(SIZE + code, (footprint() - before).coerceAtLeast(0)).apply()
            main.post { done(ok) }
        }
    }

    override fun delete(code: String, done: (Boolean) -> Unit) {
        io.execute {
            val ok = runCatching {
                Tasks.await(RemoteModelManager.getInstance().deleteDownloadedModel(TranslateRemoteModel.Builder(code).build()))
                true
            }.getOrDefault(false)
            if (ok) prefs.edit().remove(SIZE + code).apply()
            main.post { done(ok) }
        }
    }

    override fun size(code: String): Long? = prefs.getLong(SIZE + code, 0).takeIf { it > 0 }

    /** Everything the app keeps on the phone, in bytes: the packs are somewhere among the app's own files. */
    private fun footprint(): Long = listOfNotNull(context.filesDir, context.cacheDir, context.codeCacheDir,
        context.getExternalFilesDir(null)).sumOf { dir -> dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() } }

    companion object {
        /** A language pack is about 30 MB, as ML Kit documents each translate model. */
        const val ABOUT = 30_000_000L
        private const val TICK = 250L
        private const val SIZE = "size."
    }
}
