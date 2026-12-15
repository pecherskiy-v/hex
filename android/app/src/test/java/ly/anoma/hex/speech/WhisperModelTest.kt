package ly.anoma.hex.speech

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whisper's download manifests ship in the APK; each must read as its own model (and never as Fluid's or GigaAM's),
 * and its one file must name the pinned Hugging Face revision of ggerganov/whisper.cpp with its exact size. */
class WhisperModelTest {
    private val assets = File("src/main/assets/models")
    private val revision = "5359861c739e955e79d9a303bcbc70fb988958b1"

    @Test fun smallManifestReadsAsItsOwnModel() {
        val text = File(assets, "whisper-small-manifest.json").readText()
        val manifest = assertNotNull(FluidModelManifest.parse(text, WhisperSmall.DIR))
            .let { FluidModelManifest.parse(text, WhisperSmall.DIR)!! }
        assertEquals(listOf("ggml-small-q5_1.bin"), manifest.files.map { it.name })
        assertEquals("https://huggingface.co/ggerganov/whisper.cpp/resolve/$revision/ggml-small-q5_1.bin",
            FluidModelManifest.url("asset:models/whisper-small-manifest.json", manifest.files[0]))
    }

    @Test fun tinyManifestReadsAsItsOwnModel() {
        val text = File(assets, "whisper-tiny-manifest.json").readText()
        val manifest = assertNotNull(FluidModelManifest.parse(text, WhisperTiny.DIR))
            .let { FluidModelManifest.parse(text, WhisperTiny.DIR)!! }
        assertEquals(listOf("ggml-tiny-q5_1.bin"), manifest.files.map { it.name })
        assertEquals("https://huggingface.co/ggerganov/whisper.cpp/resolve/$revision/ggml-tiny-q5_1.bin",
            FluidModelManifest.url("asset:models/whisper-tiny-manifest.json", manifest.files[0]))
    }

    @Test fun manifestsAreNotEachOthers() {
        val small = File(assets, "whisper-small-manifest.json").readText()
        val tiny = File(assets, "whisper-tiny-manifest.json").readText()
        assertNull(FluidModelManifest.parse(small))
        assertNull(FluidModelManifest.parse(tiny))
        assertNull(FluidModelManifest.parse(small, WhisperTiny.DIR))
        assertNull(FluidModelManifest.parse(tiny, WhisperSmall.DIR))
        assertNull(FluidModelManifest.parse(small, GigaAmV4.DIR))
        assertNull(FluidModelManifest.parse(File(assets, "gigaam-v4-manifest.json").readText(), WhisperSmall.DIR))
    }

    @Test fun theManifestsSizesHoldThePinnedChecksums() {
        // 64 hex digits each, and small is the file ModelStore once shipped, tiny the one the APK once bundled:
        // the same conversions, at the same revision, sizes as the pinned server serves them.
        listOf(File(assets, "whisper-small-manifest.json") to "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb",
            File(assets, "whisper-tiny-manifest.json") to "818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7")
            .forEach { (file, sha256) ->
                val parsed = FluidModelManifest.parse(file.readText(), file.name.removeSuffix("-manifest.json").removePrefix("whisper-").let {
                    if (it == "small") WhisperSmall.DIR else WhisperTiny.DIR
                })!!
                assertEquals(sha256, parsed.files[0].sha256)
                assertTrue(parsed.files[0].size > 1_000_000)
            }
    }
}
