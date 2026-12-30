package ly.anoma.hex.keyboard

import android.media.SoundPool
import android.os.SystemClock
import android.os.VibratorManager
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.view.children
import ly.anoma.hex.R
import ly.anoma.hex.typing.TypingPreferences
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A key pressed with Оформление's Sound and Haptics on: both reach the phone — the vibrator through
 * KeyHaptics' own road, the click through KeyClicks' own SoundPool (the one pool of the chosen set). Pinned
 * on Android 12, the Huawei Nova's own: a whole build's range was blamed for silencing the two, and this
 * holds the road itself, the settings on, sounding and feeling both. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class KeyPressFeedbackTest {
    private val context = RuntimeEnvironment.getApplication()

    @Before fun soundAndFeelOn() {
        TypingPreferences(context).apply {
            keySound = true; soundVolume = 100; haptics = true; hapticStrength = 100; clickSet = ClickSet.Click
        }
    }

    /** Every view in and under one. */
    private fun views(view: View): Sequence<View> = sequenceOf(view) +
        ((view as? ViewGroup)?.children?.flatMap(::views) ?: emptySequence())

    /** KeyClicks' own pool, the one the keys' click plays through. */
    private fun clicks(): SoundPool {
        val field = KeyClicks::class.java.getDeclaredField("pool")
        field.isAccessible = true
        return field.get(null) as SoundPool
    }

    @Test fun aKeyPressedSoundsAndVibrates() {
        val ime = Robolectric.buildService(HexKeyboard::class.java).create().get()
        val key = views(ime.onCreateInputView()).filterIsInstance<KeyCap>().first { it.visibility == View.VISIBLE }
        // The key pressed as a finger would: down, held a moment, lifted.
        val downAt = SystemClock.uptimeMillis()
        key.dispatchTouchEvent(MotionEvent.obtain(downAt, downAt, MotionEvent.ACTION_DOWN, 5f, 5f, 0))
        key.dispatchTouchEvent(MotionEvent.obtain(downAt, downAt + 40, MotionEvent.ACTION_UP, 5f, 5f, 0))
        // The press taps the vibrator...
        val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
        assertTrue(shadowOf(vibrator).isVibrating)
        // ...and clicks the SoundPool: the Щелчок set's letter sound, res/raw/key_click itself.
        assertTrue(shadowOf(clicks()).wasResourcePlayed(R.raw.key_click))
    }
}
