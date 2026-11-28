package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The download manifest: what parses, what a manifest may not ask for, and where each file downloads from. */
class FluidModelManifestTest {
    private fun manifest(text: String) = FluidModelManifest.parse(text)

    /** A full file list, as Fluid Speech Pro's own source serves it. */
    private val files = listOf("nemo128.onnx", "encoder-model.int8.onnx", "encoder-model.int8.onnx.data",
        "decoder_joint-model.int8.onnx", "decoder_joint-model.int8.onnx.data", "vocab.txt", "config.json")

    private fun text(vararg rootExtras: String) = """
        {"model":"fluid-speech-pro","version":"1"${rootExtras.joinToString("")},"files":[
        ${files.joinToString(",") { "{\"name\":\"$it\",\"size\":1000,\"sha256\":\"${"a".repeat(64)}\"}" }}]}
    """.trimIndent()

    @Test fun theDocumentedManifestParses() {
        val parsed = manifest(text())!!
        assertEquals("1", parsed.version)
        assertEquals(files, parsed.files.map { it.name })
        assertEquals(7_000L, parsed.bytes)
        assertEquals(1_000L, parsed.files.first().size)
        assertEquals("a".repeat(64), parsed.files.first().sha256)
        assertNull(parsed.files.first().url)
    }

    @Test fun upperCaseHexChecksumsAreTakenLowerCased() {
        val parsed = manifest("""{"model":"fluid-speech-pro","version":"1","files":[{"name":"vocab.txt","size":1,"sha256":"${"A".repeat(64)}"}]}""")!!
        assertEquals("a".repeat(64), parsed.files.first().sha256)
    }

    @Test fun fieldsHexDoesNotKnowAreLeftAlone() {
        val parsed = manifest(text(""","notes":"converted 2026-01-01""""))!!
        assertEquals(files.size, parsed.files.size)
    }

    @Test fun aManifestForAnotherModelIsRefused() {
        assertNull(manifest("""{"model":"whisper-small","version":"1","files":[]}"""))
    }

    @Test fun brokenJsonIsRefused() {
        assertNull(manifest(""))
        assertNull(manifest("not json"))
        assertNull(manifest("""{"model":"fluid-speech-pro""""))
        assertNull(manifest("""[{"model":"fluid-speech-pro"}]"""))
        // The words file's parser refuses a key written twice before anything reads it.
        assertNull(manifest("""{"model":"fluid-speech-pro","model":"fluid-speech-pro","version":"1","files":[]}"""))
    }

    @Test fun missingOrWrongFieldsAreRefused() {
        assertNull(manifest("""{"version":"1","files":[{"name":"vocab.txt","size":1,"sha256":"${"a".repeat(64)}"}]}"""))
        assertNull(manifest("""{"model":"fluid-speech-pro","files":[{"name":"vocab.txt","size":1,"sha256":"${"a".repeat(64)}"}]}"""))
        assertNull(manifest("""{"model":"fluid-speech-pro","version":"1"}"""))
        assertNull(manifest("""{"model":"fluid-speech-pro","version":"1","files":{}}"""))
        assertNull(manifest("""{"model":"fluid-speech-pro","version":"","files":[]}"""))
        assertNull(manifest("""{"model":"fluid-speech-pro","version":1,"files":[]}"""))
        assertNull(manifest("""{"model":"fluid-speech-pro","version":"1","files":[{"size":1,"sha256":"${"a".repeat(64)}"}]}"""))
        assertNull(manifest("""{"model":"fluid-speech-pro","version":"1","files":[{"name":"vocab.txt","sha256":"${"a".repeat(64)}"}]}"""))
        assertNull(manifest("""{"model":"fluid-speech-pro","version":"1","files":[{"name":"vocab.txt","size":1}]}"""))
    }

    @Test fun aNameThatIsNotAPlainFileNameIsRefused() {
        fun name(value: String) =
            """{"model":"fluid-speech-pro","version":"1","files":[{"name":"$value","size":1,"sha256":"${"a".repeat(64)}"}]}"""
        assertNull(manifest(name("../escape")))
        assertNull(manifest(name("nested/file.onnx")))
        assertNull(manifest(name("\\windows")))
        assertNull(manifest(name("")))
        assertNull(manifest(name(".hidden")))
        assertNull(manifest(name("with space.onnx")))
        // The names the model really has all parse.
        files.forEach { assertEquals(it, manifest(name(it))!!.files.first().name) }
    }

    @Test fun aChecksumThatIsNotSixtyFourHexDigitsIsRefused() {
        fun sha(value: String) =
            """{"model":"fluid-speech-pro","version":"1","files":[{"name":"vocab.txt","size":1,"sha256":"$value"}]}"""
        assertNull(manifest(sha("a".repeat(63))))
        assertNull(manifest(sha("a".repeat(65))))
        assertNull(manifest(sha("z".repeat(64))))
        assertNull(manifest(sha("g".repeat(64))))
        assertNull(manifest(sha("")))
    }

    @Test fun sizesThatAreNotWholePositiveNumbersAreRefused() {
        fun size(value: String) =
            """{"model":"fluid-speech-pro","version":"1","files":[{"name":"vocab.txt","size":$value,"sha256":"${"a".repeat(64)}"}]}"""
        assertNull(manifest(size("0")))
        assertNull(manifest(size("-1")))
        assertNull(manifest(size("1.5")))
        assertNull(manifest(size("1e3")))
        assertNull(manifest(size("\"1000\"")))
        assertNull(manifest(size("null")))
    }

    @Test fun aFileListWithNothingOrADuplicateNameIsRefused() {
        assertNull(manifest("""{"model":"fluid-speech-pro","version":"1","files":[]}"""))
        val file = """{"name":"vocab.txt","size":1,"sha256":"${"a".repeat(64)}"}"""
        assertNull(manifest("""{"model":"fluid-speech-pro","version":"1","files":[$file,$file]}"""))
    }

    // Where each file downloads from -----------------------------------------------------------------------------

    @Test fun aFileWithoutItsOwnAddressDownloadsBesideTheManifest() {
        val file = FluidModelManifest.File("vocab.txt", 1, "0".repeat(64), null)
        assertEquals("https://huggingface.co/Valeriy-P/fluid-speech-pro-onnx/resolve/main/vocab.txt",
            FluidModelManifest.url("https://huggingface.co/Valeriy-P/fluid-speech-pro-onnx/resolve/main/manifest.json", file))
        assertEquals("http://192.168.1.74:10302/models/fluid-speech-pro/vocab.txt",
            FluidModelManifest.url("http://192.168.1.74:10302/models/fluid-speech-pro/manifest.json", file))
    }

    @Test fun aFileWithItsOwnAddressDownloadsFromItAbsoluteOrRelative() {
        assertEquals("https://example.com/elsewhere/vocab.txt",
            FluidModelManifest.url("https://huggingface.co/x/manifest.json",
                FluidModelManifest.File("vocab.txt", 1, "0".repeat(64), "https://example.com/elsewhere/vocab.txt")))
        assertEquals("http://192.168.1.74:10302/models/fluid-speech-pro/nemo128.onnx",
            FluidModelManifest.url("http://192.168.1.74:10302/models/fluid-speech-pro/manifest.json",
                FluidModelManifest.File("nemo128.onnx", 1, "0".repeat(64), "nemo128.onnx")))
        assertEquals("http://192.168.1.74:10302/files/encoder.onnx",
            FluidModelManifest.url("http://192.168.1.74:10302/models/fluid-speech-pro/manifest.json",
                FluidModelManifest.File("encoder-model.int8.onnx", 1, "0".repeat(64), "../../files/encoder.onnx")))
    }

    @Test fun anAddressTooBrokenToResolveHasNone() {
        assertNull(FluidModelManifest.url("not a url", FluidModelManifest.File("vocab.txt", 1, "0".repeat(64), null)))
        assertNull(FluidModelManifest.url("https://huggingface.co/manifest.json",
            FluidModelManifest.File("vocab.txt", 1, "0".repeat(64), "http://exa mple.com/x")))
    }

    @Test fun aHostIsNamedForTheSourceLine() {
        assertEquals("huggingface.co", FluidModelManifest.host(FluidModelManifest.DEFAULT_URL))
        assertEquals("192.168.1.74:10302", FluidModelManifest.host("http://192.168.1.74:10302/models/fluid-speech-pro/manifest.json"))
        assertNull(FluidModelManifest.host("not a url"))
    }
}
