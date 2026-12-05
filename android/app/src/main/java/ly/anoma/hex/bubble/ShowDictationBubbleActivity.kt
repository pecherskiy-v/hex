package ly.anoma.hex.bubble

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import ly.anoma.hex.R

/** The launcher icon's shortcut «Кнопка диктовки» (res/xml/shortcuts.xml) and the Quick Settings tile while the
 * feature is off: a transparent activity that draws nothing, so it never opens Hex's own window. With «Поверх других
 * приложений» already allowed it turns the feature on, brings the button back and finishes at once; without the
 * permission it opens Android's own screen for it with a word, and on return — in [onResume] — shows the button if
 * the permission was given. It finishes itself on every path, so it needs no `noHistory` — and must not have it:
 * Android finishes a no-history activity as soon as another one covers it, and then nothing is left to come back to. */
class ShowDictationBubbleActivity : Activity() {
    /** Set once Android's permission screen has taken the foreground: the first resume is the launch's own, and it
     * must stay; a later one without the permission is the person coming back without it, and then this goes too. */
    private var away = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Made again after Android threw the process away while the permission screen was up: no second screen and
        // no second word — the next resume is the return.
        if (savedInstanceState != null) { away = true; return }
        if (DictationBubble.overlay(this)) { show(); return }
        Toast.makeText(this, R.string.bubble_overlay_toast, Toast.LENGTH_SHORT).show()
        startActivity(DictationBubble.permissionIntent(this))
    }

    override fun onResume() {
        super.onResume()
        if (DictationBubble.overlay(this)) { show(); return }
        // Coming back from Android's screen without the permission: nothing is left to show, so nothing stays.
        if (away) finish()
    }

    override fun onPause() {
        super.onPause()
        away = true
    }

    private fun show() {
        DictationBubble.enableAndShow(this)
        finish()
    }
}
