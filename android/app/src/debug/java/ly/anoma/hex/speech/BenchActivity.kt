package ly.anoma.hex.speech

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import ly.anoma.hex.R

/** Debug builds' bench that runs with Hex itself in front, where EMUI's BroadcastQueue stops the
 * receiver's broadcast ever arriving:
 * `adb shell am start -n ly.anoma.hex/.speech.BenchActivity --es model fluid --es path /path/to/clip.wav`
 * (also "gigaam" and "whisper"; the WAV is 16 kHz mono PCM). It runs the same bench the receiver does
 * (Bench.run) on a background thread, appends it to bench.txt beside the log's lines and shows them on
 * screen; a tap, back, or half a minute of nobody looking closes it, and the file keeps the run. Debug
 * source set and debug manifest only: the Play and Preview builds have neither. */
internal class BenchActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val close = Runnable { finish() }
    private lateinit var lines: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A bench that outlasts the screen's timeout is no bench of this phone at work.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        lines = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            typeface = Typeface.MONOSPACE
            setTextColor(getColor(R.color.ink))
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(getColor(R.color.page))
            addView(lines, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        val model = intent.getStringExtra("model") ?: "fluid"
        val path = intent.getStringExtra("path")
        if (path == null) {
            show("--es path /path/to/clip.wav is missing (16 kHz mono PCM WAV; model fluid, gigaam or whisper)")
            return
        }
        show("$model: benchmarking $path…")
        // The bench holds the model and the audio, and outlives this activity only as long as it needs to.
        Thread({
            val run = Bench.run(applicationContext, model, path)
            Bench.append(applicationContext, run)
            main.post { if (!isDestroyed) show(run.lines.joinToString("\n")) }
        }, "Hex bench screen").start()
    }

    /** The lines so far, and the clock that closes them. */
    private fun show(text: String) {
        lines.text = text
        main.removeCallbacks(close)
        main.postDelayed(close, SHOWN_MS)
    }

    override fun onDestroy() { main.removeCallbacks(close); super.onDestroy() }

    /** A tap closes it once there is something to read; the window keeps the screen on meanwhile. */
    override fun onUserInteraction() { if (lines.text.isNotEmpty()) finish() }

    companion object {
        /** How long the result stays on screen before the activity closes itself. */
        private const val SHOWN_MS = 30_000L
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
