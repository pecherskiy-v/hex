package ly.anoma.hex.bubble

import android.service.quicksettings.TileService
import ly.anoma.hex.R

/** Quick Settings › Кнопка диктовки: shows the button or hides it without touching its switch, and says which it is —
 * active while the button is on the screen, inactive while the person has it hidden or the feature is off. With the
 * feature off a tap turns it on: with «Поверх других приложений» already allowed the button comes up at once, without
 * it the shortcut's own transparent activity takes over — a word, Android's screen for the permission, and the button
 * brought up on return, so no second tap is needed. The service is told at once, and comes up if it was down. */
class DictationBubbleTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.state = DictationBubble.tileState(this)
        tile.label = getString(R.string.bubble_tile)
        tile.updateTile()
    }

    @Suppress("DEPRECATION")
    override fun onClick() {
        super.onClick()
        if (!DictationBubble.enabled(this)) {
            if (DictationBubble.overlay(this)) { DictationBubble.enableAndShow(this); return }
            startActivityAndCollapse(DictationBubble.showIntent(this))
            return
        }
        DictationBubble.toggle(this)
    }
}
