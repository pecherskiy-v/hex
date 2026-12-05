package ly.anoma.hex.bubble

import android.service.quicksettings.TileService
import ly.anoma.hex.R

/** Quick Settings › Кнопка диктовки: shows the button or hides it without touching its switch, and says which it is —
 * active while the button is on the screen, inactive while the person has it hidden (or the lab is off, when a tap
 * changes nothing: the tile is only a reflection then). The service is told at once, and comes up if it was down. */
class DictationBubbleTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.state = DictationBubble.tileState(this)
        tile.label = getString(R.string.bubble_tile)
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (!DictationBubble.enabled(this)) return
        DictationBubble.toggle(this)
    }
}
