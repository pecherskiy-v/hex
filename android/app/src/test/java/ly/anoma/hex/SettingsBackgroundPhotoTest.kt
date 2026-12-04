package ly.anoma.hex

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.widget.EditText
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import java.io.File
import kotlinx.coroutines.runBlocking
import ly.anoma.hex.keyboard.HexKeyboard
import ly.anoma.hex.keyboard.KeyboardBackground
import ly.anoma.hex.keyboard.KeyboardPhoto
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.typing.TypingPreferences
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.RuntimeEnvironment

/** Оформление › Фон клавиатуры › Своё фото: размытие 0, предпросмотр и смена страниц. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsBackgroundPhotoTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before fun photoKept() {
        TypingPreferences(context).apply {
            background = KeyboardBackground.Photo; photoDim = 30; photoBlur = 5
        }
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFF808080.toInt())
        KeyboardPhoto.file(context).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    /** All EditTexts in the activity's view tree, the preview field included. */
    private fun fields(): List<EditText> {
        val found = ArrayList<EditText>()
        fun walk(view: android.view.View) {
            if (view is EditText) found.add(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(compose.activity.window.decorView)
        return found
    }

    private fun dump(tag: String) {
        compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("progress") { node -> node.config.contains(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo) }).fetchSemanticsNodes().forEach { println("RANGE[$tag] " + it.config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo]) }
    }

    @Test fun blurZeroPreviewAndPagesDoNotCrash() {
        compose.runOnUiThread {
            compose.activity.setContentView(ComposeView(compose.activity).apply {
                setContent {
                    HexSettings(Setup(chosen = true), SpeechPreferences(context), TypingPreferences(context),
                        SpeechPhase.Idle, "", null, {}, {}, {}, {}, {})
                }
            })
        }
        compose.waitForIdle()
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        compose.onNodeWithText("Keyboard background").performClick()
        // The IME (the same process) alive with its view, as on the phone, its typing listener hearing the
        // sliders.
        Robolectric.buildService(HexKeyboard::class.java).create().get().onCreateInputView()
        // The keyboard preview's own field takes the focus, as the preview button raises the IME over the page.
        compose.runOnUiThread { fields().first { it.alpha == 0f }.requestFocus() }
        // The blur slider — to zero, the choice that crashed on the phone, then up to half.
        val blur = compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo(5f, 0f..100f, 19)))
        blur.performScrollTo()
        compose.waitForIdle()
        blur.performTouchInput { click(Offset(width * 0.05f, height / 2f)) }
        compose.waitForIdle()
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo(0f, 0f..100f, 19))).assertExists()
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo(0f, 0f..100f, 19)))
            .performTouchInput { click(Offset(width * 0.5f, height / 2f)) }
        compose.waitForIdle()
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo(50f, 0f..100f, 19))).assertExists()
        // The field is one, and attached once, however the slider rebuilt the page around it.
        compose.runOnUiThread { check(fields().single { it.alpha == 0f }.parent is ViewGroup) }
        // Away and back rebuilds the tree the field rides in, blur held where it was left.
        compose.runOnUiThread { compose.activity.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Keyboard background").performClick()
        compose.waitForIdle()
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo(50f, 0f..100f, 19))).assertExists()
        // Another page that carries the field — then home, however many holders were built and dropped.
        compose.runOnUiThread { compose.activity.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Theme").performClick()
        compose.waitForIdle()
        compose.runOnUiThread { check(fields().single { it.alpha == 0f }.parent is ViewGroup) }
    }

    /** The card says what became of the last pick: a picture that would not open names its reason, and a
     * kept one says it is set — the two outcomes the page reads from the process's own state. */
    @Test fun theCardSaysWhatBecameOfTheLastPick() {
        compose.runOnUiThread {
            compose.activity.setContentView(ComposeView(compose.activity).apply {
                setContent {
                    HexSettings(Setup(chosen = true), SpeechPreferences(context), TypingPreferences(context),
                        SpeechPhase.Idle, "", null, {}, {}, {}, {}, {})
                }
            })
        }
        compose.waitForIdle()
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        compose.onNodeWithText("Keyboard background").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Choose photo").assertExists()
        // A picture that cannot be read says so, with its reason, and the card stays.
        val broken = File(context.cacheDir, "broken.jpg").apply { writeBytes(byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7)) }
        runBlocking { KeyboardPhoto.keep(context, Uri.fromFile(broken)) }
        compose.waitForIdle()
        compose.onNodeWithText("Couldn't open this photo", substring = true).assertExists()
        // A picture that is kept says so in the same place.
        val picture = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF4080FF.toInt()) }
        val kept = File(context.cacheDir, "kept.png").apply { outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        runBlocking { KeyboardPhoto.keep(context, Uri.fromFile(kept)) }
        compose.waitForIdle()
        compose.onNodeWithText("Photo set").assertExists()
    }
}
