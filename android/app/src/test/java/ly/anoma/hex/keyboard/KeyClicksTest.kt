package ly.anoma.hex.keyboard

import android.app.NotificationManager
import android.media.AudioManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** KeyClicks' own rule: which phones the click sounds on, whatever the system's touch sounds setting says. */
class KeyClicksTest {
    /** The system's playSoundEffect was silent while the phone's touch sounds were off; Hex's own click
     * plays whatever that setting says, kept quiet on a silent phone and at no volume. */
    @Test fun theClickSoundsOnlyOnARingingPhoneWithVolume() {
        assertTrue(KeyClicks.plays(AudioManager.RINGER_MODE_NORMAL, NotificationManager.INTERRUPTION_FILTER_ALL, 1f, vibrate = false))
        assertTrue(KeyClicks.plays(AudioManager.RINGER_MODE_NORMAL, NotificationManager.INTERRUPTION_FILTER_ALL, 0.05f, vibrate = false))
        assertFalse(KeyClicks.plays(AudioManager.RINGER_MODE_SILENT, NotificationManager.INTERRUPTION_FILTER_ALL, 1f, vibrate = true))
        assertFalse(KeyClicks.plays(AudioManager.RINGER_MODE_NORMAL, NotificationManager.INTERRUPTION_FILTER_ALL, 0f, vibrate = true))
    }

    /** Оформление's Щелчок в режиме вибрации, on by default: a phone in vibrate mode clicks while it is
     * asked to, and stays quiet otherwise — both phones' owners keep their vibrators, not silence. */
    @Test fun theClickSoundsInVibrateModeOnlyWhileAskedTo() {
        assertTrue(KeyClicks.plays(AudioManager.RINGER_MODE_VIBRATE, NotificationManager.INTERRUPTION_FILTER_ALL, 1f, vibrate = true))
        assertTrue(KeyClicks.plays(AudioManager.RINGER_MODE_VIBRATE, NotificationManager.INTERRUPTION_FILTER_ALL, 0.05f, vibrate = true))
        assertFalse(KeyClicks.plays(AudioManager.RINGER_MODE_VIBRATE, NotificationManager.INTERRUPTION_FILTER_ALL, 1f, vibrate = false))
        assertFalse(KeyClicks.plays(AudioManager.RINGER_MODE_VIBRATE, NotificationManager.INTERRUPTION_FILTER_ALL, 0f, vibrate = true))
    }

    /** A fully silent phone — ringing silent, or «Не беспокоить» without sounds — keeps its quiet whatever
     * the vibrate switch says; a Do-not-disturb that still allows sounds doesn't take the click. */
    @Test fun aPhoneSilentOrDisturbedWithoutSoundsStaysQuiet() {
        assertFalse(KeyClicks.plays(AudioManager.RINGER_MODE_NORMAL, NotificationManager.INTERRUPTION_FILTER_NONE, 1f, vibrate = true))
        assertFalse(KeyClicks.plays(AudioManager.RINGER_MODE_VIBRATE, NotificationManager.INTERRUPTION_FILTER_NONE, 1f, vibrate = true))
        assertFalse(KeyClicks.plays(AudioManager.RINGER_MODE_NORMAL, NotificationManager.INTERRUPTION_FILTER_ALARMS, 1f, vibrate = true))
        assertTrue(KeyClicks.plays(AudioManager.RINGER_MODE_NORMAL, NotificationManager.INTERRUPTION_FILTER_PRIORITY, 1f, vibrate = true))
    }
}
