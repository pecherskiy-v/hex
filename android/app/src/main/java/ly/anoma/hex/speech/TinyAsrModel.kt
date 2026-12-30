package ly.anoma.hex.speech

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

/** The recognizer as Hugging Face serves it (TelegramMessenger/TinyASR, revision 0b8ad96c): one gzip-packed int4
 * Zipformer2 transducer with its end-of-turn head, for English, Russian and Ukrainian. Pinned here as the download
 * verifies it and as the bundled manifest (assets/models/tinyasr-manifest.json) says; TinyAsrModelTest holds the two equal. */
internal const val TINYASR_ARCHIVE = "en-ru-uk.tzf.gz"
internal const val TINYASR_ARCHIVE_BYTES = 33_400_935L
internal const val TINYASR_ARCHIVE_SHA256 = "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53"

/** TinyASR's files on the phone, without any Android: the archive unpacked into the recognizer after its checksum, and
 * Silero VAD out of the APK after its own — each written to a temporary file and renamed into place whole, so a
 * half-unpacked file never reads as there, and the archive goes once its contents are. The tests cover the rules;
 * [TinyAsrModel] does the I/O around them. */
internal object TinyAsrFiles {
    const val MODEL = "en-ru-uk.tzf"
    const val VAD = "silero_vad.onnx"
    /** What a file still being unpacked is called, until the rename. */
    const val TEMP = ".tmp"

    /** A file's SHA-256 as 64 lowercase hex digits. */
    fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Unpacks the gzip [archive] into [target] beside it, once: its SHA-256 checked against [sha256] first (null:
     * nothing pins it), then the whole file written under a temporary name and renamed in one step. Whether [target] is
     * there now — true at once when it already was. */
    fun unpack(archive: File, target: File, sha256: String?): Boolean {
        if (target.length() > 0) return true
        if (archive.length() <= 0) return false
        if (sha256 != null && FluidModelFiles.sha256(archive) != sha256) return false
        try {
            FileInputStream(archive).use { gunzip(it, target) } || return false
        } catch (_: IOException) { return false }
        archive.delete()
        return true
    }

    /** [bytes] — the APK's asset — out as [target], once its SHA-256 is the pin for its form: the gzip archive's
     * ([gzipSha256]), unpacked, or the plain file's ([rawSha256]), written as it is. */
    fun unpack(bytes: ByteArray, target: File, gzipSha256: String, rawSha256: String): Boolean {
        if (target.length() > 0) return true
        val gzip = bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()
        if (sha256(bytes) != if (gzip) gzipSha256 else rawSha256) return false
        return try { if (gzip) gunzip(bytes.inputStream(), target) else write(bytes.inputStream(), target) } catch (_: IOException) { false }
    }

    private fun gunzip(input: InputStream, target: File): Boolean = GZIPInputStream(input).use { write(it, target) }

    /** Written whole under a temporary name, then renamed in one step. */
    private fun write(input: InputStream, target: File): Boolean {
        val temp = File(target.parentFile, target.name + TEMP)
        try {
            FileOutputStream(temp).use { input.copyTo(it) }
            if (temp.length() <= 0 || !temp.renameTo(target)) { temp.delete(); return false }
            return true
        } catch (e: IOException) { temp.delete(); throw e }
    }
}

/** TinyASR on the phone (TelegramMessenger/TinyASR, Apache-2.0): Telegram's streaming recognizer, the fork's smallest
 * model, run through the tinyasr crate's C API in libhextiny.so (src/main/cpp/hextiny.cpp) on the CPU with the Silero
 * VAD the APK carries. One downloaded file in models/tinyasr (the manifest inside the APK pins it), unpacked in place
 * once after its checksum and read from disk one tensor at a time, so no raw copy of it sits in memory beside the
 * packed model. It writes Russian and English, each dictation in exactly one language ([applies]): the model never
 * guesses one, so Automatic choosing among several is not its ([FluidDictation.live]).
 *
 * It is the one model that shows its words while the person speaks ([live]): a session hears the recording as it comes
 * on the live thread, and a whole recording is decoded through the file API on the transcription thread ([decode]) —
 * both at once when an earlier dictation is still decoding, as tinyasr.h allows. The model loads lazily once, on
 * whichever of Hex's worker threads needs it first, and stays loaded for the process; Android asking for memory
 * (onTrimMemory) or the input method going away frees it ([releaseSoon]) — never under a session: every session and
 * decode holds it ([Loaded.users]), and the last to let go frees it if unload came meanwhile. Only the thread running
 * tinyasr's work — the load, a session's push or finish, a decode — is pinned to the big cores, and only while it does
 * ([pinned]): the extra threads tinyasr starts from it, at a session's first push, inherit them, and nothing else's
 * affinity is touched. */
internal object TinyAsrModel : LocalRecognizer {
    override val label = "TinyASR"
    const val DIR = "tinyasr"
    /** The download's manifest, inside the APK: Settings' model list reads the model's size from it without the network. */
    const val MANIFEST_ASSET = "models/tinyasr-manifest.json"
    /** Silero VAD v5 (MIT), as the repo keeps it at resources/tinyasr/silero_vad.onnx.gz; app/build.gradle.kts copies it
     * into the APK's assets from there. AGP's asset merge unpacks a .gz asset and drops the extension, so the APK carries
     * the ONNX file itself ([VAD_ASSET]); a build that kept it gzip-packed is taken too ([VAD_PACKED_ASSET]). The first
     * load copies it beside the model, after its checksum. */
    const val VAD_ASSET = "tinyasr/silero_vad.onnx"
    const val VAD_PACKED_ASSET = "tinyasr/silero_vad.onnx.gz"
    /** The VAD's SHA-256 as the repo keeps it (the gzip archive) and as the APK's unpacked asset carries it: the asset is
     * checked against the one for its form before it is written beside the model. */
    const val VAD_SHA256 = "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13"
    const val VAD_ONNX_SHA256 = "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31"
    private const val LOG_TAG = "HexSpeech"

    private fun dir(app: Context) = OnnxModelFiles.dir(app, DIR)
    private fun archive(app: Context) = File(dir(app), TINYASR_ARCHIVE)
    private fun model(app: Context) = File(dir(app), TinyAsrFiles.MODEL)
    private fun vad(app: Context) = File(dir(app), TinyAsrFiles.VAD)

    /** On the phone once the unpacked recognizer is there, or the archive that unpacks into it is (the first load unpacks). */
    override fun present(app: Context) = model(app).length() > 0 || archive(app).length() > 0

    /** Its file for Settings' line: whether it is there, and its size — the unpacked recognizer's, else the archive's. */
    fun status(app: Context) = FluidSpeechPro.Status(present(app), maxOf(model(app).length(), archive(app).length()))

    /** Russian and English: the model's languages Hex dictates (Ukrainian it has too, which Hex doesn't dictate). */
    override fun applies(options: SpeechOptions) = options.spoken in LANGUAGES
    private val LANGUAGES = setOf(DictationLanguage.Russian, DictationLanguage.English)

    /** The models as tinyasr holds them, with the sessions and decodes using them: freed only when the last lets go. */
    private class Loaded(val handle: Long) { var users = 0 }
    private class Acquired(val model: Loaded, val loaded: Boolean)
    private var loaded: Loaded? = null
    private var failed = false
    /** [unload] came while something used the models: they are freed when the last user lets go. */
    private var unloadWhenFree = false
    @Volatile private var discarded = 0L
    @Volatile private var spent: Spent? = null
    private val release = Executors.newSingleThreadExecutor { Thread(it, "Hex $DIR release").apply { isDaemon = true } }
    /** Whether libhextiny.so has been loaded in this process: until then nothing touches [TinyAsr]. */
    @Volatile private var used = false

    /** The models for a session or a decode, loading them if they aren't — the archive unpacked first (FluidDictation
     * checked the files are there) — as one more user of them, to let go with [letGo]. Null when they didn't load: a load
     * that failed isn't retried in this process, every dictation would otherwise pay its wait again. */
    @Synchronized private fun acquire(app: Context): Acquired? {
        loaded?.let { it.users++; return Acquired(it, false) }
        if (failed) return null
        return try {
            val recognizer = recognizer(app) ?: return notLoaded("the archive didn't unpack")
            val detector = detector(app) ?: return notLoaded("the VAD didn't unpack")
            used = true
            val handle = pinned(SpeechThreads.poolMask) {
                TinyAsr.load(recognizer.absolutePath, detector.absolutePath, SpeechThreads.threads.coerceAtLeast(1))
            }
            if (handle == 0L) return notLoaded("tinyasr_load_file refused")
            Loaded(handle).also { loaded = it; it.users = 1 }.let { Acquired(it, true) }
        } catch (t: Throwable) {
            // UnsatisfiedLinkError too: a build without libhextiny.so says so once, and every dictation goes on without the model.
            Log.w(LOG_TAG, "$label didn't load", t)
            failed = true
            null
        }
    }

    private fun notLoaded(why: String): Acquired? { Log.w(LOG_TAG, "$label didn't load: $why"); failed = true; return null }

    @Synchronized private fun letGo(model: Loaded) {
        model.users--
        if (model.users > 0 || loaded !== model) return
        if (unloadWhenFree) free()
    }

    @Synchronized private fun free() {
        loaded?.let { if (used) runCatching { TinyAsr.free(it.handle) } }
        loaded = null; unloadWhenFree = false
    }

    /** The recognizer unpacked beside the archive — once, atomically, after the archive's checksum — or null without it. */
    private fun recognizer(app: Context): File? =
        model(app).let { if (TinyAsrFiles.unpack(archive(app), it, TINYASR_ARCHIVE_SHA256)) it else null }

    /** Silero VAD copied from the APK beside the model, once; null when the APK lacks it or it isn't the pinned file. */
    private fun detector(app: Context): File? {
        vad(app).let { if (it.length() > 0) return it }
        val dir = dir(app)
        if (!dir.isDirectory && !dir.mkdirs()) return null
        val bytes = asset(app, VAD_ASSET) ?: asset(app, VAD_PACKED_ASSET) ?: return null
        return vad(app).takeIf { TinyAsrFiles.unpack(bytes, it, VAD_SHA256, VAD_ONNX_SHA256) }
    }

    private fun asset(app: Context, name: String): ByteArray? =
        runCatching { app.assets.open(name).use { it.readBytes() } }.getOrNull()

    /** Reads the model if it isn't; whether it read one now. */
    @Synchronized override fun prepare(app: Context): Boolean {
        if (loaded != null || failed) return false
        val got = acquire(app) ?: return false
        letGo(got.model)
        return got.loaded
    }

    /** Under no lock for the decode itself: a live session may use the model meanwhile (tinyasr.h allows it), and
     * [unload] waits for both through [Loaded.users] rather than for a monitor. */
    override fun decode(app: Context, pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): OnnxRun {
        val started = System.nanoTime()
        val got = acquire(app)
        val before = cpuMs()
        val text = got?.let {
            pinned(SpeechThreads.poolMask) { transcribe(it.model.handle, options.spoken.code, pcm, count, context(options), job) }
        }
        got?.let { letGo(it.model) }
        val after = cpuMs()
        spent = Spent(job, started, System.nanoTime(), if (before < 0 || after < 0) -1L else after - before, null,
            got?.loaded == true, RanOn.TinyAsr, SpeechThreads.threads)
        return when {
            got == null -> OnnxRun.LoadFailed
            text == null -> OnnxRun.Failed
            else -> OnnxRun.Text(text)
        }
    }

    /** The whole recording through the file API (tinyasr.h): hextiny.cpp pushes it five seconds at a time and drains each
     * piece as it decodes, ✕ heard between pieces; the pieces' words as one text, or null when it failed or was abandoned. */
    private fun transcribe(handle: Long, language: String, pcm: ShortArray, count: Int, vocabulary: String?, job: Long): String? = try {
        TinyAsr.transcribe(handle, language, pcm, count, vocabulary, job)?.decodeToString()?.lines()?.asSequence()
            ?.filter { it.isNotEmpty() }?.flatMap { TinyAsrEvents.words(it).asSequence() }?.toList()?.let(TinyAsrEvents::text)
    } catch (t: Throwable) {
        // A decode that dies says why it dies — logged whole, as the other models' do.
        Log.w(LOG_TAG, "$label decode failed", t)
        null
    }

    /** The vocabulary as the engine's context biasing takes it (tinyasr_session_set_context, tinyasr_file_set_context):
     * the terms as raw text, a line each, in the title source; the engine keeps the rare words and drops what the model
     * already knows. Null with no terms. */
    private fun context(options: SpeechOptions) = options.recognitionHints.takeIf { it.isNotEmpty() }?.joinToString("\n")

    /** A live session for a dictation with [options] (Settings › Dictation › Live typing): null when the model can't write
     * it or isn't on the phone. [job] names the dictation, for its times in Diagnostics. */
    fun live(app: Context, options: SpeechOptions, job: Long): LiveDictation? {
        if (!applies(options) || !present(app)) return null
        return Session(app, options, job)
    }

    /** One live session: the models acquired at the first push (loaded there, on the live thread), tinyasr's session in
     * the dictation's one language and biased toward the vocabulary, the events kept as the words to show ([LiveWords]),
     * and everything final at the finish. Closed once, from finish or close, on the thread that fed it. */
    private class Session(private val app: Context, private val options: SpeechOptions, private val job: Long) : LiveDictation {
        private var model: Loaded? = null
        private var session = 0L
        private val words = LiveWords()
        private var loadedNow = false
        private var failed = false
        @Volatile private var stopped = false

        override fun push(pcm: ShortArray, count: Int): String? {
            if (stopped || failed) return null
            if (session == 0L) {
                val got = acquire(app) ?: run { failed = true; return null }
                model = got.model; loadedNow = got.loaded
                session = pinned(SpeechThreads.poolMask) {
                    TinyAsr.sessionNew(got.model.handle, options.spoken.code, context(options))
                }
                if (session == 0L) { failed = true; letGo(got.model); model = null; return null }
            }
            val before = words.text()
            // Pinned as the finish is: tinyasr's extra threads start at the first parallel step, which is a push, from the
            // thread making it, and inherit its cores — so the first push, above all, must already be on the big ones.
            val events = pinned(SpeechThreads.poolMask) { TinyAsr.sessionPush(session, pcm, count) }?.decodeToString()?.let(TinyAsrEvents::parse) ?: return null
            words.ingest(events)
            return words.text().takeIf { it != before }
        }

        override fun finish(): LiveResult? {
            if (stopped || failed || session == 0L) { close(); return null }
            val started = System.nanoTime()
            val cpuBefore = cpuMs()
            val events = pinned(SpeechThreads.poolMask) { TinyAsr.sessionFinish(session) }?.decodeToString()?.let(TinyAsrEvents::parse)
            val cpuAfter = cpuMs()
            close()
            if (events == null) return null
            words.ingest(events)
            // The finish alone is the decode's time: the session itself ran for as long as the recording.
            val spent = Spent(job, started, System.nanoTime(), if (cpuBefore < 0 || cpuAfter < 0) -1L else cpuAfter - cpuBefore, null,
                loadedNow, RanOn.TinyAsr, SpeechThreads.threads)
            return LiveResult(words.finalText(), words.committedCount, words.firstStart, words.lastEnd, spent)
        }

        override fun stop() { stopped = true }

        override fun close() {
            val s = session
            session = 0
            if (s != 0L) runCatching { TinyAsr.sessionFree(s) }
            model?.let { letGo(it) }
            model = null
        }
    }

    override fun abort(job: Long) { discarded = job; if (used) runCatching { TinyAsr.abort(job) } }
    override fun abandoned(job: Long) = discarded == job
    override fun spent(job: Long): Spent? = spent?.takeIf { it.job == job }
    @Synchronized override fun unload() {
        val held = loaded ?: return
        if (held.users == 0) free() else unloadWhenFree = true
    }
    override fun releaseSoon() { release.execute(::unload) }

    /** [body] on this thread kept to the big cores [mask] names (tinyasr.h's Android recipe), its affinity put back after;
     * the threads tinyasr starts meanwhile inherit them. The native side refuses the main thread and any core this thread
     * may not run on; nothing else's affinity is touched. */
    private inline fun <T> pinned(mask: Long, body: () -> T): T {
        val before = if (mask == 0L) -1L else runCatching { TinyAsr.pin(mask) }.getOrDefault(-1L)
        try { return body() } finally { if (before >= 0) runCatching { TinyAsr.unpin(before) } }
    }
}

private fun cpuMs() = runCatching { android.os.Process.getElapsedCpuTime() }.getOrDefault(-1L)
