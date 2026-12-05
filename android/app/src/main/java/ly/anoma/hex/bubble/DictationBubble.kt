package ly.anoma.hex.bubble

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.app.StatusBarManager
import android.provider.Settings
import android.service.quicksettings.Tile
import androidx.core.content.ContextCompat
import ly.anoma.hex.R

/** Labs › Прятать к краю через: how long the button may sit untouched before it becomes a strip at its edge. Off
 * until the person chooses a while. */
internal enum class BubbleDock(val ms: Long) {
    Off(0L), Seconds5(5_000L), Seconds15(15_000L);

    companion object {
        fun of(stored: String?) = entries.firstOrNull { it.name == stored } ?: Off
    }
}

/** The floating dictation button: Labs' switch, whether the person has it hidden, where it was left, how long it may
 * sit untouched, and bringing its service up or down to match the switch and what the button needs — «Поверх других
 * приложений» allowed and the microphone granted. */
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
     * lab is off. */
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
     * with the switch. Called from the app's own screens only (Labs' switch, a permission's answer, coming back to
     * the app), where Android lets a service come to the front. */
    fun sync(context: Context) {
        tileEnabled(context, enabled(context))
        sync(context, null)
    }

    private fun sync(context: Context, action: String?) {
        val intent = Intent(context, DictationBubbleService::class.java).setAction(action)
        if (allowed(context)) ContextCompat.startForegroundService(context, intent) else context.stopService(intent)
    }

    /** Shows or hides the button without touching its switch: the tile, the app's shortcut and the notification's
     * «Показать кнопку». The running service hears at once; one that is down comes up if everything allows, and then
     * shows the button or keeps it hidden as the person chose. */
    fun show(context: Context, shown: Boolean) {
        setHidden(context, !shown)
        sync(context, if (shown) ACTION_SHOW else ACTION_HIDE)
    }

    /** The launcher icon's shortcut «Показать кнопку диктовки» (res/xml/shortcuts.xml) opens the app with its action:
     * the button comes back. A launch from History or a restored one is not the shortcut's word, as it is not a
     * page's. */
    fun fromShortcut(context: Context, intent: Intent?, fresh: Boolean) {
        if (fresh && intent?.action == ACTION_SHOW) show(context, true)
    }

    /** The tile's tap: the button goes or comes back; what it is now — shown — is returned for the tile to say. */
    fun toggle(context: Context): Boolean {
        val shown = hidden(context)
        show(context, shown)
        return shown
    }

    /** The tile is Android's component to offer: with the switch on it is enabled, and Android 13 and later is asked
     * to add it to Quick Settings the once, when it is first enabled; with the switch off Android offers no tile at
     * all, as with the Quick Settings dictation tile — nothing can disagree with what Android shows. */
    fun tileEnabled(context: Context, on: Boolean) {
        val manager = context.packageManager
        val tile = ComponentName(context, DictationBubbleTile::class.java)
        val want = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        val now = manager.getComponentEnabledSetting(tile)
        if (now != want) manager.setComponentEnabledSetting(tile, want, PackageManager.DONT_KILL_APP)
        // The request to add it comes only when it was just enabled, not on every resume.
        if (!on || now == want || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        try {
            context.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
                tile, context.getString(R.string.bubble_tile), Icon.createWithResource(context, R.drawable.hex_mark),
                context.mainExecutor) {}
        } catch (_: RuntimeException) {
            // Android said no (or has no Quick Settings): the tile is still in Quick Settings' edit list.
        }
    }

    /** The button goes for good: the switch off, the tile Android offers gone with it, the window and the
     * notification away, the service with them. */
    fun remove(context: Context) {
        setEnabled(context, false)
        tileEnabled(context, false)
        context.stopService(Intent(context, DictationBubbleService::class.java))
    }
}
