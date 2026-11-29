package ly.anoma.hex.upstream

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import ly.anoma.hex.BuildConfig
import ly.anoma.hex.R
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The daily look for a new original Hex (Settings › Приватность › Сообщать о новой версии Hex, off by
 * default): a WorkManager day that asks GitHub for anomalyco/hex's latest release and, when it names a
 * version newer than the base this build carries, tells of it once per version. The ask reads that one
 * release and nothing else, and runs only while the phone is on a network. */
internal object UpstreamWatcher {
    /** What a look found: nothing yet, in progress, the base still the newest, a newer Hex named [tag],
     * or the ask itself failed. */
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object Current : State
        data object Failed : State
        data class Available(val tag: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    /** The last look's outcome, shown beside "Проверить сейчас". */
    val state: StateFlow<State> = _state
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "Hex RU upstream check") }
    private var running = false

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences("upstream", Context.MODE_PRIVATE)

    /** Whether Settings asks for the look. */
    fun enabled(context: Context) = prefs(context).getBoolean(ENABLED, false)

    /** Turns the look on or off: on schedules its day, off forgets the schedule (nothing is sent either
     * way until a look itself runs). */
    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(ENABLED, on).apply()
        if (on) schedule(context) else WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }

    /** The day itself: kept unique, so enabling it again never doubles the asks. */
    fun schedule(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UpstreamWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build())
    }

    /** "Проверить сейчас": one look off its own thread, its outcome kept for Settings to show. A
     * notification comes only for a version not yet told of — a look asked for by hand says itself in
     * Settings instead. */
    fun checkNow(context: Context) {
        val app = context.applicationContext
        synchronized(this) { if (running) return; running = true }
        _state.value = State.Checking
        worker.execute {
            val told = perform(app, notify = false)
            android.os.Handler(app.mainLooper).post {
                _state.value = told
                synchronized(this) { running = false }
            }
        }
    }

    /** One look: GitHub's answer against the base this build carries, [notify] telling of a newer Hex
     * that hasn't been told of yet. Returns what it found, or [State.Failed] when the ask itself failed. */
    fun perform(context: Context, notify: Boolean): State {
        val release = try { ask() } catch (e: Exception) { null } ?: run {
            _state.value = State.Failed
            return State.Failed
        }
        val (tag, url) = release
        prefs(context).edit().putString(CHECKED, tag).apply()
        if (!UpstreamHex.isNewer(tag, BuildConfig.UPSTREAM_VERSION)) {
            _state.value = State.Current
            return State.Current
        }
        if (notify && UpstreamHex.owesNotice(tag, prefs(context).getString(TOLD, null))) {
            tell(context, tag, url)
            prefs(context).edit().putString(TOLD, tag).apply()
        }
        _state.value = State.Available(tag)
        return State.Available(tag)
    }

    /** GitHub's latest release of the original Hex: its tag and its page, or null when the ask or the
     * answer fails. The connection is closed on every path and the answer never read past 256 KB. */
    private fun ask(): Pair<String, String>? {
        val text = try {
            open(URL(UpstreamHex.LATEST)).use { http -> http.inputStream.use { it.readLimited(256 * 1024) } }
        } catch (e: IOException) { return null }
        return UpstreamHex.parseLatest(text)
    }

    private fun open(start: URL): HttpsURLConnection {
        var target = start
        repeat(4) {
            val http = target.openConnection() as HttpsURLConnection
            try {
                http.instanceFollowRedirects = false
                http.connectTimeout = 15_000; http.readTimeout = 30_000
                http.useCaches = false
                http.setRequestProperty("User-Agent", UpstreamHex.AGENT)
                http.setRequestProperty("Accept", "application/vnd.github+json")
                when (http.responseCode) {
                    200 -> return http
                    301, 302, 303, 307, 308 ->
                        target = URL(target, http.getHeaderField("Location") ?: throw IOException("no location"))
                    else -> throw IOException("HTTP ${http.responseCode}")
                }
            } catch (e: IOException) { http.disconnect(); throw e }
            http.disconnect()
        }
        throw IOException("too many redirects")
    }

    private fun InputStream.readLimited(limit: Int): String {
        val out = StringBuilder()
        val buffer = ByteArray(8192)
        while (true) {
            val n = read(buffer); if (n < 0) break
            out.append(String(buffer, 0, n, Charsets.UTF_8))
            if (out.length > limit) throw IOException("answer too large")
        }
        return out.toString()
    }

    /** Tells of a new Hex: a notification naming it and the base this build carries, opening the
     * release's page. One a version; without the notification permission (Android 13+) nothing shows,
     * and Settings still says what the look found. */
    private fun tell(context: Context, tag: String, url: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL,
            context.getString(R.string.upstream_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0,
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE)
        manager.notify(ID, android.app.Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.hex_mark)
            .setContentTitle(context.getString(R.string.upstream_notice_title, tag))
            .setContentText(context.getString(R.string.upstream_notice_text, BuildConfig.UPSTREAM_VERSION))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
    }

    private const val ENABLED = "enabled"
    /** The tag the last look saw, named under "Проверить сейчас". */
    private const val CHECKED = "checked"
    /** The tag the last notification told of: one a version. */
    private const val TOLD = "told"
    private const val WORK = "upstream"
    private const val CHANNEL = "upstream"
    private const val ID = 41
}

/** The scheduled look itself: one [UpstreamWatcher.perform] a day, on a network. */
internal class UpstreamWorker(context: Context, params: androidx.work.WorkerParameters) :
    androidx.work.Worker(context, params) {
    override fun doWork(): Result {
        UpstreamWatcher.perform(applicationContext, notify = true)
        return Result.success()
    }
}

private inline fun <T : HttpsURLConnection, R> T.use(block: (T) -> R): R = try { block(this) } finally { disconnect() }
