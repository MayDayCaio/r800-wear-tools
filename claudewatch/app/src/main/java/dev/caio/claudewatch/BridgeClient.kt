package dev.caio.claudewatch

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference

/** Outcome of one API call. */
sealed interface Reply<out T> {
    data class Ok<T>(val value: T) : Reply<T>

    /** The bridge refused the token (401). */
    data object Unauthorized : Reply<Nothing>

    /** No host answered, or what answered was not the bridge. */
    data object Unreachable : Reply<Nothing>

    /** The bridge answered with another status: 404, 409, 400… */
    data class Rejected(val code: Int) : Reply<Nothing>
}

/**
 * Blocking client for the bridge API (docs/claude-bridge-protocol.md). Call it off the main thread.
 *
 * Hosts are tried in the configured order, starting with the one that answered last. A request
 * moves on to the next host only while it is certain the bridge has not received it, so a prompt
 * is never sent twice.
 *
 * Every request carries the token over plain HTTP, so when the Mac has a Tailscale address the
 * other hosts are left out ([tokenHosts]): that hop is encrypted, the LAN is not.
 */
class BridgeClient(
    private val connectTimeoutMs: Int = 4_000,
    private val readTimeoutMs: Int = 8_000,
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val lastGoodHost = AtomicReference<String?>(null)
    private val longPoll = AtomicReference<HttpURLConnection?>(null)

    fun state(config: BridgeConfig): Reply<BridgeState> =
        request(config, "GET", "/api/state", null, readTimeoutMs, false, ::parseState)

    /** Long poll: returns when `seq` passes [since] or after [waitSeconds] with the current state. */
    fun events(config: BridgeConfig, since: Long, waitSeconds: Int = DEFAULT_WAIT_SECONDS): Reply<BridgeState> =
        request(
            config, "GET", "/api/events?since=$since&wait=$waitSeconds", null,
            // The bridge holds the answer for waitSeconds; leave room for a slow link on top.
            waitSeconds * 1000 + readTimeoutMs, true, ::parseState,
        )

    fun permission(config: BridgeConfig, id: String, allow: Boolean): Reply<Unit> =
        request(config, "POST", "/api/permission", permissionBody(id, allow), readTimeoutMs, false) { }

    fun prompt(config: BridgeConfig, sessionId: String, text: String): Reply<Unit> =
        request(config, "POST", "/api/prompt", promptBody(sessionId, text), readTimeoutMs, false) { }

    /** Aborts a long poll in flight; its call returns [Reply.Unreachable]. */
    fun cancelLongPoll() {
        longPoll.getAndSet(null)?.disconnect()
    }

    private fun <T> request(
        config: BridgeConfig,
        method: String,
        path: String,
        body: String?,
        readTimeout: Int,
        track: Boolean,
        parse: (String) -> T,
    ): Reply<T> {
        for (host in orderedHosts(tokenHosts(config.hosts), lastGoodHost.get())) {
            var delivered = false
            var connection: HttpURLConnection? = null
            try {
                connection = open(URL("http://$host:${config.port}$path"))
                if (track) longPoll.set(connection)
                connection.requestMethod = method
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeout
                connection.useCaches = false
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("Authorization", "Bearer ${config.token}")
                connection.setRequestProperty("Accept", "application/json")
                if (body != null) {
                    val bytes = body.toByteArray(Charsets.UTF_8)
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.setFixedLengthStreamingMode(bytes.size)
                    connection.connect()
                    // From here on the bridge may have the request: do not repeat it elsewhere.
                    delivered = true
                    connection.outputStream.use { it.write(bytes) }
                }
                val code = connection.responseCode
                lastGoodHost.set(host)
                return when {
                    code == 401 -> Reply.Unauthorized
                    code in 200..299 -> {
                        val text = connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                        Reply.Ok(parse(text))
                    }
                    else -> Reply.Rejected(code)
                }
            } catch (e: IOException) {
                if (delivered) return Reply.Unreachable
            } catch (e: BridgeParseException) {
                // Something else listens there; another host may be the bridge.
                if (delivered) return Reply.Unreachable
            } catch (e: RuntimeException) {
                // HttpURLConnection reports some broken responses and aborted sockets this way.
                if (delivered) return Reply.Unreachable
            } finally {
                if (track) longPoll.compareAndSet(connection, null)
                connection?.disconnect()
            }
        }
        return Reply.Unreachable
    }

    companion object {
        const val DEFAULT_WAIT_SECONDS = 25

        /**
         * The hosts the token may be sent to. Whoever reads the token can allow tool calls and
         * send prompts, and on a LAN address it travels in the clear, also to whatever machine
         * holds that address on a foreign network. Tailscale encrypts the hop and authenticates
         * the peer, so when one of its addresses was provisioned only those are used.
         */
        fun tokenHosts(hosts: List<String>): List<String> =
            hosts.filter(::isTailscaleAddress).ifEmpty { hosts }

        /** An IPv4 literal in 100.64.0.0/10, the range Tailscale assigns from. */
        private fun isTailscaleAddress(host: String): Boolean {
            val parts = host.split('.')
            if (parts.size != 4) return false
            val octets = parts.map { part ->
                part.takeIf { it.length in 1..3 && it.all(Char::isDigit) }?.toInt()?.takeIf { it <= 255 } ?: return false
            }
            return octets[0] == 100 && octets[1] in 64..127
        }

        /** Configured order, with the host that answered last moved to the front. */
        fun orderedHosts(hosts: List<String>, lastGood: String?): List<String> =
            if (lastGood != null && lastGood in hosts) listOf(lastGood) + (hosts - lastGood) else hosts
    }
}
