package dev.caio.claudewatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpeningTest {
    private val now = 1_797_000_000L

    private fun pending(id: String, left: Long) = Pending(id, "Bash", "npm test", now - 10, now + left, complete = true)

    private fun session(id: String, status: Status, pending: Pending? = null) =
        Session(id, "Título $id", "proyecto", status, null, "", now, pending)

    private fun state(vararg sessions: Session) = BridgeState(1, now, sessions.toList())

    // --- landing ---------------------------------------------------------------------------

    @Test
    fun plainOpeningGoesToThePermissionRequest() {
        val state = state(session("a", Status.WORKING), session("b", Status.WAITING, pending("p1", 30)))
        assertEquals(Landing("b", "p1"), landing(state, wanted = null, now = now))
    }

    @Test
    fun plainOpeningStaysWhenNobodyAsks() {
        val state = state(session("a", Status.WORKING), session("b", Status.WAITING), session("c", Status.IDLE))
        assertNull(landing(state, wanted = null, now = now))
    }

    @Test
    fun anExpiredOrAnsweredRequestIsNotALanding() {
        assertNull(landing(state(session("a", Status.WAITING, pending("p1", 0))), null, now))
        // The Mac answered: the session works again, whatever the stale pending says.
        assertNull(landing(state(session("a", Status.WORKING, pending("p1", 30))), null, now))
    }

    @Test
    fun ofSeveralRequestsTheOneThatExpiresFirstWins() {
        val state = state(
            session("a", Status.WAITING, pending("p1", 50)),
            session("b", Status.WAITING, pending("p2", 12)),
            session("c", Status.WAITING, pending("p3", 12)),
        )
        assertEquals(Landing("b", "p2"), landing(state, null, now))
    }

    @Test
    fun aWantedSessionWinsOverSomeoneElsesRequest() {
        val state = state(session("a", Status.IDLE), session("b", Status.WAITING, pending("p1", 30)))
        assertEquals(Landing("a", null), landing(state, wanted = "a", now = now))
        assertEquals(Landing("b", "p1"), landing(state, wanted = "b", now = now))
    }

    @Test
    fun aWantedSessionThatIsGoneIsNoLanding() {
        assertNull(landing(state(session("b", Status.WAITING, pending("p1", 30))), wanted = "zzz", now = now))
    }

    // --- the back stack --------------------------------------------------------------------

    private val request = Screen.Permission("b", "p1")
    private val usual = listOf(Screen.Sessions, Screen.Detail("b"), request)

    @Test
    fun fromTheListItBuildsTheUsualWayBack() {
        assertEquals(usual, stackFor(listOf(Screen.Sessions), Landing("b", "p1"), explicit = false))
        assertEquals(listOf(Screen.Sessions, Screen.Detail("b")), stackFor(listOf(Screen.Sessions), Landing("b", null), explicit = true))
    }

    @Test
    fun browsingElsewhereIsReplaced() {
        assertEquals(usual, stackFor(listOf(Screen.Sessions, Screen.Settings), Landing("b", "p1"), explicit = false))
        assertEquals(usual, stackFor(listOf(Screen.Sessions, Screen.Detail("a")), Landing("b", "p1"), explicit = false))
        // An older request of the same session that is no longer the live one.
        assertEquals(usual, stackFor(listOf(Screen.Sessions, Screen.Detail("b"), Screen.Permission("b", "p0")), Landing("b", "p1"), false))
    }

    @Test
    fun aMessageBeingWrittenIsKeptUnderTheRequest() {
        val writing = listOf(Screen.Sessions, Screen.Detail("a"), Screen.Message("a"), Screen.Confirm("a", "Continúa"))
        assertEquals(writing + request, stackFor(writing, Landing("b", "p1"), explicit = false))
        val typing = listOf(Screen.Sessions, Screen.Detail("a"), Screen.Message("a"), Screen.Keyboard("a"))
        assertEquals(typing + request, stackFor(typing, Landing("b", "p1"), explicit = false))
    }

    @Test
    fun anExplicitOpeningReplacesEvenAMessageBeingWritten() {
        val writing = listOf(Screen.Sessions, Screen.Detail("a"), Screen.Confirm("a", "Continúa"))
        assertEquals(usual, stackFor(writing, Landing("b", "p1"), explicit = true))
    }

    @Test
    fun alreadyOnTheRequestNothingMoves() {
        val onTop = listOf(Screen.Sessions, Screen.Detail("a"), Screen.Confirm("a", "Sí"), request)
        assertEquals(onTop, stackFor(onTop, Landing("b", "p1"), explicit = false))
        assertEquals(usual, stackFor(usual, Landing("b", "p1"), explicit = true))
    }
}
