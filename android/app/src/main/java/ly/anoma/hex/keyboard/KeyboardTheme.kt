package ly.anoma.hex.keyboard

import ly.anoma.hex.R

/** Settings › Оформление › Theme: a ready theme for the whole board — the keys and the background they
 * sit on, where KeyColor paints the keys alone. System leaves the board to the phone's own light or
 * dark and the keys to the Key colors choice; every other theme carries a whole key set of its own and
 * the board colour under it, and while one is chosen it wins over Key colors. Own photo keeps a picture
 * of this phone under translucent keys ([KeyboardPhoto]). */
internal enum class KeyboardTheme(val key: String, val label: Int, val keys: KeyColorSet?, val board: Int?) {
    System("system", R.string.theme_system, null, null),
    /** iPhone's dark keyboard whole: a near-black board under its black keys. */
    Night("night", R.string.theme_night, KeyColorSet(keyFill = 0x2C2C2E, keyPressedFill = 0x3A3A3C,
        functionHeldFill = 0x48484A, bubbleFill = 0x1C1C1E, accentSelectFill = 0x48484A, actionFill = 0x0A84FF,
        actionPressedFill = 0x086FD6), 0xFF121214.toInt()),
    /** iPhone's light keyboard whole: a light board under its white keys, kept in a dark phone too. */
    Day("day", R.string.theme_day, KeyColorSet(darkLabels = true, keyFill = 0xFFFFFF, keyPressedFill = 0xD8DCE4,
        functionHeldFill = 0xC5C5C9, bubbleFill = 0xFFFFFF, accentSelectFill = 0xE3E3E6, actionFill = 0x007AFF,
        actionPressedFill = 0x0062CC), 0xFFD6DAE0.toInt()),
    /** The tinted key sets' own boards, each a step darker than its keys. Every board is opaque: a
     * colour without its alpha would paint nothing, leaving the window's own light under the keys. */
    Ocean("ocean", R.string.theme_ocean, KeyColorSet(keyFill = 0x294875, keyPressedFill = 0x416190,
        functionHeldFill = 0x4F70A0, bubbleFill = 0x345381, accentSelectFill = 0x4F70A0, actionFill = 0x2563EB,
        actionPressedFill = 0x1D4ED8), 0xFF0D2036.toInt()),
    Forest("forest", R.string.theme_forest, KeyColorSet(keyFill = 0x215339, keyPressedFill = 0x3B6D51,
        functionHeldFill = 0x4A7B5F, bubbleFill = 0x2D5E44, accentSelectFill = 0x4A7B5F, actionFill = 0x1F7A4C,
        actionPressedFill = 0x186B41), 0xFF0E1F15.toInt()),
    Sunset("sunset", R.string.theme_sunset, KeyColorSet(keyFill = 0x6E3524, keyPressedFill = 0x894E3C,
        functionHeldFill = 0x995D4A, bubbleFill = 0x7A402E, accentSelectFill = 0x995D4A, actionFill = 0xC2410C,
        actionPressedFill = 0x9A3412), 0xFF241009.toInt()),
    /** Own photo: the keys translucent white over the picture, its dim and blur set beside it in Settings. */
    Photo("photo", R.string.theme_photo, KeyColorSet(darkLabels = true, keyFill = 0x99FFFFFF.toInt(),
        keyPressedFill = 0xB3FFFFFF.toInt(), functionHeldFill = 0xCCFFFFFF.toInt(), bubbleFill = 0xF0FFFFFF.toInt(),
        accentSelectFill = 0xE6FFFFFF.toInt(), actionFill = 0x990070DB.toInt(),
        actionPressedFill = 0x990062CC.toInt()), null);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: System

        /** Whether a board colour reads dark, for what follows the board with its own light and dark (the
         * emoji panel). A relative luminance of one half splits them. */
        fun isDark(board: Int): Boolean {
            fun channel(c: Int): Double { val f = (c and 0xFF) / 255.0; return if (f <= 0.03928) f / 12.92 else Math.pow((f + 0.055) / 1.055, 2.4) }
            val lum = 0.2126 * channel(board ushr 16) + 0.7152 * channel(board ushr 8) + 0.0722 * channel(board)
            return lum < 0.5
        }

        /** A hairline for a board (the strip's rules and the menu's dividers): a step lighter on a dark
         * board, a step darker on a light one, opaque either way. */
        fun rule(board: Int): Int {
            fun blend(from: Int, to: Int, share: Float): Int {
                fun channel(c: Int) = (c + ((to and 0xFF) - (from and 0xFF)) * share).toInt().coerceIn(0, 255)
                val r = channel(from ushr 16 and 0xFF); val g = channel(from ushr 8 and 0xFF); val b = channel(from)
                return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
            }
            return if (isDark(board)) blend(board, 0xFFFFFF, 0.22f) else blend(board, 0x000000, 0.12f)
        }
    }
}
