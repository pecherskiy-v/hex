package ly.anoma.hex.speech

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** GigaAM v4's download manifest ships in the APK; it must read as GigaAM v4's (and never as Fluid's, a fine-tune's
 * or Whisper's), and each file must name its Hugging Face address. The bundled v4 preprocessor must be there beside it. */
class GigaAmV4ModelTest {
    private val assets = File("src/main/assets/models")
    private val text = File(assets, "gigaam-v4-manifest.json").readText()

    @Test fun bundledManifestReadsAsGigaAmV4() {
        val manifest = assertNotNull(FluidModelManifest.parse(text, GigaAmV4.DIR))
            .let { FluidModelManifest.parse(text, GigaAmV4.DIR)!! }
        assertEquals(listOf("encoder.int8.onnx", "decoder.onnx", "joint.onnx", "vocab.txt", "config.json"),
            manifest.files.map { it.name })
        manifest.files.forEach { file ->
            assertTrue(
                FluidModelManifest.url("asset:models/gigaam-v4-manifest.json", file)!!
                    .startsWith("https://huggingface.co/Valeriy-P/gigaam-v4-onnx/resolve/main/"),
            )
            assertTrue(file.size > 0)
        }
    }

    @Test fun gigaAmV4ManifestIsNotOthers() {
        assertNull(FluidModelManifest.parse(text))
        assertNull(FluidModelManifest.parse(text, GigaAmDev.DIR))
        assertNull(FluidModelManifest.parse(text, GigaAmDev10K.DIR))
        assertNull(FluidModelManifest.parse(File(assets, "gigaam-dev-manifest.json").readText(), GigaAmV4.DIR))
    }

    @Test fun preprocessorIsBundled() {
        assertTrue(File(assets, GigaAmModel.PREPROCESSOR_ASSET).length() > 10_000)
    }

    @Test fun appliesOnlyToRussian() {
        assertTrue(GigaAmV4.applies(SpeechOptions(Style.Verbatim, DictationLanguage.Russian, false)))
        assertFalse(GigaAmV4.applies(SpeechOptions(Style.Verbatim, DictationLanguage.English, false)))
    }
}
