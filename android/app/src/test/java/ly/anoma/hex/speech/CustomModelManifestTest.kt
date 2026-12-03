package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** A person's own model: any name, but its type must be one Hex runs (NeMo Conformer TDT); everything else a
 * manifest must have — plain names, sizes, 64-hex checksums — is checked as for Fluid Speech Pro. */
class CustomModelManifestTest {
    private val sha = "a".repeat(64)
    private fun manifest(type: String?, model: String = "my-tdt") = """{"model": "$model", "version": "1"""" +
        (type?.let { """, "type": "$it"""" } ?: "") +
        """, "files": [{"name": "vocab.txt", "size": 10, "sha256": "$sha"}]}"""

    @Test fun ownModelWithTdtTypeIsTaken() {
        val parsed = assertNotNull(FluidModelManifest.parse(manifest("nemo-conformer-tdt"), CustomTdt.DIR))
        assertEquals("1", FluidModelManifest.parse(manifest("nemo-conformer-tdt"), CustomTdt.DIR)!!.version)
        parsed.hashCode()
    }

    @Test fun unknownOrMissingTypeIsRefused() {
        assertNull(FluidModelManifest.parse(manifest("whisper-ggml"), CustomTdt.DIR))
        assertNull(FluidModelManifest.parse(manifest(null), CustomTdt.DIR))
    }

    @Test fun ownModelIsNeverReadAsFluid() {
        assertNull(FluidModelManifest.parse(manifest("nemo-conformer-tdt")))
    }

    @Test fun brokenManifestIsRefused() {
        assertNull(FluidModelManifest.parse("""{"type": "nemo-conformer-tdt", "files": []}""", CustomTdt.DIR))
        assertNull(FluidModelManifest.parse("not json", CustomTdt.DIR))
    }
}
