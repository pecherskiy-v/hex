package ly.anoma.hex

import android.content.Context
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import ly.anoma.hex.keyboard.KeyDesigns
import ly.anoma.hex.keyboard.KeyGroup
import ly.anoma.hex.keyboard.KeyboardBackground
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.typing.TypingPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Оформление › Конструктор клавиш и Фон клавиатуры: «По умолчанию» — первый круг палитры, перечёркнутый —
 * берёт цвет своего назад. Ничего не остаётся сохранённым (ни цвета, совпадающего с темой), и клавиши
 * снова берут цвет из темы, меняясь вместе с ней. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class KeyForgeDefaultColorTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before fun nothingKeptYet() {
        context.getSharedPreferences(TypingPreferences.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** The settings over the page's own preferences, never a view into a holder that holds it. */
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

    @Test fun defaultTakesTheFillAndTheInkOfOneSOwnBack() {
        settings()
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        compose.onNodeWithText("Key constructor").performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithText("Key constructor").performClick()
        compose.waitForIdle()
        val designs = KeyDesigns(context)
        // A colour of one's own, chosen from the palette: kept for the group, and for the label's ink.
        compose.onAllNodesWithContentDescription("#DC2626")[0].apply { performScrollTo(); performClick() }
        compose.waitForIdle()
        assertEquals(0xFFDC2626.toInt(), designs.kept(KeyGroup.Letters, null).fill)
        compose.onAllNodesWithContentDescription("#DC2626")[1].apply { performScrollTo(); performClick() }
        compose.waitForIdle()
        assertEquals(0xFFDC2626.toInt(), designs.kept(KeyGroup.Letters, null).ink)
        // «По умолчанию» takes each back: nothing of one's own kept — the JSON carries no fill, no ink —
        // so the keys take the theme's colours again and move with it when the theme changes.
        compose.onAllNodesWithContentDescription("Default")[0].apply { performScrollTo(); performClick() }
        compose.waitForIdle()
        assertNull(designs.kept(KeyGroup.Letters, null).fill)
        compose.onAllNodesWithContentDescription("Default")[1].apply { performScrollTo(); performClick() }
        compose.waitForIdle()
        assertNull(designs.kept(KeyGroup.Letters, null).ink)
        val kept = designs.text()!!
        assertFalse(kept, kept.contains("fill") || kept.contains("ink"))
    }

    @Test fun defaultTakesTheBackgroundColourOfOneSOwnBack() {
        TypingPreferences(context).apply {
            background = KeyboardBackground.Color; backgroundColor = 0xFF123456.toInt()
        }
        settings()
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        compose.onNodeWithText("Keyboard background").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("#DC2626")[0].apply { performScrollTo(); performClick() }
        compose.waitForIdle()
        assertEquals(0xFFDC2626.toInt(), TypingPreferences(context).backgroundColor)
        // The board's colour of one's own taken back the same way: the key itself gone — null read, not
        // a colour that matches the theme — the theme's own board playing until one is kept again.
        compose.onAllNodesWithContentDescription("Default")[0].apply { performScrollTo(); performClick() }
        compose.waitForIdle()
        val typing = TypingPreferences(context)
        assertNull(typing.backgroundColor)
        assertFalse(context.getSharedPreferences(TypingPreferences.PREFS, Context.MODE_PRIVATE)
            .contains(TypingPreferences.BACKGROUND_COLOR))
    }
}
