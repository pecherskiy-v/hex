package ly.anoma.hex.keyboard

import android.content.Context
import ly.anoma.hex.R
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** Settings › Оформление › Звук нажатия › Звук: the set the keys click in. Щелчок is the click Hex has
 * always carried; each of the others is four sounds of its own ([ClickSound]) drawn on the phone
 * ([ClickWavs]) — no file of anyone else's, nothing to license or download. */
internal enum class ClickSet(val key: String, val label: Int) {
    Click("click", R.string.sound_set_click),
    Soft("soft", R.string.sound_set_soft),
    Mechanical("mechanical", R.string.sound_set_mechanical),
    Typewriter("typewriter", R.string.sound_set_typewriter),
    Bubble("bubble", R.string.sound_set_bubble),
    Drop("drop", R.string.sound_set_drop);

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Click }
}

/** The four sounds a set clicks in: the letters' own, and space, delete and enter each theirs — a
 * set's Enter drawn as its own act, the Пишущей машинки's the bell its carriage returns on. */
internal enum class ClickSound(val key: String) { Letter("letter"), Space("space"), Delete("delete"), Enter("enter") }

/** The click sets' own sounds, synthesised as they are first asked for: short PCM (every one 20–150 ms,
 * 44 100 Hz, mono, 16-bit) drawn by the code here into whole WAV files in the app's own cache — the same
 * every time, so nothing of anyone else's ships and nothing needs a licence. */
internal object ClickWavs {
    /** The sounds' sampling rate: the rate of the click Hex has always carried (res/raw/key_click.wav),
     * so one set plays as loud as another. */
    private const val RATE = 44100
    /** The cache's own step: bump it to draw the sounds afresh after a change here. */
    private const val STEP = 1

    /** [set]'s [sound] as a whole WAV file, drawn the same on every phone. */
    fun wav(set: ClickSet, sound: ClickSound): ByteArray = fileOf(samples(set, sound))

    /** The file the sound plays from: drawn into the app's own cache the first time it is asked for. */
    fun file(context: Context, set: ClickSet, sound: ClickSound): File {
        val dir = File(context.cacheDir, "keysounds/$STEP")
        val file = File(dir, "${set.key}_${sound.key}.wav")
        if (!file.isFile) runCatching { dir.mkdirs(); file.writeBytes(wav(set, sound)) }
        return file
    }

    /** The sound's length, as drawn. */
    fun ms(set: ClickSet, sound: ClickSound): Int = drawn(set, sound).ms

    /** One sound's length and its drawing: [draw] gives each sample its place (−1…1) at its time, in
     * seconds, beside a noise of the sound's own. */
    private class Drawn(val ms: Int, val draw: (Double, Noise) -> Double)

    /** A tone whose note may slide: each sample steps its phase by the frequency drawn then. */
    private class Slide {
        private var phase = 0.0
        fun at(frequency: Double): Double { phase += 2 * PI * frequency / RATE; return sin(phase) }
    }

    /** A sound's own noise, always the same for it: raw, or only its edge (each sample less the one
     * before it), the sharp change a click is heard as. */
    private class Noise(seed: Long) {
        private val random = Random(seed)
        private var last = 0.0
        fun raw() = random.nextDouble() * 2.0 - 1.0
        fun edge(): Double { val sample = raw(); val edge = sample - last; last = sample; return edge }
    }

    private fun drawn(set: ClickSet, sound: ClickSound): Drawn {
        val tone = Slide()
        return when (set) {
            // Щелчок: the dry click Hex always had. Its letters stay the checked-in wav; the family's
            // shape is drawn here for the rest — a tick and its noise, deeper for space, a thud for enter.
            ClickSet.Click -> when (sound) {
                ClickSound.Letter -> Drawn(45) { t, n -> 0.55 * n.raw() * exp(-t * 120) + 0.35 * tone.at(1750.0) * exp(-t * 80) }
                ClickSound.Space -> Drawn(55) { t, n -> 0.5 * n.raw() * exp(-t * 95) + 0.4 * tone.at(620.0) * exp(-t * 60) }
                ClickSound.Delete -> Drawn(40) { t, n -> 0.5 * n.raw() * exp(-t * 120) + 0.3 * tone.at(1300.0) * exp(-t * 95) }
                ClickSound.Enter -> Drawn(65) { t, n -> 0.45 * n.raw() * exp(-t * 85) + 0.45 * tone.at(430.0) * exp(-t * 45) }
            }
            // Мягкий: a quiet tup — two low sines rising gently and settling, nothing sharp in it.
            ClickSet.Soft -> when (sound) {
                ClickSound.Letter -> tup(45, 310.0, 465.0, 55.0)
                ClickSound.Space -> tup(55, 235.0, 355.0, 45.0)
                ClickSound.Delete -> tup(35, 350.0, 525.0, 70.0)
                ClickSound.Enter -> tup(60, 195.0, 290.0, 38.0)
            }
            // Механическая клавиатура: the clack of a switch — a sharp edge of noise over the keycap's
            // own note, the note's harmonics stacked as a struck box stacks them.
            ClickSet.Mechanical -> when (sound) {
                ClickSound.Letter -> clack(45, 950.0, 55.0)
                ClickSound.Space -> clack(55, 640.0, 45.0)
                ClickSound.Delete -> clack(40, 1180.0, 75.0)
                ClickSound.Enter -> clack(70, 470.0, 40.0)
            }
            // Пишущая машинка: the typebar's slap, the spacebar's wider knock, a lighter slap for
            // delete — and for Enter the bell the carriage rings as it returns.
            ClickSet.Typewriter -> when (sound) {
                ClickSound.Letter -> Drawn(25) { t, n -> 0.7 * n.edge() * exp(-t * 230) + 0.18 * tone.at(2450.0) * exp(-t * 130) }
                ClickSound.Space -> Drawn(45) { t, n -> 0.55 * n.raw() * exp(-t * 150) + 0.3 * tone.at(660.0) * exp(-t * 85) }
                ClickSound.Delete -> Drawn(20) { t, n -> 0.55 * n.edge() * exp(-t * 260) }
                ClickSound.Enter -> {
                    val low = Slide(); val mid = Slide(); val high = Slide()
                    Drawn(150) { t, n ->
                        0.42 * low.at(1568.0) * exp(-t * 18) + 0.25 * mid.at(2093.0) * exp(-t * 22) +
                            0.1 * high.at(3729.0) * exp(-t * 30) + 0.18 * n.raw() * exp(-t * 250)
                    }
                }
            }
            // Пузырёк: a pop — one bubble's note sliding up as it leaves, a sine window over the whole of it.
            ClickSet.Bubble -> when (sound) {
                ClickSound.Letter -> pop(28, 430.0, 470.0, 95.0)
                ClickSound.Space -> pop(36, 320.0, 380.0, 65.0)
                ClickSound.Delete -> pop(24, 520.0, 520.0, 110.0)
                ClickSound.Enter -> pop(40, 260.0, 320.0, 50.0)
            }
            // Капля: a plop — the note falling as the drop lands, the longest of the sets' sounds.
            ClickSet.Drop -> when (sound) {
                ClickSound.Letter -> plop(80, 980.0, 32.0, 170.0, 20.0)
                ClickSound.Space -> plop(95, 780.0, 26.0, 140.0, 17.0)
                ClickSound.Delete -> plop(60, 1150.0, 38.0, 200.0, 26.0)
                ClickSound.Enter -> plop(110, 620.0, 21.0, 120.0, 13.0)
            }
        }
    }

    /** Мягкий's tup: [ms] long, the lower sine at [low] Hz with [high] beside it, settling at [decay] a
     * second, a whisper of noise under it. */
    private fun tup(ms: Int, low: Double, high: Double, decay: Double): Drawn {
        val one = Slide(); val two = Slide()
        return Drawn(ms) { t, n ->
            val rise = (t / 0.004).coerceAtMost(1.0)
            (0.5 * one.at(low) + 0.22 * two.at(high) + 0.04 * n.raw()) * rise * exp(-t * decay)
        }
    }

    /** Механическая клавиатура's clack: [ms] long, a switch's note at [note] Hz with its harmonics
     * stacked beside it, struck by an edge of noise, both settling at [decay] a second. */
    private fun clack(ms: Int, note: Double, decay: Double): Drawn {
        val one = Slide(); val twice = Slide(); val thrice = Slide()
        return Drawn(ms) { t, n ->
            val rise = (t / 0.001).coerceAtMost(1.0)
            (0.6 * n.edge() * exp(-t * 170) +
                (one.at(note) + 0.45 * twice.at(note * 2) + 0.18 * thrice.at(note * 3)) * 0.3 * exp(-t * decay)) * rise
        }
    }

    /** Пузырёк's pop: [ms] long, one bubble leaving [from] Hz rising [by] Hz as it goes (the faster a
     * [settle], the quicker it leaves), a sine window over the whole of it. */
    private fun pop(ms: Int, from: Double, by: Double, settle: Double): Drawn {
        val tone = Slide()
        val length = ms / 1000.0
        return Drawn(ms) { t, _ ->
            tone.at(from + by * exp(-t * settle)) *
                Math.pow(sin(PI * (t / length).coerceIn(0.0, 1.0)), 0.75)
        }
    }

    /** Капля's plop: [ms] long, the note falling from [from] Hz at [fall] a second to [to] Hz, its
     * voice fading at [fade] a second. */
    private fun plop(ms: Int, from: Double, fall: Double, to: Double, fade: Double): Drawn {
        val tone = Slide()
        return Drawn(ms) { t, _ ->
            val rise = (t / 0.002).coerceAtMost(1.0)
            0.6 * tone.at(from * exp(-t * fall) + to) * rise * exp(-t * fade)
        }
    }

    /** One sound's samples, drawn to settle at the same top whatever the recipe sums to. */
    private fun samples(set: ClickSet, sound: ClickSound): ShortArray {
        val drawn = drawn(set, sound)
        val noise = Noise("${set.key}.${sound.key}".hashCode().toLong())
        val values = DoubleArray(RATE * drawn.ms / 1000) { at -> drawn.draw(at.toDouble() / RATE, noise) }
        val peak = maxOf(1e-6, values.maxOf(::abs))
        val scale = 0.72 * Short.MAX_VALUE / peak
        return ShortArray(values.size) {
            (values[it] * scale).roundToInt().coerceIn(-32768, 32767).toShort() }
    }

    /** The samples as a whole WAV file: RIFF, one channel, 16 bits, [RATE] a second. */
    private fun fileOf(pcm: ShortArray): ByteArray = ByteArray(44 + pcm.size * 2).also { wav ->
        fun text(at: Int, written: String) { for (i in written.indices) wav[at + i] = written[i].code.toByte() }
        fun word(at: Int, value: Int) { wav[at] = (value and 255).toByte(); wav[at + 1] = ((value shr 8) and 255).toByte() }
        fun pair(at: Int, value: Int) { word(at, value); word(at + 2, value shr 16) }
        val data = pcm.size * 2
        text(0, "RIFF"); pair(4, 36 + data); text(8, "WAVE"); text(12, "fmt ")
        pair(16, 16); word(20, 1); word(22, 1); pair(24, RATE); pair(28, RATE * 2); word(32, 2); word(34, 16)
        text(36, "data"); pair(40, data)
        for (i in pcm.indices) word(44 + i * 2, pcm[i].toInt())
    }
}
