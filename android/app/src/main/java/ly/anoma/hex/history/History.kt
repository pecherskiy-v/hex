package ly.anoma.hex.history

import android.content.Context
import java.io.File
import java.util.concurrent.Executors
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import ly.anoma.hex.R
import org.json.JSONArray
import org.json.JSONObject

/** What History keeps: a dictation, or a translation (with the text it was made from). */
internal enum class HistoryKind { Dictation, Translation }

/** One kept entry: its number, when it was made, what it is, its text — for a translation the result — and, for a
 * translation, the original. */
internal data class HistoryEntry(val id: Long, val at: Long, val kind: HistoryKind, val text: String, val source: String? = null)

/** How long History keeps an entry: 1, 7 or 30 days, or always. The default is 30 days. */
internal enum class HistoryRetention(val days: Int?) {
    Day(1), Week(7), Month(30), Forever(null);

    companion object { fun of(key: String?) = entries.firstOrNull { it.name == key } ?: Month }
}

/** History's rules, without Android or files: what is kept, for how long, and how it is searched. */
internal object HistoryRules {
    const val DAY_MS = 24 * 60 * 60 * 1000L
    /** A longer text is cut to this; nothing blank is kept. */
    const val MAX_TEXT = 10_000
    /** How many entries the screen lists before "Show more". */
    const val PAGE = 50

    /** The text as it is kept, or null when there is nothing to keep. */
    fun kept(text: String?): String? = text?.trim()?.take(MAX_TEXT)?.takeIf { it.isNotEmpty() }

    /** The entries still within [retention] at [now], newest first. One exactly as old as the retention goes; one
     * dated after [now] by a clock set back stays, going when its own time comes. */
    fun live(items: List<HistoryEntry>, now: Long, retention: HistoryRetention): List<HistoryEntry> {
        val days = retention.days ?: return items
        return items.filter { now - it.at < days * DAY_MS }
    }

    /** [entry] joins [items], newest first whatever the clocks did. */
    fun add(items: List<HistoryEntry>, entry: HistoryEntry): List<HistoryEntry> = (items + entry).sortedByDescending { it.at }

    /** The entries whose text or original contains [query], ignoring case and the spaces around it; everything while
     * it is blank. */
    fun search(items: List<HistoryEntry>, query: String): List<HistoryEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return items
        return items.filter { it.text.lowercase().contains(q) || it.source?.lowercase()?.contains(q) == true }
    }

    fun delete(items: List<HistoryEntry>, id: Long) = items.filter { it.id != id }

    /** The first words of a text for a small label: whole words up to [max] characters, an ellipsis where more follows. */
    fun firstWords(text: String, max: Int = 60): String {
        val line = text.lineSequence().map(String::trim).filter(String::isNotEmpty).joinToString(" ")
        if (line.length <= max) return line
        val cut = line.substring(0, max)
        val space = cut.lastIndexOf(' ').takeIf { it > max / 2 } ?: max
        return cut.substring(0, space).trimEnd() + "…"
    }
}

/** The entries as they sit in one JSON file, written whole on each change — to a sibling first, then renamed over, so
 * a cut power never leaves it half-written. Read once per process and kept in memory. Plain Kotlin, unit-tested. */
internal class HistoryFile(private val file: File) {
    private var loaded: List<HistoryEntry>? = null
    private var next = 1L

    /** What is kept at [now]: expired entries leave the file now, not when someone next writes. */
    @Synchronized fun items(now: Long = System.currentTimeMillis(), retention: HistoryRetention = HistoryRetention.Month): List<HistoryEntry> {
        val all = loaded ?: read()
        val live = HistoryRules.live(all, now, retention)
        if (live != all) write(live) else loaded = live
        return live
    }

    /** [entry] joins under a number of its own; its time stays. The file is read before the number is taken, as a
     * first read is what tells which numbers are taken. */
    @Synchronized fun add(entry: HistoryEntry): HistoryEntry {
        val items = loaded ?: read()
        val made = entry.copy(id = next++)
        write(HistoryRules.add(items, made))
        return made
    }

    /** A new entry stamped now. Null when there is nothing to keep. */
    @Synchronized fun add(kind: HistoryKind, text: String?, source: String? = null, now: Long = System.currentTimeMillis()): HistoryEntry? {
        val kept = HistoryRules.kept(text) ?: return null
        return add(HistoryEntry(0, now, kind, kept, HistoryRules.kept(source)))
    }

    /** Takes one entry out and hands it back, for Undo. */
    @Synchronized fun delete(id: Long): HistoryEntry? {
        val items = loaded ?: read()
        val gone = items.firstOrNull { it.id == id } ?: return null
        write(HistoryRules.delete(items, id))
        return gone
    }

    /** Every entry goes. */
    @Synchronized fun clear() = write(emptyList())

    /** A missing file, or one too ruined to open, reads as empty; one entry ruined among others costs that entry alone. */
    private fun read(): List<HistoryEntry> {
        val items = runCatching {
            val list = JSONObject(file.readText()).getJSONArray("items")
            (0 until list.length()).mapNotNull { i -> runCatching { entry(list.getJSONObject(i)) }.getOrNull() }
        }.getOrDefault(emptyList())
        next = (items.maxOfOrNull { it.id } ?: 0L) + 1
        return items
    }

    private fun entry(json: JSONObject): HistoryEntry {
        // A missing or null source is a dictation's; optString would turn null into "null".
        val source = if (json.isNull("source")) null else json.getString("source")
        return HistoryEntry(json.getLong("id"), json.getLong("at"),
            if (json.getString("kind") == "translation") HistoryKind.Translation else HistoryKind.Dictation,
            json.getString("text"), source)
    }

    private fun write(items: List<HistoryEntry>) {
        loaded = items
        val json = JSONObject().put("version", 1).put("items", JSONArray().apply {
            items.forEach { put(JSONObject().put("id", it.id).put("at", it.at)
                .put("kind", if (it.kind == HistoryKind.Translation) "translation" else "dictation")
                .put("text", it.text).put("source", it.source ?: JSONObject.NULL)) }
        })
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        runCatching {
            part.writeText(json.toString())
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.onFailure { part.delete() }
    }
}

/** The app's History: every dictation of the Quick Settings tile, the bubble and the keyboard, and every translation
 * (the text-selection menu and the keyboard's translator mode), kept in one file in filesDir — never in a backup or a
 * device transfer (the manifest and data_extraction_rules.xml), a log, a report or anything sent. The retention is the
 * person's, in the "history" preferences; 30 days until they choose. Writes go through one thread of History's own, so
 * none of them runs on the one drawing the keyboard or a page; reads wait for the write in front of them. */
internal object History {
    const val FILE = "history.json"
    const val PREFS = "history"
    private var file: HistoryFile? = null
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "hex-history").apply { isDaemon = true } }
    /** Counted on each change, so an open History screen shows a new entry at once. */
    private val changes = MutableStateFlow(0L)
    val revision: StateFlow<Long> get() = changes

    private fun store(context: Context): HistoryFile = synchronized(this) {
        file ?: HistoryFile(File(context.applicationContext.filesDir, FILE)).also { file = it }
    }
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun retention(context: Context): HistoryRetention = HistoryRetention.of(prefs(context).getString("retention", null))
    fun setRetention(context: Context, value: HistoryRetention) { prefs(context).edit().putString("retention", value.name).apply() }

    /** Every kept entry, newest first; those past the retention leave now. */
    fun items(context: Context): List<HistoryEntry> = store(context).items(retention = retention(context))

    /** A dictation or a translation joins the History: its text is cut to a sane length, and blank text is not kept. */
    fun add(context: Context, kind: HistoryKind, text: String?, source: String? = null) {
        val store = store(context)
        writer.execute { store.add(kind, text, source)?.let { changed() } }
    }

    /** An entry put back as it was (Undo), under a new number so two never share one. */
    fun restore(context: Context, entry: HistoryEntry) {
        val store = store(context)
        writer.execute { store.add(entry); changed() }
    }

    fun delete(context: Context, id: Long) {
        val store = store(context)
        writer.execute { store.delete(id)?.let { changed() } }
    }
    fun clear(context: Context) {
        val store = store(context)
        writer.execute { store.clear(); changed() }
    }

    private fun changed() { changes.value = changes.value + 1 }
}

internal val HistoryRetention.label get() = when (this) {
    HistoryRetention.Day -> R.string.history_retention_day
    HistoryRetention.Week -> R.string.history_retention_week
    HistoryRetention.Month -> R.string.history_retention_month
    HistoryRetention.Forever -> R.string.history_retention_forever
}

internal val HistoryKind.label get() = when (this) {
    HistoryKind.Dictation -> R.string.history_type_dictation
    HistoryKind.Translation -> R.string.history_type_translation
}
