package dev.caio.claudewatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** What the provider lets other apps see: rows, columns, the link extra and idle tracking. */
class PublicStateTest {

    @Test
    fun `rows are every live session in urgency order, ended ones dropped`() {
        val public = publicState(
            Link.ONLINE,
            state(
                session("i", Status.IDLE, title = "Idle"),
                session("e", Status.ENDED, title = "Ended"),
                session("k", Status.WORKING, title = "Work"),
                session("w", Status.WAITING, title = "Wait"),
                session("a", Status.WAITING, title = "Ask", pending = pending(expiresAt = NOW + 30)),
                session("u", Status.UNKNOWN, title = "Odd"),
            ),
            NOW,
        )
        assertEquals(PublicLink.ONLINE, public.link)
        assertEquals(listOf("Ask", "Wait", "Work", "Idle", "Odd"), public.sessions.map { it.title })
        assertEquals(listOf("waiting", "waiting", "working", "idle", "unknown"), public.sessions.map { it.status })
    }

    @Test
    fun `at most eight rows, the most urgent kept`() {
        val sessions = (1..10).map { session("i$it", Status.IDLE, updatedAt = NOW - it) } +
            session("w", Status.WAITING, title = "Urgent")
        val public = publicState(Link.ONLINE, state(*sessions.toTypedArray()), NOW)
        assertEquals(PUBLIC_MAX_ROWS, public.sessions.size)
        assertEquals(8, PUBLIC_MAX_ROWS)
        assertEquals("Urgent", public.sessions.first().title)
    }

    @Test
    fun `pending seconds only on an open request, within 1 to 86400`() {
        val asking = session("a", Status.WAITING, pending = pending(expiresAt = NOW + 42))
        val row = publicState(Link.ONLINE, state(asking), NOW).sessions.single()
        assertEquals(42L, row.pendingSeconds(NOW))
        assertEquals(1L, row.pendingSeconds(NOW + 41))
        // Expired, or later than expiry: never zero or negative.
        assertNull(row.pendingSeconds(NOW + 42))
        assertNull(row.pendingSeconds(NOW + 500))
        // An absurdly long request is capped to what the reader accepts.
        val far = session("f", Status.WAITING, pending = pending(expiresAt = NOW + 100_000))
        assertEquals(86_400L, publicState(Link.ONLINE, state(far), NOW).sessions.single().pendingSeconds(NOW))
        // A request already expired when the state was read is not open.
        val expired = session("x", Status.WAITING, pending = pending(expiresAt = NOW - 1))
        assertNull(publicState(Link.ONLINE, state(expired), NOW).sessions.single().pendingSeconds(NOW))
        // Waiting without a request, or anything else: null.
        assertNull(publicState(Link.ONLINE, state(session("w", Status.WAITING)), NOW).sessions.single().pendingSeconds(NOW))
        assertNull(publicState(Link.ONLINE, state(session("k", Status.WORKING)), NOW).sessions.single().pendingSeconds(NOW))
    }

    @Test
    fun `link extra says online, unreachable or unconfigured`() {
        assertEquals("online", PublicLink.ONLINE.wire)
        assertEquals("unreachable", PublicLink.UNREACHABLE.wire)
        assertEquals("unconfigured", PublicLink.UNCONFIGURED.wire)
        assertEquals(PublicLink.ONLINE, publicState(Link.ONLINE, state(), NOW).link)
        assertTrue(publicState(Link.ONLINE, state(), NOW).sessions.isEmpty())
        // Unreachable: a stale state is never passed off as current.
        val unreachable = publicState(Link.UNREACHABLE, state(session("w", Status.WAITING)), NOW)
        assertEquals(PublicLink.UNREACHABLE, unreachable.link)
        assertTrue(unreachable.sessions.isEmpty())
        assertEquals(PublicState(PublicLink.UNCONFIGURED, emptyList()), publicState(Link.NOT_CONFIGURED, null, NOW))
        assertEquals(PublicState(PublicLink.UNCONFIGURED, emptyList()), publicState(Link.UNAUTHORIZED, null, NOW))
        assertEquals(PublicState(null, emptyList()), publicState(Link.CONNECTING, null, NOW))
        assertEquals(PublicState(PublicLink.ONLINE, emptyList()), publicState(Link.ONLINE, null, NOW))
    }

    @Test
    fun `the title never falls back to the project`() {
        val untitled = session("u", Status.IDLE, title = "  ", project = "secret-project")
        assertEquals("Sesión sin título", publicState(Link.ONLINE, state(untitled), NOW).sessions.single().title)
        val messy = session("m", Status.IDLE, title = " Fix\n  the   login ")
        assertEquals("Fix the login", publicState(Link.ONLINE, state(messy), NOW).sessions.single().title)
    }

    @Test
    fun `idle seconds only on an idle row whose turn end the app saw`() {
        val sessions = state(
            session("i", Status.IDLE),
            session("k", Status.WORKING),
            session("n", Status.IDLE),
        )
        val idleSince = mapOf("i" to NOW - 90, "k" to NOW - 10)
        val rows = publicState(Link.ONLINE, sessions, NOW, idleSince).sessions.associateBy { it.title }
        assertEquals(90L, rows.getValue("T-i").idleSeconds(NOW))
        assertNull(rows.getValue("T-k").idleSeconds(NOW))
        assertNull(rows.getValue("T-n").idleSeconds(NOW))
        // Clocks that disagree never give a negative age.
        assertEquals(0L, rows.getValue("T-i").idleSeconds(NOW - 1_000))
    }

    @Test
    fun `idle since is recorded on working or waiting to idle, kept while idle, dropped after`() {
        val working = state(session("a", Status.WORKING, updatedAt = NOW - 50), session("b", Status.WAITING), seq = 1)
        val done = state(
            session("a", Status.IDLE, updatedAt = NOW - 20),
            session("b", Status.IDLE, updatedAt = 0),
            session("c", Status.IDLE, updatedAt = NOW - 5),
            seq = 2,
            serverTime = NOW,
        )
        // "b" has no bridge timestamp: the server time of the state stands in. "c" was never seen busy.
        val known = trackIdleSince(working, done, emptyMap())
        assertEquals(mapOf("a" to NOW - 20, "b" to NOW), known)
        // Still idle, the bridge bumps updatedAt (an idle prompt): the first time is kept.
        val later = state(session("a", Status.IDLE, updatedAt = NOW + 60), session("b", Status.IDLE), seq = 3)
        assertEquals(known, trackIdleSince(done, later, known))
        // Working again, or gone: forgotten.
        val again = state(session("a", Status.WORKING), seq = 4)
        assertEquals(emptyMap<String, Long>(), trackIdleSince(later, again, known))
        // Without an earlier state nothing is known.
        assertEquals(emptyMap<String, Long>(), trackIdleSince(null, done, emptyMap()))
    }

    @Test
    fun `a stale known time is not kept across a turn the app did not see`() {
        val idle = state(session("x", Status.IDLE, updatedAt = NOW - 300), seq = 5)
        val known = mapOf("x" to NOW - 300)
        // The app last saw "x" working, yet has an older time for it: the new turn end wins.
        val busy = state(session("x", Status.WORKING, updatedAt = NOW - 400), seq = 4)
        assertEquals(mapOf("x" to NOW - 300), trackIdleSince(busy, idle, mapOf("x" to NOW - 5_000)))
        // Idle -> working -> idle while nothing polled: the next read sees idle -> idle with a
        // newer updatedAt. Unknown, not the old time.
        val idleAgain = state(session("x", Status.IDLE, updatedAt = NOW - 10), seq = 9)
        assertEquals(emptyMap<String, Long>(), trackIdleSince(idle, idleAgain, known, continuous = false))
        // Nothing changed for "x" between the two reads: the time stands.
        assertEquals(known, trackIdleSince(idle, state(session("x", Status.IDLE, updatedAt = NOW - 300), seq = 9), known, continuous = false))
        // Unknown stays unknown on later reads instead of being re-derived each time.
        assertEquals(emptyMap<String, Long>(), trackIdleSince(idleAgain, idleAgain, emptyMap(), continuous = false))
        // On a long poll the same change is a bump while idle, and the first time is kept.
        assertEquals(known, trackIdleSince(idle, idleAgain, known, continuous = true))
        // A transition seen across a gap is still recorded at the bridge's time.
        assertEquals(mapOf("x" to NOW - 10), trackIdleSince(busy, idleAgain, emptyMap(), continuous = false))
    }

    @Test
    fun `public changes fire on status, request or link changes, not on private ones`() {
        fun ui(link: Link, vararg sessions: Session, received: Long = 1L, seq: Long = 1) =
            BridgeUi(link, state(*sessions, seq = seq), received)
        val base = session("a", Status.WORKING, activity = "Bash ls", updatedAt = NOW - 5)
        val emissions = runBlocking {
            publicChanges(
                flowOf(
                    ui(Link.ONLINE, base),
                    // Private only: activity, updatedAt, seq, project, last message, receive time.
                    ui(Link.ONLINE, base.copy(activity = "Read x", updatedAt = NOW, project = "p2", lastMessage = "hi"), received = 9L, seq = 2),
                    // Status change.
                    ui(Link.ONLINE, base.copy(status = Status.WAITING), seq = 3),
                    // Open permission request.
                    ui(Link.ONLINE, base.copy(status = Status.WAITING, pending = pending(expiresAt = NOW + 30)), seq = 4),
                    // Same request, read again later: absolute expiry, no change.
                    ui(Link.ONLINE, base.copy(status = Status.WAITING, pending = pending(expiresAt = NOW + 30)), received = 50L, seq = 5),
                    // Mac lost.
                    ui(Link.UNREACHABLE, base.copy(status = Status.WAITING, pending = pending(expiresAt = NOW + 30)), seq = 5),
                ),
            ) { NOW }.toList()
        }
        assertEquals(4, emissions.size)
        assertEquals(listOf("working", "waiting", "waiting"), emissions.take(3).map { it.sessions.single().status })
        assertEquals(NOW + 30, emissions[2].sessions.single().pendingExpiresAt)
        assertEquals(PublicLink.UNREACHABLE, emissions[3].link)
    }

    @Test
    fun `projection keeps requested known columns in order and ignores the rest`() {
        assertEquals(listOf("title", "status", "pending_seconds", "idle_seconds"), PublicColumns.ALL)
        assertEquals(PublicColumns.ALL, publicColumns(null))
        assertEquals(PublicColumns.ALL, publicColumns(emptyArray()))
        assertEquals(listOf("status", "title"), publicColumns(arrayOf("status", "project", "title", "status", "_id")))
        // Nothing known asked for: the default columns, so an odd reader still gets the summary.
        assertEquals(PublicColumns.ALL, publicColumns(arrayOf("project", "last_message", "token")))
    }

    @Test
    fun `values follow the columns and carry nothing else`() {
        val asking = PublicSession("Login", "waiting", pendingExpiresAt = NOW + 30, idleSince = null)
        assertEquals(listOf<Any?>("Login", "waiting", 30L, null), publicValues(asking, PublicColumns.ALL, NOW))
        val idle = PublicSession("Done", "idle", pendingExpiresAt = null, idleSince = NOW - 7)
        assertEquals(listOf<Any?>(7L, "Done"), publicValues(idle, listOf("idle_seconds", "title"), NOW))
    }

    @Test
    fun `privacy - the public model has only the four public fields`() {
        val fields = PublicSession::class.java.declaredFields.filterNot { it.isSynthetic || java.lang.reflect.Modifier.isStatic(it.modifiers) }.map { it.name }.toSet()
        assertEquals(setOf("title", "status", "pendingExpiresAt", "idleSince"), fields)
        val secret = session(
            "id-123", Status.WAITING, title = "Visible", project = "proj-secret", activity = "Bash rm",
            lastMessage = "private message", pending = pending(summary = "cat ~/.ssh/id_rsa", tool = "Bash"),
        )
        val values = publicValues(publicState(Link.ONLINE, state(secret), NOW).sessions.single(), PublicColumns.ALL, NOW)
        val text = values.joinToString("|")
        for (leak in listOf("id-123", "proj-secret", "Bash", "private", "ssh", "p1")) {
            assertTrue("leaked $leak in $text", leak !in text)
        }
    }
}
