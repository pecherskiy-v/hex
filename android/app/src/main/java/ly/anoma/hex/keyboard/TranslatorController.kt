package ly.anoma.hex.keyboard

import android.view.ViewGroup
import android.widget.LinearLayout
import ly.anoma.hex.R
import ly.anoma.hex.history.History
import ly.anoma.hex.history.HistoryKind

/** What Translate takes from the field: the text before the cursor typed since the last translation Hex inserted
 * ([lastInserted]), without the spaces around it. Null when there is nothing to translate. Plain Kotlin, unit-tested. */
internal object TranslatorText {
    fun source(before: String, lastInserted: String?): String? {
        val start = lastInserted?.takeIf { it.isNotEmpty() }?.let { before.lastIndexOf(it) }?.takeIf { it >= 0 }
            ?.let { it + lastInserted.length } ?: 0
        return before.substring(start).trim().takeIf { it.isNotEmpty() }
    }
}

/** What the keyboard does for the translator's panel: opens it in the keys' own place and closes it. */
internal interface TranslatorHost {
    /** The panel opens: the strip, the translator's bar and the keys go, and the panel takes their height. */
    fun openTranslatorPanel()
    /** The panel closes: the keys come back. */
    fun closeTranslatorPanel()
}

/** Translator mode on the keyboard: the bar above the strip, the language panel, Translate for typed text, and
 * dictations translated before they are typed. */
internal class TranslatorController(private val ime: HexKeyboard) {
    private val made = lazy { TranslatorMode(ime) }
    val mode by made
    private var bar: TranslatorBar? = null
    private var panel: TranslatorPanel? = null
    private var host: TranslatorHost? = null
    private var lastInserted: String? = null
    private var busy = false

    val on get() = mode.on
    /** The panel the keyboard shows in its own place, when this keyboard view carries it. */
    val languagesPanel: TranslatorPanel? get() = panel

    /** Puts the bar at the top of [board] and the panel in the keys' place (a new keyboard view calls it as it
     * builds). [host] opens and closes the panel over the keyboard. */
    fun attach(board: LinearLayout, paints: KeyPaints, host: TranslatorHost) {
        this.host = host
        panel?.closed()
        val madeBar = TranslatorBar(ime, paints.ink, paints.key, paints.dark, onPair = { this.host?.openTranslatorPanel() },
            onSwap = { setPair(mode.pair.swapped()) }, onTranslate = ::translateTyped, onClose = { toggle(false) })
        madeBar.pair(mode.pair)
        (madeBar.parent as? ViewGroup)?.removeView(madeBar)
        board.addView(madeBar, 0, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, madeBar.barHeight))
        madeBar.visibility = if (mode.on) android.view.View.VISIBLE else android.view.View.GONE
        bar = madeBar
        val madePanel = TranslatorPanel(ime, mode, paints, onTerms = { ime.openTranslationTerms() }) {
            this.host?.closeTranslatorPanel()
        }
        madePanel.visibility = android.view.View.GONE
        (madePanel.parent as? ViewGroup)?.removeView(madePanel)
        board.addView(madePanel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0))
        panel = madePanel
    }

    /** The strip's Translate tool: the mode on; while it is on, the languages panel. */
    fun toolTapped() { if (!mode.on) toggle(true) else host?.openTranslatorPanel() }

    /** The strip's Translate button: the mode on or off. */
    fun toggle(value: Boolean = !mode.on) {
        mode.on = value
        lastInserted = null
        bar?.show(null)
        bar?.visibility = if (value) android.view.View.VISIBLE else android.view.View.GONE
    }

    /** The bar shows or hides with the panel: [shown] false while the panel takes the keyboard's place. */
    fun barShown(shown: Boolean) {
        bar?.visibility = if (shown && mode.on) android.view.View.VISIBLE else android.view.View.GONE
    }

    /** The bar's height, as the panel's own height keeps the keyboard's when it opens. */
    fun barHeight(): Int = bar?.barHeight ?: 0

    private fun setPair(pair: TranslatePair) { mode.pair = pair; bar?.pair(pair); bar?.show(null) }

    private fun note(translation: Translation, source: String) = ime.getString(
        if (translation.by == TranslatedBy.Server) R.string.translator_from_server else R.string.translator_from_phone, source)

    /** Translate: the text typed since the last translation is replaced by its translation. */
    private fun translateTyped() {
        if (busy || ime.engine.secure) return
        val ic = ime.currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(MAX_SOURCE, 0)?.toString() ?: return
        val source = TranslatorText.source(before, lastInserted) ?: run { bar?.show(ime.getString(R.string.translator_nothing)); return }
        busy = true; bar?.busy(true); bar?.show(ime.getString(R.string.translator_working))
        mode.translate(source) { result ->
            busy = false; bar?.busy(false)
            if (result == null) { bar?.show(ime.getString(R.string.translator_failed)); return@translate }
            val now = ime.currentInputConnection ?: return@translate
            val current = now.getTextBeforeCursor(MAX_SOURCE, 0)?.toString().orEmpty()
            // The field moved on while it translated: leave it, the line still shows the translation's source.
            val at = current.lastIndexOf(source)
            if (at < 0 || current.substring(at + source.length).isNotBlank()) { bar?.show(ime.getString(R.string.translator_failed)); return@translate }
            val trailing = current.length - at
            now.beginBatchEdit()
            now.deleteSurroundingText(trailing, 0)
            now.commitText(result.text, 1)
            now.endBatchEdit()
            lastInserted = result.text
            bar?.pair(mode.pair)
            // The History keeps the translation with what it was made from, on this phone (never a password field:
            // translateTyped refuses secure ones).
            History.add(ime, HistoryKind.Translation, result.text, source)
            bar?.show(note(result, source))
        }
    }

    /** A dictation while the mode is on: [insert] gets its translation, or the words as heard when neither the
     * server nor the phone could translate (the line says so). The History keeps the translation with the words it
     * came from — or the words as heard when there was none — on this phone. */
    fun dictation(text: String, insert: (text: String, language: String) -> Unit) {
        val pair = mode.pair
        bar?.show(ime.getString(R.string.translator_working))
        mode.translate(text) { result ->
            if (result == null) {
                bar?.show(ime.getString(R.string.translator_failed)); insert(text, pair.from.code)
                History.add(ime, HistoryKind.Dictation, text); return@translate
            }
            lastInserted = result.text
            bar?.pair(mode.pair)
            bar?.show(note(result, text))
            History.add(ime, HistoryKind.Translation, result.text, text)
            insert(result.text, pair.to.code)
        }
    }

    fun close() { if (made.isInitialized()) mode.close() }

    private companion object { const val MAX_SOURCE = 2000 }
}
