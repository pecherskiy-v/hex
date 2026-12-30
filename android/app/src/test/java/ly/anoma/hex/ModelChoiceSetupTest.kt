package ly.anoma.hex

import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import ly.anoma.hex.speech.FluidModelDownload
import ly.anoma.hex.speech.FluidModelState
import ly.anoma.hex.speech.LocalModel
import ly.anoma.hex.speech.TinyAsrModel
import ly.anoma.hex.speech.setupModels
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A fresh phone picks its model: setup's step lists every one there is to download, nothing comes down before a tap,
 * and with a model on the phone — whichever — no page asks for Fluid Speech Pro any more. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-w400dp-h1600dp")
class ModelChoiceSetupTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context: Context = RuntimeEnvironment.getApplication()

    @After fun stop() { FluidModelDownload.cancel(context) }

    private fun open(page: Int, check: () -> Unit) {
        context.getSharedPreferences("setup", Context.MODE_PRIVATE).edit().putInt("page", page).commit()
        ActivityScenario.launch(MainActivity::class.java).use { compose.waitForIdle(); check() }
    }
    private fun tinyAsrOnPhone() {
        LocalModel.write(context, LocalModel.TinyAsr)
        File(context.getExternalFilesDir(null), "models/${TinyAsrModel.DIR}").apply { mkdirs() }
            .resolve("en-ru-uk.tzf").writeBytes(byteArrayOf(1))
    }

    @Test fun theStepListsEveryModelAndDownloadsNothingByItself() = open(4) {
        compose.onNodeWithText("Choose a speech model").assertExists()
        setupModels { 0 }.forEach { compose.onNodeWithText(it.title(context)).performScrollTo().assertExists() }
        assertEquals(FluidModelState.Idle, FluidModelDownload.state)
    }

    @Test fun mobileDataIsAskedAboutBeforeThePickedModelComesDown() = open(4) {
        // Robolectric's network is metered, as a phone on mobile data is.
        compose.onNodeWithText("TinyASR").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("About 33 MB. Download over mobile data?").assertExists()
        assertFalse(FluidModelDownload.state.active)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        compose.onNodeWithText("Download").performClick()
        compose.waitForIdle()
        assertEquals(LocalModel.TinyAsr, LocalModel.read(context))
        assertEquals(TinyAsrModel.DIR, FluidModelDownload.target)
        assertTrue(FluidModelDownload.state.active)
        compose.onNodeWithText("Another model").performClick()
        compose.waitForIdle()
        assertFalse(FluidModelDownload.state.active)
        compose.onNodeWithText("Choose a speech model").assertExists()
    }

    @Test fun homeOffersTheListOnlyWhileNoModelIsOnThePhone() = open(3) {
        compose.onNodeWithText("Download the speech model").assertExists()
        compose.onNodeWithText("Choose").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Another model").assertDoesNotExist()
        compose.onNodeWithText("TinyASR").performScrollTo().assertExists()
    }

    @Test fun aNewPhoneHasTheFieldToTryTheKeyboardOnHome() = open(3) {
        compose.onNodeWithText("Test keyboard…").performScrollTo().assertExists()
    }

    @Test fun withTinyAsrOnThePhoneNothingAsksForAnotherModel() {
        tinyAsrOnPhone()
        open(3) {
            compose.onNodeWithText("Download the speech model").assertDoesNotExist()
            compose.onNodeWithText("Dictation").performScrollTo().performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Model not loaded", substring = true).assertDoesNotExist()
            compose.onNodeWithText("Download model").assertDoesNotExist()
        }
    }
}
