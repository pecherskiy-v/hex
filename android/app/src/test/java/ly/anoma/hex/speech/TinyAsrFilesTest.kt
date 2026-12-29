package ly.anoma.hex.speech

import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** TinyASR's files on disk: the archive unpacks into the recognizer only after its checksum, whole or not at all
 * (a temporary file renamed into place), and the archive goes once its contents are there. */
class TinyAsrFilesTest {
    private lateinit var dir: File
    private val archive get() = File(dir, "en-ru-uk.tzf.gz")
    private val model get() = File(dir, "en-ru-uk.tzf")

    @Before fun aDirectory() { dir = createTempDirectory().toFile() }

    /** A gzip of [text] at [file]. */
    private fun gzip(text: String, file: File): ByteArray {
        val bytes = text.toByteArray()
        GZIPOutputStream(FileOutputStream(file)).use { it.write(bytes) }
        return bytes
    }

    @Test fun theArchiveUnpacksAfterItsChecksumAndGoes() {
        gzip("tzf weights here", archive)
        // The pin is the archive file's, as the download verified it.
        val sha = FluidModelFiles.sha256(archive)
        assertTrue(TinyAsrFiles.unpack(archive, model, sha))
        assertEquals("tzf weights here", model.readText())
        assertFalse("the archive goes once its contents are on the phone", archive.exists())
        assertFalse("no temporary file stays behind", File(dir, "en-ru-uk.tzf.tmp").exists())
        // Unpacked once: the next call finds the model and asks for nothing.
        assertTrue(TinyAsrFiles.unpack(archive, model, "0000"))
    }

    @Test fun aWrongChecksumUnpacksNothing() {
        gzip("tzf weights here", archive)
        assertFalse(TinyAsrFiles.unpack(archive, model, TINYASR_ARCHIVE_SHA256))
        assertFalse(model.exists())
        assertFalse(File(dir, "en-ru-uk.tzf.tmp").exists())
        assertTrue("the archive stays for the download to be asked again", archive.exists())
    }

    @Test fun aBrokenArchiveLeavesNothingBehind() {
        archive.writeText("not a gzip stream")
        val sha = TinyAsrFiles.sha256(archive.readBytes())
        assertFalse(TinyAsrFiles.unpack(archive, model, sha))
        assertFalse(model.exists())
        assertFalse(File(dir, "en-ru-uk.tzf.tmp").exists())
        assertTrue(archive.exists())
    }

    @Test fun noArchiveNoModel() {
        assertFalse(TinyAsrFiles.unpack(archive, model, null))
        assertFalse(model.exists())
        // Nothing pins an archive: null checksums are taken as they come.
        gzip("pinned by hand", archive)
        assertTrue(TinyAsrFiles.unpack(archive, model, null))
    }

    @Test fun theVadIsWrittenFromTheAssetOnceItsOwnChecksumHolds() {
        val target = File(dir, "silero_vad.onnx")
        // The APK's form (AGP unpacks the .gz): the ONNX file itself, checked against its own pin.
        val onnx = "onnx bytes here".toByteArray()
        assertFalse(TinyAsrFiles.unpack(onnx, target, "gzip pin", "wrong"))
        assertFalse(target.exists())
        assertTrue(TinyAsrFiles.unpack(onnx, target, "gzip pin", TinyAsrFiles.sha256(onnx)))
        assertEquals("onnx bytes here", target.readText())
        assertFalse(File(dir, "silero_vad.onnx.tmp").exists())
        // A build that kept the archive: the gzip pin, unpacked.
        gzip("onnx from the archive", File(dir, "asset.gz"))
        val packed = File(dir, "asset.gz").readBytes()
        val other = File(dir, "vad-copy.onnx")
        assertFalse(TinyAsrFiles.unpack(packed, other, "wrong", "unused"))
        assertTrue(TinyAsrFiles.unpack(packed, other, TinyAsrFiles.sha256(packed), "unused"))
        assertEquals("onnx from the archive", other.readText())
    }

    @Test fun thePinsAreWhatTheRepoKeeps() {
        // The model's pin, as the task gave it; the VAD's, as resources/tinyasr/silero_vad.onnx.gz keeps it (checked
        // against the APK's copy in TinyAsrModelTest).
        assertEquals(33_400_935L, TINYASR_ARCHIVE_BYTES)
        assertEquals(64, TINYASR_ARCHIVE_SHA256.length)
        assertEquals(64, TinyAsrModel.VAD_SHA256.length)
        assertEquals(64, TinyAsrModel.VAD_ONNX_SHA256.length)
        assertNull(TinyAsrFiles.sha256(byteArrayOf()).takeIf { it.length != 64 })
    }
}
