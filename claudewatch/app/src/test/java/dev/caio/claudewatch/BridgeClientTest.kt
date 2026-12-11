package dev.caio.claudewatch

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Runs the client against a fake bridge on 127.0.0.1 that checks requests the way version 2 of
 * the protocol says. Hosts named *.invalid or in 100.x never touch the network.
 */
class BridgeClientTest {

    private data class Seen(val method: String, val uri: String, val time: String?, val nonce: String?, val body: String)

    private lateinit var server: HttpServer
    private val seen = CopyOnWriteArrayList<Seen>()
    private val opened = CopyOnWriteArrayList<String>()
    private val nonces = CopyOnWriteArrayList<String>()
    private val token = "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f"
    private val stateBody = """{"seq":42,"serverTime":1797000000,"sessions":[{"id":"s1","status":"idle"}]}"""

    /** The Mac's clock and the watch's, Unix seconds. */
    @Volatile private var serverClock = 1_797_000_000L
    @Volatile private var watchClock = 1_797_000_000L

    /** Whether a 401 says what time the bridge has. */
    @Volatile private var tellsTime = true

    /** Path -> (status, body). Set per test. */
    private val routes = HashMap<String, (HttpExchange) -> Pair<Int, String>>()

    /** The checks of the protocol: headers well formed, time within 90 s, nonce unseen, signature right. */
    private fun authentic(exchange: HttpExchange, body: ByteArray): Boolean {
        val time = exchange.requestHeaders.getFirst("X-Reloj-Time") ?: return false
        val nonce = exchange.requestHeaders.getFirst("X-Reloj-Nonce") ?: return false
        val signature = exchange.requestHeaders.getFirst("X-Reloj-Sig") ?: return false
        if (!Regex("^[0-9]{1,12}$").matches(time) || !Regex("^[0-9a-f]{32}$").matches(nonce)) return false
        if (abs(serverClock - time.toLong()) > 90) return false
        if (nonce in nonces) return false
        val expected = Signing.sign(
            Signing.key(token)!!, exchange.requestMethod, exchange.requestURI.toString(), time.toLong(), nonce, body,
        )
        if (expected != signature) return false
        nonces += nonce
        return true
    }

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange ->
            val raw = exchange.requestBody.readBytes()
            seen += Seen(
                exchange.requestMethod,
                exchange.requestURI.toString(),
                exchange.requestHeaders.getFirst("X-Reloj-Time"),
                exchange.requestHeaders.getFirst("X-Reloj-Nonce"),
                raw.toString(Charsets.UTF_8),
            )
            val (code, text) = when {
                !authentic(exchange, raw) -> {
                    if (tellsTime) exchange.responseHeaders.add("X-Reloj-Server-Time", serverClock.toString())
                    401 to ""
                }
                else -> routes[exchange.requestURI.path]?.invoke(exchange) ?: (404 to "")
            }
            val bytes = text.toByteArray()
            exchange.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) exchange.responseBody.use { it.write(bytes) }
            exchange.close()
        }
        server.start()
    }

    @After
    fun stop() {
        server.stop(0)
    }

    private fun client(readTimeoutMs: Int = 3_000, offset: AtomicLong = AtomicLong(0)) = BridgeClient(
        connectTimeoutMs = 1_000,
        readTimeoutMs = readTimeoutMs,
        clock = { watchClock },
        offset = offset,
        open = { url ->
            opened += url.host
            if (url.host.endsWith(".invalid") || url.host.startsWith("100.")) throw IOException("unreachable")
            url.openConnection() as HttpURLConnection
        },
    )

    private fun config(vararg hosts: String = arrayOf("127.0.0.1"), token: String = this.token) =
        BridgeConfig(hosts.toList(), server.address.port, token)

    @Test
    fun `state is signed, carries no token and parses the body`() {
        var headers: Map<String, List<String>> = emptyMap()
        routes["/api/state"] = {
            headers = it.requestHeaders.toMap()
            200 to stateBody
        }
        val reply = client().state(config())
        assertEquals(42L, (reply as Reply.Ok).value.seq)
        val request = seen.single()
        assertEquals("GET", request.method)
        assertEquals("/api/state", request.uri)
        assertEquals("1797000000", request.time)
        assertTrue(Regex("^[0-9a-f]{32}$").matches(request.nonce!!))
        // The key signs; it is never sent, in any header.
        assertFalse(headers.keys.any { it.equals("Authorization", ignoreCase = true) })
        assertFalse(headers.values.flatten().any { token in it })
    }

    @Test
    fun `every request has its own nonce`() {
        routes["/api/state"] = { 200 to stateBody }
        val client = client()
        repeat(3) { assertTrue(client.state(config()) is Reply.Ok) }
        assertEquals(3, seen.map { it.nonce }.toSet().size)
    }

    @Test
    fun `a watch with a wrong clock learns the Mac's time from the 401 and retries once`() {
        routes["/api/state"] = { 200 to stateBody }
        watchClock = serverClock - 3_600
        val offset = AtomicLong(0)
        val client = client(offset = offset)
        assertTrue(client.state(config()) is Reply.Ok)
        assertEquals(listOf((serverClock - 3_600).toString(), serverClock.toString()), seen.map { it.time })
        assertEquals(3_600L, offset.get())
        // The offset is kept: the next request is right the first time, also as both clocks move on.
        seen.clear()
        watchClock += 50
        serverClock += 50
        assertTrue(client.state(config()) is Reply.Ok)
        assertEquals(listOf(serverClock.toString()), seen.map { it.time })
    }

    @Test
    fun `a post refused for the clock is signed again and delivered once`() {
        val hits = CopyOnWriteArrayList<String>()
        routes["/api/permission"] = {
            hits += "hit"
            200 to """{"ok":true}"""
        }
        watchClock = serverClock + 500
        assertEquals(Reply.Ok(Unit), client().permission(config(), "0123456789ab", allow = false))
        assertEquals(2, seen.size)
        assertEquals(1, hits.size)
        assertEquals(seen[0].body, seen[1].body)
        assertTrue(seen[0].nonce != seen[1].nonce)
    }

    @Test
    fun `a refusal that the clock does not explain is not retried`() {
        // Same time on both sides: the key is what is wrong.
        val reply = client().state(config(token = "ff".repeat(32)))
        assertEquals(Reply.Unauthorized, reply)
        assertEquals(1, seen.size)
    }

    @Test
    fun `a second refusal after correcting the clock is final`() {
        watchClock = serverClock - 3_600
        assertEquals(Reply.Unauthorized, client().state(config(token = "ff".repeat(32))))
        assertEquals(2, seen.size)
    }

    @Test
    fun `a 401 that does not tell the time is not retried`() {
        tellsTime = false
        watchClock = serverClock - 3_600
        assertEquals(Reply.Unauthorized, client().state(config()))
        assertEquals(1, seen.size)
    }

    @Test
    fun `a token that is not a key is unauthorized without a request`() {
        assertEquals(Reply.Unauthorized, client().state(config(token = "s3cret")))
        assertTrue(opened.isEmpty())
    }

    @Test
    fun `events asks for what came after since and waits as told`() {
        routes["/api/events"] = { 200 to stateBody }
        val reply = client().events(config(), since = 41, waitSeconds = 7)
        assertTrue(reply is Reply.Ok)
        assertEquals("/api/events?since=41&wait=7", seen.single().uri)
    }

    @Test
    fun `a wrong key is unauthorized and no other host is tried`() {
        val reply = client().state(config("127.0.0.1", "second.invalid", token = "ab".repeat(32)))
        assertEquals(Reply.Unauthorized, reply)
        assertEquals(listOf("127.0.0.1"), opened)
    }

    @Test
    fun `hosts are tried in order until one answers`() {
        routes["/api/state"] = { 200 to stateBody }
        val reply = client().state(config("tailscale.invalid", "lan.invalid", "127.0.0.1"))
        assertTrue(reply is Reply.Ok)
        assertEquals(listOf("tailscale.invalid", "lan.invalid", "127.0.0.1"), opened)
    }

    @Test
    fun `the host that answered goes first next time`() {
        routes["/api/state"] = { 200 to stateBody }
        val client = client()
        val config = config("tailscale.invalid", "127.0.0.1")
        client.state(config)
        opened.clear()
        client.state(config)
        assertEquals(listOf("127.0.0.1"), opened)
        assertEquals(listOf("b", "a", "c"), BridgeClient.orderedHosts(listOf("a", "b", "c"), "b"))
        assertEquals(listOf("a", "b"), BridgeClient.orderedHosts(listOf("a", "b"), "gone"))
        assertEquals(listOf("a", "b"), BridgeClient.orderedHosts(listOf("a", "b"), null))
    }

    @Test
    fun `with a Tailscale address no other host is used`() {
        assertEquals(
            listOf("100.101.102.103"),
            BridgeClient.bridgeHosts(listOf("100.101.102.103", "192.168.1.20", "10.0.0.5")),
        )
        assertEquals(
            listOf("100.64.0.1", "100.127.255.254"),
            BridgeClient.bridgeHosts(listOf("192.168.1.20", "100.64.0.1", "mac.local", "100.127.255.254")),
        )
    }

    @Test
    fun `without a Tailscale address every provisioned host is used`() {
        val lan = listOf("192.168.1.20", "10.0.0.5")
        assertEquals(lan, BridgeClient.bridgeHosts(lan))
        // Outside 100.64.0.0/10, or not an IPv4 literal: not a Tailscale address.
        val others = listOf("100.63.255.255", "100.128.0.1", "100.100.100", "100.100.100.100.example", "100.64.0.999")
        assertEquals(others, BridgeClient.bridgeHosts(others))
    }

    @Test
    fun `a request never reaches a LAN host when Tailscale was provisioned`() {
        val client = client()
        assertEquals(Reply.Unreachable, client.state(config("100.64.0.1", "lan.invalid", "127.0.0.1")))
        assertEquals(listOf("100.64.0.1"), opened)
        assertTrue(seen.isEmpty())
        // A LAN host that answered under an earlier configuration is not remembered past the rule.
        routes["/api/state"] = { 200 to stateBody }
        assertTrue(client.state(config("127.0.0.1")) is Reply.Ok)
        opened.clear()
        seen.clear()
        assertEquals(Reply.Unreachable, client.state(config("100.64.0.1", "127.0.0.1")))
        assertEquals(listOf("100.64.0.1"), opened)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun `no host answering is unreachable`() {
        assertEquals(Reply.Unreachable, client().state(config("a.invalid", "b.invalid")))
        server.stop(0)
        assertEquals(Reply.Unreachable, client().state(config()))
    }

    @Test
    fun `a body that is not the protocol counts as unreachable`() {
        routes["/api/state"] = { 200 to "<html>router</html>" }
        assertEquals(Reply.Unreachable, client().state(config()))
    }

    @Test
    fun `permission posts the decision`() {
        routes["/api/permission"] = { 200 to """{"ok":true}""" }
        assertEquals(Reply.Ok(Unit), client().permission(config(), "p7", allow = true))
        val request = seen.single()
        assertEquals("POST", request.method)
        val body = JSONObject(request.body)
        assertEquals("p7", body.getString("id"))
        assertEquals("allow", body.getString("behavior"))
        seen.clear()
        client().permission(config(), "p7", allow = false)
        assertEquals("deny", JSONObject(seen.single().body).getString("behavior"))
    }

    @Test
    fun `an expired permission is rejected with 404`() {
        routes["/api/permission"] = { 404 to "" }
        assertEquals(Reply.Rejected(404), client().permission(config(), "old", allow = true))
    }

    @Test
    fun `prompt posts the text and reports a busy session`() {
        routes["/api/prompt"] = { 202 to """{"ok":true}""" }
        assertEquals(Reply.Ok(Unit), client().prompt(config(), "s1", "Continúa"))
        val body = JSONObject(seen.single().body)
        assertEquals("s1", body.getString("sessionId"))
        assertEquals("Continúa", body.getString("text"))
        routes["/api/prompt"] = { 409 to "" }
        assertEquals(Reply.Rejected(409), client().prompt(config(), "s1", "Continúa"))
    }

    @Test
    fun `a prompt the Mac cannot start is rejected with 503`() {
        routes["/api/prompt"] = { 503 to """{"ok":false}""" }
        assertEquals(Reply.Rejected(503), client().prompt(config(), "s1", "Continúa"))
    }

    @Test
    fun `a body with accents is signed as the bytes that travel`() {
        routes["/api/prompt"] = { 202 to """{"ok":true}""" }
        assertEquals(Reply.Ok(Unit), client().prompt(config(), "s1", "¿Qué tal? — ñ 🙂"))
        assertEquals("¿Qué tal? — ñ 🙂", JSONObject(seen.single().body).getString("text"))
    }

    @Test
    fun `a post that may have arrived is never repeated on another host`() {
        val hits = CopyOnWriteArrayList<String>()
        routes["/api/prompt"] = {
            hits += "hit"
            Thread.sleep(1_500)
            202 to """{"ok":true}"""
        }
        // Both names reach the same fake bridge; the first times out after delivering.
        val client = BridgeClient(connectTimeoutMs = 1_000, readTimeoutMs = 300, clock = { watchClock }, offset = AtomicLong(0))
        val reply = client.prompt(config("127.0.0.1", "localhost"), "s1", "Para")
        assertEquals(Reply.Unreachable, reply)
        assertEquals(1, hits.size)
    }

    @Test
    fun `cancelling a long poll returns promptly`() {
        val release = CountDownLatch(1)
        val arrived = CountDownLatch(1)
        routes["/api/events"] = {
            arrived.countDown()
            release.await(10, TimeUnit.SECONDS)
            200 to stateBody
        }
        val client = client(readTimeoutMs = 10_000)
        var reply: Reply<BridgeState>? = null
        val worker = thread { reply = client.events(config(), since = 1, waitSeconds = 20) }
        assertTrue(arrived.await(5, TimeUnit.SECONDS))
        client.cancelLongPoll()
        worker.join(3_000)
        release.countDown()
        assertEquals(Reply.Unreachable, reply)
    }

    @Test
    fun `a cancelled long poll is not started again on the next host`() {
        val release = CountDownLatch(1)
        val arrived = CountDownLatch(1)
        routes["/api/events"] = {
            arrived.countDown()
            release.await(10, TimeUnit.SECONDS)
            200 to stateBody
        }
        // Two names for the same fake bridge, neither a Tailscale address: both are usable hosts.
        val client = client(readTimeoutMs = 10_000)
        var reply: Reply<BridgeState>? = null
        val worker = thread { reply = client.events(config("127.0.0.1", "localhost"), since = 1, waitSeconds = 20) }
        assertTrue(arrived.await(5, TimeUnit.SECONDS))
        client.cancelLongPoll()
        worker.join(3_000)
        release.countDown()
        assertFalse(worker.isAlive)
        assertEquals(Reply.Unreachable, reply)
        assertEquals(listOf("127.0.0.1"), opened)
        assertEquals(1, seen.size)
    }

    @Test
    fun `a cancel that lands before the poll is on the wire still stops it`() {
        routes["/api/events"] = { 200 to stateBody }
        lateinit var client: BridgeClient
        client = BridgeClient(
            connectTimeoutMs = 1_000,
            readTimeoutMs = 3_000,
            clock = { watchClock },
            offset = AtomicLong(0),
            open = { url ->
                opened += url.host
                // The cancel arrives while the connection is being set up, before it can be aborted.
                client.cancelLongPoll()
                url.openConnection() as HttpURLConnection
            },
        )
        assertEquals(Reply.Unreachable, client.events(config("127.0.0.1", "localhost"), since = 1, waitSeconds = 1))
        assertEquals(listOf("127.0.0.1"), opened)
        assertTrue(seen.isEmpty())
        // Only the poll in flight was cancelled: the next one goes through.
        opened.clear()
        val next = BridgeClient(connectTimeoutMs = 1_000, readTimeoutMs = 3_000, clock = { watchClock }, offset = AtomicLong(0))
        next.cancelLongPoll()
        assertTrue(next.events(config(), since = 1, waitSeconds = 1) is Reply.Ok)
    }

    @Test
    fun `cancelling the long poll leaves other requests alone`() {
        routes["/api/state"] = { 200 to stateBody }
        lateinit var client: BridgeClient
        client = BridgeClient(
            connectTimeoutMs = 1_000,
            readTimeoutMs = 3_000,
            clock = { watchClock },
            offset = AtomicLong(0),
            open = { url ->
                client.cancelLongPoll()
                if (url.host.endsWith(".invalid")) throw IOException("unreachable")
                url.openConnection() as HttpURLConnection
            },
        )
        assertTrue(client.state(config("first.invalid", "127.0.0.1")) is Reply.Ok)
    }
}
