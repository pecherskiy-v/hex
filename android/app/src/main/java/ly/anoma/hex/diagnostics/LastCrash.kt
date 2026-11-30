package ly.anoma.hex.diagnostics

import android.content.Context
import android.util.Log
import java.io.File
import java.time.Instant

/** The last crash Hex kept: nothing in the app saved a trace before, so Hex's own handler for uncaught
 * exceptions — installed by the Application for every process, the keyboard's included — writes the moment,
 * the thread and the whole trace to files/last_crash.txt before handing the exception to the handler Android
 * had installed, so the dialog and the process's death stay Android's own. The file holds only the trace:
 * nothing typed or dictated, no identifiers. [reportInfo] reads its time and its first [LINES] lines. */
internal object LastCrash {
    const val FILE = "last_crash.txt"
    const val LINES = 15

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            write(app, thread, throwable)
            // The chain: whatever Android itself did with the crash still happens.
            if (previous != null) previous.uncaughtException(thread, throwable) else Runtime.getRuntime().exit(10)
        }
    }

    /** The handler's own write, which must never itself crash. */
    private fun write(app: Context, thread: Thread, throwable: Throwable) {
        runCatching {
            File(app.filesDir, FILE).writeText(buildString {
                append(Instant.now().toString()).append('\n')
                append("thread: ").append(thread.name).append('\n')
                append(Log.getStackTraceString(throwable))
            })
        }
    }

    /** The report's crash block: when the crash happened and the first [LINES] lines of what was kept, or
     * nothing when none was (a fresh install, or nothing crashed since the file was last written). */
    fun lines(context: Context): List<String> {
        val kept = runCatching { File(context.applicationContext.filesDir, FILE).readText() }.getOrNull() ?: return emptyList()
        val read = kept.lines()
        if (read.size < 2) return emptyList()
        val moment = read.first()
        return listOf("Last crash: $moment") + read.drop(1).filter(String::isNotBlank).take(LINES).map { "  $it" }
    }
}
