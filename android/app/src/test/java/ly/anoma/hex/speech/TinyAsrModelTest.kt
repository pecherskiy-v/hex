package ly.anoma.hex.speech

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** TinyASR in Settings › Dictation's model list: its manifest inside the APK pins the archive the download fetches from
 * Hugging Face's models/ folder with the size and checksum the engine's pin names; the VAD the APK carries is the
 * repo's file, checked against its pin; the model is on the phone once its unpacked file or its archive is; and the
 * model is one of the "standard" ones Diagnostics names, the live dictations it writes left out of the English-model
 * picker's timing. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class TinyAsrModelTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val dir: File get() = File(context.getExternalFilesDir(null), "models/${TinyAsrModel.DIR}")


    @Before fun nothingHeld() { dir.deleteRecursively() }

    @Test fun theManifestPinsTheArchiveAsThePinSays() {
        val text = File("src/main/assets/models/${TinyAsrModel.MANIFEST_ASSET.removePrefix("models/")}").readText()
        val manifest = FluidModelManifest.parse(text, TinyAsrModel.DIR)!!
        assertNotNull(manifest)
        val file = manifest.files.single()
        assertEquals(TINYASR_ARCHIVE, file.name)
        assertEquals(TINYASR_ARCHIVE_BYTES, file.size)
        assertEquals(TINYASR_ARCHIVE_SHA256, file.sha256)
        assertEquals(TINYASR_ARCHIVE_BYTES, manifest.bytes)
        // From the models/ folder of the pinned revision, never the repository root.
        assertEquals("https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/$TINYASR_ARCHIVE",
            FluidModelManifest.url("asset:models/${TinyAsrModel.MANIFEST_ASSET.removePrefix("models/")}", file))
        // The same manifest, as Settings reads it: "about 30 MB" before a download.
        assertEquals(ModelSize.Ahead(TINYASR_ARCHIVE_BYTES, null), ModelSizes.of(context, LocalModel.TinyAsr, TinyAsrModel.status(context)))
        assertEquals("~30 MB", ModelSizes.note(context, ModelSizes.of(context, LocalModel.TinyAsr, null)!!))
        // And no other model's manifest reads as TinyASR's, nor its as another's.
        assertNull(FluidModelManifest.parse(text, WhisperTiny.DIR))
    }

    @Test fun theVadInTheApkIsTheReposFile() {
        // AGP's asset merge unpacks the .gz and drops the extension: the APK carries the ONNX file, pinned as such; a
        // build that kept the archive would carry the repo's gzip, pinned as that.
        val names = context.assets.list("tinyasr").orEmpty().toList()
        assertTrue(names.toString(), TinyAsrModel.VAD_ASSET.removePrefix("tinyasr/") in names || TinyAsrModel.VAD_PACKED_ASSET.removePrefix("tinyasr/") in names)
        val bytes = context.assets.open(TinyAsrModel.VAD_ASSET).use { it.readBytes() }
        val sha = TinyAsrFiles.sha256(bytes)
        assertTrue(sha, sha == TinyAsrModel.VAD_ONNX_SHA256 || sha == TinyAsrModel.VAD_SHA256)
        assertEquals(TinyAsrModel.VAD_ONNX_SHA256, sha)
    }

    @Test fun theModelIsThereOnceItsFilesAre() {
        assertFalse(TinyAsrModel.present(context))
        assertEquals("TinyASR", LocalModel.TinyAsr.title(context))
        assertEquals("TinyASR", TinyAsrModel.label)
        assertEquals(TinyAsrModel.DIR, LocalModel.TinyAsr.folder(context))
        // The download's manifest files (ModelDeletionTest's hold) put the archive there: present, by its size.
        dir.mkdirs()
        File(dir, TINYASR_ARCHIVE).writeBytes(ByteArray(64))
        assertTrue(TinyAsrModel.present(context))
        assertEquals(true to 64L, TinyAsrModel.status(context).let { it.present to it.bytes })
        assertEquals(ModelSize.OnPhone(64), ModelSizes.of(context, LocalModel.TinyAsr, TinyAsrModel.status(context)))
        // Unpacked beside it, the model is what counts.
        File(dir, TinyAsrFiles.MODEL).writeBytes(ByteArray(128))
        assertEquals(true to 128L, TinyAsrModel.status(context).let { it.present to it.bytes })
        File(dir, TINYASR_ARCHIVE).delete()
        assertTrue(TinyAsrModel.present(context))
    }

    @Test fun theModelIsAStandardOneForDiagnosticsAndWritesRussianAndEnglish() {
        assertTrue(RanOn.TinyAsr.standard)
        assertFalse(RanOn.TinyAsr.fallback)
        assertEquals("TinyASR on this phone", ly.anoma.hex.diagnostics.ranOn(RanOn.TinyAsr))
        assertTrue(TinyAsrModel.applies(SpeechOptions(Style.Polished, DictationLanguage.Russian, true)))
        assertTrue(TinyAsrModel.applies(SpeechOptions(Style.Polished, DictationLanguage.English, true)))
        assertFalse(TinyAsrModel.applies(SpeechOptions(Style.Polished, DictationLanguage.German, true)))
    }

    @Test fun aLiveDictationIsNotTimedForTheEnglishModelPicker() {
        val options = SpeechOptions(Style.Polished, DictationLanguage.English, true)
        val times = DictationTimes(DictationPlace.Keyboard, 10_000, 9_000, ModelAtTick.Loaded, 0, true, 0, 100, 200, 300, 10, null,
            RanOn.TinyAsr, 4, null, live = true)
        assertNull(ModelChoice.sample(times, options))
        val decoded = DictationTimes(DictationPlace.Keyboard, 10_000, 9_000, ModelAtTick.Loaded, 0, true, 0, 100, 200, 300, 10, null,
            RanOn.TinyAsr, 4, null)
        assertNotNull(ModelChoice.sample(decoded, options))
    }

    @Test fun liveTypingIsOnByDefaultAndKept() {
        context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit().clear().commit()
        assertTrue(SpeechPreferences(context).liveTyping)
        val preferences = SpeechPreferences(context)
        preferences.liveTyping = false
        assertFalse(preferences.liveTyping)
        assertFalse("the choice is kept whoever reads it", SpeechPreferences(context).liveTyping)
    }
}
