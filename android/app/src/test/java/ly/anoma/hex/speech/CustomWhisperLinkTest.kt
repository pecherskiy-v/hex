package ly.anoma.hex.speech

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A person's own Whisper model given as a direct link to a ggml file: the link's last segment becomes the
 * file's name (only a plain http(s) address ending in .bin counts, a manifest link never does), the model runs
 * from its own folder, and the download's manifest is the link itself — one file, its size as the server said,
 * no checksum to hold it to. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class CustomWhisperLinkTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before fun clearChoice() {
        context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun aDirectLinkNamesItsFile() {
        assertEquals("ggml-ru-q5_1.bin",
            LocalModel.customWhisperFile("https://example.com/models/ggml-ru-q5_1.bin"))
        assertEquals("model.bin", LocalModel.customWhisperFile("http://192.168.1.5:8080/model.bin"))
        assertEquals("Model.BIN", LocalModel.customWhisperFile("https://example.com/a/Model.BIN"))
    }

    @Test fun anythingButABinLinkIsAManifest() {
        assertNull(LocalModel.customWhisperFile("https://example.com/my-tdt/manifest.json"))
        assertNull(LocalModel.customWhisperFile("https://example.com/model.bin.txt"))
        assertNull(LocalModel.customWhisperFile("example.com/model.bin"))
        assertNull(LocalModel.customWhisperFile("ftp://example.com/model.bin"))
        assertNull(LocalModel.customWhisperFile("not a link"))
        assertNull(LocalModel.customWhisperFile(""))
        assertNull(LocalModel.customWhisperFile("https://example.com/model%20one.bin"))
        assertEquals("model.bin", LocalModel.customWhisperFile("https://example.com/a/b/model.bin"))
    }

    @Test fun theOwnModelRunsFromItsOwnFolderUnderItsFileName() {
        LocalModel.setCustomUrl(context, "https://example.com/models/ggml-ru-q5_1.bin")
        LocalModel.write(context, LocalModel.Custom)
        val model = LocalModel.recognizer(context)
        assertTrue(model is WhisperModel)
        model as WhisperModel
        assertEquals("custom-whisper", model.dir)
        assertEquals("ggml-ru-q5_1.bin", model.file)
        assertEquals("Whisper: ggml-ru-q5_1.bin", model.label)
        // The same link is the same loaded model, kept across dictations.
        assertSame(model, LocalModel.recognizer(context))
    }

    @Test fun aManifestLinkIsStillTheTdtModel() {
        LocalModel.setCustomUrl(context, "https://example.com/my-tdt/manifest.json")
        LocalModel.write(context, LocalModel.Custom)
        assertEquals(CustomTdt, LocalModel.recognizer(context))
        // No link yet — the same.
        LocalModel.setCustomUrl(context, "")
        assertEquals(CustomTdt, LocalModel.recognizer(context))
    }

    @Test fun theChosenModelFollowsTheLinkWithoutBeingChosenAgain() {
        LocalModel.setCustomUrl(context, "https://example.com/model.bin")
        LocalModel.write(context, LocalModel.Custom)
        assertTrue(LocalModel.recognizer(context) is WhisperModel)
        LocalModel.setCustomUrl(context, "https://example.com/manifest.json")
        assertEquals(CustomTdt, LocalModel.recognizer(context))
    }

    @Test fun theDirectManifestIsTheLinkItself() {
        val source = "https://example.com/models/ggml-ru-q5_1.bin"
        val file = LocalModel.customWhisperFile(source)?.let { OwnWhisper.manifest(it, 190_085_487, source) }
        assertNotNull(file)
        assertEquals(190_085_487, file!!.bytes)
        assertEquals(listOf("ggml-ru-q5_1.bin"), file.files.map { it.name })
        // Nothing pins the file: no checksum, and the download takes the link whole, wherever it points.
        assertEquals("", file.files[0].sha256)
        assertEquals(source, FluidModelManifest.url(source, file.files[0]))
    }

    @Test fun theOwnModelIsNotMistakenForTheBundledOnes() {
        assertFalse(OwnWhisper.DIR == WhisperSmall.DIR)
        assertFalse(OwnWhisper.DIR == WhisperTiny.DIR)
        assertFalse(OwnWhisper.DIR == CustomTdt.DIR)
        // Its model never starts life on the phone.
        LocalModel.setCustomUrl(context, "https://example.com/model.bin")
        assertFalse(LocalModel.recognizer(context).present(context))
    }
}
