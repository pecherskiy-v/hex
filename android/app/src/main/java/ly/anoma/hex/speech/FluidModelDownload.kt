package ly.anoma.hex.speech

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.concurrent.atomic.AtomicLong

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
    data class Failed(val reason: String) : FluidModelState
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

    /** Whether [run] is no longer the download in progress — cancelled, or started over. */
    fun stale(run: Long): Boolean = runs.get() != run

    /** The service reports each change; a stale run's word never lands. */
    fun report(run: Long, next: FluidModelState) { if (!stale(run)) state = next }

    /** Starts the download unless one is already running (its button is hidden then, but the notification
     * outlives the screen it was tapped on, and the service is what decides). */
    fun start(app: Context) {
        if (state.active) return
        cancelled = false
        val run = runs.incrementAndGet()
        state = FluidModelState.Fetching
        try {
            app.startForegroundService(Intent(app, FluidModelService::class.java).putExtra(FluidModelService.EXTRA_RUN, run))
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
        state = FluidModelState.Idle
        app.stopService(Intent(app, FluidModelService::class.java))
    }

    /** Where the model's finished files live and where its parts wait — both under models/, the same storage, so
     * each part becomes its file in one rename once every file has verified. Null when the phone offers no
     * external files dir to either. */
    fun dir(app: Context): File? = app.getExternalFilesDir(null)?.let { File(it, "models/${FluidSpeechPro.DIR}") }
    fun staging(app: Context): File? = dir(app)?.parentFile?.let { File(it, FluidModelFiles.STAGING) }

    /** Whether there is anything of the model to delete: its finished files, or parts a download left. */
    fun hasFiles(app: Context): Boolean =
        dir(app)?.listFiles()?.isNotEmpty() == true || staging(app)?.listFiles()?.isNotEmpty() == true

    /** The Удалить модель action: the finished files and any waiting parts, gone at once (a running download is
     * cancelled first, or it would keep writing as its files went). */
    fun delete(app: Context) {
        cancel(app)
        dir(app)?.deleteRecursively()
        staging(app)?.deleteRecursively()
    }
}
