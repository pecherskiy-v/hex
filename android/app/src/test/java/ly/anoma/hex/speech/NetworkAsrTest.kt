package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkAsrTest {
    // The address checks: what Settings accepts, and what keeps plain http on the phone's own network.
    @Test fun anEmptyAddressIsAllowed() {
        assertNull(NetworkAsr.urlProblem(""))
    }

    @Test fun aPrivateHttpAddressPasses() {
        listOf("http://192.168.1.74:10302", "http://10.0.0.5:8080", "http://172.16.0.1", "http://172.31.255.255:10302",
            "http://127.0.0.1:10302", "http://localhost:10302", "http://hex.lan", "http://hex.local:10302",
            "http://[::1]:10302", "http://[fe80::1]:10302", "http://[fd12:3456::]:9000",
            "HTTP://192.168.1.74:10302", "https://192.168.1.74:10302", "https://asr.example.com:443",
            "https://asr.example.com/hex").forEach { assertNull(NetworkAsr.urlProblem(it)) }
    }

    @Test fun plainHttpOutsideThePhoneSNetworkIsRefused() {
        assertEquals(NetworkAsr.UrlProblem.NotPrivate, NetworkAsr.urlProblem("http://asr.example.com:10302"))
        assertEquals(NetworkAsr.UrlProblem.NotPrivate, NetworkAsr.urlProblem("http://8.8.8.8"))
        assertEquals(NetworkAsr.UrlProblem.NotPrivate, NetworkAsr.urlProblem("http://172.32.0.1"))
        assertEquals(NetworkAsr.UrlProblem.NotPrivate, NetworkAsr.urlProblem("http://100.64.0.1"))
        assertEquals(NetworkAsr.UrlProblem.NotPrivate, NetworkAsr.urlProblem("http://[2400:db00::1]"))
    }

    @Test fun anAddressThatIsNotAServerUrlIsRefused() {
        assertEquals(NetworkAsr.UrlProblem.NotHttp, NetworkAsr.urlProblem("ftp://192.168.1.74"))
        assertEquals(NetworkAsr.UrlProblem.NotHttp, NetworkAsr.urlProblem("192.168.1.74:10302"))
        assertEquals(NetworkAsr.UrlProblem.NotHttp, NetworkAsr.urlProblem("not a url"))
        assertEquals(NetworkAsr.UrlProblem.NotHttp, NetworkAsr.urlProblem("http://"))
        assertEquals(NetworkAsr.UrlProblem.NoHost, NetworkAsr.urlProblem("http:///path"))
        assertEquals(NetworkAsr.UrlProblem.Password, NetworkAsr.urlProblem("http://key@192.168.1.74:10302"))
        assertEquals(NetworkAsr.UrlProblem.Query, NetworkAsr.urlProblem("http://192.168.1.74:10302?model=x"))
        assertEquals(NetworkAsr.UrlProblem.Query, NetworkAsr.urlProblem("http://192.168.1.74:10302#model"))
    }

    @Test fun privateHostsAreRecognized() {
        listOf("192.168.0.0", "192.168.255.255", "10.1.2.3", "172.16.0.0", "172.31.255.255", "169.254.4.5",
            "127.0.0.1", "127.1.2.3", "localhost", "hex.lan", "hex.local", "HEX.LAN", "[::1]", "[FE80::1]",
            "[fd00::]", "fe90::1" /* unbracketed still reads as a literal */).forEach { assertTrue(it, NetworkAsr.hostIsPrivate(it)) }
        listOf("8.8.8.8", "172.15.0.1", "172.32.0.1", "192.169.0.1", "100.64.0.1", "example.com", "lan",
            "locally.notlocal", "[2001:db8::1]", "192.168.1.256", "192.168.1").forEach { assertFalse(it, NetworkAsr.hostIsPrivate(it)) }
    }

    // The request body: the fields the API takes, in order, around a correct WAV file.
    @Test fun multipartCarriesTheFieldsAndTheWav() {
        val pcm = shortArrayOf(0, 1, -1, Short.MIN_VALUE, Short.MAX_VALUE, 258)
        val body = NetworkAsr.multipart(pcm, pcm.size, "ru", "Ada, Oslo", "b").decodeToString()
        val expected = "--b\r\n" +
            "Content-Disposition: form-data; name=\"model\"\r\n\r\nwhisper-1\r\n" +
            "--b\r\nContent-Disposition: form-data; name=\"language\"\r\n\r\nru\r\n" +
            "--b\r\nContent-Disposition: form-data; name=\"prompt\"\r\n\r\nAda, Oslo\r\n" +
            "--b\r\nContent-Disposition: form-data; name=\"response_format\"\r\n\r\njson\r\n" +
            "--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n" +
            "Content-Type: audio/wav\r\n\r\n"
        assertTrue(body.startsWith(expected))
        assertTrue(body.endsWith("\r\n--b--\r\n"))
    }

    @Test fun automaticOmitsTheLanguageAndAnEmptyPrompt() {
        val body = NetworkAsr.multipart(ShortArray(10), 10, null, "", "x").decodeToString()
        assertFalse(body.contains("language"))
        assertFalse(body.contains("prompt"))
    }

    @Test fun theWavIsMono16khzPcm16LittleEndian() {
        val wav = NetworkAsr.wav(shortArrayOf(0x1234.toShort(), -2), 2)
        assertEquals(48, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals(40, readLittle(wav, 4))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals(16, readLittle(wav, 16))
        assertEquals(1, readShort(wav, 20))
        assertEquals(1, readShort(wav, 22))
        assertEquals(16_000, readLittle(wav, 24))
        assertEquals(32_000, readLittle(wav, 28))
        assertEquals(2, readShort(wav, 32))
        assertEquals(16, readShort(wav, 34))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
        assertEquals(4, readLittle(wav, 40))
        assertEquals(0x34, wav[44].toInt() and 0xff)
        assertEquals(0x12, wav[45].toInt() and 0xff)
        assertEquals(0xfe, wav[46].toInt() and 0xff)
        assertEquals(0xff, wav[47].toInt() and 0xff)
        // Only the [count] samples asked for go out, not the rest of the recording buffer.
        assertEquals(44, NetworkAsr.wav(shortArrayOf(7, 7, 7), 0).size)
    }

    private fun readLittle(bytes: ByteArray, at: Int) =
        (0 until 4).fold(0) { value, i -> value or ((bytes[at + i].toInt() and 0xff) shl 8 * i) }

    private fun readShort(bytes: ByteArray, at: Int) =
        (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8)

    // The answer's parsing.
    @Test fun theTextFieldOfTheJsonAnswerIsTheTranscription() {
        assertEquals("Привет", NetworkAsr.readTranscription("""{"text":"Привет"}""", plain = false))
        assertEquals("two words", NetworkAsr.readTranscription(""" {"text":  "two words" } """, plain = false))
    }

    @Test fun jsonEscapesComeBackAsThemselves() {
        assertEquals("a\"b\\c\nd\te", NetworkAsr.readTranscription("""{"text":"a\"b\\c\nd\te"}""", plain = false))
        assertEquals("ж", NetworkAsr.readTranscription("""{"text":"ж"}""", plain = false))
    }

    @Test fun aPlainAnswerIsTheTranscription() {
        assertEquals("plain words", NetworkAsr.readTranscription(" plain words ", plain = true))
    }

    @Test fun anAnswerWithNoTextIsRejected() {
        assertNull(NetworkAsr.readTranscription("""{"error":"no"}""", plain = false))
        assertNull(NetworkAsr.readTranscription("""not json""", plain = false))
        assertNull(NetworkAsr.readTranscription("""{"text":""}""", plain = false))
        assertNull(NetworkAsr.readTranscription("""{"text":"  "}""", plain = false))
        assertNull(NetworkAsr.readTranscription("", plain = true))
        assertNull(NetworkAsr.readTranscription("", plain = false))
    }

    // The fallback decision.
    @Test fun theServerIsUsedOnlyWithAnAddressNoTranslationAndNotLatelyUnreachable() {
        assertTrue(usesServer("http://192.168.1.74:10302", translate = false, unreachableUntil = 0, now = 100))
        // The switch off, or an address Settings refuses: null, and the phone's model answers alone.
        assertFalse(usesServer(null, translate = false, unreachableUntil = 0, now = 100))
        // Translate what I say writes English; only the phone's model does.
        assertFalse(usesServer("http://192.168.1.74:10302", translate = true, unreachableUntil = 0, now = 100))
        // A server that couldn't be reached lately is not waited for again until its time passes.
        assertFalse(usesServer("http://192.168.1.74:10302", translate = false, unreachableUntil = 130, now = 100))
        assertTrue(usesServer("http://192.168.1.74:10302", translate = false, unreachableUntil = 130, now = 130))
    }

    @Test fun theReadTimeoutGrowsWithTheAudio() {
        assertEquals(2500, NetworkAsr.readTimeoutMs(0))
        assertEquals(2500, NetworkAsr.readTimeoutMs(80_000))
        assertEquals(3500, NetworkAsr.readTimeoutMs(80_001))
        assertEquals(1500 + 12_000, NetworkAsr.readTimeoutMs(16_000 * 60))
    }
}
