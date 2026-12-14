package ly.anoma.hex.speech

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** GigaAM-Dev's download manifest ships in the APK; it must read as GigaAM-Dev's (and never as Fluid's or GigaAM's),
 * and each file must name its Hugging Face address. The bundled v4 preprocessor must be there beside it. */
class GigaAmDevModelTest {
    private val assets = File("src/main/assets/models")
    private val text = File(assets, "gigaam-dev-manifest.json").readText()

    @Test fun bundledManifestReadsAsGigaAmDev() {
        val manifest = assertNotNull(FluidModelManifest.parse(text, GigaAmDev.DIR))
            .let { FluidModelManifest.parse(text, GigaAmDev.DIR)!! }
        assertEquals(
            listOf("encoder.int8.onnx", "decoder.onnx", "joint.onnx", "vocab.txt", "config.json"),
            manifest.files.map { it.name },
        )
        manifest.files.forEach { file ->
            assertTrue(
                FluidModelManifest.url("asset:models/gigaam-dev-manifest.json", file)!!
                    .startsWith("https://huggingface.co/pecherskiy-v/gigaam-dev-onnx/resolve/main/"),
            )
            assertTrue(file.size > 0)
        }
    }

    @Test fun gigaAmDevManifestIsNotOthers() {
        assertNull(FluidModelManifest.parse(text))
        assertNull(FluidModelManifest.parse(text, GigaAm.DIR))
        assertNull(FluidModelManifest.parse(File(assets, "gigaam-manifest.json").readText(), GigaAmDev.DIR))
    }

    @Test fun preprocessorIsBundled() {
        assertTrue(File(assets, "gigaam_v4.onnx").length() > 10_000)
    }

    @Test fun appliesOnlyToRussian() {
        assertTrue(GigaAmDev.applies(SpeechOptions(Style.Verbatim, DictationLanguage.Russian, false)))
        assertFalse(GigaAmDev.applies(SpeechOptions(Style.Verbatim, DictationLanguage.English, false)))
    }
}
