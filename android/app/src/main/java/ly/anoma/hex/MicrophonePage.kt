package ly.anoma.hex

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import ly.anoma.hex.speech.Microphone

/** A Settings › Диктовка › Микрофон choice's name. Automatic's is the word every choice page uses. */
internal val Microphone.label get() = when (this) {
    Microphone.Phone -> R.string.microphone_phone
    Microphone.Automatic -> R.string.settings_automatic
    Microphone.Headset -> R.string.microphone_headset
}

/** What the choice means, one line under its name: where a dictation listens, and that a Bluetooth headset switches
 * to call quality. */
internal val Microphone.detail get() = when (this) {
    Microphone.Phone -> R.string.microphone_phone_detail
    Microphone.Automatic -> R.string.microphone_automatic_detail
    Microphone.Headset -> R.string.microphone_headset_detail
}

/** Settings › Диктовка › Микрофон's page: the phone's own microphone (the default), Automatic (what every dictation
 * did before: a Bluetooth headset when one is connected, else Android's choice), or a headset's — Bluetooth first,
 * then USB, then wired, else the phone's. A choice is kept at once and the page returns to Диктовка, as the other
 * choice pages do. */
@Composable internal fun MicrophonePage(chosen: Microphone, pick: (Microphone) -> Unit) {
    Card {
        Microphone.entries.forEachIndexed { i, it ->
            if (i != 0) Rule()
            Entry(stringResource(it.label), stringResource(it.detail), value = if (it == chosen) "✓" else "", action = { pick(it) })
        }
    }
}
