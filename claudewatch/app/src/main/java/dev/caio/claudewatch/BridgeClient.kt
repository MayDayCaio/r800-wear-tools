package dev.caio.claudewatch

import java.io.IOException
import java.net.HttpRetryException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Outcome of one API call. */
sealed interface Reply<out T> {
    data class Ok<T>(val value: T) : Reply<T>

    /** The bridge refused the signature (401), or the provisioned token cannot sign at all. */
    data object Unauthorized : Reply<Nothing>

    /** No host answered, or what answered was not the bridge. */
    data object Unreachable : Reply<Nothing>

    /** The bridge answered with another status: 404, 409, 503, 400… */
    data class Rejected(val code: Int) : Reply<Nothing>
}

/**
 * Blocking client for the bridge API (docs/claude-bridge-protocol.md, version 2). Call it off the
 * main thread.
 *
 * Every request is signed ([Signing]); the token itself never travels. The signature covers the
 * watch's idea of the Mac's time, so the client keeps a clock [offset]: when the bridge answers
 * 401 and says what time it has, the offset is corrected and the request repeated, once.
 *
 * Hosts are tried in the order [bridgeHosts] gives, starting with the one that answered last. A
 * request moves on to the next host only while it is certain the bridge has not received it, so
 * a prompt is never sent twice.
 */
class BridgeClient(
    private val connectTimeoutMs: Int = 4_000,
    private val readTimeoutMs: Int = 8_000,
    /** The watch's wall clock, Unix seconds. */
    private val clock: () -> Long = { System.currentTimeMillis() / 1000L },
    /** Seconds to add to [clock] to get the Mac's time. Shared, so every client learns it once. */
    private val offset: AtomicLong = sharedOffset,
    private val random: SecureRandom = SecureRandom(),
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val lastGoodHost = AtomicReference<String?>(null)
    private val longPoll = AtomicReference<HttpURLConnection?>(null)

    /** Counts [cancelLongPoll] calls: a long poll that sees it move stops, whatever host it was on. */
    private val cancelGeneration = AtomicInteger(0)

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

    /**
     * Aborts a long poll in flight; its call returns [Reply.Unreachable] without trying another
     * host. Other requests, and long polls started afterwards, are not affected.
     */
    fun cancelLongPoll() {
        // Counted before the connection is cut, so the poll that fails because of it sees the cancel.
        cancelGeneration.incrementAndGet()
        longPoll.getAndSet(null)?.disconnect()
    }

    private fun <T> request(
        config: BridgeConfig,
        method: String,
        target: String,
        body: String?,
        readTimeout: Int,
        track: Boolean,
        parse: (String) -> T,
    ): Reply<T> {
        // A token that is not a key cannot sign anything; only a new provisioned file fixes that.
        val key = Signing.key(config.token) ?: return Reply.Unauthorized
        val bytes = body?.toByteArray(Charsets.UTF_8)
        // Only a long poll can be cancelled; null for every other request.
        val generation = if (track) cancelGeneration.get() else null
        for (host in orderedHosts(bridgeHosts(config.hosts), lastGoodHost.get())) {
            var clockCorrected = false
            while (true) {
                // A cancelled poll must not reappear on another host, or after a clock correction:
                // the bridge would go on believing that a watch is listening.
                if (cancelled(generation)) return Reply.Unreachable
                when (val result = exchange(host, config.port, key, method, target, bytes, readTimeout, generation, parse)) {
                    is Exchange.Done -> return result.reply
                    Exchange.NotDelivered -> {
                        if (cancelled(generation)) return Reply.Unreachable
                        break
                    }
                    is Exchange.Refused -> {
                        // 401 changes nothing on the bridge, so the request can be repeated; once,
                        // and only when the bridge's clock explains the refusal.
                        val serverTime = result.serverTime
                        if (clockCorrected || serverTime == null || serverTime == result.sentTime) return Reply.Unauthorized
                        offset.set(serverTime - clock())
                        clockCorrected = true
                    }
                }
            }
        }
        return Reply.Unreachable
    }

    /** Whether [cancelLongPoll] was called since a long poll read [generation]. */
    private fun cancelled(generation: Int?): Boolean = generation != null && cancelGeneration.get() != generation

    private sealed interface Exchange<out T> {
        data class Done<T>(val reply: Reply<T>) : Exchange<T>

        /** The host certainly did not get the request: the next one may be tried. */
        data object NotDelivered : Exchange<Nothing>

        /** 401. [serverTime] is the bridge's clock, when it said so. */
        data class Refused(val sentTime: Long, val serverTime: Long?) : Exchange<Nothing>
    }

    /** One signed request to one host. A fresh nonce every time: the bridge accepts each once. */
    private fun <T> exchange(
        host: String,
        port: Int,
        key: ByteArray,
        method: String,
        target: String,
        body: ByteArray?,
        readTimeout: Int,
        /** Set for a long poll: the value of [cancelGeneration] when its call began. */
        generation: Int?,
        parse: (String) -> T,
    ): Exchange<T> {
        val track = generation != null
        var delivered = false
        var connection: HttpURLConnection? = null
        val time = clock() + offset.get()
        val nonce = Signing.nonce(random)
        try {
            connection = open(URL("http://$host:$port$target"))
            if (track) {
                longPoll.set(connection)
                // A cancel that came before the connection was tracked had nothing to disconnect.
                if (cancelled(generation)) throw IOException("long poll cancelled")
            }
            connection.requestMethod = method
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeout
            connection.useCaches = false
            connection.instanceFollowRedirects = false
            connection.setRequestProperty(Signing.HEADER_TIME, time.toString())
            connection.setRequestProperty(Signing.HEADER_NONCE, nonce)
            connection.setRequestProperty(
                Signing.HEADER_SIGNATURE,
                Signing.sign(key, method, target, time, nonce, body ?: ByteArray(0)),
            )
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                // Streamed, so the HTTP stack never resends the body on its own.
                connection.setFixedLengthStreamingMode(body.size)
                connection.connect()
                // From here on the bridge may have the request: do not repeat it elsewhere.
                delivered = true
                connection.outputStream.use { it.write(body) }
            }
            val code = try {
                connection.responseCode
            } catch (e: HttpRetryException) {
                // The JDK refuses to hand over a 401 to a streamed request; the status is in the exception.
                e.responseCode()
            }
            lastGoodHost.set(host)
            return when {
                code == 401 -> Exchange.Refused(time, serverTime(connection))
                code in 200..299 -> {
                    val text = connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                    Exchange.Done(Reply.Ok(parse(text)))
                }
                else -> Exchange.Done(Reply.Rejected(code))
            }
        } catch (e: IOException) {
            // Fall through: unreachable if it may have arrived, otherwise the next host.
        } catch (e: BridgeParseException) {
            // Something else listens there; another host may be the bridge.
        } catch (e: RuntimeException) {
            // HttpURLConnection reports some broken responses and aborted sockets this way.
        } finally {
            if (track) longPoll.compareAndSet(connection, null)
            connection?.disconnect()
        }
        return if (delivered) Exchange.Done(Reply.Unreachable) else Exchange.NotDelivered
    }

    private fun serverTime(connection: HttpURLConnection): Long? = try {
        connection.getHeaderField(Signing.HEADER_SERVER_TIME)?.trim()?.toLongOrNull()?.takeIf { it > 0L }
    } catch (e: RuntimeException) {
        null
    }

    companion object {
        const val DEFAULT_WAIT_SECONDS = 25

        /** Clock offset learned by any client of this process. */
        private val sharedOffset = AtomicLong(0L)

        /**
         * The hosts a request may go to (protocol, "Hosts"): only the Tailscale addresses when
         * one was provisioned; the LAN addresses are the fallback of a setup with no Tailscale
         * at all. Requests are signed but not encrypted, so what the watch shows and sends is
         * readable on a LAN; Tailscale encrypts the hop and authenticates the peer.
         */
        fun bridgeHosts(hosts: List<String>): List<String> =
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
