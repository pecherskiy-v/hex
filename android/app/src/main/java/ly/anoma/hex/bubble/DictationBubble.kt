package ly.anoma.hex.bubble

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/** The floating dictation button: Labs' switch, where the person left the button, and bringing its service up or down
 * to match the switch and what the button needs — «Поверх других приложений» allowed and the microphone granted. */
internal object DictationBubble {
    const val PREFS = "bubble"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context) = prefs(context).getBoolean("enabled", false)
    fun setEnabled(context: Context, on: Boolean) { prefs(context).edit().putBoolean("enabled", on).apply() }

    /** The edge the button was last left at: the right one until it is dragged to the left. */
    fun right(context: Context) = prefs(context).getString("edge", "right") == "right"
    /** The height it was left at, as a part of the room it had ([BubbleGeometry.part]), half way down until moved. */
    fun part(context: Context) = prefs(context).getInt("part", BubbleGeometry.WHOLE / 2)
    fun place(context: Context, right: Boolean, part: Int) {
        prefs(context).edit().putString("edge", if (right) "right" else "left").putInt("part", part).apply()
    }

    /** Android's permission for the button to draw over other apps, and the microphone's, each as it stands. */
    fun overlay(context: Context) = Settings.canDrawOverlays(context)
    fun microphone(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Whether the button may show now. */
    fun allowed(context: Context) = enabled(context) && overlay(context) && microphone(context)

    /** Starts the service when the button may show and stops it otherwise. Called from the app's own screens only
     * (Labs' switch, a permission's answer, coming back to the app), where Android lets a service come to the front. */
    fun sync(context: Context) {
        val intent = Intent(context, DictationBubbleService::class.java)
        if (allowed(context)) ContextCompat.startForegroundService(context, intent) else context.stopService(intent)
    }

    /** The button goes and the switch turns off: its menu's «Убрать кнопку» and the notification's «Убрать». */
    fun remove(context: Context) {
        setEnabled(context, false)
        context.stopService(Intent(context, DictationBubbleService::class.java))
    }
}
