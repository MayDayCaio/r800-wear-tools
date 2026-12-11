package dev.caio.claudewatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertsTest {

    private fun changes(before: BridgeState?, after: BridgeState, now: Long = after.serverTime) =
        alertChanges(before, after, now)

    @Test
    fun `a new permission request posts a permission alert`() {
        val p = pending()
        val result = changes(
            state(session("a", Status.WORKING)),
            state(session("a", Status.WAITING, title = "Login", pending = p)),
        )
        assertEquals(listOf(AlertChange.Post(Alert.Permission("a", "Login", p))), result)
    }

    @Test
    fun `a second request in the same session alerts again`() {
        val result = changes(
            state(session("a", Status.WAITING, pending = pending("p1"))),
            state(session("a", Status.WAITING, pending = pending("p2"))),
        )
        assertEquals(listOf(AlertChange.Post(Alert.Permission("a", "T-a", pending("p2")))), result)
    }

    @Test
    fun `nothing changes, nothing is posted`() {
        val s = state(
            session("a", Status.WAITING, pending = pending()),
            session("b", Status.WAITING),
            session("c", Status.IDLE),
            session("d", Status.WORKING),
        )
        assertEquals(emptyList<AlertChange>(), changes(s, s.copy(seq = 2)))
    }

    @Test
    fun `waiting without a request alerts with the message`() {
        val result = changes(
            state(session("a", Status.WORKING)),
            state(session("a", Status.WAITING, lastMessage = "Claude necesita\n tu atención")),
        )
        assertEquals(
            listOf(AlertChange.Post(Alert.Waiting("a", "T-a", "Claude necesita tu atención", quiet = false, at = NOW))),
            result,
        )
    }

    @Test
    fun `a request that expires while still waiting turns into a quiet waiting alert`() {
        val before = state(session("a", Status.WAITING, pending = pending(expiresAt = NOW + 60)), serverTime = NOW)
        // The bridge cleared it.
        val cleared = state(session("a", Status.WAITING), serverTime = NOW + 60)
        assertEquals(
            listOf(AlertChange.Post(Alert.Waiting("a", "T-a", "", quiet = true, at = NOW))),
            changes(before, cleared),
        )
        // Or it is still in the body, but past its time.
        val stale = state(session("a", Status.WAITING, pending = pending(expiresAt = NOW + 60)), serverTime = NOW + 61)
        assertEquals(
            listOf(AlertChange.Post(Alert.Waiting("a", "T-a", "", quiet = true, at = NOW))),
            changes(before, stale),
        )
    }

    @Test
    fun `a turn that ends posts a finished alert with a preview`() {
        val result = changes(
            state(session("a", Status.WORKING)),
            state(session("a", Status.IDLE, lastMessage = "Hecho.\nLos tests pasan.")),
        )
        assertEquals(listOf(AlertChange.Post(Alert.Finished("a", "T-a", "Hecho. Los tests pasan.", at = NOW))), result)
    }

    @Test
    fun `waiting then idle also counts as a finished turn`() {
        val result = changes(
            state(session("a", Status.WAITING, pending = pending())),
            state(session("a", Status.IDLE, lastMessage = "Listo")),
        )
        assertEquals(listOf(AlertChange.Post(Alert.Finished("a", "T-a", "Listo", at = NOW))), result)
    }

    @Test
    fun `a session that works again or ends loses its alert`() {
        assertEquals(
            listOf(AlertChange.Cancel("a")),
            changes(state(session("a", Status.WAITING, pending = pending())), state(session("a", Status.WORKING))),
        )
        assertEquals(
            listOf(AlertChange.Cancel("a")),
            changes(state(session("a", Status.IDLE)), state(session("a", Status.WORKING))),
        )
        assertEquals(
            listOf(AlertChange.Cancel("a")),
            changes(state(session("a", Status.IDLE)), state(session("a", Status.ENDED))),
        )
    }

    @Test
    fun `a session that disappears loses its alert`() {
        assertEquals(
            listOf(AlertChange.Cancel("gone")),
            changes(state(session("gone", Status.WAITING), session("b", Status.IDLE)), state(session("b", Status.IDLE))),
        )
    }

    @Test
    fun `first state alerts what waits, not what finished some time ago`() {
        val p = pending()
        val result = changes(
            null,
            state(
                session("asks", Status.WAITING, pending = p),
                session("waits", Status.WAITING),
                session("idle", Status.IDLE, lastMessage = "viejo"),
                session("works", Status.WORKING),
                session("ended", Status.ENDED),
            ),
        )
        assertEquals(
            listOf(
                AlertChange.Post(Alert.Permission("asks", "T-asks", p)),
                AlertChange.Post(Alert.Waiting("waits", "T-waits", "", quiet = false, at = NOW)),
                AlertChange.Cancel("works"),
                AlertChange.Cancel("ended"),
            ),
            result,
        )
    }

    @Test
    fun `a new idle session is not a finished turn`() {
        assertEquals(
            emptyList<AlertChange>(),
            changes(state(session("a", Status.IDLE)), state(session("a", Status.IDLE), session("b", Status.IDLE))),
        )
    }

    // -----------------------------------------------------------------------------------------
    // What was already notified survives a restart of the service
    // -----------------------------------------------------------------------------------------

    private class Stored {
        var map: Map<String, String> = emptyMap()
        fun ledger() = AlertLedger(map) { map = it }
    }

    private fun posts(before: BridgeState?, after: BridgeState) =
        changes(before, after).filterIsInstance<AlertChange.Post>().map { it.alert }

    @Test
    fun `a restarted service knows what it already alerted`() {
        val stored = Stored()
        val waiting = state(
            session("asks", Status.WAITING, pending = pending("aaaaaaaaaaaa")),
            session("waits", Status.WAITING, updatedAt = NOW - 30),
        )
        val first = stored.ledger()
        for (alert in posts(null, waiting)) {
            assertFalse(first.seen(alert))
            first.record(alert)
        }
        // A new service, the same state on the Mac: nothing here is news.
        val second = stored.ledger()
        val again = posts(null, waiting)
        assertEquals(2, again.size)
        again.forEach { assertTrue(it.toString(), second.seen(it)) }
    }

    @Test
    fun `after a restart a new request or a new wait is still news`() {
        val stored = Stored()
        val first = stored.ledger()
        posts(null, state(
            session("asks", Status.WAITING, pending = pending("aaaaaaaaaaaa")),
            session("waits", Status.WAITING, updatedAt = NOW - 30),
        )).forEach(first::record)
        val second = stored.ledger()
        val news = posts(null, state(
            session("asks", Status.WAITING, pending = pending("bbbbbbbbbbbb")),
            session("waits", Status.WAITING, updatedAt = NOW),
        ))
        assertEquals(2, news.size)
        news.forEach { assertFalse(it.toString(), second.seen(it)) }
    }

    @Test
    fun `the same moment under another kind of alert is news`() {
        val ledger = Stored().ledger()
        ledger.record(Alert.Waiting("a", "T", "", quiet = false, at = NOW))
        assertTrue(ledger.seen(Alert.Waiting("a", "T", "otro texto", quiet = true, at = NOW)))
        assertFalse(ledger.seen(Alert.Finished("a", "T", "", at = NOW)))
        assertFalse(ledger.seen(Alert.Waiting("b", "T", "", quiet = false, at = NOW)))
    }

    @Test
    fun `the ledger forgets cancelled alerts and sessions that are gone`() {
        val stored = Stored()
        val ledger = stored.ledger()
        val a = Alert.Permission("a", "T", pending("aaaaaaaaaaaa"))
        val b = Alert.Waiting("b", "T", "", quiet = false, at = NOW)
        val c = Alert.Finished("c", "T", "", at = NOW)
        listOf(a, b, c).forEach(ledger::record)
        ledger.forget("a")
        assertFalse(ledger.seen(a))
        ledger.retain(setOf("a", "c"))
        assertFalse(ledger.seen(b))
        assertTrue(ledger.seen(c))
        assertEquals(setOf("c"), stored.map.keys)
        assertTrue(stored.ledger().seen(c))
    }

    @Test
    fun `the ledger writes only when something changed`() {
        var writes = 0
        val ledger = AlertLedger(emptyMap()) { writes++ }
        val alert = Alert.Finished("a", "T", "", at = NOW)
        ledger.record(alert)
        ledger.record(alert)
        ledger.retain(setOf("a", "b"))
        ledger.forget("zzz")
        assertEquals(1, writes)
    }
}
