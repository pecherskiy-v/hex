package ly.anoma.hex

import android.content.Context
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import ly.anoma.hex.keyboard.KeyChoice
import ly.anoma.hex.keyboard.KeyDesigns
import ly.anoma.hex.keyboard.KeyGroup
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.speech.WordReplacement
import ly.anoma.hex.typing.AppLanguages
import ly.anoma.hex.typing.OwnHolds
import ly.anoma.hex.typing.TypingPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The other deletions with no way back ask first, each in the same dialog: a word replacement, a key's own holds,
 * the languages remembered for every app, and the Key constructor's choices. Cancel keeps everything; the red
 * button does the deed. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class DeletionConfirmTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before fun nothingKeptYet() {
        listOf("speech", "typing", AppLanguages.FILE).forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        KeyDesigns(context).clear()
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

    /** The dialog's confirm button, told from the page's own entry of the same name by the title beside it. */
    private fun confirm(title: String, text: String) =
        compose.onNode(hasText(text) and hasAnySibling(hasText(title))).performClick()

    @Test fun aWordReplacementIsAskedBeforeItGoes() {
        val speech = SpeechPreferences(context)
        speech.customVocabulary = true
        speech.wordReplacements = listOf(WordReplacement("teh", "the"))
        settings()
        compose.onNodeWithText("Dictation").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Word replacements").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Remove the replacement?").assertExists()
        compose.onNodeWithText("teh → the. To use it again, you’ll have to add it back by hand.").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(listOf(WordReplacement("teh", "the")), SpeechPreferences(context).wordReplacements)
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        confirm("Remove the replacement?", "Remove")
        compose.waitForIdle()
        assertEquals(emptyList<WordReplacement>(), SpeechPreferences(context).wordReplacements)
        compose.onNodeWithText("Remove the replacement?").assertDoesNotExist()
        compose.onNodeWithText("Remove").assertDoesNotExist()
    }

    @Test fun aKeysOwnHoldsAreAskedBeforeTheyGo() {
        OwnHolds(context).put('a', listOf("@"))
        settings()
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        compose.onNodeWithText("Own hold symbols").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Remove the holds of A?").assertExists()
        compose.onNodeWithText("A → @. To use them again, you’ll have to enter them anew.").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(listOf('a' to listOf("@")), OwnHolds(context).entries())
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        confirm("Remove the holds of A?", "Remove")
        compose.waitForIdle()
        assertTrue(OwnHolds(context).entries().isEmpty())
        compose.onNodeWithText("Remove").assertDoesNotExist()
    }

    @Test fun theRememberedLanguagesAreAskedBeforeTheyGo() {
        TypingPreferences(context).rememberAppLanguage = true
        AppLanguages(context).keep("com.example.app", true)
        settings()
        compose.onNodeWithText("Keyboard").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Forget the remembered languages").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Forget the remembered languages?").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(mapOf("com.example.app" to true), AppLanguages(context).kept())
        compose.onNodeWithText("Forget the remembered languages").performScrollTo().performClick()
        compose.waitForIdle()
        confirm("Forget the remembered languages?", "Forget")
        compose.waitForIdle()
        assertTrue(AppLanguages(context).kept().isEmpty())
        // The switch itself stays on: Hex learns the languages anew as the person types.
        assertTrue(TypingPreferences(context).rememberAppLanguage)
    }

    @Test fun theKeyConstructorsChoicesAreAskedBeforeTheyGo() {
        val designs = KeyDesigns(context)
        designs.put(KeyGroup.Letters, null, KeyChoice(fill = 0xFFDC2626.toInt()))
        settings()
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        compose.onNodeWithText("Key constructor").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Reset this choice").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Reset this choice?").assertExists()
        compose.onNodeWithText("Letters: their own shape, colour and transparency go, and they take the board’s again. " +
            "To get them back, you’d have to choose them anew.").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(0xFFDC2626.toInt(), designs.kept(KeyGroup.Letters, null).fill)
        // Reset this choice: the scope's own choice alone goes.
        compose.onNodeWithText("Reset this choice").performScrollTo().performClick()
        compose.waitForIdle()
        confirm("Reset this choice?", "Reset")
        compose.waitForIdle()
        assertEquals(KeyChoice(), designs.kept(KeyGroup.Letters, null))
        // Reset everything: every key's own.
        designs.put(KeyGroup.Service, "space", KeyChoice(fill = 0xFF123456.toInt()))
        compose.onNodeWithText("Reset everything").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Reset everything?").assertExists()
        confirm("Reset everything?", "Reset")
        compose.waitForIdle()
        assertNull(designs.text())
        assertEquals(KeyChoice(), designs.kept(KeyGroup.Service, "space"))
    }
}
