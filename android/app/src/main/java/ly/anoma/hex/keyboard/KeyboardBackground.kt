package ly.anoma.hex.keyboard

import ly.anoma.hex.R

/** Settings › Оформление › Keyboard background: what sits under the keys — the theme's own board
 * (None), one colour of one's own, or this phone's picture ([KeyboardPhoto]) under its dim and
 * blur. It plays with any theme (the theme keeps painting the keys) and with the Key constructor,
 * whose translucent keys and labels read against it. */
internal enum class KeyboardBackground(val key: String, val label: Int) {
    None("none", R.string.background_none),
    Color("color", R.string.background_color),
    Photo("photo", R.string.background_photo);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: None
    }
}

/** Whether Hex's own app UI reads dark following the keyboard: Ночь yes, День no, Системная the phone's
 * [system]; another theme the brightness of its board — the background choice standing over it, its own
 * colour or the picture's average [backdrop] deciding the same way, and none of one's own leaving the
 * board the theme keeps, as None. */
internal fun appDark(theme: KeyboardTheme, background: KeyboardBackground, backdrop: Int?, system: Boolean): Boolean =
    when (background) {
        KeyboardBackground.None -> when (theme) {
            KeyboardTheme.System -> system
            else -> KeyboardTheme.isDark(theme.board!!)
        }
        // A colour of one's own stands over any theme; without one, the theme's board decides as in None.
        KeyboardBackground.Color -> backdrop?.let(KeyboardTheme::isDark)
            ?: theme.board?.let(KeyboardTheme::isDark) ?: system
        KeyboardBackground.Photo -> backdrop?.let(KeyboardTheme::isDark) ?: system
    }
