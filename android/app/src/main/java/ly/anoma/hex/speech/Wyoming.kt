package ly.anoma.hex.speech

/** The Wyoming protocol (rhasspy/wyoming — the one Home Assistant's speech servers speak): events over a TCP
 * socket, each a JSON header — its type, its data — and, when the event carries audio, the raw bytes after it:
 *
 *     <json length>\n<json><payload length>\n<payload>
 *
 * the JSON's data marking that a payload follows with `"payload": true`. Plain Kotlin, no Android imports, so
 * the framing and its reading run in unit tests; [WyomingAsr] does the socket work. */
internal object Wyoming {

    /** One event: its type, its data (the JSON's fields) and its payload when it carries one. */
    class Event(val type: String, val data: Map<String, Any?> = emptyMap(), val payload: ByteArray? = null) {
        override fun toString() = "Event($type)"
    }

    /** The event's bytes on the wire. */
    fun encode(event: Event): ByteArray {
        val header = header(event).toByteArray()
        fun frame(bytes: ByteArray) = bytes.size.toString().toByteArray() + NL + bytes
        return frame(header) + (event.payload?.let { frame(it) } ?: ByteArray(0))
    }

    /** The JSON header a wire's bytes carry, read back: the parsed event, its payload taken apart when the
     * header says one follows. */
    fun parse(header: String, payload: ByteArray?): Event {
        val map = readObject(header)
        @Suppress("UNCHECKED_CAST")
        val data = (map["data"] as? Map<String, Any?>) ?: emptyMap()
        return Event(map["type"] as? String ?: "", if (payload == null) data else data - "payload", payload)
    }

    /** The transcript event's text, null when it carries none to use (unreadable or empty). */
    fun textOf(event: Event): String? = (event.data["text"] as? String)?.trim()?.takeIf { it.isNotEmpty() }

    /** The name the info event (describe's answer) gives the speech program the server runs, null when it
     * names none. */
    fun nameOf(info: Event): String? =
        (info.data["asr"] as? List<*>)?.firstOrNull()?.let { it as? Map<*, *> }?.get("name") as? String

    /** A JSON object read into its fields: strings, numbers, booleans, null, and the nested objects and
     * arrays those fields carry (a map or a list). Also the reader of http answers' JSON, as it is plain
     * Kotlin where Android's own org.json is not; anything it cannot read is simply left out. */
    fun readObject(json: String): Map<String, Any?> = Reader(json).objectAt()

    /** [json] walked one character at a time; anything it cannot read is simply left out. */
    private class Reader(private val json: String) {
        private var at = 0

        fun objectAt(): Map<String, Any?> {
            skip()
            if (at >= json.length || json[at] != '{') return emptyMap()
            at++
            return fields()
        }

        private fun skip() { while (at < json.length && json[at].isWhitespace()) at++ }

        private fun string(): String {
            if (at < json.length && json[at] == '"') at++
            val out = StringBuilder()
            while (at < json.length) {
                val c = json[at++]
                if (c == '"') return out.toString()
                if (c == '\\' && at < json.length) {
                    when (val next = json[at++]) {
                        'n' -> out.append('\n'); 'r' -> out.append('\r'); 't' -> out.append('\t')
                        'b' -> out.append('\b'); 'f' -> out.append('\u000C')
                        'u' -> if (at + 4 <= json.length) {
                            out.append(json.substring(at, at + 4).toIntOrNull(16)?.toChar() ?: next); at += 4
                        } else out.append(next)
                        else -> out.append(next)
                    }
                } else out.append(c)
            }
            return out.toString()
        }

        private fun fields(): LinkedHashMap<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            while (true) {
                skip()
                if (at >= json.length || json[at] == '}') { if (at < json.length) at++; break }
                if (json[at] == ',') { at++; continue }
                val key = string()
                skip(); if (at < json.length && json[at] == ':') at++
                out[key] = value()
            }
            return out
        }

        private fun value(): Any? {
            skip()
            if (at >= json.length) return null
            when (val c = json[at]) {
                '"' -> return string()
                '{' -> { at++; return fields() }
                '[' -> {
                    at++
                    val out = ArrayList<Any?>()
                    while (true) {
                        skip()
                        if (at >= json.length || json[at] == ']') { at++; break }
                        if (json[at] == ',') { at++; continue }
                        out.add(value())
                    }
                    return out
                }
                't' -> { at += 4; return true }
                'f' -> { at += 5; return false }
                'n' -> { at += 4; return null }
            }
            val start = at
            while (at < json.length && json[at] != ',' && json[at] != '}' && json[at] != ']' && !json[at].isWhitespace()) at++
            return json.substring(start, at).let { text -> text.toLongOrNull() ?: text.toDoubleOrNull() ?: text }
        }
    }

    /** The event's JSON header, its data marked as carrying a payload when it does — written spaced as the
     * protocol's own json.dumps writes it, so a frame reads back the same on both ends. */
    private fun header(event: Event): String {
        val data = LinkedHashMap(event.data)
        if (event.payload != null) data["payload"] = true
        return buildString {
            append("{\"type\": ").append(quote(event.type))
            if (data.isNotEmpty()) {
                append(", \"data\": {")
                data.entries.forEachIndexed { i, (name, value) ->
                    if (i != 0) append(", ")
                    append(quote(name)).append(": ").append(field(value))
                }
                append('}')
            }
            append('}')
        }
    }

    /** One data field, JSON-written. */
    private fun field(value: Any?): String = when (value) {
        null -> "null"
        is Boolean -> value.toString()
        is Number -> value.toString()
        else -> quote(value.toString())
    }

    /** One JSON string, escaped as the protocol's reader takes it. */
    private fun quote(text: String): String = buildString {
        append('"')
        for (c in text) when (c) {
            '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
            else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
        }
        append('"')
    }

    private val NL = "\n".toByteArray()
}
