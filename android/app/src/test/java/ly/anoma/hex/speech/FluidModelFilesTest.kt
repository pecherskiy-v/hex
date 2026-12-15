package ly.anoma.hex.speech

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The download's rules about files on disk: the SHA-256 every file is verified with, where a .part resumes, how
 * much free space a download insists on, and the progress line Settings and the notification show. */
class FluidModelFilesTest {
    private fun temp(name: String, bytes: ByteArray): File =
        Files.createTempDirectory("fluid-model").resolve(name).toFile().apply { writeBytes(bytes) }

    // Hash verification ---------------------------------------------------------------------------------------------

    @Test fun aFileHashesToItsSha256() {
        // sha256("abc"), a fixed answer: the check is against the digest, not itself.
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            FluidModelFiles.sha256(temp("vocab.txt", "abc".toByteArray())))
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            FluidModelFiles.sha256(temp("empty", ByteArray(0))))
    }

    @Test fun hashVerificationCatchesAChangedByte() {
        val good = temp("model.onnx", ByteArray(300_000) { (it % 251).toByte() })
        val sha = FluidModelFiles.sha256(good)
        // The file as it should be verifies; the same bytes with one flipped in the middle, or one short, don't.
        assertEquals(sha, FluidModelFiles.sha256(temp("again.onnx", good.readBytes())))
        val changed = good.readBytes().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        assertFalse(sha == FluidModelFiles.sha256(temp("changed.onnx", changed)))
        assertFalse(sha == FluidModelFiles.sha256(temp("short.onnx", good.readBytes().copyOf((good.length() - 1).toInt()))))
    }

    // The resume offset ---------------------------------------------------------------------------------------------

    @Test fun aPartWithFewerBytesThanTheFileResumesAtItsEnd() {
        val part = temp("encoder.onnx.part", ByteArray(1_000))
        assertEquals(1_000L, FluidModelFiles.resumeOffset(part, 10_000L))
    }

    @Test fun noPartAtAllResumesFromNothing() {
        val gone = temp("gone.part", ByteArray(0)).apply { delete() }
        assertEquals(0L, FluidModelFiles.resumeOffset(gone, 10_000L))
        // A directory where the part should be is not a part to keep.
        val dir = Files.createTempDirectory("not-a-part").toFile()
        assertEquals(0L, FluidModelFiles.resumeOffset(dir, 10_000L))
    }

    @Test fun anEmptyPartResumesFromNothing() {
        val empty = temp("empty.part", ByteArray(0))
        assertEquals(0L, FluidModelFiles.resumeOffset(empty, 10_000L))
    }

    @Test fun aPartAsLongAsTheFileHasNothingLeftToFetch() {
        // A whole part, and an oversized (corrupt) one: neither is appended to — the hash decides whether it stays.
        assertEquals(0L, FluidModelFiles.resumeOffset(temp("whole.part", ByteArray(10_000)), 10_000L))
        assertEquals(0L, FluidModelFiles.resumeOffset(temp("longer.part", ByteArray(10_001)), 10_000L))
    }

    @Test fun aPartLongerThanTheFileIsNotResumedEither() {
        // A manifest that shrank since the part was written: what the file now is cannot begin mid-part.
        val part = temp("small.part", ByteArray(5))
        assertEquals(0L, FluidModelFiles.resumeOffset(part, 4L))
    }

    // A file another model already has ---------------------------------------------------------------------------------

    @Test fun aFileAnotherModelHoldsByHashIsFoundToBeCopiedInsteadOfFetched() {
        val models = Files.createTempDirectory("models").toFile()
        val encoder = ByteArray(300_000) { (it % 251).toByte() }
        val sha = FluidModelFiles.sha256(temp("encoder", encoder))
        val size = encoder.size.toLong()
        fun held(dir: String, bytes: ByteArray = encoder) = File(models, dir).apply { mkdirs() }
            .resolve("encoder.int8.onnx").apply { writeBytes(bytes) }
        fun find(model: String, name: String = "encoder.int8.onnx", length: Long = size, digest: String = sha) =
            FluidModelFiles.alreadyOnPhone(models, model, name, length, digest)?.canonicalPath

        held("gigaam-v4")
        // The model's own directory is not a sibling's: nothing to copy for v4 itself...
        assertNull(find("gigaam-v4"))
        // ...while another model is given the same file by name, size and hash.
        assertEquals(File(models, "gigaam-v4/encoder.int8.onnx").canonicalPath, find("gigaam-dev"))
        // A staging directory's parts are not a model's verified files, whatever they hold.
        File(models, "gigaam-v4").deleteRecursively()
        held(FluidModelFiles.STAGING + "-gigaam-dev")
        assertNull(find("gigaam-dev"))
        assertNull(find("gigaam-v4"))
        // Two models holding it: whichever asks, the other's copy is found; a third model gets one of them.
        held("gigaam-dev")
        held("gigaam-dev-10k")
        assertEquals(File(models, "gigaam-dev-10k/encoder.int8.onnx").canonicalPath, find("gigaam-dev"))
        assertEquals(File(models, "gigaam-dev/encoder.int8.onnx").canonicalPath, find("gigaam-dev-10k"))
        assertTrue(
            find("gigaam-v4") in setOf(
                File(models, "gigaam-dev/encoder.int8.onnx").canonicalPath,
                File(models, "gigaam-dev-10k/encoder.int8.onnx").canonicalPath,
            ),
        )
        // Another name, another size or another hash is not the file.
        assertNull(find("gigaam-v4", name = "decoder.onnx"))
        assertNull(find("gigaam-v4", length = size + 1))
        assertNull(find("gigaam-v4", digest = "0".repeat(64)))
        // A file of the right size but other bytes is not it either: the hash, not the length, decides.
        listOf("gigaam-dev", "gigaam-dev-10k").forEach { File(models, it).deleteRecursively() }
        held("gigaam-dev", encoder.also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() })
        assertNull(find("gigaam-v4"))
    }

    // Free space and the progress line ------------------------------------------------------------------------------

    @Test fun aDownloadInsistsOnRoomForTheModelAndSome() {
        // About 850 MB whatever the manifest says (a smaller model still wants its margin), more for a bigger one.
        assertEquals(850L * 1024 * 1024, FluidModelFiles.neededFree(750L * 1024 * 1024))
        assertEquals(1_050L * 1024 * 1024, FluidModelFiles.neededFree(1_000L * 1024 * 1024))
        assertTrue(FluidModelFiles.spaceProblem(849L * 1024 * 1024, 750L * 1024 * 1024))
        assertFalse(FluidModelFiles.spaceProblem(851L * 1024 * 1024, 750L * 1024 * 1024))
        assertFalse(FluidModelFiles.spaceProblem(2_000L * 1024 * 1024, 750L * 1024 * 1024))
    }

    @Test fun theProgressLineCountsMegabytesOfTheTotal() {
        assertEquals("0 MB of 850 MB", FluidModelFiles.progress(0, 850_000_000))
        assertEquals("38 MB of 850 MB", FluidModelFiles.progress(38_400_000, 850_000_000))
        assertEquals("850 MB of 850 MB", FluidModelFiles.progress(850_000_000, 850_000_000))
        assertEquals("0 MB of 0 MB", FluidModelFiles.progress(0, 0))
    }
}
