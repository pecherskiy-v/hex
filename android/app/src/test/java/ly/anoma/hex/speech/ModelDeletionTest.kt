package ly.anoma.hex.speech

import android.content.Context
import android.content.res.Configuration
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.util.Locale

/** Deleting a model on the phone asks first, in words made of the facts alone: the model by name, the size it
 * takes, what getting it back takes — and, when it was chosen, what dictation switches to. After the deed one
 * message says what went; GigaAM v3's retirement says so too, once, with or without files to remove. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class ModelDeletionTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val models: File get() = File(context.getExternalFilesDir(null), "models")
    private val russian: Context get() = context.createConfigurationContext(
        Configuration(context.resources.configuration).apply { setLocale(Locale("ru")) })

    @Before fun nothingHeld() {
        models.deleteRecursively()
        context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** The model's files on the phone, one byte each. */
    private fun hold(model: LocalModel) {
        val dir = File(models, model.dir!!).apply { mkdirs() }
        ModelSizes.manifest(context, model)!!.files.forEach { File(dir, it.name).writeText("x") }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    // The question --------------------------------------------------------------------------------------------------

    @Test fun theQuestionNamesTheModelAndItsSizeInBothLanguages() {
        assertEquals("GigaAM-Dev, 242 MB on this phone. To use it again, you’ll have to download it once more.",
            ModelDeletion.question(context, LocalModel.GigaAmDev, 242_000_000L, chosen = false, fallback = null))
        assertEquals("GigaAM-Dev, 242 МБ на телефоне. Чтобы снова пользоваться ею, её придётся скачать заново.",
            ModelDeletion.question(russian, LocalModel.GigaAmDev, 242_000_000L, chosen = false, fallback = null))
    }

    @Test fun aChosenModelSaysWhatDictationSwitchesTo() {
        hold(LocalModel.Fluid)
        val fallback = ModelDeletion.fallback(context, LocalModel.GigaAmDev)
        assertEquals(LocalModel.Fluid, fallback)
        assertEquals("GigaAM-Dev, 242 MB on this phone. To use it again, you’ll have to download it once more. " +
            "Dictation will switch to Fluid Speech Pro.",
            ModelDeletion.question(context, LocalModel.GigaAmDev, 242_000_000L, chosen = true, fallback = fallback))
        assertEquals("GigaAM-Dev, 242 МБ на телефоне. Чтобы снова пользоваться ею, её придётся скачать заново. " +
            "Диктовка перейдёт на Fluid Speech Pro.",
            ModelDeletion.question(russian, LocalModel.GigaAmDev, 242_000_000L, chosen = true, fallback = fallback))
    }

    @Test fun theLastModelSaysDictationIsLeftWithNone() {
        assertEquals("GigaAM-Dev, 242 MB on this phone. To use it again, you’ll have to download it once more. " +
            "Dictation will be left with no model on this phone: only while the server answers.",
            ModelDeletion.question(context, LocalModel.GigaAmDev, 242_000_000L, chosen = true, fallback = LocalModel.None))
        assertEquals("GigaAM-Dev, 242 МБ на телефоне. Чтобы снова пользоваться ею, её придётся скачать заново. " +
            "Диктовка останется без модели на телефоне: только пока отвечает сервер.",
            ModelDeletion.question(russian, LocalModel.GigaAmDev, 242_000_000L, chosen = true, fallback = LocalModel.None))
    }

    @Test fun theFallbackIsFluidThenTheFirstOtherModelThenNone() {
        assertEquals(LocalModel.None, ModelDeletion.fallback(context, LocalModel.GigaAmDev))
        hold(LocalModel.WhisperTiny)
        assertEquals(LocalModel.WhisperTiny, ModelDeletion.fallback(context, LocalModel.GigaAmDev))
        // Fluid Speech Pro comes first whenever it is on the phone.
        hold(LocalModel.Fluid)
        assertEquals(LocalModel.Fluid, ModelDeletion.fallback(context, LocalModel.GigaAmDev))
        // Fluid itself deleted: the first other model of the list, never itself.
        assertEquals(LocalModel.WhisperTiny, ModelDeletion.fallback(context, LocalModel.Fluid))
        assertEquals(LocalModel.Fluid, ModelDeletion.fallback(context, LocalModel.WhisperTiny))
        // A model alone on the phone is no fallback to itself.
        models.deleteRecursively()
        hold(LocalModel.GigaAmDev)
        assertEquals(LocalModel.None, ModelDeletion.fallback(context, LocalModel.GigaAmDev))
    }

    @Test fun theBytesAreTheFootprintOnThePhonePartsIncluded() {
        hold(LocalModel.GigaAmDev)
        File(models, "${GigaAmDev.DIR}/config.json").writeBytes(ByteArray(2_500_000))
        assertEquals(2_500_004L, ModelDeletion.bytes(context, LocalModel.GigaAmDev, GigaAmDev.status(context)))
        // A model whose files aren't whole: whatever is there, a download's parts too, is what the question names.
        models.deleteRecursively()
        val parts = File(models, "${FluidModelFiles.STAGING}-${GigaAmDev.DIR}").apply { mkdirs() }
        File(parts, "config.json.part").writeBytes(ByteArray(1_000))
        assertEquals(1_000L, ModelDeletion.bytes(context, LocalModel.GigaAmDev, GigaAmDev.status(context)))
        // Nothing at all: no bytes.
        assertEquals(0L, ModelDeletion.bytes(context, LocalModel.Whisper, WhisperSmall.status(context)))
    }

    @Test fun theModelsAreNamedAsTheListNamesThem() {
        assertEquals("GigaAM-Dev", LocalModel.GigaAmDev.title(context))
        assertEquals("Fluid Speech Pro", LocalModel.Fluid.title(context))
        assertEquals("Your own model", LocalModel.Custom.title(context))
        assertEquals("No fallback model", LocalModel.None.title(context))
        assertEquals(CustomTdt.DIR, LocalModel.Custom.folder(context))
        // A link to a Whisper file names that model, and its folder is the file's.
        LocalModel.setCustomUrl(context, "https://example.com/ggml-small-q5_1.bin")
        assertEquals(OwnWhisper.model("ggml-small-q5_1.bin").label, LocalModel.Custom.title(context))
        assertEquals(OwnWhisper.DIR, LocalModel.Custom.folder(context))
        assertEquals("Model " + OwnWhisper.model("ggml-small-q5_1.bin").label + " deleted",
            ModelDeletion.deleted(context, LocalModel.Custom))
        LocalModel.setCustomUrl(context, "")
        assertEquals("Your own model deleted", ModelDeletion.deleted(context, LocalModel.Custom))
        assertEquals("Model GigaAM-Dev deleted", ModelDeletion.deleted(context, LocalModel.GigaAmDev))
    }

    // The deed ------------------------------------------------------------------------------------------------------

    @Test fun deleteRemovesTheFilesMovesTheChoiceAndSaysSo() {
        hold(LocalModel.GigaAmDev); hold(LocalModel.Fluid)
        LocalModel.write(context, LocalModel.GigaAmDev)
        ModelDeletion.delete(context, LocalModel.GigaAmDev)
        assertFalse(LocalModel.GigaAmDev.recognizer.present(context))
        assertFalse(FluidModelDownload.hasFiles(context, GigaAmDev.DIR))
        assertTrue(LocalModel.Fluid.recognizer.present(context))
        assertEquals(LocalModel.Fluid, LocalModel.read(context))
        idle()
        assertEquals("Model GigaAM-Dev deleted", ShadowToast.getTextOfLatestToast())
    }

    @Test fun deletingTheLastChosenModelChoosesNone() {
        hold(LocalModel.GigaAmDev)
        LocalModel.write(context, LocalModel.GigaAmDev)
        ModelDeletion.delete(context, LocalModel.GigaAmDev)
        assertEquals(LocalModel.None, LocalModel.read(context))
    }

    @Test fun deletingAModelNotChosenKeepsTheChoice() {
        hold(LocalModel.GigaAmDev)
        LocalModel.write(context, LocalModel.Whisper)
        ModelDeletion.delete(context, LocalModel.GigaAmDev)
        assertEquals(LocalModel.Whisper, LocalModel.read(context))
    }

    @Test fun deleteTakesThePartsToo() {
        val parts = File(models, "${FluidModelFiles.STAGING}-${WhisperSmall.DIR}").apply { mkdirs() }
        File(parts, "ggml-small-q5_1.bin.part").writeText("x")
        ModelDeletion.delete(context, LocalModel.Whisper)
        assertFalse(FluidModelDownload.hasFiles(context, WhisperSmall.DIR))
    }

    // FluidModelDownload.delete and footprint ----------------------------------------------------------------------

    @Test fun deleteSaysWhetherAnythingWasThereAndIsGoneNow() {
        assertFalse(FluidModelDownload.delete(context, GigaAmDev.DIR))
        hold(LocalModel.GigaAmDev)
        val parts = File(models, "${FluidModelFiles.STAGING}-${GigaAmDev.DIR}").apply { mkdirs() }
        File(parts, "config.json.part").writeBytes(ByteArray(1_000))
        assertEquals(1_005L, FluidModelDownload.footprint(context, GigaAmDev.DIR))
        assertTrue(FluidModelDownload.delete(context, GigaAmDev.DIR))
        assertEquals(0L, FluidModelDownload.footprint(context, GigaAmDev.DIR))
        assertFalse(parts.exists())
    }

    // GigaAM v3's retirement ----------------------------------------------------------------------------------------

    @Test fun theRetirementMessageTellsOfTheFilesWhenThereWereAny() {
        assertEquals("GigaAM v3 is replaced by GigaAM v4, its old files deleted", ModelDeletion.replaced(context, true))
        assertEquals("GigaAM v3 is replaced by GigaAM v4", ModelDeletion.replaced(context, false))
        assertEquals("GigaAM v3 заменена на GigaAM v4, старые файлы удалены", ModelDeletion.replaced(russian, true))
        assertEquals("GigaAM v3 заменена на GigaAM v4", ModelDeletion.replaced(russian, false))
    }

    /** The retirement's message, once the cleanup thread has had its turn: the main looper idled until it lands. */
    private fun retirementMessage(): String? {
        val until = System.currentTimeMillis() + 10_000
        while (ShadowToast.getTextOfLatestToast() == null && System.currentTimeMillis() < until) { idle(); Thread.sleep(20) }
        idle()
        return ShadowToast.getTextOfLatestToast()
    }

    @Test fun readingTheOldChoiceRemovesV3sFilesAndTellsOnce() {
        val v3 = File(models, LocalModel.RETIRED_V3_KEY).apply { mkdirs() }
        File(v3, "encoder-model.onnx").writeText("x")
        context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit().putString(LocalModel.PREF, "gigaam").commit()
        assertEquals(LocalModel.GigaAmV4, LocalModel.read(context))
        assertEquals("GigaAM v3 is replaced by GigaAM v4, its old files deleted", retirementMessage())
        assertFalse(v3.exists())
        assertEquals(1, ShadowToast.shownToastCount())
        // Read again: v4, with no second message.
        assertEquals(LocalModel.GigaAmV4, LocalModel.read(context))
        idle()
        assertEquals(1, ShadowToast.shownToastCount())
    }

    @Test fun aPhoneWithoutV3FilesIsToldOfTheMoveAlone() {
        context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit().putString(LocalModel.PREF, "gigaam").commit()
        LocalModel.read(context)
        assertEquals("GigaAM v3 is replaced by GigaAM v4", retirementMessage())
    }
}
