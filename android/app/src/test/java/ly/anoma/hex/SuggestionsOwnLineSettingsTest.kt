package ly.anoma.hex

import android.content.Context
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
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

/** Settings › Оформление › Top row › Suggestions on their own line: on by default with its one line, turning off gives the
 * single strip again; with Keyboard tools off it waits, as the rows below it do; and Labs › Keyboard › Keyboard tools
 * between words, pointless with two lines, is switched off itself and says why. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class SuggestionsOwnLineSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before fun defaults() {
        TypingPreferences(context).keyboardTools = true
        TypingPreferences(context).suggestionsOwnLine = true
    }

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

    /** Settings › Оформление › Top row, where the strip's buttons are. */
    private fun topRow() {
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Top row").performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test fun theSwitchIsOnByDefaultWithItsLineAndTurnsOff() {
        settings(); topRow()
        compose.onNodeWithText("Suggestions on their own line").performScrollTo().assertIsOn()
        compose.onNodeWithText("Word suggestions show in a line above the tools", substring = true).assertExists()
        compose.onNodeWithText("The buttons have their own line under the suggestions", substring = true).assertExists()
        compose.onNodeWithText("Suggestions on their own line").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Suggestions on their own line").assertIsOff()
        assertFalse(TypingPreferences(context).suggestionsOwnLine)
        compose.onNodeWithText("The buttons show in the suggestion strip while it has nothing else to show").assertExists()
    }

    @Test fun theSwitchReadsTheValueItKept() {
        TypingPreferences(context).suggestionsOwnLine = false
        settings(); topRow()
        compose.onNodeWithText("Suggestions on their own line").performScrollTo().assertIsOff()
        compose.onNodeWithText("Suggestions on their own line").performClick()
        compose.waitForIdle()
        assertTrue(TypingPreferences(context).suggestionsOwnLine)
    }

    @Test fun withKeyboardToolsOffTheSwitchWaits() {
        TypingPreferences(context).keyboardTools = false
        settings(); topRow()
        compose.onNodeWithText("Suggestions on their own line").performScrollTo().assertIsNotEnabled()
        assertTrue(TypingPreferences(context).suggestionsOwnLine) // kept for when the tools come back
    }

    @Test fun theToolsBetweenWordsLabIsSwitchedOffWithTheLineAndSaysWhy() {
        settings()
        compose.onNodeWithText("Labs").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Keyboard tools between words").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("With Suggestions on their own line (Top row) the tools always have their line", substring = true).assertExists()
        // The line off: the lab is a switch again, with its own words.
        TypingPreferences(context).suggestionsOwnLine = false
        settings()
        compose.onNodeWithText("Labs").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Keyboard tools between words").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("After a sentence ends, the strip shows the top row", substring = true).assertExists()
    }
}
