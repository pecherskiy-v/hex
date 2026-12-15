package ly.anoma.hex.speech

import android.content.Context
import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

/** The sizes Settings › Dictation's model list shows: a manifest's sum rounded to the nearest 10 MB before a
 * download, the files' footprint in whole megabytes once they are on the phone, and for a GigaAM variant whose
 * encoder a sibling already holds, the bytes still to fetch. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class ModelSizesTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val models: File get() = File(context.getExternalFilesDir(null), "models")

    @Before fun noModels() { models.deleteRecursively() }

    /** Puts a model's files on the phone: one byte each, enough for the presence check and a known footprint. */
    private fun hold(model: LocalModel) {
        val dir = File(models, model.dir!!).apply { mkdirs() }
        ModelSizes.manifest(context, model)!!.files.forEach { file -> File(dir, file.name).writeText("x") }
    }

    // Rounding ------------------------------------------------------------------------------------------------------

    @Test fun aboutRoundsToTheNearestTenMegabytes() {
        // The models' own sums: GigaAM's 254 MB says 250, Whisper small's 190 stays 190, tiny's 32 says 30 and
        // Fluid's 801 says 800; a half rounds up to the ten above.
        assertEquals(250, ModelSizes.approxMb(254_022_226))
        assertEquals(190, ModelSizes.approxMb(190_085_487))
        assertEquals(30, ModelSizes.approxMb(32_152_673))
        assertEquals(800, ModelSizes.approxMb(800_986_095))
        assertEquals(240, ModelSizes.approxMb(244_999_999))
        assertEquals(250, ModelSizes.approxMb(245_000_000))
    }

    @Test fun theFootprintCountsWholeMegabytes() {
        assertEquals(254, ModelSizes.wholeMb(254_022_226))
        assertEquals(7, ModelSizes.wholeMb(7_319_079))
        assertEquals(32, ModelSizes.wholeMb(32_152_673))
        assertEquals(242, ModelSizes.wholeMb(242_000_000))
        assertEquals(1, ModelSizes.wholeMb(1_400_000))
        assertEquals(2, ModelSizes.wholeMb(1_500_000))
    }

    // What is left to fetch -----------------------------------------------------------------------------------------

    @Test fun theBundledManifestsNameEachModelsFilesAndSums() {
        val fluid = ModelSizes.manifest(context, LocalModel.Fluid)!!
        assertEquals(listOf("config.json", "decoder_joint-model.int8.onnx", "decoder_joint-model.int8.onnx.data",
            "encoder-model.int8.onnx", "encoder-model.int8.onnx.data", "nemo128.onnx", "vocab.txt"), fluid.files.map { it.name })
        assertEquals(800_986_095L, fluid.bytes)
        val small = ModelSizes.manifest(context, LocalModel.Whisper)!!
        assertEquals(listOf("ggml-small-q5_1.bin"), small.files.map { it.name })
        assertEquals(190_085_487L, small.bytes)
        val tiny = ModelSizes.manifest(context, LocalModel.WhisperTiny)!!
        assertEquals(listOf("ggml-tiny-q5_1.bin"), tiny.files.map { it.name })
        assertEquals(32_152_673L, tiny.bytes)
    }

    @Test fun aGigaAmVariantWhoseSiblingHoldsTheEncoderHasOnlyItsHeadLeft() {
        val v4 = ModelSizes.manifest(context, LocalModel.GigaAmV4)!!
        val dev = ModelSizes.manifest(context, LocalModel.GigaAmDev)!!
        val tenK = ModelSizes.manifest(context, LocalModel.GigaAmDev10K)!!
        // The encoder, vocab and config are one file in all three; the decoder and joint are each variant's own.
        assertEquals(7_319_079L, ModelSizes.left(dev, v4))
        assertEquals(7_319_079L, ModelSizes.left(v4, tenK))
        assertEquals(7_319_079L, ModelSizes.left(tenK, dev))
        // A manifest shares everything with itself: nothing is left.
        assertEquals(0L, ModelSizes.left(v4, v4))
    }

    @Test fun whisperModelsShareNothing() {
        val small = ModelSizes.manifest(context, LocalModel.Whisper)!!
        val tiny = ModelSizes.manifest(context, LocalModel.WhisperTiny)!!
        assertEquals(small.bytes, ModelSizes.left(small, tiny))
        assertEquals(tiny.bytes, ModelSizes.left(tiny, small))
    }

    // The row's size ------------------------------------------------------------------------------------------------

    @Test fun aModelOnThePhoneSaysItsFootprint() {
        hold(LocalModel.GigaAmV4)
        // Five files of one byte each: the footprint is the files' own, not the manifest's sum.
        assertEquals(ModelSize.OnPhone(5L), ModelSizes.of(context, LocalModel.GigaAmV4, GigaAmV4.status(context)))
    }

    @Test fun aModelNotOnThePhoneSaysItsManifestWhole() {
        assertEquals(ModelSize.Ahead(254_022_226L, null), ModelSizes.of(context, LocalModel.GigaAmV4, GigaAmV4.status(context)))
        assertEquals(ModelSize.Ahead(190_085_487L, null), ModelSizes.of(context, LocalModel.Whisper, WhisperSmall.status(context)))
        assertEquals(ModelSize.Ahead(800_986_095L, null), ModelSizes.of(context, LocalModel.Fluid, FluidSpeechPro.status(context)))
    }

    @Test fun aGigaAmWithASiblingOnThePhoneSaysOnlyWhatIsLeft() {
        hold(LocalModel.GigaAmV4)
        assertEquals(ModelSize.Ahead(254_022_226L, 7_319_079L),
            ModelSizes.of(context, LocalModel.GigaAmDev, GigaAmDev.status(context)))
        assertEquals(ModelSize.Ahead(254_022_226L, 7_319_079L),
            ModelSizes.of(context, LocalModel.GigaAmDev10K, GigaAmDev10K.status(context)))
        // v4 itself is on the phone: its own row says its files' footprint, not what a download would cost.
        assertEquals(ModelSize.OnPhone(5L), ModelSizes.of(context, LocalModel.GigaAmV4, GigaAmV4.status(context)))
    }

    @Test fun thePersonsOwnModelHasNoSizeUntilItIsOnThePhone() {
        assertEquals(ModelSize.Unknown, ModelSizes.of(context, LocalModel.Custom, CustomTdt.status(context)))
        assertEquals(ModelSize.Unknown, ModelSizes.of(context, LocalModel.None, null))
        // Once its file is there, the row says its footprint.
        val file = "ggml-small-q5_1.bin"
        File(models, OwnWhisper.DIR).apply { mkdirs() }
        File(models, "${OwnWhisper.DIR}/$file").writeBytes(ByteArray(1_000_000))
        assertEquals(ModelSize.OnPhone(1_000_000L),
            ModelSizes.of(context, LocalModel.Custom, OwnWhisper.model(file).status(context)))
    }

    // The words -----------------------------------------------------------------------------------------------------

    @Test fun theSizeLinesAreWordedInBothLanguages() {
        val russian = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(Locale("ru")) })
        fun lines(app: Context) = listOf(
            ModelSizes.note(app, ModelSize.Ahead(254_022_226L, null)),
            ModelSizes.note(app, ModelSize.Ahead(254_022_226L, 7_319_079L)),
            ModelSizes.note(app, ModelSize.OnPhone(254_022_226L)),
            ModelSizes.note(app, ModelSize.Unknown),
        )
        assertEquals(listOf("~250 MB", "only ~7 MB to download", "downloaded · 254 MB", null), lines(context))
        assertEquals(listOf("около 250 МБ", "скачать нужно лишь ~7 МБ", "скачана · 254 МБ", null), lines(russian))
    }
}
