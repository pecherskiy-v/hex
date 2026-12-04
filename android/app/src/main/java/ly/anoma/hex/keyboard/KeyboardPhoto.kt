package ly.anoma.hex.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Settings › Оформление › Theme › Own photo: the picture the keys sit on. The system's Photo Picker
 * hands it over without any permission, and it is copied into the app's own storage (nothing is left
 * pointing outside), downscaled to what a keyboard-sized view needs. The dim and blur are Settings'
 * own sliders: the dim a black veil over the picture, the blur the phone's own (RenderEffect) on
 * Android 12 and later and, on a phone without it, a copy blurred once ahead of the drawing. */
internal object KeyboardPhoto {
    private const val NAME = "keyboard_photo.jpg"
    private const val TAG = "HexPhoto"

    /** What the last picked picture came to, for Settings to say in its card. It lives in the process,
     * not in a composition: the picker can take the screen away and bring it back while the picture is
     * still being read, and the page that returns reads this. Null until the first pick of the process. */
    sealed interface Outcome {
        /** The picture is being read and written. */
        data object Pending : Outcome
        /** Kept, and the keys are already being built over it. */
        data class Kept(val width: Int, val height: Int) : Outcome
        /** Not kept, and the picture that was kept before stays. */
        data class Failed(val reason: Reason) : Outcome
    }

    /** Why a picked picture could not be kept, as a word Settings can say. */
    enum class Reason { Open, Format, Memory, Write }

    private val last = MutableStateFlow<Outcome?>(null)
    /** The outcome of the last pick, read by the Settings page whenever it is composed. */
    val outcome: StateFlow<Outcome?> = last

    fun file(context: Context): File = File(context.filesDir, NAME)

    /** Keeps the picked [uri] as the keyboard's picture: read whole, decoded no bigger than the screen
     * needs and written as JPEG — the write landing whole or not at all (a temporary file renamed over
     * the old picture, so nothing interrupted leaves a half-written one behind). The outcome is also
     * published to [outcome] for the page that asked.
     *
     * Every failure is logged ([Log.w], the tag "HexPhoto") with the step it fell at, the picture's
     * MIME type and its size where the decoder got far enough to know one, and the exception where
     * there was one. [Throwable] is caught throughout, [OutOfMemoryError] among them: a picture the
     * phone cannot hold must say so, never take the keyboard down with it. The one thing rethrown is
     * cancellation — the caller's scope is the process's own, so it never comes, but a cancelled read
     * must not report itself as a picture that would not open. */
    suspend fun keep(context: Context, uri: Uri): Outcome {
        last.value = Outcome.Pending
        return withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val mime = try { app.contentResolver.getType(uri) } catch (e: Throwable) {
                if (e is CancellationException) throw e
                warn("type", null, "?", e); null
            }
            try {
                val screen = app.resources.displayMetrics.widthPixels.coerceAtLeast(1)
                val picture = when (val decoded = decode(app, uri, screen, mime)) {
                    is Decoded.Picture -> decoded.bitmap
                    is Decoded.None -> return@withContext Outcome.Failed(decoded.reason).also { last.value = it }
                }
                val width = picture.width
                val height = picture.height
                if (!write(app, picture, mime)) return@withContext Outcome.Failed(Reason.Write).also { last.value = it }
                Outcome.Kept(width, height).also { last.value = it }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                warn("keep", mime, "?", e)
                Outcome.Failed(reasonOf(e)).also { last.value = it }
            }
        }
    }

    /** The kept picture as the keyboard draws it, or null while there is none. Kept in memory for the
     * keyboard's life, so reopening the panel never decodes it again. Synchronized: the keyboard reads
     * it on the main thread while Settings reads it again for its preview. */
    @Synchronized fun read(context: Context): Bitmap? {
        val kept = file(context)
        if (!kept.isFile) return null
        val stamp = kept.length() to kept.lastModified()
        cache?.takeIf { it.first == stamp }?.let { return it.second }
        return BitmapFactory.decodeFile(kept.path)?.also { cache = stamp to it }
    }
    private var cache: Pair<Pair<Long, Long>, Bitmap>? = null

    /** Dimming: the slider's whole percents as the veil's alpha, 0 clear to 70% black at 100 — enough
     * to settle a busy picture while the keys stay readable on it. */
    fun dimAlpha(percent: Int): Int = (percent.coerceIn(0, 100) * 178) / 100

    /** The kept picture's own average colour with the veil of [dim] over it, sampled sparsely: the
     * stand-in board the label inks and the Key constructor's translucent keys read against, until
     * they are drawn over the picture itself. Null while there is no picture. */
    fun average(context: Context, dim: Int): Int? {
        val picture = read(context) ?: return null
        val step = maxOf(1, minOf(picture.width, picture.height) / 32)
        val samples = ArrayList<Int>()
        var y = 0
        while (y < picture.height) {
            var x = 0
            while (x < picture.width) { samples.add(picture.getPixel(x, y)); x += step }
            y += step
        }
        return averaged(samples.toIntArray(), dim)
    }

    /** [samples]'s average with the veil of [dim] black over it: the picture as one colour, opaque. */
    internal fun averaged(samples: IntArray, dim: Int): Int? {
        if (samples.isEmpty()) return null
        var red = 0L; var green = 0L; var blue = 0L
        samples.forEach { c -> red += c ushr 16 and 0xFF; green += c ushr 8 and 0xFF; blue += c and 0xFF }
        fun channel(total: Long) = (total / samples.size).toInt().coerceIn(0, 255)
        val plain = 0xFF000000.toInt() or (channel(red) shl 16) or (channel(green) shl 8) or channel(blue)
        return Contrast.blended(0xFF000000.toInt(), dimAlpha(dim), plain)
    }

    /** Blur: the slider's whole percents as a radius in px at [density], 0 sharp to about 24 dp. */
    fun blurRadius(percent: Int, density: Float): Float = percent.coerceIn(0, 100) / 100f * 24f * density

    /** A copy blurred for a phone RenderEffect hasn't reached (before Android 12): halved while a side
     * stays wider than the radius, then scaled back, the bilinear filtering softening it about as far. */
    fun blurred(bitmap: Bitmap, radius: Float): Bitmap {
        if (radius <= 0f) return bitmap
        var small = bitmap
        while (small.width > radius && small.height > radius && small.width > 4 && small.height > 4)
            small = Bitmap.createScaledBitmap(small, small.width / 2, small.height / 2, true)
        if (small === bitmap) return bitmap
        return Bitmap.createScaledBitmap(small, bitmap.width, bitmap.height, true)
    }

    /** What a decoder made of a picture: a bitmap, or the reason it could not. */
    private sealed interface Decoded {
        data class Picture(val bitmap: Bitmap) : Decoded
        data class None(val reason: Reason) : Decoded
    }

    /** The picture behind [uri], no side over about two screen pixels: ImageDecoder first, then
     * BitmapFactory where ImageDecoder cannot run or cannot read these bytes. */
    private fun decode(context: Context, uri: Uri, screen: Int, mime: String?): Decoded {
        var size = "?"
        try {
            val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                size = "${info.size.width}x${info.size.height}"
                val (width, height) = targetSize(info.size.width, info.size.height, screen)
                decoder.setTargetSize(width, height)
                // A HARDWARE bitmap cannot be compressed back out as the JPEG the keyboard keeps.
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            return Decoded.Picture(picture)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            warn("imagedecoder", mime, size, e)
        }
        // The stock path's own reader: read the bytes once (a photo picker's URI is not a file, and
        // BitmapFactory has no resolver of its own), then the bounds pass and the sample pass below.
        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: OutOfMemoryError) {
            warn("open", mime, size, e); return Decoded.None(Reason.Memory)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            warn("open", mime, size, e); return Decoded.None(reasonOf(e))
        }
        if (bytes == null || bytes.isEmpty()) {
            warn("open", mime, size)
            return Decoded.None(Reason.Open)
        }
        return factored(bytes, screen, mime)
    }

    /** The same decoding of a picture's [bytes] — the way tests hand one over — or null where no
     * decoder on this phone can read them. */
    internal fun decode(bytes: ByteArray, screen: Int): Bitmap? {
        try {
            var size = "?"
            val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                size = "${info.size.width}x${info.size.height}"
                val (width, height) = targetSize(info.size.width, info.size.height, screen)
                decoder.setTargetSize(width, height)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            return picture
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            warn("imagedecoder", null, "?", e)
        }
        return (factored(bytes, screen, null) as? Decoded.Picture)?.bitmap
    }

    /** BitmapFactory's own reading alone: the path a phone takes where ImageDecoder cannot read these
     * bytes — the second of the two, and the one tests can name on its own. */
    internal fun decodeFallback(bytes: ByteArray, screen: Int): Bitmap? =
        (factored(bytes, screen, null) as? Decoded.Picture)?.bitmap

    /** BitmapFactory's own reading: the bounds pass, the sample that keeps the picture about two pixels
     * per screen pixel, and — because BitmapFactory leaves the bytes' own EXIF turn in place — the
     * turn applied by hand. */
    private fun factored(bytes: ByteArray, screen: Int, mime: String?): Decoded {
        // The bounds pass: decodeByteArray returns null here by design, its null saying nothing — the
        // bounds land in the options — so it is the bounds that are read, never that null.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds) }
        catch (e: OutOfMemoryError) { warn("bounds", mime, "?", e); return Decoded.None(Reason.Memory) }
        catch (e: Throwable) {
            if (e is CancellationException) throw e
            warn("bounds", mime, "?", e); return Decoded.None(Reason.Format)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            warn("bounds", mime, "${bounds.outWidth}x${bounds.outHeight}")
            return Decoded.None(Reason.Format)
        }
        val size = "${bounds.outWidth}x${bounds.outHeight}"
        val pick = BitmapFactory.Options().apply { inSampleSize = sample(bounds.outWidth, bounds.outHeight, screen) }
        val plain = try { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, pick) }
        catch (e: OutOfMemoryError) { warn("decode", mime, size, e); return Decoded.None(Reason.Memory) }
        catch (e: Throwable) {
            if (e is CancellationException) throw e
            warn("decode", mime, size, e); return Decoded.None(Reason.Format)
        }
        if (plain == null) { warn("decode", mime, size); return Decoded.None(Reason.Format) }
        val turn = try {
            ExifInterface(bytes.inputStream())
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL).let(::turn)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            warn("exif", mime, size, e)
            0
        }
        if (turn == 0) return Decoded.Picture(plain)
        return try {
            val turned = Bitmap.createBitmap(plain, 0, 0, plain.width, plain.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
            if (turned !== plain) plain.recycle()
            Decoded.Picture(turned)
        } catch (e: OutOfMemoryError) { warn("turn", mime, size, e); Decoded.Picture(plain) }
        catch (e: Throwable) {
            if (e is CancellationException) throw e
            warn("turn", mime, size, e); Decoded.Picture(plain)
        }
    }

    /** The written picture, whole or not at all: JPEG to a temporary file beside the old one, renamed
     * over it, so a process taken mid-write leaves the picture that was kept before. */
    private fun write(context: Context, picture: Bitmap, mime: String?): Boolean {
        val kept = file(context)
        val folder = kept.parentFile
        if (folder != null && !folder.isDirectory && !folder.mkdirs()) {
            warn("write", mime, "${picture.width}x${picture.height}")
            picture.recycle(); return false
        }
        val writing = File(folder, kept.name + ".part")
        try {
            writing.outputStream().use {
                if (!picture.compress(Bitmap.CompressFormat.JPEG, 92, it)) {
                    warn("write", mime, "${picture.width}x${picture.height}")
                    writing.delete(); return false
                }
            }
            // rename replaces the old picture atomically on the phone's own filesystem: until it lands,
            // the picture kept before is still the one on disk.
            if (!writing.renameTo(kept)) {
                warn("rename", mime, "${picture.width}x${picture.height}")
                writing.delete(); return false
            }
            cache = null
            return true
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            warn("write", mime, "${picture.width}x${picture.height}", e)
            writing.delete()
            return false
        } finally {
            picture.recycle()
        }
    }

    /** One failure on one line: the step it fell at, the picture's MIME type and the size a decoder
     * had reached, and the exception where there was one. */
    private fun warn(step: String, mime: String?, size: String, error: Throwable? = null) {
        val line = "step=$step mime=$mime size=$size"
        if (error == null) Log.w(TAG, line) else Log.w(TAG, line, error)
    }

    private fun reasonOf(error: Throwable): Reason = when (error) {
        is OutOfMemoryError -> Reason.Memory
        is FileNotFoundException, is SecurityException -> Reason.Open
        else -> Reason.Format
    }

    /** The decoding sample that keeps a picture about two pixels per screen pixel: halved while its longest
     * side runs past twice the screen. */
    internal fun sample(width: Int, height: Int, screen: Int): Int {
        var sample = 1
        val target = screen * 2
        while (maxOf(width, height) / sample > target) sample *= 2
        return sample
    }

    /** The exact size ImageDecoder is told to decode a [width] x [height] picture at, its shape kept: it
     * scales to precisely what it is handed, so the shape must be brought to it, and anything already
     * about two screen pixels a side is taken as it is. */
    internal fun targetSize(width: Int, height: Int, screen: Int): Pair<Int, Int> {
        val target = screen * 2
        val longest = maxOf(width, height)
        if (longest <= target || longest <= 0) return maxOf(1, width) to maxOf(1, height)
        val scale = target.toFloat() / longest
        return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
    }

    /** An EXIF orientation tag as the whole turn its pixels need, the flipped tags read as their own turns
     * (the mirror itself a keyboard background can do without; a sideways picture it cannot). */
    internal fun turn(orientation: Int): Int = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
        ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180
        ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
        else -> 0
    }
}
