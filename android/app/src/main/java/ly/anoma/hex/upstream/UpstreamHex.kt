package ly.anoma.hex.upstream

import ly.anoma.hex.words.Json
import ly.anoma.hex.words.StrictJson

/** The original Hex that Hex RU builds on: anomalyco/hex on GitHub, whose latest release names the base a
 * Hex RU build carries (BuildConfig.UPSTREAM_VERSION). The check for a new one reads GitHub's API for that
 * one release and nothing else — no account, no token, no identifier — once a day while Settings asks for
 * it (Settings › Приватность › Сообщать о новой версии Hex). */
internal object UpstreamHex {
    /** GitHub's API for the repo's latest release: all the check ever reads. */
    const val LATEST = "https://api.github.com/repos/anomalyco/hex/releases/latest"

    /** The repo's releases page, opened when a new one is told of. */
    const val RELEASES = "https://github.com/anomalyco/hex/releases/latest"

    /** The one request's own name: it says what asks and nothing about whom. */
    const val AGENT = "HexRU"

    /** A release tag as X.Y.Z numbers ("v0.3.1" → [0, 3, 1], "0.2.2" the same); null for anything else. */
    fun numbers(tag: String): IntArray? {
        val parts = tag.trim().removePrefix("v").split('.')
        if (parts.size != 3) return null
        val out = IntArray(3)
        for (i in 0..2) { val n = parts[i].toIntOrNull() ?: return null; if (n < 0) return null; out[i] = n }
        return out
    }

    /** Whether [tag]'s version is newer than [than]'s — 0.10.0 over 0.9.9 as numbers, not as text. A tag
     * not in X.Y.Z shape never is, whatever it says. */
    fun isNewer(tag: String, than: String): Boolean {
        val a = numbers(tag) ?: return false
        val b = numbers(than) ?: return false
        for (i in 0..2) if (a[i] != b[i]) return a[i] > b[i]
        return false
    }

    /** The latest release's own tag and page from GitHub's answer to [LATEST]: null for anything but an
     * object whose tag_name is an X.Y.Z tag. The page is the answer's html_url when it is an HTTPS one,
     * else the repo's releases page. */
    fun parseLatest(text: String): Pair<String, String>? {
        val obj = runCatching { StrictJson.parse(text, 12) as? Json.Obj }.getOrNull() ?: return null
        var tag: String? = null
        var url: String? = null
        for ((name, value) in obj.members) when {
            name == "tag_name" && value is Json.Str -> tag = value.value
            name == "html_url" && value is Json.Str -> url = value.value
        }
        return tag?.takeIf { numbers(it) != null }?.let { it to (url?.takeIf { p -> p.startsWith("https://") } ?: RELEASES) }
    }

    /** Whether [tag] still owes its notification: one a version, the last shown kept beside it. */
    fun owesNotice(tag: String, lastShown: String?) = tag != lastShown
}
