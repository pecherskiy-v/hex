package ly.anoma.hex.keyboard

import android.media.AudioManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** KeyClicks' own rule: which phones the click sounds on, whatever the system's touch sounds setting says. */
class KeyClicksTest {
    @Test fun theClickSoundsOnlyOnARingingPhoneWithVolume() {
        // The system's playSoundEffect was silent while the phone's touch sounds were off; Hex's own click
        // plays whatever that setting says, kept quiet on a silent or vibrating phone, and at no volume.
        assertTrue(KeyClicks.plays(AudioManager.RINGER_MODE_NORMAL, 1f))
        assertTrue(KeyClicks.plays(AudioManager.RINGER_MODE_NORMAL, 0.05f))
        assertFalse(KeyClicks.plays(AudioManager.RINGER_MODE_VIBRATE, 1f))
        assertFalse(KeyClicks.plays(AudioManager.RINGER_MODE_SILENT, 1f))
        assertFalse(KeyClicks.plays(AudioManager.RINGER_MODE_NORMAL, 0f))
    }
}
