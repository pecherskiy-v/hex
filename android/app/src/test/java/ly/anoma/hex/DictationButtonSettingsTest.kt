package ly.anoma.hex

import android.content.Context
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import ly.anoma.hex.bubble.DictationBubble
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.typing.TypingPreferences
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Settings › Диктовка › Плавающая кнопка диктовки: the switch is there, prominent at the top, and is no longer in
 * Labs. Its value is the same preference it always was, so a person's old choice survives the move. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class DictationButtonSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before fun theSwitchOff() { DictationBubble.setEnabled(context, false) }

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

    @Test fun theSwitchIsInDictationAndNotInLabs() {
        settings()
        compose.onNodeWithText("Dictation").performScrollTo().performClick()
        compose.waitForIdle()
        // Prominent: the switch and its description are on the page.
        compose.onNodeWithText("Floating dictation button").assertExists()
        compose.onNodeWithText("A round button over other apps", substring = true).assertExists()
        // Back Home, then Labs: the switch is not there any more.
        compose.runOnUiThread { compose.activity.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Labs").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Floating dictation button").assertDoesNotExist()
    }

    @Test fun theSwitchReadsTheValueItAlreadyHad() {
        // The same key in the same preferences: what was chosen before the move stays chosen.
        context.getSharedPreferences(DictationBubble.PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", true).commit()
        settings()
        compose.onNodeWithText("Dictation").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Floating dictation button").assertIsOn()
        assertTrue(DictationBubble.enabled(context))
    }
}
