package ly.anoma.hex.speech

import java.net.URI

/** Settings › Dictation › Network server's protocol: which kind of server the person runs. HTTP — the
 * OpenAI-compatible transcriber of desktop Hex's Labs — and Wyoming — the protocol Home Assistant's speech
 * servers speak — talk plain text over the wire, so they only ever name a host on the phone's own network
 * ([NetworkAsr.hostIsPrivate] keeps it there in code); https may name any host, the request being encrypted. */
internal enum class ServerProtocol(val scheme: String, val defaultPort: Int, val label: Int) {
    Http("http", 10302, ly.anoma.hex.R.string.network_protocol_http),
    Https("https", 443, ly.anoma.hex.R.string.network_protocol_https),
    Wyoming("wyoming", 10300, ly.anoma.hex.R.string.network_protocol_wyoming)
}

/** The server as the person chose it: its protocol, its host and its port. */
internal data class ServerChoice(val protocol: ServerProtocol, val host: String, val port: Int)

/** What Settings' Network server page keeps of a choice: the parts it is written as — protocol, host, port —
 * and what stops one naming a server dictations may be sent to. Plain Kotlin, no Android imports, so the
 * checks and the older choice's migration run in unit tests. */
internal object ServerAddress {

    /** Why [problem] refuses a choice. */
    enum class Problem { NotHost, NotPrivate, BadPort }

    /** What stops [protocol]/[host]/[port] naming a server: null when they do, and when no host is given (the
     * page simply waiting for one). The host is a name or an IP — an address, a path or a password is refused —
     * and plain http and Wyoming must name one on the phone's own network, cleartext over the internet being
     * refused in code. */
    fun problem(protocol: ServerProtocol, host: String, port: Int): Problem? {
        val name = host.trim()
        if (name.isEmpty()) return null
        if (name.contains("://") || name.contains('/') || name.contains('@') || name.contains(' ')) return Problem.NotHost
        if (port !in 1..65535) return Problem.BadPort
        if (protocol != ServerProtocol.Https && !NetworkAsr.hostIsPrivate(name.removePrefix("[").removeSuffix("]"))) return Problem.NotPrivate
        return null
    }

    /** The address the OpenAI-compatible client opens for an http or https choice — never asked of Wyoming,
     * which is a socket, not a url. */
    fun url(choice: ServerChoice): String = "${choice.protocol.scheme}://${choice.host.trim()}:${choice.port}"

    /** The choice as one line, Settings' and Diagnostics' summary of it. */
    fun summary(choice: ServerChoice): String =
        "${choice.protocol.scheme}://${choice.host.trim()}:${choice.port}"

    /** An older install's saved url, split into the choice it stands for: its protocol — https when it named
     * one — its host and its port, the protocol's own when the url named none. Null when it names no host. */
    fun carried(url: String): ServerChoice? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        val protocol = if (uri.scheme?.lowercase() == "https") ServerProtocol.Https else ServerProtocol.Http
        return ServerChoice(protocol, host, uri.port.takeIf { it > 0 } ?: protocol.defaultPort)
    }

    /** The port the page shows after the protocol moves from [was] to [now]: the new one's own when the person
     * kept the old one's (or nothing yet), their own otherwise. */
    fun port(was: ServerProtocol, now: ServerProtocol, port: Int): Int =
        if (port <= 0 || port == was.defaultPort) now.defaultPort else port
}
