package ly.anoma.hex.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.app.NotificationManager
import ly.anoma.hex.R
import ly.anoma.hex.typing.TypingPreferences

/** Hex's own key click, one SoundPool for the process, loaded with the chosen set alone: the system's
 * playSoundEffect stays silent while the phone's Touch sounds are off (sound_effects_enabled=0), so the
 * keys carry a click of their own that follows only Оформление's Sound switch and volume, on the
 * sonification channel the system's own UI sounds take. A phone ringing fully silent keeps its quiet,
 * as those do — vibrating only while Оформление asks for it. */
internal object KeyClicks {
    private var pool: SoundPool? = null
    /** The loaded set's four sounds by [ClickSound.ordinal], and the set they belong to. */
    private var sounds: IntArray? = null
    private var loaded: ClickSet? = null
    /** Settings' own pool for the sample a choice plays, its one sound the last chosen. */
    private var samples: SoundPool? = null
    private var sample = 0

    /** Whether the click plays on a phone in [ringerMode] with «Не беспокоить» at [filter], at [volume],
     * with Оформление's Щелчок в режиме вибрации [vibrate]: not while it rings fully silent — silent, or
     * Do-not-disturb without sounds — nor at no volume; vibrating only while asked. */
    fun plays(ringerMode: Int, filter: Int, volume: Float, vibrate: Boolean) = volume > 0f &&
        ringerMode != AudioManager.RINGER_MODE_SILENT &&
        filter != NotificationManager.INTERRUPTION_FILTER_NONE && filter != NotificationManager.INTERRUPTION_FILTER_ALARMS &&
        (ringerMode == AudioManager.RINGER_MODE_NORMAL || vibrate)

    fun play(context: Context, volume: Float, sound: ClickSound = ClickSound.Letter) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val filter = context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
            ?: NotificationManager.INTERRUPTION_FILTER_ALL
        if (!plays(audio.ringerMode, filter, volume, vibrate(context))) return
        // A load still under way quietly drops this one; the next key sounds.
        ids(context)?.let { pool?.play(it[sound.ordinal], volume, volume, 1, 0, 1f) }
    }

    /** The sample Settings plays as a sound set is chosen: its letter click at the volume Оформление
     * keeps, whatever the phone's ringer — the tap that chose the set asked to hear it. */
    fun sample(context: Context, set: ClickSet, volume: Float) {
        if (volume <= 0f) return
        val player = samples ?: SoundPool.Builder().setMaxStreams(1).setAudioAttributes(voice()).build()
            .also { samples = it }
        if (sample != 0) player.unload(sample)
        sample = if (set == ClickSet.Click) player.load(context, R.raw.key_click, 1)
        else player.load(ClickWavs.file(context, set, ClickSound.Letter).absolutePath, 1)
        player.setOnLoadCompleteListener { _, id, status -> if (id == sample && status == 0) player.play(id, volume, volume, 1, 0, 1f) }
    }

    private fun voice() = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

    /** Оформление's Щелчок в режиме вибрации, read as each key goes down: Settings may change it under
     * a keyboard already showing. */
    private fun vibrate(context: Context) = context.getSharedPreferences(TypingPreferences.PREFS, Context.MODE_PRIVATE)
        .getBoolean(TypingPreferences.SOUND_IN_VIBRATE, true)

    /** The chosen set's four sounds in the one pool, loading it the first time — and again alone when
     * another set is chosen: nothing but the set asked for is ever loaded. */
    private fun ids(context: Context): IntArray? {
        val prefs = context.getSharedPreferences(TypingPreferences.PREFS, Context.MODE_PRIVATE)
        val set = ClickSet.of(prefs.getString(TypingPreferences.SOUND_SET, null))
        if (set == loaded && sounds != null) return sounds
        pool?.release(); pool = null; sounds = null; loaded = null
        val fresh = SoundPool.Builder().setMaxStreams(1).setAudioAttributes(voice()).build()
        val ids = IntArray(ClickSound.entries.size)
        for (sound in ClickSound.entries) ids[sound.ordinal] =
            if (set == ClickSet.Click && sound == ClickSound.Letter) fresh.load(context, R.raw.key_click, 1)
            else fresh.load(ClickWavs.file(context, set, sound).absolutePath, 1)
        pool = fresh; sounds = ids; loaded = set
        return ids
    }
}
