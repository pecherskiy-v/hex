package ly.anoma.hex

import android.content.Context
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import ly.anoma.hex.speech.Microphone
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.typing.TypingPreferences
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Settings › Диктовка › Микрофон: the entry on the Dictation page names the choice, and its own page lists the
 * phone's microphone (the default), Automatic and Headset, a line under each; a tap keeps the choice and comes
 * back to Диктовка, as the other choice pages do. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class MicrophoneSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before fun fresh() { SpeechPreferences(context).microphone = Microphone.Phone }

    private fun settings() {
        compose.runOnUiThread {
            compose.activity.setContentView(ComposeView(compose.activity).apply {
                setContent {
                    HexSettings(Setup(chosen = true), SpeechPreferences(context), TypingPreferences(context),
                        SpeechPhase.Idle, "", null, {}, {}, {}, {}, {})
                }
            })
        }
        compose.waitForIdle()
    }

    /** Settings › Диктовка, where the entry sits between the language and the recording length. */
    private fun dictation() {
        compose.onNodeWithText("Dictation").performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun microphonePage() {
        compose.onNodeWithText("Microphone").performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test fun theEntryNamesThePhoneMicrophoneTheDefaultAndItsPageListsTheThreeChoicesWithALineEach() {
        settings(); dictation()
        compose.onNodeWithText("Microphone").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Phone microphone").performScrollTo().assertIsDisplayed()
        assertEquals(Microphone.Phone, SpeechPreferences(context).microphone)
        microphonePage()
        compose.onNodeWithText("Phone microphone").assertIsDisplayed()
        compose.onNodeWithText("Automatic").assertIsDisplayed()
        compose.onNodeWithText("Headset").assertIsDisplayed()
        compose.onNodeWithText("Always the phone’s own microphone, whatever headset is connected").assertIsDisplayed()
        compose.onNodeWithText("A Bluetooth headset when one is connected, else whatever Android chooses; " +
            "a Bluetooth headset switches to call quality").assertIsDisplayed()
        compose.onNodeWithText("Bluetooth, wired or USB; the phone’s microphone when none is connected. " +
            "A Bluetooth headset switches to call quality").assertIsDisplayed()
    }

    @Test fun choosingHeadsetKeepsItAndComesBackToDictationShowingIt() {
        settings(); dictation(); microphonePage()
        compose.onNodeWithText("Headset").performClick()
        compose.waitForIdle()
        assertEquals(Microphone.Headset, SpeechPreferences(context).microphone)
        // Back on Диктовка: the entry says Headset, and the page's lines are gone.
        compose.onNodeWithText("Microphone").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Headset").assertIsDisplayed()
        compose.onNodeWithText("Bluetooth, wired or USB; the phone’s microphone when none is connected. " +
            "A Bluetooth headset switches to call quality").assertDoesNotExist()
        microphonePage()
        compose.onNodeWithText("Automatic").performClick()
        compose.waitForIdle()
        assertEquals(Microphone.Automatic, SpeechPreferences(context).microphone)
    }

    @Test fun thePageReadsTheChoiceKept() {
        SpeechPreferences(context).microphone = Microphone.Headset
        settings(); dictation()
        compose.onNodeWithText("Headset").performScrollTo().assertIsDisplayed()
        microphonePage()
        compose.onNodeWithText("✓").assertIsDisplayed()
    }
}
