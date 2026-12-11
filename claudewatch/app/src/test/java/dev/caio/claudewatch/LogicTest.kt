package dev.caio.claudewatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal const val NOW = 1_797_000_000L

internal fun session(
    id: String,
    status: Status,
    updatedAt: Long = NOW,
    title: String = "T-$id",
    project: String = "proj",
    activity: String? = null,
    lastMessage: String = "",
    pending: Pending? = null,
) = Session(id, title, project, status, activity, lastMessage, updatedAt, pending)

internal fun pending(
    id: String = "p1",
    expiresAt: Long = NOW + 60,
    createdAt: Long = expiresAt - 60,
    tool: String = "Bash",
    summary: String = "npm test",
    complete: Boolean = true,
) = Pending(id, tool, summary, createdAt, expiresAt, complete)

internal fun state(vararg sessions: Session, seq: Long = 1, serverTime: Long = NOW) =
    BridgeState(seq, serverTime, sessions.toList())

class LogicTest {

    @Test
    fun `server clock advances with the watch's elapsed time`() {
        assertEquals(NOW + 12, serverNow(NOW, receivedAtElapsedMs = 1_000, nowElapsedMs = 13_999, wallClockSec = 5))
        assertEquals(NOW, serverNow(NOW, receivedAtElapsedMs = 2_000, nowElapsedMs = 1_000, wallClockSec = 5))
    }

    @Test
    fun `without a server time the wall clock is used`() {
        assertEquals(5, serverNow(0, 0, 60_000, wallClockSec = 5))
    }

    @Test
    fun `remaining time never goes below zero`() {
        val p = pending(expiresAt = NOW + 60)
        assertEquals(60, remainingSeconds(p, NOW))
        assertEquals(1, remainingSeconds(p, NOW + 59))
        assertEquals(0, remainingSeconds(p, NOW + 60))
        assertEquals(0, remainingSeconds(p, NOW + 500))
        assertEquals(1f, remainingFraction(p, NOW), 0.001f)
        assertEquals(0.5f, remainingFraction(p, NOW + 30), 0.001f)
        assertEquals(0f, remainingFraction(p, NOW + 90), 0.001f)
        assertEquals(0f, remainingFraction(Pending("p", "", "", NOW, NOW), NOW), 0.001f)
    }

    @Test
    fun `countdown text`() {
        assertEquals("42 s", countdownText(42))
        assertEquals("1 s", countdownText(1))
        assertEquals("caducó", countdownText(0))
        assertEquals("caducó", countdownText(-3))
    }

    @Test
    fun `a pending request is live only while waiting and before it expires`() {
        val p = pending()
        assertEquals(p, session("a", Status.WAITING, pending = p).livePending(NOW))
        assertNull(session("a", Status.WAITING, pending = p).livePending(NOW + 60))
        assertNull(session("a", Status.WORKING, pending = p).livePending(NOW))
        assertNull(session("a", Status.WAITING).livePending(NOW))
    }

    @Test
    fun `sessions sort by who needs the user, then by recency`() {
        val sorted = sortSessions(
            listOf(
                session("ended", Status.ENDED, NOW),
                session("idle-old", Status.IDLE, NOW - 500),
                session("working", Status.WORKING, NOW - 50),
                session("idle-new", Status.IDLE, NOW - 5),
                session("waiting", Status.WAITING, NOW - 900),
                session("asking", Status.WAITING, NOW - 999, pending = pending()),
                session("new-kind", Status.UNKNOWN, NOW),
                session("working-new", Status.WORKING, NOW - 1),
            ),
            NOW,
        )
        assertEquals(
            listOf("asking", "waiting", "working-new", "working", "idle-new", "idle-old", "new-kind", "ended"),
            sorted.map { it.id },
        )
    }

    @Test
    fun `an expired request no longer goes first`() {
        val sorted = sortSessions(
            listOf(
                session("expired", Status.WAITING, NOW - 100, pending = pending(expiresAt = NOW - 1)),
                session("waiting", Status.WAITING, NOW - 10),
            ),
            NOW,
        )
        assertEquals(listOf("waiting", "expired"), sorted.map { it.id })
    }

    @Test
    fun `most urgent is the first that is not ended`() {
        assertEquals(
            "w",
            mostUrgent(state(session("i", Status.IDLE), session("w", Status.WAITING), session("k", Status.WORKING)), NOW)?.id,
        )
        assertEquals("i", mostUrgent(state(session("e", Status.ENDED), session("i", Status.IDLE, NOW - 9)), NOW)?.id)
        assertNull(mostUrgent(state(session("e", Status.ENDED)), NOW))
        assertNull(mostUrgent(state(), NOW))
        assertNull(mostUrgent(null, NOW))
    }

    @Test
    fun `status labels`() {
        assertEquals("pide permiso", statusLabel(session("a", Status.WAITING, pending = pending()), NOW))
        assertEquals("te espera", statusLabel(session("a", Status.WAITING), NOW))
        assertEquals("te espera", statusLabel(session("a", Status.WAITING, pending = pending(expiresAt = NOW)), NOW))
        assertEquals("trabajando", statusLabel(session("a", Status.WORKING), NOW))
        assertEquals("en reposo", statusLabel(session("a", Status.IDLE), NOW))
        assertEquals("terminada", statusLabel(session("a", Status.ENDED), NOW))
        assertEquals("estado desconocido", statusLabel(session("a", Status.UNKNOWN), NOW))
    }

    @Test
    fun `status line adds the activity or how long ago`() {
        assertEquals("trabajando · Bash", statusLine(session("a", Status.WORKING, activity = "Bash"), NOW))
        assertEquals("trabajando", statusLine(session("a", Status.WORKING), NOW))
        assertEquals("en reposo · hace 22 min", statusLine(session("a", Status.IDLE, NOW - 22 * 60), NOW))
        assertEquals("terminada · hace 3 h", statusLine(session("a", Status.ENDED, NOW - 3 * 3600 - 5), NOW))
        assertEquals("pide permiso", statusLine(session("a", Status.WAITING, pending = pending()), NOW))
    }

    @Test
    fun `ago text`() {
        assertEquals("ahora", agoText(NOW - 59, NOW))
        assertEquals("hace 1 min", agoText(NOW - 60, NOW))
        assertEquals("hace 59 min", agoText(NOW - 3599, NOW))
        assertEquals("hace 1 h", agoText(NOW - 3600, NOW))
        assertEquals("hace 2 d", agoText(NOW - 2 * 86_400, NOW))
        assertEquals("ahora", agoText(NOW + 30, NOW))
        assertEquals("ahora", agoText(0, NOW))
    }

    @Test
    fun `title falls back to the project and then to a plain name`() {
        assertEquals("Arregla", displayTitle(session("a", Status.IDLE, title = " Arregla ")))
        assertEquals("sinsin", displayTitle(session("a", Status.IDLE, title = "", project = "sinsin")))
        assertEquals("Sesión sin título", displayTitle(session("a", Status.IDLE, title = "", project = "")))
    }

    @Test
    fun `preview is one short line`() {
        assertEquals("hola mundo", preview("  hola\n\n  mundo "))
        assertEquals("", preview("  \n"))
        val long = preview("a".repeat(300), max = 20)
        assertEquals(20, long.length)
        assertTrue(long.endsWith("…"))
    }

    @Test
    fun `prompt is trimmed, capped at 2000 and null when empty`() {
        assertEquals("Continúa", cleanPrompt("  Continúa\n"))
        assertNull(cleanPrompt("   "))
        assertNull(cleanPrompt(null))
        assertEquals(2000, cleanPrompt("x".repeat(2500))!!.length)
    }

    @Test
    fun `glance shows the most urgent session`() {
        val g = glance(
            Link.ONLINE,
            state(session("i", Status.IDLE), session("w", Status.WAITING, title = "Login", pending = pending())),
            NOW,
        )
        assertEquals(Glance("Login", "pide permiso", "w", urgent = true), g)
        val calm = glance(Link.ONLINE, state(session("k", Status.WORKING, title = "Build", activity = "Edit")), NOW)
        assertEquals(Glance("Build", "trabajando · Edit", "k", urgent = false), calm)
    }

    @Test
    fun `glance explains why there is nothing to show`() {
        assertEquals("Nada en marcha", glance(Link.ONLINE, state(), NOW).headline)
        assertEquals("Nada en marcha", glance(Link.ONLINE, state(session("e", Status.ENDED)), NOW).headline)
        val unconfigured = glance(Link.NOT_CONFIGURED, null, NOW)
        assertEquals("Sin conectar", unconfigured.headline)
        assertEquals("Abre Reloj en el Mac y pulsa Conectar", unconfigured.detail)
        assertEquals("Clave caducada", glance(Link.UNAUTHORIZED, null, NOW).headline)
        // A stale state is not shown as if it were current.
        val stale = glance(Link.UNREACHABLE, state(session("w", Status.WAITING)), NOW)
        assertEquals("No llego al Mac", stale.headline)
        assertNull(stale.sessionId)
        assertEquals("No llego al Mac", glance(Link.CONNECTING, null, NOW).headline)
    }

    @Test
    fun `the first public row is still the most urgent session's title and wire status`() {
        val first = publicState(
            Link.ONLINE, state(session("i", Status.IDLE), session("w", Status.WAITING, title = "Login")), NOW,
        ).sessions.first()
        assertEquals("Login" to "waiting", first.title to first.status)
        assertEquals(emptyList<PublicSession>(), publicState(Link.ONLINE, state(session("e", Status.ENDED)), NOW).sessions)
        assertEquals(emptyList<PublicSession>(), publicState(Link.UNREACHABLE, state(session("w", Status.WAITING)), NOW).sessions)
        assertEquals(emptyList<PublicSession>(), publicState(Link.ONLINE, null, NOW).sessions)
    }

    @Test
    fun `backoff doubles up to a minute while the app is on screen`() {
        assertEquals(0, backoffMs(0, watching = true))
        assertEquals(2_000, backoffMs(1, watching = true))
        assertEquals(4_000, backoffMs(2, watching = true))
        assertEquals(32_000, backoffMs(5, watching = true))
        assertEquals(60_000, backoffMs(6, watching = true))
        assertEquals(60_000, backoffMs(1_000, watching = true))
    }

    @Test
    fun `backoff keeps growing up to ten minutes when nobody is looking`() {
        assertEquals(0, backoffMs(0, watching = false))
        assertEquals(2_000, backoffMs(1, watching = false))
        assertEquals(32_000, backoffMs(5, watching = false))
        assertEquals(64_000, backoffMs(6, watching = false))
        assertEquals(512_000, backoffMs(9, watching = false))
        assertEquals(600_000, backoffMs(10, watching = false))
        assertEquals(600_000, backoffMs(1_000, watching = false))
    }

    @Test
    fun `the provisioned file is read again on the first failure and then every tenth`() {
        assertTrue(shouldReloadConfig(failures = 1, unauthorized = false))
        (2..10).forEach { assertFalse("failure $it", shouldReloadConfig(it, unauthorized = false)) }
        assertTrue(shouldReloadConfig(failures = 11, unauthorized = false))
        assertTrue(shouldReloadConfig(failures = 21, unauthorized = false))
    }

    @Test
    fun `a refused token always reads the provisioned file again`() {
        (1..12).forEach { assertTrue("failure $it", shouldReloadConfig(it, unauthorized = true)) }
    }

    @Test
    fun `allow is offered only when the bridge says the summary is complete`() {
        fun request(tool: String, summary: String, complete: Boolean) = Pending("p", tool, summary, NOW, NOW + 60, complete)
        for (tool in listOf("Bash", "Write", "Edit", "MultiEdit", "NotebookEdit")) {
            assertTrue(tool, canAllowFromWatch(request(tool, "~/src/app/Main.kt", complete = true)))
            assertFalse(tool, canAllowFromWatch(request(tool, "…/src/app/Main.kt", complete = false)))
        }
        // The length of the summary decides nothing any more: the bridge's flag does.
        assertTrue(canAllowFromWatch(request("Bash", "x".repeat(120), complete = true)))
        assertFalse(canAllowFromWatch(request("Bash", "npm test", complete = false)))
    }

    @Test
    fun `a request without the complete field can only be denied`() {
        assertFalse(canAllowFromWatch(Pending("p", "Bash", "npm test", NOW, NOW + 60)))
    }

    @Test
    fun `allow is never offered for other tools or with nothing to read`() {
        fun request(tool: String, summary: String) = Pending("p", tool, summary, NOW, NOW + 60, complete = true)
        // Any other tool arrives as its name only, with no argument to judge.
        assertFalse(canAllowFromWatch(request("WebFetch", "WebFetch")))
        assertFalse(canAllowFromWatch(request("Task", "Task")))
        assertFalse(canAllowFromWatch(request("bash", "npm test")))
        assertFalse(canAllowFromWatch(request("mcp__github__create_issue", "mcp__github__create_issue")))
        assertFalse(canAllowFromWatch(request("", "")))
        assertFalse(canAllowFromWatch(request("Bash", "  ")))
    }

    @Test
    fun `answers to a permission say what happened`() {
        assertEquals("Permitido", permissionResultText(Reply.Ok(Unit), allow = true))
        assertEquals("Denegado", permissionResultText(Reply.Ok(Unit), allow = false))
        // A late answer: the bridge no longer holds the request.
        assertEquals("Caducó: decide en el Mac", permissionResultText(Reply.Rejected(404), allow = true))
        assertEquals("Caducó: decide en el Mac", permissionResultText(Reply.Rejected(404), allow = false))
        assertEquals(Texts.SEND_FAILED, permissionResultText(Reply.Rejected(400), allow = false))
        assertEquals(Texts.UNREACHABLE, permissionResultText(Reply.Unreachable, allow = false))
        assertEquals(Texts.UNAUTHORIZED, permissionResultText(Reply.Unauthorized, allow = false))
    }

    @Test
    fun `answers to a prompt say what happened`() {
        assertEquals("Enviado", promptResultText(Reply.Ok(Unit)))
        assertEquals("La sesión está ocupada", promptResultText(Reply.Rejected(409)))
        assertEquals("Claude no está disponible en el Mac", promptResultText(Reply.Rejected(503)))
        assertEquals(Texts.GONE, promptResultText(Reply.Rejected(404)))
        assertEquals(Texts.SEND_FAILED, promptResultText(Reply.Rejected(400)))
        assertEquals(Texts.UNREACHABLE, promptResultText(Reply.Unreachable))
        assertEquals(Texts.UNAUTHORIZED, promptResultText(Reply.Unauthorized))
    }

    @Test
    fun `a seq that goes backwards is a change, the bridge restarted`() {
        val before = state(session("a", Status.IDLE), seq = 900)
        assertTrue(stateChanged(before, state(session("a", Status.IDLE), seq = 3)))
        assertTrue(stateChanged(before, state(seq = 0)))
        assertTrue(stateChanged(null, before))
        assertTrue(stateChanged(before, state(session("a", Status.WORKING), seq = 900)))
        assertFalse(stateChanged(before, before.copy(serverTime = NOW + 25)))
    }

    @Test
    fun `a notification action is sent only for the request the session holds now`() {
        val held = state(session("a", Status.WAITING, pending = pending("aaaaaaaaaaaa")))
        assertEquals(ActionCheck.SEND, checkAction(held, "a", "aaaaaaaaaaaa", allow = true, now = NOW))
        assertEquals(ActionCheck.SEND, checkAction(held, "a", "aaaaaaaaaaaa", allow = false, now = NOW))
        // The session moved on to another request: the old buttons answer nothing.
        assertEquals(ActionCheck.IGNORE, checkAction(held, "a", "bbbbbbbbbbbb", allow = true, now = NOW))
        assertEquals(ActionCheck.IGNORE, checkAction(held, "a", "bbbbbbbbbbbb", allow = false, now = NOW))
        // The same id under another session is not this request.
        assertEquals(ActionCheck.EXPIRED, checkAction(held, "b", "aaaaaaaaaaaa", allow = false, now = NOW))
        // Past its time, cleared, or the session works again or is gone.
        assertEquals(ActionCheck.EXPIRED, checkAction(held, "a", "aaaaaaaaaaaa", allow = false, now = NOW + 60))
        assertEquals(ActionCheck.EXPIRED, checkAction(state(session("a", Status.WAITING)), "a", "aaaaaaaaaaaa", allow = false, now = NOW))
        assertEquals(ActionCheck.EXPIRED, checkAction(state(session("a", Status.WORKING)), "a", "aaaaaaaaaaaa", allow = false, now = NOW))
        assertEquals(ActionCheck.EXPIRED, checkAction(state(), "a", "aaaaaaaaaaaa", allow = false, now = NOW))
    }

    @Test
    fun `an allow action is ignored when the request may only be denied`() {
        val partial = state(session("a", Status.WAITING, pending = pending("aaaaaaaaaaaa", complete = false)))
        assertEquals(ActionCheck.IGNORE, checkAction(partial, "a", "aaaaaaaaaaaa", allow = true, now = NOW))
        assertEquals(ActionCheck.SEND, checkAction(partial, "a", "aaaaaaaaaaaa", allow = false, now = NOW))
    }

    @Test
    fun `polls are spaced even when the bridge answers at once`() {
        assertEquals(5_000, nextPollDelayMs(0, changed = false))
        assertEquals(0, nextPollDelayMs(25_000, changed = false))
        assertEquals(500, nextPollDelayMs(0, changed = true))
        assertEquals(0, nextPollDelayMs(700, changed = true))
        assertEquals(5_000, nextPollDelayMs(-10, changed = false))
    }

    @Test
    fun `only waiting sessions carry the accent`() {
        assertTrue(needsUser(session("a", Status.WAITING)))
        assertFalse(needsUser(session("a", Status.WORKING)))
        assertFalse(needsUser(session("a", Status.IDLE)))
    }

    // --- titles and prose -------------------------------------------------------------------

    @Test
    fun displayTitleIsOneLine() {
        assertEquals("Run this exact command", displayTitle(session("a", Status.IDLE).copy(title = "  Run this\n exact   command ")))
    }

    @Test
    fun fitCharsCutsANameToWhatFits() {
        assertEquals("backend", fitChars(" backend ") { true })
        assertEquals("backend-fac…", fitChars("backend-facturacion") { it.length <= 12 })
        // No mark or space is left hanging before the ellipsis.
        assertEquals("backend…", fitChars("backend-facturacion") { it.length <= 9 })
        assertEquals("", fitChars("backend") { false })
        assertEquals("", fitChars("  ") { false })
    }

    @Test
    fun fitWordsKeepsWhatFits() {
        assertEquals("Arregla el test", fitWords("Arregla el test") { true })
        assertEquals("", fitWords("   ") { false })
    }

    @Test
    fun fitWordsCutsAfterAWholeWord() {
        val title = "Run this exact shell command and nothing else"
        assertEquals("Run this exact shell…", fitWords(title) { it.length <= 22 })
        assertEquals("Run this exact…", fitWords(title) { it.length <= 20 })
        assertEquals("Run…", fitWords(title) { it.length <= 4 })
    }

    @Test
    fun fitWordsLeavesNoPunctuationHangingBeforeTheEllipsis() {
        assertEquals("Arregla el test…", fitWords("Arregla el test, y luego el otro") { it.length <= 18 })
        assertEquals("Mira esto…", fitWords("Mira esto: (el fichero) entero") { it.length <= 12 })
    }

    @Test
    fun fitWordsGivesBackAWordThatCannotBeCut() {
        assertEquals("Supercalifragilístico", fitWords("Supercalifragilístico") { false })
        assertEquals("Supercalifragilístico y más", fitWords("Supercalifragilístico y más") { false })
    }

    @Test
    fun plainProseDropsMarkdownMarks() {
        assertEquals("Hecho. He creado desde-el-reloj.txt.", plainProse("**Hecho.** He creado `desde-el-reloj.txt`."))
        assertEquals("Resumen\n· uno\n· dos", plainProse("## Resumen\n- uno\n* dos"))
        assertEquals("Antes\n\nnpm test\n\nDespués", plainProse("Antes\n\n\n```sh\nnpm test\n```\n\n\nDespués"))
        assertEquals("a_b_c 2 * 3", plainProse("  a_b_c 2 * 3  "))
        assertEquals("", plainProse("  \n "))
    }

    @Test
    fun statusDetailIsWhatGoesWithTheStatus() {
        assertEquals("Bash", statusDetail(session("a", Status.WORKING, activity = "Bash"), NOW))
        assertNull(statusDetail(session("a", Status.WORKING), NOW))
        assertEquals("hace 22 min", statusDetail(session("a", Status.IDLE, NOW - 22 * 60), NOW))
        assertNull(statusDetail(session("a", Status.WAITING, pending = pending()), NOW))
        assertNull(statusDetail(session("a", Status.UNKNOWN), NOW))
    }
}
