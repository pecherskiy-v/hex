package ly.anoma.hex

import android.content.Context
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import ly.anoma.hex.speech.LocalModel
import ly.anoma.hex.speech.ModelSizes
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.typing.TypingPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.File

/** Settings › Диктовка › модель на телефоне: «Удалить» never deletes at once. The dialog names the model and
 * the size it takes on the phone, says what getting it back takes and — when it was the model chosen — what
 * dictation switches to; Cancel leaves everything as it was, and the red Delete removes the files, moves the
 * choice and says so in a Toast. Fluid Speech Pro's own card asks the same question. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class ModelDeletionDialogTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context: Context = RuntimeEnvironment.getApplication()
    private val models: File get() = File(context.getExternalFilesDir(null), "models")

    @Before fun aPhoneHoldingGigaAmDev() {
        models.deleteRecursively()
        context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit().clear().commit()
        hold(LocalModel.GigaAmDev, 2_500_000)
        LocalModel.write(context, LocalModel.GigaAmDev)
    }

    @After fun noModelsLeft() { models.deleteRecursively() }

    /** The model's files on the phone: the first one [bytes] long, the rest a byte each — 3 MB whole. */
    private fun hold(model: LocalModel, bytes: Int = 1) {
        val dir = File(models, model.dir!!).apply { mkdirs() }
        ModelSizes.manifest(context, model)!!.files.forEachIndexed { i, file ->
            File(dir, file.name).writeBytes(ByteArray(if (i == 0) bytes else 1))
        }
    }

    private fun settings() {
        compose.runOnUiThread {
            val view = ComposeView(compose.activity).apply {
                setContent {
                    HexSettings(Setup(chosen = true), SpeechPreferences(context), TypingPreferences(context),
                        SpeechPhase.Idle, "", null, {}, {}, {}, {}, {})
                }
            }
            check(view.parent == null)
            compose.activity.setContentView(view)
        }
        compose.waitForIdle()
    }

    private fun dictation() {
        settings()
        compose.onNodeWithText("Dictation").performScrollTo().performClick()
        compose.waitForIdle()
    }

    private val alone = "Dictation will be left with no model on this phone: only while the server answers."
    private val again = "To use it again, you’ll have to download it once more."

    @Test fun cancelKeepsTheModelTheFilesAndTheChoice() {
        dictation()
        compose.onNodeWithText("Delete model").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Delete model?").assertExists()
        compose.onNodeWithText("GigaAM-Dev, 3 MB on this phone. $again $alone").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Delete model?").assertDoesNotExist()
        assertTrue(LocalModel.GigaAmDev.recognizer.present(context))
        assertEquals(LocalModel.GigaAmDev, LocalModel.read(context))
        assertNull(ShadowToast.getTextOfLatestToast())
    }

    @Test fun deleteRemovesTheFilesMovesTheChoiceAndSaysSo() {
        dictation()
        compose.onNodeWithText("Delete model").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Delete model?").assertDoesNotExist()
        assertFalse(LocalModel.GigaAmDev.recognizer.present(context))
        assertEquals(LocalModel.None, LocalModel.read(context))
        // The Delete entry is gone with the files — no restart needed — and the message came.
        compose.onNodeWithText("Delete model").assertDoesNotExist()
        assertEquals("Model GigaAM-Dev deleted", ShadowToast.getTextOfLatestToast())
    }

    @Test fun withFluidOnThePhoneTheQuestionNamesItAsTheSwitch() {
        hold(LocalModel.Fluid)
        dictation()
        // Two entries carry the name — the list's for GigaAM-Dev and Fluid Speech Pro's card's below it: the first.
        compose.onAllNodesWithText("Delete model")[0].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("GigaAM-Dev, 3 MB on this phone. $again Dictation will switch to Fluid Speech Pro.").assertExists()
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        assertFalse(LocalModel.GigaAmDev.recognizer.present(context))
        assertTrue(LocalModel.Fluid.recognizer.present(context))
        assertEquals(LocalModel.Fluid, LocalModel.read(context))
        // The chosen row shows the switch, and Fluid's own Delete is still there for its own question.
        compose.onAllNodesWithText("Delete model")[0].assertExists()
        assertEquals("Model GigaAM-Dev deleted", ShadowToast.getTextOfLatestToast())
    }

    @Test fun fluidsOwnCardAsksTheSameQuestion() {
        models.deleteRecursively()
        hold(LocalModel.Fluid, 2_500_000)
        LocalModel.write(context, LocalModel.Fluid)
        dictation()
        compose.onNodeWithText("Delete model").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Delete model?").assertExists()
        compose.onNodeWithText("Fluid Speech Pro, 3 MB on this phone. $again $alone").assertExists()
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        assertFalse(LocalModel.Fluid.recognizer.present(context))
        assertEquals(LocalModel.None, LocalModel.read(context))
        compose.onNodeWithText("Delete model").assertDoesNotExist()
        assertEquals("Model Fluid Speech Pro deleted", ShadowToast.getTextOfLatestToast())
    }
}
