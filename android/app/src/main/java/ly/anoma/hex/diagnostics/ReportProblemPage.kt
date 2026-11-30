package ly.anoma.hex.diagnostics

import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ly.anoma.hex.Card
import ly.anoma.hex.Label
import ly.anoma.hex.R
import ly.anoma.hex.hexColor
import ly.anoma.hex.keyboard.hexClip

/** Home › «Сообщить о проблеме»: nothing leaves the phone by itself. The page holds the promise, the copy
 * button with the very text it hands over under it — monospace, selectable, so a person sees what they give —
 * and the GitHub button, which copies the same text again and opens this fork's issue form, carrying it in
 * the form's own field while it fits a browser's address bar. */
@Composable
internal fun ReportProblemPage() {
    val context = LocalContext.current
    // The server's reachability is a network round trip, so the block is built off the main thread.
    var info by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { info = withContext(Dispatchers.IO) { reportInfo(context) } }

    Label(stringResource(R.string.report_note), muted = true, size = 14, lines = Int.MAX_VALUE)
    if (info == null) Label(stringResource(R.string.report_collecting), muted = true, size = 14)

    var copied by remember { mutableStateOf(false) }
    fun copy() {
        val text = info ?: return
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(hexClip(context.getString(R.string.app_name), text))
        // Android 13 and later show their own copied preview.
        copied = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
    }
    Button(stringResource(if (copied) R.string.home_copied else R.string.report_copy_info), info != null) { copy() }

    // What Copy copies and GitHub carries, under the button, shown whole: a person checks what they give
    // before they give it.
    info?.let { text ->
        Card {
            SelectionContainer {
                BasicText(text, Modifier.padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 16.dp),
                    style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp,
                        color = hexColor(R.color.ink)))
            }
        }
    }

    Button(stringResource(R.string.report_open_github), info != null) {
        // Copied first, so the text is at hand wherever the form could not carry it.
        copy()
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(issueUrl(info!!))))
    }
}

/** One of the page's two full-width buttons, Send feedback's own look. */
@Composable
private fun Button(text: String, enabled: Boolean, action: () -> Unit) {
    // Both states share the same modifiers and differ only in colour; a graphics layer that existed only while
    // disabled left the whole button undrawn once it went away as it became enabled.
    Box(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp))
        .background(hexColor(if (enabled) R.color.ink else R.color.sheet))
        .clickable(enabled, role = Role.Button, onClick = action),
        contentAlignment = Alignment.Center) { Label(text, inverted = enabled, muted = !enabled, weight = FontWeight.SemiBold) }
}
