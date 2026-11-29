package ly.anoma.hex.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import ly.anoma.hex.R

/** Hex's own key click (res/raw), one SoundPool for the process, loaded once: the system's playSoundEffect
 * stays silent while the phone's Touch sounds are off (sound_effects_enabled=0), so the keys carry a click
 * of their own that follows only Оформление's Sound switch and volume, on the sonification channel the
 * system's own UI sounds take. A phone ringing silent or vibrating only keeps its quiet, as those do. */
internal object KeyClicks {
    private var pool: SoundPool? = null
    private var sound = 0

    /** Whether the click plays on a phone in [ringerMode] at [volume]: not while it rings silent or
     * vibrating only, nor at no volume. */
    fun plays(ringerMode: Int, volume: Float) =
        ringerMode == AudioManager.RINGER_MODE_NORMAL && volume > 0f

    fun play(context: Context, volume: Float) {
        val ringer = context.getSystemService(AudioManager::class.java)?.ringerMode ?: return
        if (!plays(ringer, volume)) return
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
}
