package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The Network server page's own rules: what stops a choice, and how an older install's saved url is carried
 * into the protocol, host and port it stands for. */
class ServerAddressTest {
    @Test fun aChoiceOnTheHomeNetworkPassesHttpAndWyoming() {
        listOf("192.168.1.74", "10.0.0.5", "172.16.0.1", "127.0.0.1", "localhost", "hex.lan", "hex.local",
            "[::1]", "fe80::1", "fd12:3456::").forEach { host ->
            assertNull(ServerAddress.problem(ServerProtocol.Http, host, 10302))
            assertNull(ServerAddress.problem(ServerProtocol.Wyoming, host, 10300))
        }
        // https may name any host, the request being encrypted.
        assertNull(ServerAddress.problem(ServerProtocol.Https, "asr.example.com", 443))
    }

    @Test fun plainProtocolsOutsideTheHomeNetworkAreRefused() {
        assertEquals(ServerAddress.Problem.NotPrivate, ServerAddress.problem(ServerProtocol.Http, "asr.example.com", 10302))
        assertEquals(ServerAddress.Problem.NotPrivate, ServerAddress.problem(ServerProtocol.Http, "8.8.8.8", 80))
        assertEquals(ServerAddress.Problem.NotPrivate, ServerAddress.problem(ServerProtocol.Wyoming, "asr.example.com", 10300))
    }

    @Test fun aHostThatIsNotAHostAndAPortThatIsNotOneAreRefused() {
        assertEquals(ServerAddress.Problem.NotHost, ServerAddress.problem(ServerProtocol.Http, "http://192.168.1.74", 10302))
        assertEquals(ServerAddress.Problem.NotHost, ServerAddress.problem(ServerProtocol.Http, "192.168.1.74/v1", 10302))
        assertEquals(ServerAddress.Problem.NotHost, ServerAddress.problem(ServerProtocol.Http, "key@192.168.1.74", 10302))
        assertEquals(ServerAddress.Problem.BadPort, ServerAddress.problem(ServerProtocol.Http, "192.168.1.74", 0))
        assertEquals(ServerAddress.Problem.BadPort, ServerAddress.problem(ServerProtocol.Http, "192.168.1.74", 65536))
        // No host at all is nothing to refuse: the page simply waits for one.
        assertNull(ServerAddress.problem(ServerProtocol.Http, "  ", 10302))
    }

    @Test fun anOlderUrlIsCarriedIntoItsChoice() {
        assertEquals(ServerChoice(ServerProtocol.Http, "192.168.1.74", 10302), ServerAddress.carried("http://192.168.1.74:10302"))
        assertEquals(ServerChoice(ServerProtocol.Http, "192.168.1.74", 10302), ServerAddress.carried("http://192.168.1.74"))
        assertEquals(ServerChoice(ServerProtocol.Https, "asr.example.com", 8443), ServerAddress.carried("https://asr.example.com:8443/"))
        assertEquals(ServerChoice(ServerProtocol.Https, "192.168.1.74", 443), ServerAddress.carried("https://192.168.1.74"))
        assertNull(ServerAddress.carried(""))
        assertNull(ServerAddress.carried("not a url"))
    }

    @Test fun thePortFollowsTheProtocolUntilItIsThePersonSOwn() {
        assertEquals(10300, ServerAddress.port(ServerProtocol.Http, ServerProtocol.Wyoming, 10302))
        assertEquals(443, ServerAddress.port(ServerProtocol.Wyoming, ServerProtocol.Https, 10300))
        assertEquals(8080, ServerAddress.port(ServerProtocol.Http, ServerProtocol.Wyoming, 8080))
        // Nothing yet counts as the protocol's own, so a choice made on a fresh page brings its default.
        assertEquals(10300, ServerAddress.port(ServerProtocol.Http, ServerProtocol.Wyoming, 0))
    }
}
