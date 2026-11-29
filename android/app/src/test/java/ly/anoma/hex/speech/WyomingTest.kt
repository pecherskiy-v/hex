package ly.anoma.hex.speech

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The Wyoming protocol's own framing: the bytes an event goes on the wire as, and the event the server's
 * bytes read back as (rhasspy/wyoming's length lines, JSON header and payload). */
class WyomingTest {
    @Test fun anEventIsFramedAsItsLengthItsJsonAndItsPayload() {
        val bytes = Wyoming.encode(Wyoming.Event("audio-chunk",
            mapOf("rate" to 16000, "width" to 2, "channels" to 1), byteArrayOf(1, 2, 3, 4)))
        val header = "{\"type\": \"audio-chunk\", \"data\": {\"rate\": 16000, \"width\": 2, \"channels\": 1, \"payload\": true}}"
        val headerBytes = header.toByteArray()
        val expected = headerBytes.size.toString().toByteArray() + "\n".toByteArray() + headerBytes +
            "4\n".toByteArray() + byteArrayOf(1, 2, 3, 4)
        assertArrayEquals(expected, bytes)
    }

    @Test fun anEventWithoutAPayloadCarriesOnlyItsJson() {
        val bytes = Wyoming.encode(Wyoming.Event("audio-stop"))
        val header = "{\"type\": \"audio-stop\"}".toByteArray()
        assertArrayEquals(header.size.toString().toByteArray() + "\n".toByteArray() + header, bytes)
    }

    @Test fun theHeaderSaysWhatTheServerAnswered() {
        val text = Wyoming.encode(Wyoming.Event("transcript", mapOf("text" to "привет, мир")))
        // The first line is the JSON's own length; the JSON after it reads back as the event it names.
        val line = String(text, 0, text.indexOf('\n'.code.toByte()))
        val header = String(text, text.indexOf('\n'.code.toByte()) + 1, line.toInt())
        assertEquals("привет, мир", Wyoming.textOf(Wyoming.parse(header, null)))
    }

    @Test fun aPayloadFollowsWhenTheHeaderSaysSoAndIsTakenApart() {
        val header = "{\"type\": \"audio-chunk\", \"data\": {\"rate\": 16000, \"payload\": true}}"
        val event = Wyoming.parse(header, byteArrayOf(5, 6))
        assertEquals("audio-chunk", event.type)
        assertEquals(16000L, event.data["rate"])
        assertNull(event.data["payload"])
        assertArrayEquals(byteArrayOf(5, 6), event.payload)
    }

    @Test fun theJsonReaderReadsWhatTheServerSends() {
        val read = Wyoming.readObject(
            "{\"version\": \"1.0\", \"asr\": [{\"name\": \"faster-whisper\", \"installed\": true, \"models\": []}]}")
        assertEquals("1.0", read["version"])
        @Suppress("UNCHECKED_CAST")
        val asr = (read["asr"] as List<Map<String, Any?>>).first()
        assertEquals("faster-whisper", asr["name"])
        assertEquals(true, asr["installed"])
        assertEquals("faster-whisper", Wyoming.nameOf(Wyoming.Event("info", read)))
        // Escapes written and read alike, and an empty text is none to use.
        val escaped = Wyoming.readObject("{\"text\": \"say \\\"hi\\\"\\nnow\"}")["text"]
        assertEquals("say \"hi\"\nnow", escaped)
        assertNull(Wyoming.textOf(Wyoming.Event("transcript", mapOf("text" to "  "))))
        assertNull(Wyoming.nameOf(Wyoming.Event("info")))
    }
}
