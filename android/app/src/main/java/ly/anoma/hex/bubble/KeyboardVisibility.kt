package ly.anoma.hex.bubble

import java.util.concurrent.CopyOnWriteArraySet

/** Whether Hex's own keyboard is on the screen just now, as [ly.anoma.hex.keyboard.HexKeyboard] tells it from the
 * InputMethodService's own callbacks, and who wants to know at once. The keyboard and the button's service are one
 * process, so the truth is kept here: no broadcast to miss, no preference to go stale. The button hides while the
 * keyboard is up — unless the person hid it themselves, which the keyboard neither undoes nor brings back. */
internal object KeyboardVisibility {
    @Volatile var shown: Boolean = false
        private set
    private val listeners = CopyOnWriteArraySet<(Boolean) -> Unit>()

    fun listen(listener: (Boolean) -> Unit) { listeners += listener }
    fun deafen(listener: (Boolean) -> Unit) { listeners -= listener }

    /** The keyboard's word on it, told on the main thread and only when it changed. */
    fun set(shown: Boolean) {
        if (this.shown == shown) return
        this.shown = shown
        listeners.forEach { it(shown) }
    }

    /** Forgets the keyboard and everyone listening: nothing of the last process is to be told twice. */
    fun reset() { shown = false; listeners.clear() }
}
