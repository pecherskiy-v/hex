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

        /** The colour the colour choice falls back to: the board as it always was. */
        const val FALLBACK_COLOR = 0xFFE5E8EC.toInt()
    }
}
