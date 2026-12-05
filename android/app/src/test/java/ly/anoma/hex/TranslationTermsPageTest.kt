package ly.anoma.hex

import android.content.Context
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.typing.TypingPreferences
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The translator's «Условия перевода»: Google's translation disclaimer, in full, on its own page. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class TranslationTermsPageTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context: Context = RuntimeEnvironment.getApplication()

    @Test fun thePageShowsGooglesDisclaimerInFull() {
        compose.runOnUiThread {
            compose.activity.setContentView(ComposeView(compose.activity).apply {
                setContent {
                    HexSettings(Setup(chosen = true), SpeechPreferences(context), TypingPreferences(context),
                        SpeechPhase.Idle, "", null, {}, {}, {}, {}, {},
                        startPage = MainActivity.PAGE_TRANSLATION_TERMS)
                }
            })
        }
        compose.waitForIdle()
        compose.onNodeWithText("Translation terms").assertExists()
        compose.onNodeWithText("THIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE.", substring = true).assertExists()
        compose.onNodeWithText("THE GOOGLE PRIVACY POLICY AND TERMS OF SERVICE APPLY.", substring = true).assertExists()
    }
}
