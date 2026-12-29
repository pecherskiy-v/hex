package ly.anoma.hex.speech

import ly.anoma.hex.words.Json
import ly.anoma.hex.words.StrictJson

/** One of tinyasr's words (tinyasr.h): its text with its punctuation, its times in seconds from the audio's start, and
 * [join]: written without a space before it (a Khmer syllable, a Chinese character). */
internal data class TinyWord(val text: String, val start: Float, val end: Float, val join: Boolean = false) {
    /** A word whose times say where speech is: one with a letter or a digit (a mark alone says nothing). */
    val spoken get() = text.any { it.isLetterOrDigit() }
}

/** What a live session's push or finish said (tinyasr.h): [Commit], final words appended to the session's; [Replace],
 * every committed word replaced at the finish (tinypar's paragraphs); [Partial], the open sentence and the streaming
 * tail after it, replacing the partial before it; or the end-of-turn head's reading at a pause, which the shown text
 * carries nothing of (the open sentence's last word says it with its "..."). */
internal sealed interface TinyEvent {
    data class Commit(val words: List<TinyWord>) : TinyEvent
    data class Replace(val words: List<TinyWord>) : TinyEvent
    data class Partial(val open: List<TinyWord>, val tail: List<TinyWord>) : TinyEvent
    data class EndOfTurn(val at: Float, val p: Float) : TinyEvent
}

/** Reads tinyasr's JSON: the events a session returns, and the words a file's pieces come as. Pure Kotlin, so the
 * tests cover it; anything that isn't what tinyasr.h describes reads as nothing — a dictation never dies over its preview. */
internal object TinyAsrEvents {
    /** A JSON array of events (tinyasr_session_push, tinyasr_session_finish); empty for anything else. */
    fun parse(json: String): List<TinyEvent> = runCatching {
        when (val root = StrictJson.parse(json, maxDepth = 6)) {
            is Json.Arr -> root.items.mapNotNull(::event)
            else -> emptyList()
        }
    }.getOrDefault(emptyList())

    /** A JSON array of words (tinyasr_file_next's piece, an event's `words`, `open` or `tail`); empty for anything else. */
    fun words(json: String): List<TinyWord> = runCatching {
        when (val root = StrictJson.parse(json, maxDepth = 6)) {
            is Json.Arr -> root.items.mapNotNull(::word)
            else -> emptyList()
        }
    }.getOrDefault(emptyList())

    /** The words as one line: a `join` word attaches to the one before it, every other gets a space. */
    fun text(words: List<TinyWord>): String {
        val out = StringBuilder()
        for (word in words) {
            if (out.isNotEmpty() && !word.join) out.append(' ')
            out.append(word.text)
        }
        return out.toString()
    }

    private fun event(item: Json): TinyEvent? {
        val obj = item as? Json.Obj ?: return null
        return when ((obj.members["type"] as? Json.Str)?.value) {
            "commit" -> TinyEvent.Commit(list(obj.members["words"]))
            "replace" -> TinyEvent.Replace(list(obj.members["words"]))
            "partial" -> TinyEvent.Partial(list(obj.members["open"]), list(obj.members["tail"]))
            "eou" -> TinyEvent.EndOfTurn(number(obj.members["at"]), number(obj.members["p"]))
            else -> null
        }
    }

    private fun list(value: Json?): List<TinyWord> = (value as? Json.Arr)?.items?.mapNotNull(::word) ?: emptyList()

    private fun word(item: Json): TinyWord? {
        val obj = item as? Json.Obj ?: return null
        val text = (obj.members["text"] as? Json.Str)?.value ?: return null
        return TinyWord(text, number(obj.members["start"]), number(obj.members["end"]),
            (obj.members["join"] as? Json.Bool)?.value == true)
    }

    /** A JSON number as a float; 0 for anything else. */
    private fun number(value: Json?): Float = (value as? Json.Num)?.text?.toFloatOrNull() ?: 0f
}

/** The words a live session has so far, fed its events in order: the committed words (replaced whole by a Replace at
 * the finish), the open sentence after them and the streaming tail after that — the shown text is all three, and the
 * final text the committed words alone. */
internal class LiveWords {
    private val committed = ArrayList<TinyWord>()
    private var open: List<TinyWord> = emptyList()
    private var tail: List<TinyWord> = emptyList()

    fun ingest(events: List<TinyEvent>) {
        for (event in events) when (event) {
            is TinyEvent.Commit -> committed.addAll(event.words)
            is TinyEvent.Replace -> { committed.clear(); committed.addAll(event.words) }
            is TinyEvent.Partial -> { open = event.open; tail = event.tail }
            is TinyEvent.EndOfTurn -> {}
        }
    }

    /** Everything shown while the person speaks: committed, open, tail. */
    val shown get() = committed + open + tail
    /** The shown text. */
    fun text() = TinyAsrEvents.text(shown)
    /** The final text: the committed words once the finish made everything final. */
    fun finalText() = TinyAsrEvents.text(committed)
    /** Where the committed speech starts and ends (seconds), for the coverage rule: null where no word has a letter or digit. */
    val firstStart get() = committed.firstOrNull { it.spoken }?.start
    val lastEnd get() = committed.lastOrNull { it.spoken }?.end
    val committedCount get() = committed.size
}
