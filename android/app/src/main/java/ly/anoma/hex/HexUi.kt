package ly.anoma.hex

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import ly.anoma.hex.keyboard.KeyboardBackground
import ly.anoma.hex.keyboard.KeyboardPhoto
import ly.anoma.hex.keyboard.KeyboardTheme
import ly.anoma.hex.keyboard.appDark
import ly.anoma.hex.typing.TypingPreferences

/** Hex's own light and dark, which follow the keyboard's theme: Ночь a dark app, День a light one,
 * Системная the phone's own, another theme the brightness of its board — the background choice's own
 * colour standing over it. Kept as a CompositionLocal of the one bit every colour of the app's UI
 * reads ([hexColor]), so a theme chosen in Settings turns the whole app at once, with no restart. */
internal val LocalHexDark = staticCompositionLocalOf { false }

/** One of the app's own colour resources, read for the keyboard's theme rather than the phone's. */
@Composable
internal fun hexColor(id: Int): Color {
    val dark = LocalHexDark.current
    val context = LocalContext.current
    val resources = remember(context, dark) {
        context.createConfigurationContext(Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        }).resources
    }
    return Color(resources.getColor(id, null))
}

/** The app's own dark as the keyboard's theme asks for it, reread the moment the theme or its
 * background changes in Settings — the same "typing" store the keyboard itself listens to, so the
 * app turns with the theme the keyboard already turned with. */
@Composable
internal fun keyboardDark(typing: TypingPreferences): State<Boolean> {
    val system = isSystemInDarkTheme()
    val dark = remember { mutableStateOf(false) }
    val context = LocalContext.current
    DisposableEffect(context, typing, system) {
        fun read() { dark.value = appDark(typing, context, system) }
        read()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> read() }
        val prefs = context.getSharedPreferences("typing", Context.MODE_PRIVATE)
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return dark
}

/** The keyboard's theme and background as the one bit the app needs: as [appDark], with the
 * background read from the preferences and the picture averaged where one is kept. */
private fun appDark(typing: TypingPreferences, context: Context, system: Boolean): Boolean {
    val backdrop = when (typing.background) {
        KeyboardBackground.None -> null
        KeyboardBackground.Color -> typing.backgroundColor
        KeyboardBackground.Photo -> KeyboardPhoto.average(context, typing.photoDim)
    }
    return appDark(typing.theme, typing.background, backdrop, system)
}
