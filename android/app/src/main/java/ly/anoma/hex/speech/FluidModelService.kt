package ly.anoma.hex.speech

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.os.IBinder
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import ly.anoma.hex.MainActivity
import ly.anoma.hex.R

/** Fluid Speech Pro's download, as a foreground service: started from Settings, it keeps running when the screen
 * is left, with its progress in a notification that Cancel stops. Every file is fetched into models/fluid-speech-pro.download/
 * as a .part beside its finished name, resumed from wherever its bytes ended after a network drop (an HTTP Range
 * request; a server that answers the whole file instead is obeyed), hashed against the manifest's SHA-256 — a file
 * that fails it is fetched once more from nothing — and only when every file has verified does each part become
 * its file in models/fluid-speech-pro/ by a rename on the same storage, so the model is never half-present under
 * its own name. A file another model on the phone already holds, by hash, is copied into its part instead of
 * fetched (the GigaAM v4 variants share one encoder), and verified the same way. The manifest, the hashes, the
 * resume offsets, the shared files and the space check are [FluidModelManifest] and [FluidModelFiles], which the
 * unit tests cover; this is the I/O around them. TinyASR's one file is an archive the engine reads unpacked: once it
 * verified and moved into place, [TinyAsrFiles.unpack] unpacks it beside itself, atomically ([TinyAsrModel]). */
internal class FluidModelService : Service() {
    companion object {
        const val EXTRA_RUN = "run"
        /** A yes to setup's mobile-data question: this one download doesn't wait for Wi-Fi. */
        const val EXTRA_ALLOW_METERED = "allowMetered"
        const val ACTION_CANCEL = "cancel"
        private const val CHANNEL = "model_download"
        const val NOTIFICATION = 0x6D
        /** The failure a finished download leaves behind, apart from the service's own ongoing notification. */
        const val FINAL = 0x6E
        const val CONNECT_MS = 15_000
        const val READ_MS = 30_000
        /** How many times one file may lose the network before the download gives up saying so. */
        const val RETRIES = 12
        const val CHUNK = 64 * 1024
        /** The manifests that ship inside the APK, whose files download straight from their pinned servers. */
        private val ASSET_MANIFESTS = setOf(GigaAmV4.MANIFEST_ASSET, GigaAmDev.MANIFEST_ASSET, GigaAmDev10K.MANIFEST_ASSET,
            WhisperSmall.MANIFEST_ASSET, WhisperTiny.MANIFEST_ASSET, ParakeetModel.MANIFEST_ASSET, TinyAsrModel.MANIFEST_ASSET)
    }

    @Volatile private var running = false
    private var lastText: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // From the notification's Cancel, where the service is already in front; never started this way for a download.
        if (intent?.action == ACTION_CANCEL) { FluidModelDownload.cancel(this); stopSelf(); return START_NOT_STICKY }
        startForeground(NOTIFICATION, notification(getString(R.string.dictation_model_checking), indeterminate = true),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        val run = intent?.getLongExtra(EXTRA_RUN, -1L) ?: -1L
        // A cancel already moved past this run: nothing to download, and the notification goes with the service.
        if (running || FluidModelDownload.stale(run)) { stopSelf(); return START_NOT_STICKY }
        running = true
        Thread({
            try {
                val app = applicationContext
                // The Wi-Fi-only setting, lifted for a download setup's mobile-data question said yes to — the
                // setting itself is never changed behind the person's back.
                val wifiOnly = SpeechPreferences(app).modelWifiOnly && !allowMetered(intent)
                val source = when (FluidModelDownload.target) {
                    GigaAmV4.DIR -> GigaAmV4.MANIFEST_ASSET
                    GigaAmDev.DIR -> GigaAmDev.MANIFEST_ASSET
                    GigaAmDev10K.DIR -> GigaAmDev10K.MANIFEST_ASSET
                    WhisperSmall.DIR -> WhisperSmall.MANIFEST_ASSET
                    WhisperTiny.DIR -> WhisperTiny.MANIFEST_ASSET
                    ParakeetModel.DIR -> ParakeetModel.MANIFEST_ASSET
                    TinyAsrModel.DIR -> TinyAsrModel.MANIFEST_ASSET
                    CustomTdt.DIR -> LocalModel.customUrl(app)
                    OwnWhisper.DIR -> LocalModel.customUrl(app)
                    else -> SpeechPreferences(app).modelManifestUrl
                }
                download(app, run, source, wifiOnly)
            } finally {
                running = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                // A failure stays said after the service goes: the notification is left behind, tappable away,
                // opening the page that can start the download again.
                (FluidModelDownload.state as? FluidModelState.Failed)?.let { failed ->
                    getSystemService(NotificationManager::class.java)?.notify(FINAL,
                        notification(getString(R.string.dictation_model_failed, failed.reason), terminal = true))
                }
                stopSelf()
            }
        }, "Hex model download").start()
        return START_NOT_STICKY
    }

    // The download itself -------------------------------------------------------------------------------------------

    /** Brings every file of the manifest onto the phone, verified, and moves them into the model's directory —
     * or leaves a sentence in [FluidModelState.Failed]. A cancel leaves the parts as they are. */
    private fun download(app: Context, run: Long, source: String, wifiOnly: Boolean) {
        val dir = FluidModelDownload.dir(app) ?: return fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_storage))
        val staging = FluidModelDownload.staging(app) ?: return fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_storage))
        if (!staging.isDirectory && !staging.mkdirs()) return fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_storage))
        val manifest = manifest(app, run, source, wifiOnly) ?: return
        // Parts a different manifest (or an older one) left behind are not this download's: they go first.
        val wanted = manifest.files.map { it.name + FluidModelFiles.PART }.toSet()
        staging.listFiles()?.forEach { if (it.name !in wanted) it.delete() }
        // Before anything is written: the phone must have room for the whole model (about 850 MB).
        if (FluidModelFiles.spaceProblem(dir.parentFile!!.usableSpace, manifest.bytes))
            return fail(run, FluidModelFailure.Space, getString(R.string.dictation_model_failed_space, mb(FluidModelFiles.neededFree(manifest.bytes))))
        val total = manifest.bytes
        // A file another model on the phone already holds — the same bytes, by hash — is copied in place of its
        // download (the GigaAM v4 variants share one encoder); the copy is verified like anything fetched, and a
        // copy that fails leaves the part as it was for the download to resume.
        for (file in manifest.files) copyShared(dir.parentFile!!, file, staging)?.let { announce(run, FluidModelState.Verifying) }
        var done = manifest.files.sumOf { File(staging, it.name + FluidModelFiles.PART).length().coerceAtMost(it.size) }
        for (file in manifest.files) {
            val part = File(staging, file.name + FluidModelFiles.PART)
            var hashAttempts = 0
            while (true) {
                var failures = 0
                while (true) {
                    if (FluidModelDownload.stale(run)) return stopped(run)
                    // A part already as long as the file has nothing to fetch, whatever the network: its hash
                    // decides below whether it stays.
                    if (part.isFile && part.length() >= file.size) break
                    if (wifiOnly && metered(app)) {
                        announce(run, FluidModelState.WaitingForWifi)
                        if (!wait(3_000)) return stopped(run)
                        continue
                    }
                    val address = FluidModelManifest.url(source, file)
                        ?: return fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_manifest))
                    if (!privateEnough(address)) return fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_private))
                    val offset = FluidModelFiles.resumeOffset(part, file.size)
                    announce(run, FluidModelState.Downloading(done + offset, total, failures > 0))
                    try {
                        val code = copy(address, part, file.size, offset) { written ->
                            announce(run, FluidModelState.Downloading(done + offset + written, total))
                        }
                        if (code !in 200..299) return fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_http, code))
                        break
                    } catch (e: IOException) {
                        if (++failures > RETRIES) return fail(run, FluidModelFailure.Connection, getString(R.string.dictation_model_failed_connection))
                        announce(run, FluidModelState.Downloading(done + part.length(), total, true))
                        if (!wait(backoff(failures))) return stopped(run)
                    }
                }
                announce(run, FluidModelState.Verifying)
                // A direct link has no checksum to hold it to (nothing pins the file); the size is what decides.
                if (file.sha256.isEmpty() || FluidModelFiles.sha256(part) == file.sha256) break
                if (++hashAttempts >= 2) return fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_hash, file.name))
                part.delete()
            }
            done += file.size
        }
        // Every file has verified: each part becomes its file in one rename, on the same storage.
        if (!dir.isDirectory && !dir.mkdirs()) return fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_move))
        for (file in manifest.files)
            if (!File(staging, file.name + FluidModelFiles.PART).renameTo(File(dir, file.name)))
                return fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_move))
        staging.delete()
        // TinyASR's file is a gzip archive the engine reads unpacked ([TinyAsrModel]): once its checksum verified and it
        // is in place, it is unpacked beside itself — a temporary file renamed whole — so the model is ready as the
        // download says Done. (A crash in between is covered: the model's first load unpacks what it finds.)
        if (FluidModelDownload.target == TinyAsrModel.DIR &&
            !TinyAsrFiles.unpack(File(dir, TINYASR_ARCHIVE), File(dir, TinyAsrFiles.MODEL), TINYASR_ARCHIVE_SHA256))
            return fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_unpack))
        announce(run, FluidModelState.Done)
    }

    /** Brings a file another model under [models] already has into this download's staging as its part, unless the
     * part is whole already: true when it did (nothing of this file is left to fetch). */
    private fun copyShared(models: File, file: FluidModelManifest.File, staging: File): Boolean {
        val part = File(staging, file.name + FluidModelFiles.PART)
        if (part.isFile && part.length() >= file.size) return false
        val shared = FluidModelFiles.alreadyOnPhone(models, FluidModelDownload.target, file.name, file.size, file.sha256) ?: return false
        return try { shared.copyTo(part, overwrite = true); true } catch (_: IOException) { false }
    }

    /** Reads the manifest itself, waiting for Wi-Fi and retrying a lost connection as its files do. Null when the
     * download ends here — failed, or cancelled (which the caller never sees). */
    private fun manifest(app: Context, run: Long, source: String, wifiOnly: Boolean): FluidModelManifest.Manifest? {
        // A person's own Whisper model named by a direct link to its ggml file: the manifest is built from the link.
        if (FluidModelDownload.target == OwnWhisper.DIR) return directManifest(app, run, source, wifiOnly)
        // GigaAM's and Whisper's manifests ship inside the APK (their files download straight from Hugging Face).
        if (source in ASSET_MANIFESTS) return runCatching {
            app.assets.open(source).use { FluidModelManifest.parse(it.readBytes().toString(Charsets.UTF_8), FluidModelDownload.target) }
        }.getOrNull() ?: run { fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_manifest)); null }
        var failures = 0
        while (true) {
            if (FluidModelDownload.stale(run)) { stopped(run); return null }
            if (wifiOnly && metered(app)) {
                announce(run, FluidModelState.WaitingForWifi)
                if (!wait(3_000)) { stopped(run); return null }
                continue
            }
            announce(run, FluidModelState.Fetching)
            val connection = try { URL(source).openConnection() as HttpURLConnection } catch (e: Exception) { null }
            try {
                connection?.connectTimeout = CONNECT_MS
                connection?.readTimeout = READ_MS
                val code = connection?.responseCode ?: -1
                if (code !in 200..299) { fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_http, code)); return null }
                val text = connection!!.inputStream.use { input ->
                    val out = StringBuilder()
                    val buffer = ByteArray(CHUNK)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        // A manifest is a few hundred bytes; 64 KB is not one.
                        if (total > CHUNK) { fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_manifest)); return null }
                        out.append(String(buffer, 0, read, Charsets.UTF_8))
                    }
                    out.toString()
                }
                val parsed = FluidModelManifest.parse(text, FluidModelDownload.target)
                if (parsed == null) fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_manifest))
                return parsed
            } catch (e: IOException) {
                if (++failures > RETRIES) { fail(run, FluidModelFailure.Connection, getString(R.string.dictation_model_failed_connection)); return null }
                if (!wait(backoff(failures))) { stopped(run); return null }
            } finally { connection?.disconnect() }
        }
    }

    /** The manifest of a person's own Whisper model given as a direct link: one file, its name the link's last
     * segment, its size asked of the server, no checksum — nothing pins the file, its link names it whole. */
    private fun directManifest(app: Context, run: Long, source: String, wifiOnly: Boolean): FluidModelManifest.Manifest? {
        val name = LocalModel.customWhisperFile(source)
        if (name == null) { fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_manifest)); return null }
        if (!privateEnough(source)) { fail(run, FluidModelFailure.Source, getString(R.string.dictation_model_failed_private)); return null }
        var failures = 0
        while (true) {
            if (FluidModelDownload.stale(run)) { stopped(run); return null }
            if (wifiOnly && metered(app)) {
                announce(run, FluidModelState.WaitingForWifi)
                if (!wait(3_000)) { stopped(run); return null }
                continue
            }
            announce(run, FluidModelState.Fetching)
            val size = try { fileSize(source) } catch (e: IOException) { null }
            if (size != null) return OwnWhisper.manifest(name, size, source)
            if (++failures > RETRIES) { fail(run, FluidModelFailure.Connection, getString(R.string.dictation_model_failed_connection)); return null }
            if (!wait(backoff(failures))) { stopped(run); return null }
        }
    }

    /** The size of the file [url] names: its HEAD answer's Content-Length, or — when the server won't take HEAD —
     * a one-byte ranged GET, whose Content-Range names the whole file ("bytes 0-0/190085487"); a server without
     * ranges answers a plain GET's headers, whose Content-Length says it. Null when none is given: the download
     * bounds its copy by the size, so it can't run without one. Network trouble is an IOException, retried above. */
    private fun fileSize(url: String): Long? {
        val head = URL(url).openConnection() as HttpURLConnection
        try {
            head.connectTimeout = CONNECT_MS
            head.readTimeout = READ_MS
            head.requestMethod = "HEAD"
            if (head.responseCode in 200..299) return head.contentLengthLong.takeIf { it > 0 }
        } finally { head.disconnect() }
        val range = URL(url).openConnection() as HttpURLConnection
        try {
            range.connectTimeout = CONNECT_MS
            range.readTimeout = READ_MS
            range.setRequestProperty("Range", "bytes=0-0")
            val code = range.responseCode
            val total = when (code) {
                206 -> range.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                in 200..299 -> range.contentLengthLong
                else -> -1L
            }
            return total?.takeIf { it > 0 }
        } finally { range.disconnect() }
    }

    /** Streams [address]'s body into [part]: appended from [offset] when the server honours the range request,
     * rewritten from nothing when it answers the whole file instead. Any network trouble, and a body that isn't
     * exactly the manifest's bytes — short, or longer — is an IOException; the HTTP answer is returned, and the
     * reading stops between chunks when the download is cancelled. [progress] hears this file's bytes grow. */
    private fun copy(address: String, part: File, size: Long, offset: Long, progress: (Long) -> Unit): Int {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_MS
            connection.readTimeout = READ_MS
            if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
            val code = connection.responseCode
            if (code !in 200..299) return code
            val append = code == 206 && offset > 0
            connection.inputStream.use { input ->
                FileOutputStream(part, append).use { output ->
                    val buffer = ByteArray(CHUNK)
                    var written = 0L
                    while (true) {
                        if (FluidModelDownload.cancelled) throw IOException("cancelled")
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (offset + written > size) throw IOException("longer than the manifest says")
                        progress(written)
                    }
                    if (offset + written != size) throw IOException("short body")
                }
            }
            return code
        } finally { connection.disconnect() }
    }

    /** Whether the phone's network charges for data, so a Wi-Fi-only download waits; no answer counts as yes. */
    private fun metered(app: Context): Boolean =
        app.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true

    /** Plain http may only name a host on the phone's own network — the rule the network server's address
     * follows, kept here for the manifest's file addresses too; https names any. */
    private fun privateEnough(address: String): Boolean {
        val uri = runCatching { URI(address) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        return scheme == "https" || (scheme == "http" && uri.host?.let(NetworkAsr::hostIsPrivate) == true)
    }

    /** Waits [ms] in slices a cancel ends at once; false when it did. */
    private fun wait(ms: Long): Boolean {
        var left = ms
        while (left > 0) {
            if (FluidModelDownload.cancelled) return false
            val slice = minOf(left, 250L)
            Thread.sleep(slice)
            left -= slice
        }
        return !FluidModelDownload.cancelled
    }

    private fun backoff(failures: Int): Long = minOf(60_000L, 2_000L shl minOf(failures - 1, 5))

    private fun fail(run: Long, failure: FluidModelFailure, reason: String) { announce(run, FluidModelState.Failed(failure, reason)) }

    /** What a cancel leaves: Idle — the parts stay, so starting again resumes them. */
    private fun stopped(run: Long) { announce(run, FluidModelState.Idle) }

    private fun mb(bytes: Long) = String.format(Locale.ROOT, "%.0f MB", bytes / 1e6)

    // The notification ------------------------------------------------------------------------------------------------

    /** Reports [state] to Settings and the notification, which only changes when its line does: a chunk of
     * progress is for the screen, not a notification per read. */
    private fun announce(run: Long, state: FluidModelState) {
        if (FluidModelDownload.stale(run)) return
        FluidModelDownload.report(run, state)
        val text = when (state) {
            is FluidModelState.Fetching -> getString(R.string.dictation_model_checking)
            is FluidModelState.WaitingForWifi -> getString(R.string.dictation_model_waiting_wifi)
            is FluidModelState.Downloading -> getString(R.string.dictation_model_progress,
                FluidModelFiles.progress(state.bytes, state.of), percent(state))
            is FluidModelState.Verifying -> getString(R.string.dictation_model_verifying)
            is FluidModelState.Failed -> getString(R.string.dictation_model_failed, state.reason)
            else -> return
        }
        if (text == lastText) return
        lastText = text
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val downloading = state as? FluidModelState.Downloading
        manager.notify(NOTIFICATION, notification(text, downloading?.let(::percent), state is FluidModelState.Fetching))
    }

    private fun percent(state: FluidModelState.Downloading): Int = FluidModelFiles.percent(state.bytes, state.of)

    /** Whether this start was given a yes to the mobile-data question (setup's step). */
    private fun allowMetered(intent: Intent?): Boolean = intent?.getBooleanExtra(EXTRA_ALLOW_METERED, false) ?: false

    private fun notification(text: String, percent: Int? = null, indeterminate: Boolean = false,
                             terminal: Boolean = false): Notification {
        val cancel = PendingIntent.getService(this, 1,
            Intent(this, FluidModelService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 2,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_PAGE, MainActivity.PAGE_DICTATION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.hex_mark)
            .setContentTitle(getString(R.string.dictation_model_fluid))
            .setContentText(text)
            .setProgress(100, percent ?: 0, indeterminate)
            .setOngoing(!terminal)
            .setAutoCancel(terminal)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .apply { if (!terminal) addAction(Notification.Action.Builder(null, getString(R.string.home_cancel), cancel).build()) }
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.dictation_model_notification_channel), NotificationManager.IMPORTANCE_LOW))
    }
}
