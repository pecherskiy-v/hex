package ly.anoma.hex.diagnostics

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.res.Resources
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import ly.anoma.hex.keyboard.tapUsage
import ly.anoma.hex.BuildConfig
import ly.anoma.hex.R
import ly.anoma.hex.keyboard.StripNotice
import ly.anoma.hex.keyboard.Tap
import ly.anoma.hex.keyboard.TapCounts
import ly.anoma.hex.keyboard.TapPlay
import ly.anoma.hex.keyboard.tap
import ly.anoma.hex.keyboard.vibrates
import ly.anoma.hex.speech.DictationPlace
import ly.anoma.hex.speech.DictationTimes
import ly.anoma.hex.speech.FluidSpeechPro
import ly.anoma.hex.speech.ModelAtTick
import ly.anoma.hex.speech.RanOn
import ly.anoma.hex.speech.ServerAddress
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.SpeechThreads
import ly.anoma.hex.speech.lastDictation
import ly.anoma.hex.typing.TypingPreferences

/** Labs › Diagnostics (Hex Preview and debug builds, [BuildConfig.DIAGNOSTICS]): a plain-text report a tester copies and
 * pastes wherever they like. It holds this phone's model, Android version, memory and processor, Hex's choices on it, how
 * long the last dictation's steps took and what the vibrator supports: nothing typed or said, no identifiers, no list of apps,
 * and nothing is sent. Nothing here runs until a button on the page is tapped. */
internal object Diagnostics {
    val facts = MutableStateFlow<List<String>?>(null)
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "Hex diagnostics") }

    fun check(context: Context) {
        val c = context.applicationContext
        worker.execute { facts.value = collect(c) }
    }

    /** What a key press plays, through KeyHaptics with its gate (Hex's Haptics switch at Оформление's strength). */
    fun testTick(context: Context) = tap(context, TypingPreferences(context).hapticLevel, Tap.Press)

    /** A plainly stronger pulse on the same usage Hex's taps play ([KeyHaptics.tapUsage]), without Hex's gates:
     * felt here but not with Test tick means the tick arrives too weak, or Hex's switch stops it; felt with
     * neither means the phone stops that usage's vibration itself. */
    fun strongPulse(context: Context) {
        val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        val effect = VibrationEffect.createOneShot(80, if (vibrator.hasAmplitudeControl()) 255 else VibrationEffect.DEFAULT_AMPLITUDE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(tapUsage(Build.VERSION.SDK_INT)))
        else @Suppress("DEPRECATION") vibrator.vibrate(effect, AudioAttributes.Builder()
            .setUsage(tapUsage(Build.VERSION.SDK_INT)).build())
    }

    fun report() = report(facts.value, tapCounts(), lastDictation.value)

    /** KeyHaptics' counts since Hex's process started, read live: the keyboard shares the process. */
    fun tapCounts() = tapCountLine(TapCounts.asked.get(), TapCounts.stopped.get())

    /** Android's own keyboard tap on [view], which Android's settings control, for comparison with Hex's. */
    fun androidTap(view: View) = view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

    /** What each of Hex's taps plays on this phone, decided by KeyHaptics' own Tap.plays. */
    fun tapPlays(context: Context): List<Pair<Tap, TapPlay>> {
        val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return emptyList()
        return Tap.entries.map { it to it.plays(vibrator) }
    }

    /** The page's words for [tapLines], in the person's language. */
    fun tapWords(c: Context) = TapWords(
        mapOf(Tap.Press to c.getString(R.string.diagnostics_tap_press), Tap.Release to c.getString(R.string.diagnostics_tap_release),
            Tap.Start to c.getString(R.string.diagnostics_tap_start), Tap.End to c.getString(R.string.diagnostics_tap_end)),
        mapOf(VibrationEffect.EFFECT_CLICK to c.getString(R.string.diagnostics_tap_click),
            VibrationEffect.EFFECT_TICK to c.getString(R.string.diagnostics_tap_tick)),
        c.getString(R.string.diagnostics_tap_predefined), c.getString(R.string.diagnostics_tap_pulse),
        c.getString(R.string.diagnostics_tap_default_strength), c.getString(R.string.diagnostics_tap_strength))

    private fun collect(c: Context): List<String> {
        val memory = ActivityManager.MemoryInfo().also { c.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        val cores = cores()
        val channel = when (BuildConfig.BUILD_TYPE) { "preview" -> "preview"; "release" -> "play"; else -> BuildConfig.BUILD_TYPE }
        val status = FluidSpeechPro.status(c)
        val preferences = SpeechPreferences(c)
        return listOf(
            "Build: Hex RU ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}, base Hex ${BuildConfig.UPSTREAM_VERSION}), $channel, ${BuildConfig.GIT_HASH}, ${BuildConfig.BUILD_DATE}",
            // Build.ID is the public build number every phone on that release shares; Build.DISPLAY can carry a self-built
            // ROM's builder name, so it isn't used.
            "Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), " +
                "build ${Build.ID}, security patch ${Build.VERSION.SECURITY_PATCH}",
            processorLine("${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}", cores, SpeechThreads.debugRatings),
            "Memory: ${gb(memory.totalMem)} total, ${gb(memory.availMem)} available" + if (memory.lowMemory) ", low" else "",
            "Speech: ${SpeechThreads.threads} threads; Fluid Speech Pro " +
                (if (status.present) "files present, ${String.format(Locale.ROOT, "%.0f", status.bytes / 1e6)} MB"
                    else "files missing") + "; network server " +
                (if (preferences.networkServer) preferences.networkChoice.takeIf { it.host.isNotEmpty() }
                    ?.let(ServerAddress::summary) ?: "on, no address" else "off"),
        ) + haptics(c)
    }

    private fun haptics(c: Context): List<String> {
        val haptics = TypingPreferences(c).haptics
        val vibrator = c.getSystemService(VibratorManager::class.java)?.defaultVibrator
        fun system(name: String) = runCatching { Settings.System.getString(c.contentResolver, name) ?: "not set" }.getOrDefault("not readable")
        @SuppressLint("DiscouragedApi")
        val declared = Resources.getSystem().getIdentifier("config_keyboardVibrationSettingsSupported", "bool", "android")
            .let { if (it == 0) "not declared" else if (Resources.getSystem().getBoolean(it)) "yes" else "no" }
        fun support(effect: Int) = when (vibrator?.areAllEffectsSupported(effect)) {
            Vibrator.VIBRATION_EFFECT_SUPPORT_YES -> "yes"
            Vibrator.VIBRATION_EFFECT_SUPPORT_NO -> "no"
            else -> "unknown"
        }
        val ringer = when (c.getSystemService(AudioManager::class.java)?.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> "sound"; AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            AudioManager.RINGER_MODE_SILENT -> "silent"; else -> "unknown"
        }
        return hapticsLines(HapticsFacts(haptics, declared == "yes", system("keyboard_vibration_enabled"),
            system(Settings.System.HAPTIC_FEEDBACK_ENABLED), system("haptic_feedback_intensity"), ringer,
            vibrator?.hasVibrator() == true, support(VibrationEffect.EFFECT_CLICK), support(VibrationEffect.EFFECT_TICK),
            vibrator?.hasAmplitudeControl() == true)) + tapLines(TapWords.English, tapPlays(c))
    }

    private fun cores() = (0 until Runtime.getRuntime().availableProcessors()).map {
        Core(it, read("/sys/devices/system/cpu/cpu$it/cpu_capacity")?.toIntOrNull(),
            read("/sys/devices/system/cpu/cpu$it/cpufreq/cpuinfo_max_freq")?.toLongOrNull())
    }

    private fun gb(bytes: Long) = String.format(Locale.ROOT, "%.1f GB", bytes / 1e9)
}

internal fun read(path: String) = runCatching { File(path).readText().trim() }.getOrNull()

internal class Core(val index: Int, val capacity: Int?, val maxKhz: Long?)

/** What the report says about haptics: Hex's switch, Android's settings and what the vibrator says it plays. */
internal class HapticsFacts(val hex: Boolean, val keyboardSettingHere: Boolean, val keyboardValue: String,
                            val touchFeedback: String, val touchStrength: String, val soundMode: String, val vibrator: Boolean,
                            val click: String, val tick: String, val strength: Boolean)

internal fun hapticsLines(h: HapticsFacts): List<String> {
    fun yes(value: Boolean) = if (value) "yes" else "no"
    fun onOff(stored: String) = when (stored) { "1" -> "on"; "0" -> "off"; else -> stored }
    // Shown for information: Hex doesn't follow Android's Keyboard vibration value (KeyHaptics' vibrates()).
    val keyboard = if (h.keyboardSettingHere) "${onOff(h.keyboardValue)} (Hex doesn't follow it)"
        else "this phone has none (stored value ${h.keyboardValue})"
    val ringer = when (h.soundMode) { "sound" -> "sound on"; "vibrate" -> "vibrate only"; else -> h.soundMode }
    // The same rules as KeyHaptics' vibrates(): Hex's own switch, and a phone ringing silent.
    val stopper = when {
        !h.hex -> "Hex's Haptics switch is off"
        h.soundMode == "silent" -> "the phone is silent"
        else -> null
    }
    return listOf(
        "Hex's Haptics switch: ${if (h.hex) "on" else "off"}",
        "Keyboard vibration switch: $keyboard",
        "Touch feedback: ${onOff(h.touchFeedback)}, strength ${h.touchStrength}; ringer: $ringer",
        "So Hex asks the phone to vibrate on a key press: " + if (stopper == null) "yes" else "no, because $stopper",
        "Your phone says it can play: click ${h.click}, tick ${h.tick}, strength control ${yes(h.strength)}" +
            if (h.vibrator) "" else " (it reports no vibrator)",
    )
}

/** The words [tapLines] uses: each tap's name, each predefined effect's name, and the patterns that join them. */
internal class TapWords(val taps: Map<Tap, String>, val effects: Map<Int, String>, val predefined: String, val pulse: String,
                        val defaultStrength: String, val strength: String) {
    companion object {
        /** The copied report's words, the same in every language like the rest of the report. */
        val English = TapWords(
            mapOf(Tap.Press to "Key press", Tap.Release to "Held key lifting", Tap.Start to "Dictation start", Tap.End to "Dictation end"),
            mapOf(VibrationEffect.EFFECT_CLICK to "click", VibrationEffect.EFFECT_TICK to "tick"),
            "%1\$s: Android's %2\$s", "%1\$s: a %2\$d ms pulse %3\$s, because this phone doesn't offer Android's %4\$s",
            "at the phone's default strength", "at %1\$d%% strength")
    }
}

/** Each of Hex's taps and what it plays here, in plain words: "Key press: Android’s click", or a pulse and why. */
internal fun tapLines(words: TapWords, plays: List<Pair<Tap, TapPlay>>): List<String> = plays.map { (tap, play) ->
    val name = words.taps[tap] ?: tap.name
    when (play) {
        is TapPlay.Predefined -> words.predefined.format(name, words.effects[play.effect] ?: "effect ${play.effect}")
        is TapPlay.Pulse -> words.pulse.format(name, play.millis,
            if (play.amplitude == VibrationEffect.DEFAULT_AMPLITUDE) words.defaultStrength
            else words.strength.format(Locale.ROOT, (play.amplitude * 100 + 127) / 255),
            words.effects[play.missing] ?: "effect ${play.missing}")
    }
}

/** A count stuck at 0 while typing means Hex's gate stopped the taps; a climbing count with nothing felt means Android or
 * the phone dropped them. */
internal fun tapCountLine(asked: Int, stopped: Int) =
    "Taps Hex asked for: $asked, stopped by Hex's settings: $stopped (since Hex last started)"

/** "0-3,6" for 0, 1, 2, 3 and 6. */
internal fun cpuRanges(cpus: Collection<Int>): String {
    val sorted = cpus.toSortedSet().toList()
    val parts = mutableListOf<String>()
    var i = 0
    while (i < sorted.size) {
        var j = i
        while (j + 1 < sorted.size && sorted[j + 1] == sorted[j] + 1) j++
        parts += if (i == j) "${sorted[i]}" else "${sorted[i]}-${sorted[j]}"
        i = j + 1
    }
    return parts.joinToString(",")
}

/** Neighbouring cores with the same capacity and top frequency, as the kernel reports them. */
internal fun clusters(cores: List<Core>): List<List<Core>> {
    val groups = mutableListOf<MutableList<Core>>()
    for (core in cores) {
        val last = groups.lastOrNull()?.last()
        if (last != null && last.index + 1 == core.index && last.capacity == core.capacity && last.maxKhz == core.maxKhz) groups.last() += core
        else groups += mutableListOf(core)
    }
    return groups
}

/** The Processor line; a debug build's stand-in core ratings say so, so its report can't pass for a phone's. */
internal fun processorLine(soc: String, cores: List<Core>, debugRatings: List<Int?>?) =
    "Processor: $soc, ${cores.size} cores; ${clusterSummary(cores)}" +
        (debugRatings?.let { r -> " (debug core ratings: ${r.joinToString(", ") { it?.toString() ?: "none" }})" } ?: "")

internal fun clusterSummary(cores: List<Core>): String =
    clusters(cores).joinToString("; ") { group ->
        val first = group.first()
        "cpu ${cpuRanges(group.map { it.index })}: capacity ${first.capacity ?: "not readable"}, " +
            (first.maxKhz?.let(::frequency)?.let { "up to $it" } ?: "top frequency not reported")
    }

/** A core's top frequency in kHz as people say it; under 1 MHz (an emulator's 2) is no real core's. */
internal fun frequency(khz: Long): String? = when {
    khz < 1_000 -> null
    khz < 1_000_000 -> "${khz / 1_000} MHz"
    else -> String.format(Locale.ROOT, "%.2f GHz", khz / 1e6)
}

/** The model that wrote a dictation, in plain words. */
internal fun ranOn(ran: RanOn) = when (ran) {
    RanOn.Server -> "the network server"
    RanOn.Fluid -> "Fluid Speech Pro on this phone"
    RanOn.GigaAmV4 -> "GigaAM v4 on this phone"
    RanOn.GigaAmDev -> "GigaAM-Dev on this phone"
    RanOn.GigaAmDev10K -> "GigaAM-Dev 10K on this phone"
    RanOn.Whisper -> "Whisper on this phone"
}

/** The last real dictation's durations (MicCapture's [DictationTimes]), or that there was none since Hex started. */
internal fun lastDictationLines(t: DictationTimes?): String = buildString {
    append("Last dictation (durations only, held in memory until Hex's process ends; a dictation discarded with ✕ isn't counted; nothing said or typed):")
    if (t == null) { append(" none since Hex started\n"); return@buildString }
    append('\n')
    val mark = if (t.tick) "✓" else "the 1-minute stop"
    append(when (t.place) {
        DictationPlace.Keyboard -> "  in the keyboard"
        DictationPlace.Home -> "  on Home"
        DictationPlace.QuickSettings -> "  from Quick Settings"
        DictationPlace.Bubble -> "  from the bubble button"
    })
    append(String.format(Locale.ROOT, ", %.1f s recorded, %.1f s kept", t.recordedMs / 1000.0, t.keptMs / 1000.0))
    append("; ").append(ranOn(t.ran))
    if (t.threads > 0) append("; ${t.threads} threads")
    append("; model ").append(when (t.model) {
        ModelAtTick.Loaded -> "already loaded"
        ModelAtTick.LoadedWhileSpeaking -> "loaded while you spoke"
        ModelAtTick.Loading -> "still loading at $mark, ready ${t.modelReadyMs} ms after"
        ModelAtTick.LoadedAfter -> "loaded after $mark"
        ModelAtTick.Unknown -> "state not known"
    }).append('\n')
    append("  after $mark: ")
    append("recording stopped ${t.stoppedMs} ms, decode started ${t.decodeStartedMs} ms, decode finished ${t.decodeEndedMs} ms, ")
    append(t.insertedMs?.let { "text inserted $it ms" } ?: "no text inserted").append('\n')
    val wall = t.decodeEndedMs - t.decodeStartedMs
    append("  decode $wall ms; processor ").append(if (t.cpuMs < 0) "not readable" else "${t.cpuMs} ms")
    if (t.cpuMs >= 0 && wall > 0) append(String.format(Locale.ROOT, ", %.1f× the decode's wall time", t.cpuMs.toDouble() / wall))
    append('\n')
}

/** The text the page shows and Copy copies. */
internal fun report(facts: List<String>?, taps: String? = null, last: DictationTimes? = null): String = buildString {
    append("Hex diagnostics\n")
    facts?.forEach { append(it).append('\n') }
    if (taps != null) append(taps).append('\n')
    append('\n').append(lastDictationLines(last))
}
