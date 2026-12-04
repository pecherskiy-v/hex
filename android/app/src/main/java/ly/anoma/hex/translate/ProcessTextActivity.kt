package ly.anoma.hex.translate

import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ly.anoma.hex.Action
import ly.anoma.hex.Card
import ly.anoma.hex.GoogleBadge
import ly.anoma.hex.HexTheme
import ly.anoma.hex.Label
import ly.anoma.hex.R
import ly.anoma.hex.Rule
import ly.anoma.hex.history.History
import ly.anoma.hex.history.HistoryKind
import ly.anoma.hex.keyboard.TranslatePair
import ly.anoma.hex.keyboard.Translation
import ly.anoma.hex.keyboard.TranslatorMode
import ly.anoma.hex.keyboard.hexClip
import ly.anoma.hex.keyboardDark
import ly.anoma.hex.typing.TypingPreferences

/** What the window shows of the translation. */
internal sealed class ProcessTextState {
    object Working : ProcessTextState()
    data class Done(val translation: Translation) : ProcessTextState()
    data class Failed(val line: String) : ProcessTextState()
}

/** «Перевести (Hex RU)» in the text-selection menu of any app (ACTION_PROCESS_TEXT): a small window over the app with
 * the selected text and its translation, made by the keyboard's translator mode's engine (the home server's Ollama
 * when Settings › Dictation › Network server is on, the phone's own translator otherwise or when it doesn't answer).
 * Copy puts the translation in the clipboard; Replace, only for a selection from an editable field, hands the
 * translation back to the app in the result; Close, Back or a tap outside leave the field as it was. */
class ProcessTextActivity : ComponentActivity() {
    private val typing by lazy { TypingPreferences(this) }
    private lateinit var translator: TranslatorMode
    private lateinit var request: ProcessTextRequest
    private lateinit var pair: TranslatePair
    private lateinit var source: String
    private var cut = false
    private var state by mutableStateOf<ProcessTextState>(ProcessTextState.Working)
    private var copied by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val read = ProcessText.read(intent?.getCharSequenceExtra(ProcessText.EXTRA_TEXT),
            intent?.getBooleanExtra(ProcessText.EXTRA_READONLY, false))
        if (read == null) { finish(); return }
        request = read
        val (text, wasCut) = ProcessText.source(read.text)
        source = text; cut = wasCut
        translator = TranslatorMode(this)
        pair = menuPair(translator.pair, translator.pairChosen, source)
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0.32f)
        setContent {
            // The window follows the keyboard's theme as the app does.
            val dark by keyboardDark(typing)
            HexTheme(dark) {
                TranslateSheet(state, source, cut, pair, copied, request.editable, dismiss = ::finish, copy = ::copy, replace = ::replace)
            }
        }
        translate()
    }

    private fun translate() {
        state = ProcessTextState.Working
        translator.translate(source, pair) { result ->
            if (isFinishing || isDestroyed) return@translate
            // The History keeps the translation with its original, on this phone.
            if (result != null) History.add(this, HistoryKind.Translation, result.text, source)
            state = result?.let { ProcessTextState.Done(it) } ?: ProcessTextState.Failed(getString(R.string.process_text_failed))
        }
    }

    /** The translation as it stands, null while it is being made or failed. */
    private fun text(): String? = (state as? ProcessTextState.Done)?.translation?.text

    private fun copy() {
        val text = text() ?: return
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(hexClip(getString(R.string.app_name), text))
        // Android 13 and later show their own copied preview; older ones get the word on the button a moment.
        copied = true
        window.decorView.postDelayed({ copied = false }, 1_500)
    }

    /** The app replaces its selection with the translation: RESULT_OK and EXTRA_PROCESS_TEXT, as the menu's contract says. */
    private fun replace() {
        val text = text() ?: return
        setResult(RESULT_OK, Intent().putExtra(ProcessText.EXTRA_TEXT, text))
        finish()
    }

    override fun onDestroy() { if (::translator.isInitialized) translator.close(); super.onDestroy() }
}

@Composable
private fun TranslateSheet(state: ProcessTextState, source: String, cut: Boolean, pair: TranslatePair, copied: Boolean,
                           editable: Boolean, dismiss: () -> Unit, copy: () -> Unit, replace: () -> Unit) {
    val none = remember { MutableInteractionSource() }
    // A tap outside the card closes it, as Back does: the field keeps its text.
    Box(Modifier.fillMaxSize().clickable(none, null, onClick = dismiss).safeDrawingPadding().padding(12.dp),
        contentAlignment = Alignment.Center) {
        Card(Modifier.widthIn(max = 520.dp).fillMaxWidth().clickable(remember { MutableInteractionSource() }, null) {}) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Label(stringResource(R.string.translator_button_google) + " · " + pair.label, muted = true, size = 13)
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SelectionContainer { Label(source, size = 15, lines = Int.MAX_VALUE) }
                    if (cut) Label(stringResource(R.string.process_text_cut, ProcessText.MAX_CHARS), muted = true, size = 13)
                    Rule()
                    when (val s = state) {
                        ProcessTextState.Working -> Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Label(stringResource(R.string.translator_working), muted = true)
                        }
                        is ProcessTextState.Failed -> Label(s.line, size = 15, lines = Int.MAX_VALUE)
                        is ProcessTextState.Done -> Column {
                            SelectionContainer {
                                Label(s.translation.text, size = 16, weight = FontWeight.Medium, lines = Int.MAX_VALUE)
                            }
                            // Google's official badge stands by the translation, as on the keyboard's bar: the
                            // translation is Google's, whoever carried it out.
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                GoogleBadge(Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    val done = state as? ProcessTextState.Done
                    if (done != null) {
                        Action(stringResource(if (copied) R.string.home_copied else R.string.home_copy), copy)
                        // A cut selection's translation would leave the rest of the field's text behind: never replaces.
                        if (editable && !cut) Action(stringResource(R.string.process_text_replace), replace)
                    }
                    Action(stringResource(R.string.quick_close), dismiss)
                }
                // Google's disclaimer, verbatim and in capitals as Google asks — the same small line as on the
                // keyboard's language panel, at the foot of this window.
                Label(stringResource(R.string.translator_disclaimer), muted = true, size = 9, lines = Int.MAX_VALUE)
            }
        }
    }
}
