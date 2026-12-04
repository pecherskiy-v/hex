package ly.anoma.hex.history

import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ly.anoma.hex.Action
import ly.anoma.hex.Card
import ly.anoma.hex.Entry
import ly.anoma.hex.GoogleBadge
import ly.anoma.hex.Label
import ly.anoma.hex.R
import ly.anoma.hex.Rule
import ly.anoma.hex.hexColor
import ly.anoma.hex.inter
import ly.anoma.hex.keyboard.hexClip

/** Settings › История: the dictations and translations kept on this phone, newest first — a search over their
 * texts, a tap copying one and a hold taking it away (the last one with its Undo), how long they are kept, and
 * the one ask that clears them all. */
@Composable
internal fun HistoryPage(context: Context, retention: HistoryRetention, chooseRetention: () -> Unit) {
    // The file is read off the main thread each time it changed; null until the first read ends.
    val revision by History.revision.collectAsState()
    var items by remember { mutableStateOf<List<HistoryEntry>?>(null) }
    LaunchedEffect(revision) { items = withContext(Dispatchers.IO) { History.items(context) } }
    var query by remember { mutableStateOf("") }
    var shown by remember { mutableIntStateOf(HistoryRules.PAGE) }
    LaunchedEffect(query) { shown = HistoryRules.PAGE }
    // The entry whose text was just copied — its row says so for a moment — and the one a hold took away,
    // which stays above the list for its Undo.
    var copied by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(copied) { if (copied != null) { delay(1_500); copied = null } }
    var removed by remember { mutableStateOf<HistoryEntry?>(null) }
    var askingClear by remember { mutableStateOf(false) }
    BackHandler(askingClear) { askingClear = false }

    Label(stringResource(R.string.history_detail), muted = true, size = 14, lines = Int.MAX_VALUE, mod = Modifier.padding(start = 16.dp))
    Card {
        Entry(stringResource(R.string.history_retention), stringResource(R.string.history_retention_detail),
            value = stringResource(retention.label), action = chooseRetention)
        Rule()
        if (askingClear) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label(stringResource(R.string.history_clear_confirm), weight = FontWeight.Medium, lines = 3,
                mod = Modifier.weight(1f).padding(start = 16.dp))
            Action(stringResource(R.string.learn_fixes_delete_action)) { History.clear(context); removed = null; askingClear = false }
            Action(stringResource(R.string.learn_fixes_cancel)) { askingClear = false }
        } else Entry(stringResource(R.string.history_clear), value = "", action = { askingClear = true })
    }
    Card {
        val ink = hexColor(R.color.ink)
        BasicTextField(query, { query = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            textStyle = TextStyle(color = ink, fontFamily = inter, fontSize = 16.sp), cursorBrush = SolidColor(ink),
            decorationBox = { field -> Box { if (query.isEmpty()) Label(stringResource(R.string.history_search_hint), muted = true); field() } })
    }
    val kept = items ?: return
    val found = HistoryRules.search(kept, query)
    val visible = found.take(shown)
    when {
        kept.isEmpty() -> Label(stringResource(R.string.history_empty), muted = true, size = 14, lines = Int.MAX_VALUE,
            mod = Modifier.padding(start = 16.dp))
        found.isEmpty() -> Label(stringResource(R.string.history_nothing_found, query.trim()), muted = true, size = 14, lines = Int.MAX_VALUE,
            mod = Modifier.padding(start = 16.dp))
        else -> Card {
            removed?.let { gone ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Label(stringResource(R.string.history_deleted), weight = FontWeight.Medium, mod = Modifier.weight(1f).padding(start = 16.dp))
                    Action(stringResource(R.string.words_undo)) { History.restore(context, gone); removed = null }
                }
                Rule()
            }
            visible.forEachIndexed { i, entry ->
                if (i != 0) Rule()
                HistoryRow(entry, copied == entry.id, copy = {
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(hexClip(context.getString(R.string.app_name), entry.text))
                    copied = entry.id
                }, delete = { History.delete(context, entry.id); removed = entry })
            }
            if (found.size > visible.size) {
                Rule()
                Entry(stringResource(R.string.history_more), value = "", action = { shown += HistoryRules.PAGE })
            }
        }
    }
}

/** One entry: its kind and when, then the text — for a translation the original above, quiet, and the translation
 * under it. A tap copies the text (the kind's place says "Copied" for a moment); a hold takes the entry away. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryRow(entry: HistoryEntry, copied: Boolean, copy: () -> Unit, delete: () -> Unit) {
    Column(Modifier.fillMaxWidth()
        .combinedClickable(role = Role.Button, onClick = copy, onLongClickLabel = stringResource(R.string.dictionary_delete), onLongClick = delete)
        .padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Label(stringResource(entry.kind.label), weight = FontWeight.Medium, size = 13)
            // The system's own words for how long ago, in the phone's language: "5 min. ago", "yesterday", "3 Jan".
            Label(DateUtils.getRelativeTimeSpanString(entry.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_RELATIVE).toString(), muted = true, size = 13, mod = Modifier.weight(1f))
            if (copied) Label(stringResource(R.string.home_copied), weight = FontWeight.Medium, size = 13)
        }
        entry.source?.let { Label(it, muted = true, size = 13, lines = 2, mod = Modifier.padding(top = 2.dp)) }
        Label(entry.text, size = 15, lines = 4, mod = Modifier.padding(top = 2.dp))
        // A translation in History carries Google's official badge beside it: the translation is Google's,
        // whoever carried it out, and History never shows one without it.
        if (entry.kind == HistoryKind.Translation) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            GoogleBadge(Modifier.padding(top = 2.dp))
        }
    }
}
