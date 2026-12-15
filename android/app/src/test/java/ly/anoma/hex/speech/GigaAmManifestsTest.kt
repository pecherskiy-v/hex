package ly.anoma.hex.speech

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The three GigaAM variants are one encoder with three heads, and their manifests say so: encoder.int8.onnx,
 * vocab.txt and config.json are the same file in all three (the download copies them from a sibling instead of
 * fetching them again), while decoder.onnx and joint.onnx — the fine-tuned tensors — are each variant's own. */
class GigaAmManifestsTest {
    private val assets = File("src/main/assets/models")
    // Each object's MANIFEST_ASSET constant is not a member of the base class, so the asset names are listed here.
    private val manifests = listOf(
        GigaAmV4 to GigaAmV4.MANIFEST_ASSET,
        GigaAmDev to GigaAmDev.MANIFEST_ASSET,
        GigaAmDev10K to GigaAmDev10K.MANIFEST_ASSET,
    ).associate { (model, asset) ->
        val text = File(assets, asset.removePrefix("models/")).readText()
        model to FluidModelManifest.parse(text, model.dir)!!.files.associateBy { it.name }
    }

    @Test fun theEncoderVocabAndConfigAreOneFileInAllThree() {
        for (name in listOf("encoder.int8.onnx", "vocab.txt", "config.json")) {
            val entries = manifests.values.map { it.getValue(name) }
            assertEquals(name, 1, entries.map { it.sha256 }.toSet().size)
            assertEquals(name, 1, entries.map { it.size }.toSet().size)
        }
        // The encoder is the int8 one tools/gigaam-dev-onnx builds: about 247 MB, not the fp32 one.
        assertTrue(manifests.getValue(GigaAmV4).getValue("encoder.int8.onnx").size in 200_000_000..260_000_000)
    }

    @Test fun theHeadIsEachVariantsOwn() {
        for (name in listOf("decoder.onnx", "joint.onnx")) {
            val digests = manifests.values.map { it.getValue(name).sha256 }
            assertEquals(name, 3, digests.toSet().size)
        }
        assertNotEquals(manifests.getValue(GigaAmDev).getValue("decoder.onnx").sha256,
            manifests.getValue(GigaAmDev10K).getValue("decoder.onnx").sha256)
    }

    @Test fun eachNamesItsOwnRepository() {
        manifests.forEach { (model, files) ->
            val repo = when (model) { GigaAmV4 -> "gigaam-v4-onnx"; GigaAmDev -> "gigaam-dev-onnx"; else -> "gigaam-dev-10k-onnx" }
            files.values.forEach { assertEquals("https://huggingface.co/Valeriy-P/$repo/resolve/main/${it.name}", it.url) }
        }
    }
}
