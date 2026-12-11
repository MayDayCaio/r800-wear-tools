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
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Runs the client against a fake bridge on 127.0.0.1. Hosts named *.invalid or in 100.x never touch the network. */
class BridgeClientTest {

    private data class Seen(val method: String, val uri: String, val auth: String?, val body: String)

    private lateinit var server: HttpServer
    private val seen = CopyOnWriteArrayList<Seen>()
    private val opened = CopyOnWriteArrayList<String>()
    private val token = "s3cret"
    private val stateBody = """{"seq":42,"serverTime":1797000000,"sessions":[{"id":"s1","status":"idle"}]}"""

    /** Path -> (status, body). Set per test. */
    private val routes = HashMap<String, (HttpExchange) -> Pair<Int, String>>()

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val auth = exchange.requestHeaders.getFirst("Authorization")
            seen += Seen(exchange.requestMethod, exchange.requestURI.toString(), auth, body)
            val (code, text) = when {
                auth != "Bearer $token" -> 401 to ""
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

    private fun client(readTimeoutMs: Int = 3_000) = BridgeClient(
        connectTimeoutMs = 1_000,
        readTimeoutMs = readTimeoutMs,
        open = { url ->
            opened += url.host
            if (url.host.endsWith(".invalid") || url.host.startsWith("100.")) throw IOException("unreachable")
            url.openConnection() as HttpURLConnection
        },
    )

    private fun config(vararg hosts: String = arrayOf("127.0.0.1"), token: String = this.token) =
        BridgeConfig(hosts.toList(), server.address.port, token)

    @Test
    fun `state sends the bearer token and parses the body`() {
        routes["/api/state"] = { 200 to stateBody }
        val reply = client().state(config())
        assertEquals(42L, (reply as Reply.Ok).value.seq)
        assertEquals(Seen("GET", "/api/state", "Bearer $token", ""), seen.single())
    }

    @Test
    fun `events asks for what came after since and waits as told`() {
        routes["/api/events"] = { 200 to stateBody }
        val reply = client().events(config(), since = 41, waitSeconds = 7)
        assertTrue(reply is Reply.Ok)
        assertEquals("/api/events?since=41&wait=7", seen.single().uri)
    }

    @Test
    fun `a wrong token is unauthorized and no other host is tried`() {
        val reply = client().state(config("127.0.0.1", "second.invalid", token = "wrong"))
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
    fun `with a Tailscale address the token is offered to no other host`() {
        assertEquals(
            listOf("100.101.102.103"),
            BridgeClient.tokenHosts(listOf("100.101.102.103", "192.168.1.20", "10.0.0.5")),
        )
        assertEquals(
            listOf("100.64.0.1", "100.127.255.254"),
            BridgeClient.tokenHosts(listOf("192.168.1.20", "100.64.0.1", "mac.local", "100.127.255.254")),
        )
    }

    @Test
    fun `without a Tailscale address every provisioned host is used`() {
        val lan = listOf("192.168.1.20", "10.0.0.5")
        assertEquals(lan, BridgeClient.tokenHosts(lan))
        // Outside 100.64.0.0/10, or not an IPv4 literal: not a Tailscale address.
        val others = listOf("100.63.255.255", "100.128.0.1", "100.100.100", "100.100.100.100.example", "100.64.0.999")
        assertEquals(others, BridgeClient.tokenHosts(others))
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
    fun `a post that may have arrived is never repeated on another host`() {
        val hits = CopyOnWriteArrayList<String>()
        routes["/api/prompt"] = {
            hits += "hit"
            Thread.sleep(1_500)
            202 to """{"ok":true}"""
        }
        // Both names reach the same fake bridge; the first times out after delivering.
        val client = BridgeClient(connectTimeoutMs = 1_000, readTimeoutMs = 300)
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
}
