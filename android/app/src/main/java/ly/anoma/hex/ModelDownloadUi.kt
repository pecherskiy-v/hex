package ly.anoma.hex

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ly.anoma.hex.speech.FluidModelState

/** The model download's pieces of screen, shared by setup's step and Home's card: the Hex mark breathing while
 * the download goes, the thin bar under it, and the one friendly line each state of the download shows. Nothing
 * technical reaches the screen here — no paths, hashes or addresses; the step's Подробности is the only place
 * the precise reason appears. */

/** The Hex mark, [breathing] while there is something to wait for: a slow turn and a gentle pulse, quieter than
 * a spinner and just as alive. */
@Composable
internal fun BreathingMark(breathing: Boolean, size: Int = 76) {
    val transition = rememberInfiniteTransition(label = "model")
    val turn by transition.animateFloat(0f, 360f,
        infiniteRepeatable(tween(8_000, easing = LinearEasing)), label = "turn")
    val pulse by transition.animateFloat(1f, 1.07f,
        infiniteRepeatable(tween(1_600, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse), label = "pulse")
    Icon(painterResource(R.drawable.hex_mark), null,
        Modifier.size(size.dp).graphicsLayer {
            if (!breathing) return@graphicsLayer
            rotationZ = turn
            scaleX = pulse; scaleY = pulse
        })
}

/** The thin progress bar: [fraction] of the model down (null before the manifest has said how big it is, and
 * while it is being checked), a small piece sliding back and forth so something is moving either way. */
@Composable
internal fun ThinProgress(fraction: Float?) {
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (fraction != null)
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight()
                .background(MaterialTheme.colorScheme.primary))
        else {
            val travel by rememberInfiniteTransition(label = "bar").animateFloat(0f, 1f,
                infiniteRepeatable(tween(1_400, easing = LinearEasing), repeatMode = RepeatMode.Reverse), label = "travel")
            Box(Modifier.fillMaxWidth(0.25f).fillMaxHeight().graphicsLayer { translationX = travel * size.width * 3f }
                .background(MaterialTheme.colorScheme.primary))
        }
    }
}

/** The friendly line for a running download: "Загружаю модель… 340 из 800 МБ", or what stands in for the states
 * around the transfer itself. Rounded megabytes, one line, nothing technical. */
@Composable
internal fun downloadLine(state: FluidModelState): String = when (state) {
    is FluidModelState.Fetching -> stringResource(R.string.setup_model_preparing)
    is FluidModelState.WaitingForWifi -> stringResource(R.string.setup_model_waiting_wifi)
    is FluidModelState.Verifying -> stringResource(R.string.setup_model_verifying)
    is FluidModelState.Downloading -> stringResource(R.string.setup_model_downloading, megabytes(state.bytes), megabytes(state.of))
    else -> ""
}

/** A byte count as whole megabytes, rounded: 339.6 МБ reads as 340. */
internal fun megabytes(bytes: Long): Int = ((bytes + 500_000) / 1_000_000).toInt()
