package ly.anoma.hex.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The keyboard background's own picture: what a picked picture is read with, and what one that cannot be
 * read says about it. ImageDecoder where Robolectric has it, BitmapFactory where it has not — the two
 * paths the phone takes, one after the other. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardPhotoTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    private fun resource(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("photo/$name")!!.use { it.readBytes() }

    /** A JPEG a 50 Мп camera might hand over: 6000×8000, made here so the test need not carry megabytes. */
    private val huge: ByteArray by lazy { hugeJpeg() }

    private fun hugeJpeg(): ByteArray {
        val width = 6000
        val height = 8000
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        image.eraseColor(0xFFC0C0C0.toInt())
        val canvas = Canvas(image)
        val paint = Paint().apply { color = 0xFF404040.toInt() }
        for (x in 0 until width step 300) canvas.drawRect(x.toFloat(), 0f, (x + 150).toFloat(), height.toFloat(), paint)
        return ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }

    @Test fun aHugeJpegIsDecodedNoBiggerThanTwoScreens() {
        val picture = KeyboardPhoto.decode(huge, 1080)
        assertNotNull("a 6000×8000 JPEG must decode", picture)
        val side = maxOf(picture!!.width, picture.height)
        assertTrue("no side over two screens, got ${picture.width}×${picture.height}", side <= 2160)
        assertTrue("and not an empty picture", picture.width > 0 && picture.height > 0)
    }

    @Test fun aPngIsDecodedAtItsOwnSize() {
        val picture = KeyboardPhoto.decode(resource("plain.png"), 1080)
        assertNotNull("a PNG must decode", picture)
        assertEquals(40, picture!!.width)
        assertEquals(24, picture.height)
    }

    @Test fun aJpegTurnedByExifIsReadTheRightWayUp() {
        // The file holds 64×32 with Orientation 6 (a quarter turn): what the keyboard draws is 32×64.
        val picture = KeyboardPhoto.decode(resource("turned.jpg"), 1080)
        assertNotNull("an EXIF-turned JPEG must decode", picture)
        assertTrue("turned upright, got ${picture!!.width}×${picture.height}", picture.height > picture.width)
        assertEquals(32, picture.width)
        assertEquals(64, picture.height)
    }

    /** BitmapFactory's own reading, where ImageDecoder cannot read the bytes: the same two screens, and
     * the EXIF turn applied by hand. */
    @Test fun theBitmapFactoryPathSamplesAHugeJpegAndTurnsAnExifOne() {
        val sampled = KeyboardPhoto.decodeFallback(huge, 1080)
        assertNotNull("a 6000×8000 JPEG must decode", sampled)
        assertTrue("no side over two screens, got ${sampled!!.width}×${sampled.height}",
            maxOf(sampled.width, sampled.height) <= 2160)
        val turned = KeyboardPhoto.decodeFallback(resource("turned.jpg"), 1080)
        assertNotNull("an EXIF-turned JPEG must decode", turned)
        assertEquals(32, turned!!.width)
        assertEquals(64, turned.height)
    }

    @Test fun theTargetKeepsThePictureWithinTwoScreens() {
        assertEquals(1620 to 2160, KeyboardPhoto.targetSize(6000, 8000, 1080))
        assertEquals(2160 to 1620, KeyboardPhoto.targetSize(8000, 6000, 1080))
        assertEquals(40 to 24, KeyboardPhoto.targetSize(40, 24, 1080))
    }

    @Test fun aKeptPictureIsWrittenAndPublished() {
        val picked = File(context.cacheDir, "picked.png").apply { writeBytes(resource("plain.png")) }
        val outcome = runBlocking { KeyboardPhoto.keep(context, Uri.fromFile(picked)) }
        assertEquals(KeyboardPhoto.Outcome.Kept(40, 24), outcome)
        assertEquals(outcome, KeyboardPhoto.outcome.value)
        val kept = KeyboardPhoto.file(context)
        assertTrue("the picture is kept as a JPEG", kept.isFile)
        assertNotNull(BitmapFactory.decodeFile(kept.path))
    }

    @Test fun aBrokenFileFailsWithAReasonAndKeepsThePictureBefore() {
        // The picture that was kept first stays: a broken pick replaces nothing.
        val picked = File(context.cacheDir, "picked.png").apply { writeBytes(resource("plain.png")) }
        assertEquals(KeyboardPhoto.Outcome.Kept(40, 24), runBlocking { KeyboardPhoto.keep(context, Uri.fromFile(picked)) })
        val before = KeyboardPhoto.file(context).readBytes()

        val broken = File(context.cacheDir, "broken.jpg").apply { writeBytes(byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7)) }
        val outcome = runBlocking { KeyboardPhoto.keep(context, Uri.fromFile(broken)) }
        assertTrue("a broken file reports a failure, not an exception: $outcome", outcome is KeyboardPhoto.Outcome.Failed)
        assertEquals(KeyboardPhoto.Reason.Format, (outcome as KeyboardPhoto.Outcome.Failed).reason)
        assertEquals(outcome, KeyboardPhoto.outcome.value)
        assertTrue("the picture kept before stays whole", before.contentEquals(KeyboardPhoto.file(context).readBytes()))
        // And nothing half-written is left beside it.
        assertNull(File(context.filesDir, "keyboard_photo.jpg.part").takeIf { it.exists() })
    }
}
