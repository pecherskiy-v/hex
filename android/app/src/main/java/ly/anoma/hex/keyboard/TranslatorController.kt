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

/** Translator mode on the keyboard: the bar above the strip, Translate for typed text, and dictations translated
 * before they are typed. */
internal class TranslatorController(private val ime: HexKeyboard) {
    private val made = lazy { TranslatorMode(ime) }
    val mode by made
    private var bar: TranslatorBar? = null
    private var lastInserted: String? = null
    private var busy = false

    val on get() = mode.on

    /** Puts the bar at the top of [board] while the mode is on (a new keyboard view calls it as it builds). */
    fun attach(board: LinearLayout, ink: Int, key: Int) {
        val made = TranslatorBar(ime, ink, key, onPair = { setPair(mode.pair.nextTarget()) },
            onSwap = { setPair(mode.pair.swapped()) }, onTranslate = ::translateTyped, onClose = { toggle(false) })
        made.pair(mode.pair)
        (made.parent as? ViewGroup)?.removeView(made)
        board.addView(made, 0, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, made.barHeight))
        made.visibility = if (mode.on) android.view.View.VISIBLE else android.view.View.GONE
        bar = made
    }

    /** The strip's Translate button: the mode on or off. */
    fun toggle(value: Boolean = !mode.on) {
        mode.on = value
        lastInserted = null
        bar?.show(null)
        bar?.visibility = if (value) android.view.View.VISIBLE else android.view.View.GONE
    }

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
            bar?.show(note(result, text))
            History.add(ime, HistoryKind.Translation, result.text, text)
            insert(result.text, pair.to.code)
        }
    }

    fun close() { if (made.isInitialized()) mode.close() }

    private companion object { const val MAX_SOURCE = 2000 }
}
