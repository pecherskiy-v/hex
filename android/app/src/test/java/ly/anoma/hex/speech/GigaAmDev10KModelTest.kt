package ly.anoma.hex.speech

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** GigaAM-Dev 10K's download manifest ships in the APK; it must read as the 10K's own (and never as Fluid's, GigaAM
 * v4's, GigaAM-Dev's or Whisper's), and each file must name its Hugging Face address. */
class GigaAmDev10KModelTest {
    private val assets = File("src/main/assets/models")
    private val text = File(assets, "gigaam-dev-10k-manifest.json").readText()

    @Test fun bundledManifestReadsAsGigaAmDev10K() {
        val manifest = assertNotNull(FluidModelManifest.parse(text, GigaAmDev10K.DIR))
            .let { FluidModelManifest.parse(text, GigaAmDev10K.DIR)!! }
        assertEquals(GigaAmModel.FILES, manifest.files.map { it.name })
        manifest.files.forEach { file ->
            assertTrue(
                FluidModelManifest.url("asset:models/gigaam-dev-10k-manifest.json", file)!!
                    .startsWith("https://huggingface.co/Valeriy-P/gigaam-dev-10k-onnx/resolve/main/"),
            )
            assertTrue(file.size > 0)
        }
    }

    @Test fun gigaAmDev10KManifestIsNotOthers() {
        assertNull(FluidModelManifest.parse(text))
        assertNull(FluidModelManifest.parse(text, GigaAmV4.DIR))
        assertNull(FluidModelManifest.parse(text, GigaAmDev.DIR))
        assertNull(FluidModelManifest.parse(text, WhisperSmall.DIR))
    }

    @Test fun appliesOnlyToRussian() {
        assertTrue(GigaAmDev10K.applies(SpeechOptions(Style.Verbatim, DictationLanguage.Russian, false)))
        assertFalse(GigaAmDev10K.applies(SpeechOptions(Style.Verbatim, DictationLanguage.English, false)))
    }
}
