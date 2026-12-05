package ly.anoma.hex.bubble

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.app.StatusBarManager
import android.provider.Settings
import android.service.quicksettings.Tile
import androidx.core.content.ContextCompat
import ly.anoma.hex.R

/** Settings › Dictation › Dock to the edge after: how long the button may sit untouched before it becomes a strip
 * at its edge. Off until the person chooses a while. */
internal enum class BubbleDock(val ms: Long) {
    Off(0L), Seconds5(5_000L), Seconds15(15_000L);

    companion object {
        fun of(stored: String?) = entries.firstOrNull { it.name == stored } ?: Off
    }
}

/** The floating dictation button: its switch in Settings › Dictation, whether the person has it hidden, where it was
 * left, how long it may sit untouched, and bringing its service up or down to match the switch and what the button
 * needs — «Поверх других приложений» allowed and the microphone granted. */
internal object DictationBubble {
    const val PREFS = "bubble"
    /** The tile's, the shortcut's and the notification's words to the service: the button comes back, or goes
     * without the switch going off. [ACTION_REMOVE] turns the switch off, as the notification's «Убрать» does. */
    const val ACTION_SHOW = "ly.anoma.hex.bubble.SHOW"
    const val ACTION_HIDE = "ly.anoma.hex.bubble.HIDE"
    const val ACTION_REMOVE = "ly.anoma.hex.bubble.REMOVE"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context) = prefs(context).getBoolean("enabled", false)
    /** The switch on is the person asking for the button: whatever hiding was kept is forgotten, and it comes back. */
    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("enabled", on).apply { if (on) putBoolean("hidden", false) }.apply()
    }

    /** «Скрыта»: the button is off the screen until shown again — the tile, the shortcut, the notification's action
     * or the keyboard's going never turn the switch off, and the keyboard's coming never brings it back. Kept on the
     * phone, so a restart finds it where the person left it. */
    fun hidden(context: Context) = prefs(context).getBoolean("hidden", false)
    fun setHidden(context: Context, hidden: Boolean) { prefs(context).edit().putBoolean("hidden", hidden).apply() }

    /** Whether the button is on the screen as far as the person's choices go: the switch on and not hidden. What the
     * keyboard does with it is the service's own business. */
    fun shown(context: Context) = enabled(context) && !hidden(context)

    /** The Quick Settings tile's state: active while the button is on the screen, inactive while it is hidden or the
     * switch is off. */
    fun tileState(context: Context) = if (shown(context)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE

    /** How long the button may sit untouched before it docks; off until chosen. */
    fun dock(context: Context): BubbleDock = BubbleDock.of(prefs(context).getString("dock", null))
    fun setDock(context: Context, dock: BubbleDock) { prefs(context).edit().putString("dock", dock.name).apply() }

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

    /** Starts the service when the button may show and stops it otherwise, and keeps the tile Android offers in step
     * with the switch. Called from the app's own screens only (the Dictation switch, a permission's answer, coming back
     * to the app), where Android lets a service come to the front. */
    fun sync(context: Context) {
        tileEnabled(context, enabled(context))
        sync(context, null)
    }

    private fun sync(context: Context, action: String?) {
        val intent = Intent(context, DictationBubbleService::class.java).setAction(action)
        if (allowed(context)) ContextCompat.startForegroundService(context, intent) else context.stopService(intent)
    }

    /** Shows or hides the button without touching its switch: the tile, the shortcut and the notification's
     * «Показать кнопку». The running service hears at once; one that is down comes up if everything allows, and then
     * shows the button or keeps it hidden as the person chose. */
    fun show(context: Context, shown: Boolean) {
        setHidden(context, !shown)
        sync(context, if (shown) ACTION_SHOW else ACTION_HIDE)
    }

    /** The shortcut's and the tile's word while the feature is off: the switch goes on — which forgets whatever
     * hiding was kept — and the service comes up with the button shown. Safe to call again while the button is
     * already up: the switch and the service are told the same thing. */
    fun enableAndShow(context: Context) {
        setEnabled(context, true)
        sync(context, ACTION_SHOW)
    }

    /** The transparent activity that turns the feature on, or opens Android's screen for the permission and brings
     * the button up on return: what the Quick Settings tile starts when the feature is off and the permission is
     * missing. In a task of its own, as a Service must start it. */
    fun showIntent(context: Context): Intent =
        Intent(context, ShowDictationBubbleActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Android's own screen for «Поверх других приложений», opened for this app alone. In a task of its own, over
     * the one [ShowDictationBubbleActivity] waits in. */
    fun permissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The tile's tap: the button goes or comes back; what it is now — shown — is returned for the tile to say. */
    fun toggle(context: Context): Boolean {
        val shown = hidden(context)
        show(context, shown)
        return shown
    }

    /** The tile is Android's component to offer, and now it is always offered: with the feature off its tap turns it
     * on. Android 13 and later is asked to add it to Quick Settings the once, when the feature is first turned on —
     * not on every resume. */
    fun tileEnabled(context: Context, on: Boolean) {
        val manager = context.packageManager
        val tile = ComponentName(context, DictationBubbleTile::class.java)
        val want = PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        val now = manager.getComponentEnabledSetting(tile)
        if (now != want) manager.setComponentEnabledSetting(tile, want, PackageManager.DONT_KILL_APP)
        if (!on || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val prefs = prefs(context)
        if (prefs.getBoolean("tileAsked", false)) return
        prefs.edit().putBoolean("tileAsked", true).apply()
        try {
            context.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
                tile, context.getString(R.string.bubble_tile), Icon.createWithResource(context, R.drawable.hex_mark),
                context.mainExecutor) {}
        } catch (_: RuntimeException) {
            // Android said no (or has no Quick Settings): the tile is still in Quick Settings' edit list.
        }
    }

    /** The button goes for good: the switch off, the window and the notification away, the service with them. The
     * tile stays offered, so the person can bring the button back from Quick Settings. */
    fun remove(context: Context) {
        setEnabled(context, false)
        tileEnabled(context, false)
        context.stopService(Intent(context, DictationBubbleService::class.java))
    }
}
