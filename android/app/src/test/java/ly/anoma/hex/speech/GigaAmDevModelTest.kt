package ly.anoma.hex.speech

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** GigaAM-Dev's download manifest ships in the APK; it must read as GigaAM-Dev's (and never as Fluid's, GigaAM v4's,
 * the 10K's or Whisper's), and each file must name its Hugging Face address. */
class GigaAmDevModelTest {
    private val assets = File("src/main/assets/models")
    private val text = File(assets, "gigaam-dev-manifest.json").readText()

    @Test fun bundledManifestReadsAsGigaAmDev() {
        val manifest = assertNotNull(FluidModelManifest.parse(text, GigaAmDev.DIR))
            .let { FluidModelManifest.parse(text, GigaAmDev.DIR)!! }
        assertEquals(GigaAmModel.FILES, manifest.files.map { it.name })
        manifest.files.forEach { file ->
            assertTrue(
                FluidModelManifest.url("asset:models/gigaam-dev-manifest.json", file)!!
                    .startsWith("https://huggingface.co/Valeriy-P/gigaam-dev-onnx/resolve/main/"),
            )
            assertTrue(file.size > 0)
        }
    }

    @Test fun gigaAmDevManifestIsNotOthers() {
        assertNull(FluidModelManifest.parse(text))
        assertNull(FluidModelManifest.parse(text, GigaAmV4.DIR))
        assertNull(FluidModelManifest.parse(text, GigaAmDev10K.DIR))
        assertNull(FluidModelManifest.parse(File(assets, "gigaam-dev-10k-manifest.json").readText(), GigaAmDev.DIR))
    }

    @Test fun appliesOnlyToRussian() {
        assertTrue(GigaAmDev.applies(SpeechOptions(Style.Verbatim, DictationLanguage.Russian, false)))
        assertFalse(GigaAmDev.applies(SpeechOptions(Style.Verbatim, DictationLanguage.English, false)))
    }
}
