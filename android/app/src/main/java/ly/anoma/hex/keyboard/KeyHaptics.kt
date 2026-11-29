package ly.anoma.hex.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.util.concurrent.atomic.AtomicInteger

/** Hex's taps, Android's own keyboard pair (HapticFeedbackVibrationProvider: a key press is EFFECT_CLICK, a
 * release EFFECT_TICK). Each plays the phone's predefined effect where its vibrator says it has one, or a
 * short pulse at the phone's default strength where it doesn't. */
internal enum class Tap(private val predefined: Int, private val millis: Long) {
    /** A key going down, or an emoji picked: a click. */
    Press(VibrationEffect.EFFECT_CLICK, 20),
    /** A key held [KeyboardMetrics.RELEASE_TICK_MS] or more lifting: Gboard's second tick. */
    Release(VibrationEffect.EFFECT_TICK, 12),
    /** Dictation starting: a click. */
    Start(VibrationEffect.EFFECT_CLICK, 20),
    /** Dictation ending (done, cancelled or failed): a tick. */
    End(VibrationEffect.EFFECT_TICK, 12);

    fun effect(vibrator: Vibrator, amplitude: Int = VibrationEffect.DEFAULT_AMPLITUDE): VibrationEffect = when (val play = plays(vibrator)) {
        is TapPlay.Predefined -> if (amplitude == VibrationEffect.DEFAULT_AMPLITUDE) VibrationEffect.createPredefined(play.effect)
        // A strength Оформление chose under the phone's own plays the fallback pulse at it, the predefined
        // effects having no strength of their own.
        else VibrationEffect.createOneShot(millis, amplitude)
        is TapPlay.Pulse -> VibrationEffect.createOneShot(play.millis, if (amplitude == VibrationEffect.DEFAULT_AMPLITUDE) play.amplitude else amplitude)
    }

    fun plays(vibrator: Vibrator) = plays(vibrator.areAllEffectsSupported(predefined) == Vibrator.VIBRATION_EFFECT_SUPPORT_YES)

    /** What this tap plays on a vibrator that does or doesn't offer its predefined effect; also what Labs › Diagnostics
     * names. */
    fun plays(offered: Boolean): TapPlay =
        if (offered) TapPlay.Predefined(predefined) else TapPlay.Pulse(millis, VibrationEffect.DEFAULT_AMPLITUDE, predefined)
}

internal sealed interface TapPlay {
    /** Android's predefined [effect] (VibrationEffect.EFFECT_*). */
    data class Predefined(val effect: Int) : TapPlay
    /** A one-shot pulse of [millis] at [amplitude] (1–255, or DEFAULT_AMPLITUDE), because the vibrator doesn't offer [missing]. */
    data class Pulse(val millis: Long, val amplitude: Int, val missing: Int) : TapPlay
}

/** Hex asks for a tap whenever its own Haptics switch is on, at the strength Оформление chose. It doesn't read
 * Android's Keyboard vibration value: a Galaxy S23 (One UI 9) stores 0 there with touch vibration on, which
 * silenced Hex. A phone ringing silent (which Do Not Disturb's quiet reports as well) stops them, as [vibrates]
 * keeps it below. [level] is that strength in whole percents, 0 while the switch is off. */
internal fun vibrates(level: Int, ringerMode: Int) = level > 0 && ringerMode != AudioManager.RINGER_MODE_SILENT

/** The usage Hex's taps play with on an Android of [sdk]: hardware feedback from 13 (VibrationAttributes, a
 * usage no system setting turns off), and before it the audio usage Android maps to physical emulation,
 * which the touch feedback setting doesn't gate either. The touch usage would be the natural one, but the
 * system's touch feedback setting gates it, and a Xiaomi (Android 15, HyperOS) with that setting off muted
 * every tap; silent mode and Do Not Disturb are kept by [vibrates] instead, this usage being one Android
 * doesn't quiet on its own. */
internal fun tapUsage(sdk: Int): Int =
    if (sdk >= Build.VERSION_CODES.TIRAMISU) VibrationAttributes.USAGE_HARDWARE_FEEDBACK
    else AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE

/** Plays [tap] on the vibrator itself rather than through View.performHapticFeedback, whose keyboard
 * effects each phone maker may tie to its own keyboard's settings (One UI does), so the Haptics switch is
 * felt on every phone; only this path plays, so a press is never felt twice. The taps play at [tapUsage]'s
 * usage, which no touch feedback setting gates; a silent phone stops them first. */
internal fun tap(context: Context, level: Int, tap: Tap) {
    val ringer = context.getSystemService(AudioManager::class.java)?.ringerMode ?: return
    if (!vibrates(level, ringer)) { TapCounts.stopped.incrementAndGet(); return }
    val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
    if (!vibrator.hasVibrator()) return
    val effect = tap.effect(vibrator, KeyLooks.amplitude(level))
    TapCounts.asked.incrementAndGet()
    val usage = tapUsage(Build.VERSION.SDK_INT)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        vibrator.vibrate(effect, VibrationAttributes.createForUsage(usage))
    else @Suppress("DEPRECATION") vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(usage).build())
}

/** Labs › Diagnostics' haptics counts, in memory only: taps that reached the vibrator, and taps Hex's settings stopped. */
internal object TapCounts {
    val asked = AtomicInteger()
    val stopped = AtomicInteger()
}
