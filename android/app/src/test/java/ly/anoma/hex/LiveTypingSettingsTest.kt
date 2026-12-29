package ly.anoma.hex

import android.content.Context
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import ly.anoma.hex.speech.LocalModel
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.typing.TypingPreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Settings › Диктовка › Ввод в реальном времени: the switch sits beside the model list while TinyASR is the chosen
 * model, on by default with its one line, and goes with another model — its value kept for when TinyASR is chosen again. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class LiveTypingSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before fun tinyAsrChosen() { LocalModel.write(context, LocalModel.TinyAsr) }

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

    private fun dictation() {
        compose.onNodeWithText("Dictation").performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test fun theSwitchIsThereWithItsLineWhileTinyAsrIsChosenAndGoesWithAnotherModel() {
        settings()
        dictation()
        compose.onNodeWithText("Live typing").performScrollTo().assertIsOn()
        compose.onNodeWithText("Words appear in the field while you speak", substring = true).assertExists()
        // TinyASR's row says what it writes, as the other rows do.
        compose.onNodeWithText("Russian and English, typing live as you speak", substring = true).assertExists()
        // Another model: the switch is gone, the choice kept.
        compose.onNodeWithText("No fallback model").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Live typing").assertDoesNotExist()
        assertTrue(SpeechPreferences(context).liveTyping)
        assertFalse(LocalModel.read(context) == LocalModel.TinyAsr)
    }

    @Test fun theSwitchReadsTheValueItKeptAndChangesIt() {
        SpeechPreferences(context).liveTyping = false
        settings()
        dictation()
        compose.onNodeWithText("Live typing").performScrollTo().assertIsOff()
        compose.onNodeWithText("Live typing").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Live typing").assertIsOn()
        assertTrue(SpeechPreferences(context).liveTyping)
    }
}
