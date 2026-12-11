package dev.caio.claudewatch

import org.junit.Assert.assertEquals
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
            listOf(AlertChange.Post(Alert.Waiting("a", "T-a", "Claude necesita tu atención", quiet = false))),
            result,
        )
    }

    @Test
    fun `a request that expires while still waiting turns into a quiet waiting alert`() {
        val before = state(session("a", Status.WAITING, pending = pending(expiresAt = NOW + 60)), serverTime = NOW)
        // The bridge cleared it.
        val cleared = state(session("a", Status.WAITING), serverTime = NOW + 60)
        assertEquals(
            listOf(AlertChange.Post(Alert.Waiting("a", "T-a", "", quiet = true))),
            changes(before, cleared),
        )
        // Or it is still in the body, but past its time.
        val stale = state(session("a", Status.WAITING, pending = pending(expiresAt = NOW + 60)), serverTime = NOW + 61)
        assertEquals(
            listOf(AlertChange.Post(Alert.Waiting("a", "T-a", "", quiet = true))),
            changes(before, stale),
        )
    }

    @Test
    fun `a turn that ends posts a finished alert with a preview`() {
        val result = changes(
            state(session("a", Status.WORKING)),
            state(session("a", Status.IDLE, lastMessage = "Hecho.\nLos tests pasan.")),
        )
        assertEquals(listOf(AlertChange.Post(Alert.Finished("a", "T-a", "Hecho. Los tests pasan."))), result)
    }

    @Test
    fun `waiting then idle also counts as a finished turn`() {
        val result = changes(
            state(session("a", Status.WAITING, pending = pending())),
            state(session("a", Status.IDLE, lastMessage = "Listo")),
        )
        assertEquals(listOf(AlertChange.Post(Alert.Finished("a", "T-a", "Listo"))), result)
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
                AlertChange.Post(Alert.Waiting("waits", "T-waits", "", quiet = false)),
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
}
