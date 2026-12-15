package ly.anoma.hex.speech

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/** Why a download failed, as the three lines a person needs to choose what to do (setup's step and Home's card
 * say them); the sentence [FluidModelState.Failed] carries stays for Подробности, which names the precise
 * reason. [Connection] is the network gone, [Space] the phone too full, [Source] everything else — a manifest
 * that couldn't be read, an HTTP error, a checksum, a place to write to. */
internal enum class FluidModelFailure { Connection, Space, Source }

/** Where a Fluid Speech Pro download stands, as Settings reads it (and the notification is written from):
 * waiting to be started, fetching the manifest, waiting for Wi-Fi, transferring with its byte counts (a network
 * drop shows as [Downloading] with `retrying`, resuming from where its bytes ended), verifying a file's hash,
 * failed with a sentence, or done. [Idle] is also what a cancel leaves: the .part files stay, so starting again
 * resumes rather than begins over. */
internal sealed interface FluidModelState {
    data object Idle : FluidModelState
    data object Fetching : FluidModelState
    data object WaitingForWifi : FluidModelState
    data class Downloading(val bytes: Long, val of: Long, val retrying: Boolean = false) : FluidModelState
    data object Verifying : FluidModelState
    data class Failed(val failure: FluidModelFailure, val reason: String) : FluidModelState
    data object Done : FluidModelState
    val active get() = this is Fetching || this is WaitingForWifi || this is Downloading || this is Verifying
}

/** Fluid Speech Pro's download, started from Settings and run by [FluidModelService] — a foreground service, so
 * leaving the screen neither stops it nor loses it. Settings reads [state]; the service is its only writer.
 * [cancel] stops it between chunks of I/O, and every start or cancel moves to a new [run]: a thread left over
 * from either is stale the moment it next looks, and can never write over a newer download's state or parts. */
internal object FluidModelDownload {
    var state: FluidModelState by mutableStateOf(FluidModelState.Idle)
        private set

    /** A cancel, seen between the chunks of a read or the slices of a wait; the run token is what decides for
     * good, this is what stops the I/O now. */
    @Volatile var cancelled = false
        private set

    private val runs = AtomicLong(0)
    private val main = Handler(Looper.getMainLooper())
    /** Who else hears each change of [state] as it lands — the keyboard's strip, which keeps the download's
     * percent current in its line. Called on the main thread; the service stays the only writer. */
    private val listeners = CopyOnWriteArrayList<(FluidModelState) -> Unit>()

    /** The model the download in progress (or the last one) is for: its directory name under models/ — Fluid
     * Speech Pro's unless Settings started GigaAM's. */
    @Volatile var target: String = FluidSpeechPro.DIR
        private set

    /** Whether [run] is no longer the download in progress — cancelled, or started over. */
    fun stale(run: Long): Boolean = runs.get() != run

    /** The service reports each change; a stale run's word never lands. */
    fun report(run: Long, next: FluidModelState) { if (!stale(run)) changed(next) }

    /** Hears each change of [state], on the main thread, until [deafen]. */
    fun listen(hears: (FluidModelState) -> Unit) { listeners.add(hears) }
    fun deafen(hears: (FluidModelState) -> Unit) { listeners.remove(hears) }

    private fun changed(next: FluidModelState) {
        state = next
        if (listeners.isNotEmpty()) main.post { listeners.forEach { it(next) } }
    }

    /** Starts the download unless one is already running (its button is hidden then, but the notification
     * outlives the screen it was tapped on, and the service is what decides). [allowMetered] is a yes to the
     * mobile-data question — setup's step asks it — and lifts the Wi-Fi-only wait for this one download,
     * without touching the setting itself. */
    fun start(app: Context, allowMetered: Boolean = false, model: String = FluidSpeechPro.DIR) {
        if (state.active) return
        target = model
        cancelled = false
        val run = runs.incrementAndGet()
        state = FluidModelState.Fetching
        try {
            app.startForegroundService(Intent(app, FluidModelService::class.java)
                .putExtra(FluidModelService.EXTRA_RUN, run)
                .putExtra(FluidModelService.EXTRA_ALLOW_METERED, allowMetered))
        } catch (e: Exception) {
            // A start Android refuses (the app in the background, say): nothing is running.
            if (!stale(run)) { state = FluidModelState.Idle; runs.incrementAndGet() }
        }
    }

    /** Stops a running download: the parts stay on the phone, so starting again resumes them. */
    fun cancel(app: Context) {
        if (!state.active) return
        runs.incrementAndGet()
        cancelled = true
        changed(FluidModelState.Idle)
        app.stopService(Intent(app, FluidModelService::class.java))
    }

    /** Where the model's finished files live and where its parts wait — both under models/, the same storage, so
     * each part becomes its file in one rename once every file has verified. Null when the phone offers no
     * external files dir to either. */
    fun dir(app: Context, model: String = target): File? = app.getExternalFilesDir(null)?.let { File(it, "models/$model") }
    fun staging(app: Context, model: String = target): File? = dir(app, model)?.parentFile?.let { File(it, FluidModelFiles.STAGING + if (model == FluidSpeechPro.DIR) "" else "-$model") }

    /** Whether there is anything of the model to delete: its finished files, or parts a download left. */
    fun hasFiles(app: Context, model: String = FluidSpeechPro.DIR): Boolean =
        dir(app, model)?.listFiles()?.isNotEmpty() == true || staging(app, model)?.listFiles()?.isNotEmpty() == true

    /** The Удалить модель action: the finished files and any waiting parts, gone at once (a running download is
     * cancelled first, or it would keep writing as its files went). Whether the phone held anything of the model
     * and it is gone now — false when there was nothing there, or something stayed. */
    fun delete(app: Context, model: String = FluidSpeechPro.DIR): Boolean {
        val had = hasFiles(app, model)
        if (target == model) cancel(app)
        dir(app, model)?.deleteRecursively()
        staging(app, model)?.deleteRecursively()
        return had && !hasFiles(app, model)
    }

    /** Everything of the model on the phone, in bytes: its finished files and any parts a download left. */
    fun footprint(app: Context, model: String = FluidSpeechPro.DIR): Long =
        listOfNotNull(dir(app, model), staging(app, model)).sumOf { place ->
            if (place.isDirectory) place.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L
        }
}
