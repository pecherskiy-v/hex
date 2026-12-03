package ly.anoma.hex.speech

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** GigaAM's download manifest ships in the APK; it must read as GigaAM's (and never as Fluid's), and each file
 * must name its own Hugging Face address. The bundled preprocessor must be there beside it. */
class GigaAmModelTest {
    private val assets = File("src/main/assets/models")
    private val text = File(assets, "gigaam-manifest.json").readText()

    @Test fun bundledManifestReadsAsGigaAm() {
        val manifest = assertNotNull(FluidModelManifest.parse(text, GigaAm.DIR)).let { FluidModelManifest.parse(text, GigaAm.DIR)!! }
        assertEquals(listOf("v3_ctc.int8.onnx", "v3_vocab.txt", "config.json"), manifest.files.map { it.name })
        manifest.files.forEach { file ->
            assertTrue(FluidModelManifest.url("asset:models/gigaam-manifest.json", file)!!
                .startsWith("https://huggingface.co/istupakov/gigaam-v3-onnx/resolve/main/"))
        }
    }

    @Test fun gigaAmManifestIsNotFluids() {
        assertNull(FluidModelManifest.parse(text))
    }

    @Test fun preprocessorIsBundled() {
        assertTrue(File(assets, "gigaam_v3.onnx").length() > 10_000)
    }
}
