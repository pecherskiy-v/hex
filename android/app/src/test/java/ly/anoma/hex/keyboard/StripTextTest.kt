package ly.anoma.hex.keyboard

import ly.anoma.hex.diagnostics.Core
import ly.anoma.hex.diagnostics.clusterSummary
import android.os.VibrationEffect
import ly.anoma.hex.diagnostics.HapticsFacts
import ly.anoma.hex.diagnostics.TapWords
import ly.anoma.hex.diagnostics.tapLines
import ly.anoma.hex.diagnostics.hapticsLines
import ly.anoma.hex.diagnostics.tapCountLine
import ly.anoma.hex.diagnostics.cpuRanges
import ly.anoma.hex.diagnostics.frequency
import ly.anoma.hex.diagnostics.report
import ly.anoma.hex.diagnostics.lastDictationLines
import ly.anoma.hex.diagnostics.processorLine
import ly.anoma.hex.speech.DictationPlace
import ly.anoma.hex.speech.DictationTimes
import ly.anoma.hex.speech.ModelAtTick
import ly.anoma.hex.speech.RanOn
import ly.anoma.hex.speech.modelAtTick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StripTextTest {
    /** A word ten times as wide as its size, in the same units as the space it is given. */
    private fun fit(available: Float) = fitTextSize(available, StripText.SIZE, StripText.MIN) { it * 10 }

    @Test fun aWordThatFitsKeepsTheStripSize() {
        assertEquals(StripText.SIZE, fit(StripText.SIZE * 10), 0f)
    }
    @Test fun aLongWordShrinksOnlyAsFarAsItMust() {
        assertEquals(13.5f, fit(135f), 0.01f)
    }
    @Test fun aWordWithNoRoomStopsAtTheMinimum() {
        assertEquals(StripText.MIN, fit(StripText.MIN * 10 - 1), 0.01f)
    }
    @Test fun noRoomAtAllStillGivesTheMinimum() {
        assertEquals(StripText.MIN, fit(0f), 0f)
    }

    // Labs › Diagnostics, whose report a tester copies from the page.

    @Test fun diagnosticsCoreListsJoinRuns() {
        assertEquals("0-3,6", cpuRanges(listOf(6, 2, 0, 1, 3)))
        assertEquals("7", cpuRanges(listOf(7)))
    }
    @Test fun diagnosticsGroupNeighbouringCoresWithTheSameCapacity() {
        // A Snapdragon 8 Elite: six performance cores, then two prime cores.
        val cores = (0..5).map { Core(it, 870, 3_532_800) } + (6..7).map { Core(it, 1024, 4_320_000) }
        assertEquals("cpu 0-5: capacity 870, up to 3.53 GHz; cpu 6-7: capacity 1024, up to 4.32 GHz", clusterSummary(cores))
        assertEquals("cpu 0-1: capacity not readable, top frequency not reported", clusterSummary(listOf(Core(0, null, null), Core(1, null, null))))
        // An emulator's cpufreq says 2 (kHz): no real core runs at that.
        assertEquals("cpu 0-3: capacity 1024, top frequency not reported", clusterSummary((0..3).map { Core(it, 1024, 2) }))
        // A debug build's stand-in ratings (the emulator check) say so on the Processor line; a phone's line is unchanged.
        val emulator = (0..3).map { Core(it, null, 2) }
        assertEquals("Processor: Google Ranchu, 4 cores; cpu 0-3: capacity not readable, top frequency not reported " +
            "(debug core ratings: 300, 300, 1024, 1024)", processorLine("Google Ranchu", emulator, listOf(300, 300, 1024, 1024)))
        assertEquals("Processor: QTI SM8750, 8 cores; cpu 0-5: capacity 870, up to 3.53 GHz; cpu 6-7: capacity 1024, up to 4.32 GHz",
            processorLine("QTI SM8750", cores, null))
    }
    @Test fun diagnosticsGiveFrequenciesFromKilohertz() {
        assertEquals("2.00 GHz", frequency(2_000_000))
        assertEquals("4.32 GHz", frequency(4_320_000))
        assertEquals("1.00 GHz", frequency(1_000_000))
        assertEquals("999 MHz", frequency(999_999))
        assertEquals("300 MHz", frequency(300_000))
        assertNull(frequency(2))
        assertNull(frequency(0))
    }
    @Test fun diagnosticsSayWhatThePhoneDoesWithHaptics() {
        // A realme on Android 16 that only feels the system's own keyboard-switch vibration.
        assertEquals(listOf(
            "Hex's Haptics switch: on",
            "Keyboard vibration switch: this phone has none (stored value 0)",
            "Touch feedback: on, strength not set; ringer: vibrate only",
            "So Hex asks the phone to vibrate on a key press: yes",
            "Your phone says it can play: click unknown, tick unknown, strength control no",
        ), hapticsLines(HapticsFacts(true, false, "0", "1", "not set", "vibrate", true, "unknown", "unknown", false)))
        // A phone with the keyboard switch off (a Pixel, or a Galaxy S23 on One UI 9 storing 0): Hex still asks,
        // as only its own switch and a silent phone stop it; the touch feedback setting no longer does.
        val pixel = hapticsLines(HapticsFacts(true, true, "0", "0", "2", "silent", true, "yes", "yes", true))
        assertEquals("Keyboard vibration switch: off (Hex doesn't follow it)", pixel[1])
        assertEquals("Touch feedback: off, strength 2; ringer: silent", pixel[2])
        assertEquals("So Hex asks the phone to vibrate on a key press: no, because the phone is silent", pixel[3])
        assertEquals("So Hex asks the phone to vibrate on a key press: yes",
            hapticsLines(HapticsFacts(true, true, "0", "0", "2", "sound", true, "yes", "yes", true))[3])
        val off = hapticsLines(HapticsFacts(false, true, "not set", "1", "not set", "sound", false, "no", "no", false))
        assertEquals("Hex's Haptics switch: off", off[0])
        assertEquals("Keyboard vibration switch: not set (Hex doesn't follow it)", off[1])
        assertEquals("Touch feedback: on, strength not set; ringer: sound on", off[2])
        assertEquals("So Hex asks the phone to vibrate on a key press: no, because Hex's Haptics switch is off", off[3])
        assertEquals("Your phone says it can play: click no, tick no, strength control no (it reports no vibrator)", off[4])
        assertEquals("Keyboard vibration switch: this phone has none (stored value not set)",
            hapticsLines(HapticsFacts(true, false, "not set", "1", "not set", "sound", true, "yes", "yes", true))[1])
        assertEquals("Taps Hex asked for: 12, stopped by Hex's settings: 0 (since Hex last started)", tapCountLine(12, 0))
    }
    @Test fun diagnosticsNameWhatEachTapPlays() {
        // The same decision tap() makes: Android's effect where offered, else Hex's pulse.
        val offered = Tap.entries.map { it to it.plays(offered = true) }
        assertEquals(listOf("Key press: Android's click", "Held key lifting: Android's tick", "Dictation start: Android's click",
            "Dictation end: Android's tick"), tapLines(TapWords.English, offered))
        assertEquals("Key press: a 20 ms pulse at the phone's default strength, because this phone doesn't offer Android's click",
            tapLines(TapWords.English, listOf(Tap.Press to Tap.Press.plays(offered = false))).single())
        // A pulse at a set strength, as Hex played before #2718.
        assertEquals("Held key lifting: a 12 ms pulse at 31% strength, because this phone doesn't offer Android's tick",
            tapLines(TapWords.English, listOf(Tap.Release to TapPlay.Pulse(12, 80, VibrationEffect.EFFECT_TICK))).single())
    }
    @Test fun diagnosticsReportTheLastDictationsSteps() {
        // A keyboard dictation with ✓, the model already loaded from the one before, 4 threads.
        assertEquals("""
            Last dictation (durations only, held in memory until Hex's process ends; a dictation discarded with ✕ isn't counted; nothing said or typed):
              in the keyboard, 10.4 s recorded, 9.8 s kept; Fluid Speech Pro on this phone; 4 threads; model already loaded
              after ✓: recording stopped 31 ms, decode started 52 ms, decode finished 9870 ms, text inserted 9884 ms
              decode 9818 ms; processor 30436 ms, 3.1× the decode's wall time

        """.trimIndent(), lastDictationLines(DictationTimes(DictationPlace.Keyboard, 10_400, 9_800, ModelAtTick.Loaded, 0,
            true, 31, 52, 9_870, 9_884, 30_436, RanOn.Fluid, 4)))
        // Stopped at 1 minute without ✓, the model loaded by the decode, no text, and nothing readable from the processor.
        assertEquals("""
            Last dictation (durations only, held in memory until Hex's process ends; a dictation discarded with ✕ isn't counted; nothing said or typed):
              on Home, 60.0 s recorded, 58.2 s kept; Fluid Speech Pro on this phone; model loaded after the 1-minute stop
              after the 1-minute stop: recording stopped 0 ms, decode started 1250 ms, decode finished 1300 ms, no text inserted
              decode 50 ms; processor not readable

        """.trimIndent(), lastDictationLines(DictationTimes(DictationPlace.Home, 60_000, 58_200, ModelAtTick.LoadedAfter, 0,
            false, 0, 1_250, 1_300, null, -1)))
        // The network server answered this one: its own line, and no thread count to report.
        val server = lastDictationLines(DictationTimes(DictationPlace.Keyboard, 11_000, 10_600, ModelAtTick.Unknown, 0,
            true, 30, 41, 231, 240, 697, RanOn.Server))
        assertTrue(server.contains("  in the keyboard, 11.0 s recorded, 10.6 s kept; the network server; model state not known\n"))
        assertTrue(server.endsWith("  decode 190 ms; processor 697 ms, 3.7× the decode's wall time\n"))
        // The model still loading at ✓ says when it was ready; from Quick Settings names its own place.
        assertTrue(lastDictationLines(DictationTimes(DictationPlace.QuickSettings, 5_000, 4_800, ModelAtTick.Loading, 1_240,
            true, 20, 25, 2_025, 2_030, 7_000)).contains(
            "  from Quick Settings, 5.0 s recorded, 4.8 s kept; Fluid Speech Pro on this phone; model still loading at ✓, ready 1240 ms after"))
        // None since the process started.
        assertTrue(lastDictationLines(null).endsWith("nothing said or typed): none since Hex started\n"))
    }
    @Test fun diagnosticsSayWhereTheModelWasAtTheTick() {
        assertEquals(ModelAtTick.Loaded, modelAtTick(tick = 100, prepared = 50, prepareLoaded = false, decodeLoaded = false))
        assertEquals(ModelAtTick.LoadedWhileSpeaking, modelAtTick(tick = 100, prepared = 50, prepareLoaded = true, decodeLoaded = false))
        assertEquals(ModelAtTick.Loading, modelAtTick(tick = 100, prepared = 150, prepareLoaded = true, decodeLoaded = false))
        // Stopped at 1 minute: no tick, so a load that finished is a load while speaking.
        assertEquals(ModelAtTick.LoadedWhileSpeaking, modelAtTick(tick = 0, prepared = 150, prepareLoaded = true, decodeLoaded = false))
        assertEquals(ModelAtTick.LoadedAfter, modelAtTick(tick = 100, prepared = 0, prepareLoaded = false, decodeLoaded = true))
        assertEquals(ModelAtTick.Unknown, modelAtTick(tick = 100, prepared = 0, prepareLoaded = false, decodeLoaded = false))
    }
    @Test fun diagnosticsJoinTheFactsTheTapsAndTheLastDictation() {
        assertEquals("""
            Hex diagnostics
            Build: Hex 0.2.2 (build 5), preview
            Taps Hex asked for: 12, stopped by Hex's settings: 0 (since Hex last started)

            Last dictation (durations only, held in memory until Hex's process ends; a dictation discarded with ✕ isn't counted; nothing said or typed): none since Hex started

        """.trimIndent(), report(listOf("Build: Hex 0.2.2 (build 5), preview"),
            "Taps Hex asked for: 12, stopped by Hex's settings: 0 (since Hex last started)"))
        val withLast = report(listOf("Build: Hex 0.2.2 (build 5), preview"),
            last = DictationTimes(DictationPlace.Keyboard, 3_000, 2_200, ModelAtTick.Loaded, 0, true, 40, 41, 3_421, 3_433, 9_800))
        assertTrue(withLast.contains("\n\nLast dictation (durations only"))
        assertTrue(withLast.endsWith("  decode 3380 ms; processor 9800 ms, 2.9× the decode's wall time\n"))
    }
    @Test fun undoBesideANoteIsItsIconSoTheNoteKeepsTheLine() {
        // "Stopped at 1 minute" or the low-memory note shares the line with Undo: the chip drops its words, the note
        // may wrap once. Alone, Undo dictation keeps its words and the hint line stays one line.
        assertEquals(UndoLook(label = false, noteLines = 2), undoLook(shared = true))
        assertEquals(UndoLook(label = true, noteLines = 1), undoLook(shared = false))
    }
}
