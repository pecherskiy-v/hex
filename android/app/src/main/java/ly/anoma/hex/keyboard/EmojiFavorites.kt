package ly.anoma.hex.keyboard

import android.content.Context

/** The emoji panel's favourites, where an emoji held in the picker goes and an emoji held in the favourites'
 * row of it leaves — one toggle both ways, newest first, kept to the one line the row shows ([LIMIT]). Their
 * own preferences hold them as the picker holds its recents (a comma-joined list, no emoji carrying one),
 * the pure shaping split out for tests. */
internal class EmojiFavorites(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun read(): List<String> = synchronized(this) { parse(prefs.getString(KEY, null)) }

    fun toggle(emoji: String) {
        val joined = synchronized(this) { join(toggled(read(), emoji)) }
        prefs.edit().putString(KEY, joined).apply()
    }

    companion object {
        /** The one line of them the panel rows first: how many favourites it holds. */
        const val LIMIT = 24
        private const val PREFS = "emoji_favorites"
        private const val KEY = "favorites"

        /** The favourites as their preference keeps them: comma-split, empty pieces dropped, doubles once. */
        fun parse(joined: String?): List<String> = joined?.split(',')?.filter { it.isNotEmpty() }?.distinct() ?: emptyList()

        fun join(favorites: List<String>) = favorites.joinToString(",")

        /** [emoji] at the head of the favourites, or gone from among them; the list kept to [LIMIT]. */
        fun toggled(favorites: List<String>, emoji: String): List<String> =
            if (favorites.contains(emoji)) favorites - emoji else (listOf(emoji) + favorites).take(LIMIT)
    }
}
