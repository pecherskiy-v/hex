package ly.anoma.hex.keyboard

import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.VibrationAttributes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** KeyHaptics' own choices: the usage the taps play with on each Android, and the phones they stay silent on. */
class KeyHapticsTest {
    @Test fun tapsPlayAsHardwareFeedbackFromThirteen() {
        // The touch usage is the one the system's touch feedback setting gates — a Xiaomi on HyperOS with it
        // off muted every tap — so from 13 the taps play as hardware feedback, which no setting turns off.
        assertEquals(VibrationAttributes.USAGE_HARDWARE_FEEDBACK, tapUsage(Build.VERSION_CODES.TIRAMISU))
        assertEquals(VibrationAttributes.USAGE_HARDWARE_FEEDBACK, tapUsage(Build.VERSION_CODES.UPSIDE_DOWN_CAKE))
        // Before 13, the audio usage Android maps to physical emulation, which that setting doesn't gate either.
        assertEquals(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, tapUsage(Build.VERSION_CODES.S))
        assertEquals(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, tapUsage(32))
    }

    @Test fun tapsStaySilentOnlyOnASilentPhone() {
        // Hex's own switch at Оформление's strength, and a phone ringing silent (Do Not Disturb's quiet
        // reports the same); vibrate-only keeps the taps, as a keyboard that vibrates should.
        assertTrue(vibrates(50, AudioManager.RINGER_MODE_NORMAL))
        assertTrue(vibrates(50, AudioManager.RINGER_MODE_VIBRATE))
        assertFalse(vibrates(50, AudioManager.RINGER_MODE_SILENT))
        assertFalse(vibrates(0, AudioManager.RINGER_MODE_NORMAL))
        assertFalse(vibrates(0, AudioManager.RINGER_MODE_SILENT))
    }
}
