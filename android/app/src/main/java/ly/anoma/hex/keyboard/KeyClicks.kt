package ly.anoma.hex.keyboard

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import ly.anoma.hex.R
import ly.anoma.hex.typing.TypingPreferences

/** Hex's own key click (res/raw), one SoundPool for the process, loaded once: the system's playSoundEffect
 * stays silent while the phone's Touch sounds are off (sound_effects_enabled=0), so the keys carry a click
 * of their own that follows only Оформление's Sound switch and volume, on the sonification channel the
 * system's own UI sounds take. A phone ringing fully silent keeps its quiet, as those do — vibrating only
 * while Оформление asks for it. */
internal object KeyClicks {
    private var pool: SoundPool? = null
    private var sound = 0

    /** Whether the click plays on a phone in [ringerMode] with «Не беспокоить» at [filter], at [volume],
     * with Оформление's Щелчок в режиме вибрации [vibrate]: not while it rings fully silent — silent, or
     * Do-not-disturb without sounds — nor at no volume; vibrating only while asked. */
    fun plays(ringerMode: Int, filter: Int, volume: Float, vibrate: Boolean) = volume > 0f &&
        ringerMode != AudioManager.RINGER_MODE_SILENT &&
        filter != NotificationManager.INTERRUPTION_FILTER_NONE && filter != NotificationManager.INTERRUPTION_FILTER_ALARMS &&
        (ringerMode == AudioManager.RINGER_MODE_NORMAL || vibrate)

    fun play(context: Context, volume: Float) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val filter = context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
            ?: NotificationManager.INTERRUPTION_FILTER_ALL
        if (!plays(audio.ringerMode, filter, volume, vibrate(context))) return
        if (sound == 0) {
            pool = SoundPool.Builder().setMaxStreams(1)
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .build()
            sound = pool!!.load(context, R.raw.key_click, 1)
        }
        // A load still under way quietly drops this one; the next key sounds.
        pool?.play(sound, volume, volume, 1, 0, 1f)
    }

    /** Оформление's Щелчок в режиме вибрации, read as each key goes down: Settings may change it under
     * a keyboard already showing. */
    private fun vibrate(context: Context) = context.getSharedPreferences(TypingPreferences.PREFS, Context.MODE_PRIVATE)
        .getBoolean(TypingPreferences.SOUND_IN_VIBRATE, true)
}
