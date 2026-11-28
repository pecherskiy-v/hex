package ly.anoma.hex.speech

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import ly.anoma.hex.BuildConfig

/** Debug builds' dictation benchmark, reached from adb rather than Hex's own screens:
 * `adb shell am broadcast -a ru.pecherskiy_v.hex.BENCH --es path /path/to/clip.wav`
 * (the WAV is 16 kHz mono PCM). It transcribes the file with Fluid Speech Pro and logs the text with its
 * load, decode and wall times and the audio's length, to tag HexBench — measuring the phone, not a person
 * speaking — and appends the run to bench.txt in Hex's external files dir (Bench.append), which is what a
 * run leaves behind where EMUI drops the log's lines. Registered in the debug manifest only, and it does
 * nothing outside debug and preview builds. Where EMUI also blocks the broadcast, start debug's
 * BenchActivity instead, which runs the same bench with Hex in front. */
internal class BenchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!BuildConfig.DIAGNOSTICS) return
        val app = context.applicationContext
        val path = intent.getStringExtra("path") ?: return
        val pending = goAsync()
        Thread({
            try {
                val run = Bench.run(app, path)
                run.lines.forEach { Log.i(TAG, it) }
                Bench.append(app, run)
            } finally {
                pending.finish()
            }
        }, "Hex bench").start()
    }

    private companion object {
        const val TAG = "HexBench"
    }
}
