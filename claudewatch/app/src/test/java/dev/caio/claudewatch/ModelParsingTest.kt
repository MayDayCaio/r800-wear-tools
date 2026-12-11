package dev.caio.claudewatch

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ModelParsingTest {

    /** The sample of docs/claude-bridge-protocol.md, with the ellipses filled in. */
    private val sample = """
        {
          "seq": 42,
          "serverTime": 1797000000,
          "sessions": [
            {
              "id": "a9882b48-0000",
              "title": "Arregla el test de login",
              "project": "sinsin",
              "status": "working",
              "activity": "Bash",
              "lastMessage": "Voy a ello",
              "updatedAt": 1797000000,
              "pending": { "id": "p7", "tool": "Bash", "summary": "npm test", "createdAt": 1797000000, "expiresAt": 1797000060 }
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `parses the full sample of the protocol`() {
        val state = parseState(sample)
        assertEquals(
            BridgeState(
                seq = 42,
                serverTime = 1797000000,
                sessions = listOf(
                    Session(
                        id = "a9882b48-0000",
                        title = "Arregla el test de login",
                        project = "sinsin",
                        status = Status.WORKING,
                        activity = "Bash",
                        lastMessage = "Voy a ello",
                        updatedAt = 1797000000,
                        pending = Pending("p7", "Bash", "npm test", 1797000000, 1797000060),
                    ),
                ),
            ),
            state,
        )
    }

    @Test
    fun `null activity and pending stay null and empty texts stay empty`() {
        val state = parseState(
            """{"seq":1,"serverTime":5,"sessions":[{"id":"s","title":"","project":"p","status":"idle",
               "activity":null,"lastMessage":"","updatedAt":3,"pending":null}]}""",
        )
        val session = state.sessions.single()
        assertNull(session.activity)
        assertNull(session.pending)
        assertEquals("", session.title)
        assertEquals("", session.lastMessage)
        assertEquals(Status.IDLE, session.status)
    }

    @Test
    fun `a null text is empty, never the word null`() {
        val session = parseState(
            """{"seq":1,"sessions":[{"id":"s","title":null,"project":null,"status":"idle","lastMessage":null}]}""",
        ).sessions.single()
        assertEquals("", session.title)
        assertEquals("", session.project)
        assertEquals("", session.lastMessage)
    }

    @Test
    fun `unknown fields are ignored and missing optional ones get defaults`() {
        val state = parseState(
            """{"seq":7,"extra":{"a":[1,2]},"sessions":[{"id":"s","status":"waiting","colour":"red",
               "pending":{"id":"p1","nested":{"x":1}}}]}""",
        )
        assertEquals(7, state.seq)
        assertEquals(0, state.serverTime)
        val session = state.sessions.single()
        assertEquals(Status.WAITING, session.status)
        assertEquals(Pending("p1", "", "", 0, 0), session.pending)
        assertEquals(0, session.updatedAt)
    }

    @Test
    fun `every wire status maps and a new one is unknown`() {
        fun status(wire: String) =
            parseState("""{"seq":1,"sessions":[{"id":"s","status":"$wire"}]}""").sessions.single().status
        assertEquals(Status.WORKING, status("working"))
        assertEquals(Status.WAITING, status("waiting"))
        assertEquals(Status.IDLE, status("idle"))
        assertEquals(Status.ENDED, status("ended"))
        assertEquals(Status.UNKNOWN, status("compacting"))
    }

    @Test
    fun `a pending request without id counts as none`() {
        val session = parseState(
            """{"seq":1,"sessions":[{"id":"s","status":"waiting","pending":{"tool":"Bash"}}]}""",
        ).sessions.single()
        assertNull(session.pending)
    }

    @Test
    fun `no sessions is a valid state`() {
        assertEquals(BridgeState(3, 9, emptyList()), parseState("""{"seq":3,"serverTime":9,"sessions":[]}"""))
    }

    @Test
    fun `malformed bodies are errors`() {
        val bad = listOf(
            "",
            "not json",
            "[]",
            "{}",
            """{"seq":1}""",
            """{"sessions":[]}""",
            """{"seq":"x","sessions":[]}""",
            """{"seq":1,"sessions":{}}""",
            """{"seq":1,"sessions":[42]}""",
            """{"seq":1,"sessions":[{"title":"no id"}]}""",
            """{"seq":1,"sessions":[{"id":"s"}""",
        )
        for (body in bad) {
            assertThrows(body, BridgeParseException::class.java) { parseState(body) }
        }
    }

    @Test
    fun `parses the provisioned config`() {
        assertEquals(
            BridgeConfig(listOf("100.84.12.7", "192.168.1.20"), 47800, "abc123"),
            parseConfig("""{"hosts":["100.84.12.7","192.168.1.20"],"port":47800,"token":"abc123"}"""),
        )
    }

    @Test
    fun `config defaults the port and drops unusable hosts`() {
        assertEquals(
            BridgeConfig(listOf("10.0.0.2"), DEFAULT_PORT, "t"),
            parseConfig("""{"hosts":["", "10.0.0.2", "evil/path?x=1", "10.0.0.2"],"token":" t "}"""),
        )
    }

    @Test
    fun `config without hosts or token is no config`() {
        assertNull(parseConfig(""))
        assertNull(parseConfig("cat: /data/misc/reloj/bridge.json: No such file or directory"))
        assertNull(parseConfig("""{"hosts":[],"port":47800,"token":"t"}"""))
        assertNull(parseConfig("""{"hosts":["10.0.0.2"],"port":47800,"token":""}"""))
        assertNull(parseConfig("""{"hosts":["10.0.0.2"],"port":47800,"token":null}"""))
        assertNull(parseConfig("""{"hosts":["10.0.0.2"],"port":0,"token":"t"}"""))
        assertNull(parseConfig("""{"port":47800,"token":"t"}"""))
    }

    @Test
    fun `request bodies follow the protocol and escape text`() {
        assertEquals("allow", JSONObject(permissionBody("p7", true)).getString("behavior"))
        val deny = JSONObject(permissionBody("p7", false))
        assertEquals("p7", deny.getString("id"))
        assertEquals("deny", deny.getString("behavior"))
        val prompt = JSONObject(promptBody("s1", "di \"hola\"\ny sigue"))
        assertEquals("s1", prompt.getString("sessionId"))
        assertEquals("di \"hola\"\ny sigue", prompt.getString("text"))
    }

    private fun pendingOf(fields: String): Pending? =
        parseState("""{"seq":1,"sessions":[{"id":"s","status":"waiting","pending":{"id":"0123456789ab",$fields}}]}""")
            .sessions.single().pending

    @Test
    fun `pending complete is read as sent`() {
        assertEquals(
            Pending("0123456789ab", "Edit", "~/src/Main.kt", 5, 65, complete = true),
            pendingOf(""""tool":"Edit","summary":"~/src/Main.kt","createdAt":5,"expiresAt":65,"complete":true"""),
        )
        assertEquals(false, pendingOf(""""tool":"Bash","summary":"npm test…","complete":false""")!!.complete)
    }

    @Test
    fun `a missing or odd complete field means not complete`() {
        assertEquals(false, pendingOf(""""tool":"Bash","summary":"npm test"""")!!.complete)
        assertEquals(false, pendingOf(""""tool":"Bash","summary":"npm test","complete":null""")!!.complete)
        assertEquals(false, pendingOf(""""tool":"Bash","summary":"npm test","complete":"true"""")!!.complete)
        assertEquals(false, pendingOf(""""tool":"Bash","summary":"npm test","complete":1""")!!.complete)
    }
}
