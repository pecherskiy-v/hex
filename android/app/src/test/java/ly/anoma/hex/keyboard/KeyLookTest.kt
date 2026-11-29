package ly.anoma.hex.keyboard

import android.os.VibrationEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Оформление's own logic: the sliders' bounds and the one-handed choices, each drawn or laid out
 * inside them whatever the preferences keep. */
class KeyLookTest {
    @Test fun cornersStayBetweenSquareAndFullyRounded() {
        assertEquals(7, KeyLooks.corner(7))
        assertEquals(0, KeyLooks.corner(0))
        assertEquals(KeyLooks.CORNER_MAX, KeyLooks.corner(99))
        assertEquals(KeyLooks.CORNER_MIN, KeyLooks.corner(-3))
        // Gboard's own roundness is a step of the slider, not a special one.
        assertEquals(KeyboardMetrics.CORNER.toInt(), KeyLooks.corner(KeyboardMetrics.CORNER.toInt()))
    }

    @Test fun lettersScaleAroundTheirOwnSize() {
        assertEquals(1f, KeyLooks.letterScale(100))
        assertEquals(0.7f, KeyLooks.letterScale(KeyLooks.LETTER_MIN))
        assertEquals(1.3f, KeyLooks.letterScale(KeyLooks.LETTER_MAX))
        assertEquals(KeyLooks.letterScale(KeyLooks.LETTER_MIN), KeyLooks.letterScale(1))
        assertEquals(KeyLooks.letterScale(KeyLooks.LETTER_MAX), KeyLooks.letterScale(400))
    }

    @Test fun theKeyClicksVolumeIsAWholeShareOfItsOwn() {
        assertEquals(1f, KeyLooks.volume(100))
        assertEquals(0f, KeyLooks.volume(0))
        assertEquals(0.55f, KeyLooks.volume(55))
        assertEquals(1f, KeyLooks.volume(140))
    }

    @Test fun theTapsPlayThePhonesOwnEffectsOnlyAtFullStrength() {
        assertEquals(VibrationEffect.DEFAULT_AMPLITUDE, KeyLooks.amplitude(100))
        // Anything over full is full, never a raw amplitude of its own.
        assertEquals(VibrationEffect.DEFAULT_AMPLITUDE, KeyLooks.amplitude(200))
        // A chosen strength plays the fallback pulse at its own share of the vibrator's range.
        assertEquals(127, KeyLooks.amplitude(50))
        assertEquals(25, KeyLooks.amplitude(10))
        // Never still, however far down the slider: the switch is what turns the taps off.
        assertEquals(1, KeyLooks.amplitude(0))
    }

    @Test fun oneHandedIsOffUntilASideIsChosen() {
        assertEquals(OneHand.Off, OneHand.of(null))
        assertEquals(OneHand.Off, OneHand.of("middle"))
        assertEquals(OneHand.Left, OneHand.of("left"))
        assertEquals(OneHand.Right, OneHand.of("right"))
        assertEquals(1f, OneHand.Off.share)
        assertEquals(OneHand.SHARE, OneHand.Left.share)
        assertEquals(OneHand.SHARE, OneHand.Right.share)
        assertTrue(OneHand.SHARE > 0.7f && OneHand.SHARE < 0.9f)
    }
}
