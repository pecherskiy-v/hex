package ly.anoma.hex.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Settings › Оформление › Theme › Own photo: the picture the keys sit on. The system's Photo Picker
 * hands it over without any permission, and it is copied into the app's own storage (nothing is left
 * pointing outside), downscaled to what a keyboard-sized view needs. The dim and blur are Settings'
 * own sliders: the dim a black veil over the picture, the blur the phone's own (RenderEffect) on
 * Android 12 and later and, on a phone without it, a copy blurred once ahead of the drawing. */
internal object KeyboardPhoto {
    private const val NAME = "keyboard_photo.jpg"

    fun file(context: Context): File = File(context.filesDir, NAME)

    /** Keeps the picked [uri] as the keyboard's picture: decoded no bigger than the screen needs and
     * written as JPEG. False when the picker's picture could not be read; the previous one stays. */
    suspend fun keep(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return@withContext false
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext false
            val pick = BitmapFactory.Options().apply {
                inSampleSize = sample(bounds.outWidth, bounds.outHeight, context.resources.displayMetrics.widthPixels)
            }
            val picture = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, pick) }
                ?: return@withContext false
            file(context).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            picture.recycle(); cache = null
            true
        } catch (_: Exception) { false }
    }

    /** The kept picture as the keyboard draws it, or null while there is none. Kept in memory for the
     * keyboard's life, so reopening the panel never decodes it again. */
    fun read(context: Context): Bitmap? {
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

    /** The decoding sample that keeps a picture about two pixels per screen pixel: halved while its longest
     * side runs past twice the screen. */
    internal fun sample(width: Int, height: Int, screen: Int): Int {
        var sample = 1
        val target = screen * 2
        while (maxOf(width, height) / sample > target) sample *= 2
        return sample
    }
}
