package ly.anoma.hex

import android.content.Context
import android.media.SoundPool
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import ly.anoma.hex.keyboard.ClickSet
import ly.anoma.hex.keyboard.ClickSound
import ly.anoma.hex.keyboard.ClickWavs
import ly.anoma.hex.keyboard.KeyClicks
import ly.anoma.hex.keyboard.TapCounts
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.typing.TypingPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Labs › Keyboard › Key click volume › Звук: a choice sounds its sample, is kept and marked — and the page stays
 * open to try the sets against each other, closed by back alone. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class SettingsSoundSetTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before fun soundAndFeelOn() {
        TypingPreferences(context).apply { keySound = true; haptics = true; soundVolume = 100; clickSet = ClickSet.Click }
        TapCounts.asked.set(0)
    }

    /** Settings' own sample pool, the one a choice loads its letter click into. */
    private fun samplePool(): SoundPool {
        val field = KeyClicks::class.java.getDeclaredField("samples")
        field.isAccessible = true
        return field.get(null) as SoundPool
    }

    @Test fun choosingSoundsTheSampleKeepsItAndStaysOpen() {
        compose.runOnUiThread {
            compose.activity.setContentView(ComposeView(compose.activity).apply {
                setContent {
                    HexSettings(Setup(chosen = true), SpeechPreferences(context), TypingPreferences(context),
                        SpeechPhase.Idle, "", null, {}, {}, {}, {}, {})
                }
            })
        }
        compose.waitForIdle()
        // The set is chosen from Labs › Keyboard › Key click volume's block (Hex RU: our click settings live in
        // upstream Hex's row, no second screen of our own).
        compose.onNodeWithText("Labs").performScrollTo().performClick()
        compose.onNodeWithText("Sound").performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithText("Sound").performClick()
        // Three choices in a row, the page open throughout: Soft twice, then Mechanical keyboard.
        compose.onNodeWithText("Soft").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Soft").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Mechanical keyboard").performClick()
        compose.waitForIdle()
        // The page never left: every set is still there to take another, the last one taken marked ✓.
        compose.onNodeWithText("Typewriter").assertExists()
        compose.onNodeWithText("Drop").assertExists()
        compose.onNodeWithText("✓").assertExists()
        assertEquals(ClickSet.Mechanical, TypingPreferences(context).clickSet)
        // Each tap sounded: the chosen set's letter click in Settings' own sample pool, played as its
        // load lands — a road of Hex's own, which the phone's touch sounds setting doesn't gate.
        val letter = ClickWavs.file(context, ClickSet.Mechanical, ClickSound.Letter).absolutePath
        val pool = shadowOf(samplePool())
        pool.notifyPathLoaded(letter, true)
        assertTrue(pool.wasPathPlayed(letter))
        // Each tap felt as a key press: the keys' own haptic road asked of the vibrator, once a choice.
        assertEquals(3, TapCounts.asked.get())
        // Back alone closes the page, onto Labs again.
        compose.runOnUiThread { compose.activity.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Key click volume").assertExists()
    }
}
