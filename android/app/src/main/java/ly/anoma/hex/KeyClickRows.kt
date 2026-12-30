package ly.anoma.hex

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import ly.anoma.hex.hexColor
import ly.anoma.hex.keyboard.KeyClick
import ly.anoma.hex.keyboard.KeyClicks
import ly.anoma.hex.keyboard.KeyLooks
import ly.anoma.hex.typing.TypingPreferences

/** Labs › Keyboard › Silent keys (#4357) and Key click volume (#3005), inside the Keyboard group's card. Silent keys
 * mutes the key click; while it is on, the rest has nothing to set and is hidden (its choices are kept). Key click
 * volume is the toggle and, while it is on, a 5–100% slider that clicks at the level shown as it moves — in the click's
 * own set, as the keys play it. This Hex's click settings sit under it in the same block and nowhere else: the set the
 * keys click in (Щелчок and its own sets, their page one tap away), and whether a phone in vibrate mode still clicks. */
@Composable
internal fun KeyClickRows(typing: TypingPreferences, revision: Int, soundOn: Boolean, openSounds: () -> Unit) {
    val context = LocalContext.current
    val silent = remember(revision) { typing.silentKeys }
    Toggle(stringResource(R.string.silent_keys), stringResource(R.string.silent_keys_detail), silent) {
        typing.silentKeys = it
    }
    if (silent) return
    Rule()
    val on = remember(revision) { typing.keyClickVolume }
    val set = remember(revision) { typing.clickSet }
    val inVibrate = remember(revision) { typing.soundInVibrate }
    Toggle(stringResource(R.string.key_click_volume), stringResource(R.string.key_click_volume_detail), on) {
        typing.keyClickVolume = it
    }
    if (on) {
        // Saved when the drag ends, so the settings listener doesn't recompose the page at every step.
        var percent by remember(revision) { mutableIntStateOf(typing.keyClickPercent) }
        val name = stringResource(R.string.key_click_volume)
        val ink = hexColor(R.color.ink)
        val track = hexColor(R.color.modifier)
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Slider(value = percent.toFloat(),
                onValueChange = { v ->
                    val p = KeyClick.clamp((v / KeyClick.STEP).roundToInt() * KeyClick.STEP)
                    if (p != percent) { percent = p; KeyClicks.sample(context, set, KeyLooks.volume(p)) }
                },
                onValueChangeFinished = { typing.keyClickPercent = percent },
                valueRange = KeyClick.MIN.toFloat()..KeyClick.MAX.toFloat(),
                steps = (KeyClick.MAX - KeyClick.MIN) / KeyClick.STEP - 1,
                colors = SliderDefaults.colors(thumbColor = ink, activeTrackColor = ink, inactiveTrackColor = track,
                    activeTickColor = track, inactiveTickColor = ink),
                modifier = Modifier.weight(1f).semantics { contentDescription = name })
            Label(stringResource(R.string.key_click_volume_percent, percent), size = 14,
                mod = Modifier.widthIn(min = 44.dp))
        }
        if (!soundOn) {
            // Оформление's Sound switch is off: nothing plays, whatever the level — say so rather than a silent slider.
            Label(stringResource(R.string.key_click_volume_sound_off), size = 14, muted = true, lines = Int.MAX_VALUE,
                mod = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
        }
        Rule()
    }
    Rule()
    Entry(stringResource(R.string.sound_set), value = stringResource(set.label), action = openSounds)
    Rule()
    // A phone kept in vibrate mode may still click; one fully silent never does.
    Toggle(stringResource(R.string.key_sound_vibrate), stringResource(R.string.key_sound_vibrate_detail), inVibrate) {
        typing.soundInVibrate = it
    }
}
