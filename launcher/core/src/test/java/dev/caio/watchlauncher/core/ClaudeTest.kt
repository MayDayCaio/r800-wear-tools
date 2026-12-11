package dev.caio.watchlauncher.core

import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure half of the Claude bridge: rows of the companion's provider -> sessions -> one mood. */
class ClaudeTest {
    private val at: Instant = Instant.parse("2026-12-11T15:40:00Z")

    private fun row(title: String?, status: String?, vararg more: Pair<String, String?>) =
        mapOf("title" to title, "status" to status) + more

    private fun rows(vararg rows: Map<String, String?>, link: String? = null) = ClaudeRead.Rows(rows.toList(), link)

    private fun state(vararg rows: Map<String, String?>, previous: ClaudeState = ClaudeState()) =
        previous.after(rows(*rows), at)

    // --- rows -> sessions ---------------------------------------------------------------------

    @Test fun theProviderRowOfTodayBecomesOneSession() {
        val s = state(row("launcher del reloj", "working"))
        assertEquals(ClaudeLink.ONLINE, s.link)
        assertEquals(1, s.sessions.size)
        val session = s.sessions.single()
        assertEquals("launcher del reloj", session.title)
        assertEquals(ClaudeStatus.WORKING, session.state)
        assertEquals("trabajando", session.status)
        assertNull(session.project)
        assertNull(session.activity)
        assertNull(session.lastMessage)
        assertNull(session.pendingUntil)
        assertEquals(session, s.urgent)
    }

    @Test fun everyWireStatusHasItsSpanishWord() {
        assertEquals("te espera", state(row("a", "waiting")).urgent!!.status)
        assertEquals("trabajando", state(row("a", "working")).urgent!!.status)
        assertEquals("en reposo", state(row("a", "idle")).urgent!!.status)
        assertEquals("sin datos", state(row("a", "unknown")).urgent!!.status)
        assertEquals(ClaudeStatus.UNKNOWN, state(row("a", "something new")).urgent!!.state)
        assertEquals(ClaudeStatus.UNKNOWN, state(row("a", null)).urgent!!.state)
        assertEquals(ClaudeStatus.WAITING, state(row("a", " Waiting ")).urgent!!.state)
    }

    @Test fun optionalColumnsAreReadWhenAProviderSendsThem() {
        val s = state(
            row(
                "launcher", "waiting",
                "project" to "scratch", "activity" to "Bash", "last_message" to "¿Puedo ejecutar gradle?",
                "pending_seconds" to "42",
            ),
        )
        val session = s.urgent!!
        assertEquals("scratch", session.project)
        assertEquals("Bash", session.activity)
        assertEquals("¿Puedo ejecutar gradle?", session.lastMessage)
        assertEquals(at.plusSeconds(42), session.pendingUntil)
        assertEquals(42, session.pendingSecondsLeft(at))
        assertEquals(12, session.pendingSecondsLeft(at.plusSeconds(30)))
        assertNull("an expired request is no request", session.pendingSecondsLeft(at.plusSeconds(42)))
        assertEquals("pide permiso", session.status)
    }

    @Test fun malformedRowsAreDroppedOrRepaired() {
        val s = state(
            row(null, "working"),
            row("   ", "waiting"),
            row("  dos \n espacios  ", "idle", "project" to "  ", "pending_seconds" to "pronto"),
            row("acabada", "ended"),
            row("negativa", "waiting", "pending_seconds" to "-5"),
            emptyMap(),
        )
        assertEquals(listOf("negativa", "dos espacios"), s.sessions.map { it.title })
        assertNull(s.sessions[1].project)
        assertNull(s.sessions[1].pendingUntil)
        assertNull(s.sessions[0].pendingUntil)
    }

    @Test fun aVeryLongTitleOrAFloodOfRowsIsCut() {
        val s = state(*Array(40) { row("sesión $it " + "x".repeat(500), "idle") })
        assertEquals(CLAUDE_MAX_SESSIONS, s.sessions.size)
        assertTrue(s.sessions.all { it.title.length <= CLAUDE_MAX_TEXT })
    }

    @Test fun sessionsAreOrderedByWhoNeedsTheUserFirst() {
        val s = state(
            row("d", "idle"), row("c", "working"), row("b", "waiting"),
            row("a", "waiting", "pending_seconds" to "30"), row("e", "unknown"),
        )
        assertEquals(listOf("a", "b", "c", "d", "e"), s.sessions.map { it.title })
    }

    // --- link ---------------------------------------------------------------------------------

    @Test fun theLinkSaysWhyThereIsNothing() {
        val before = state(row("a", "working"))
        assertEquals(ClaudeState(ClaudeLink.NOT_INSTALLED), before.after(ClaudeRead.NotInstalled, at))
        assertEquals(ClaudeState(ClaudeLink.DENIED), before.after(ClaudeRead.Denied, at))
        assertEquals(ClaudeState(ClaudeLink.UNKNOWN), before.after(ClaudeRead.Failed, at))
        // Today's provider sends no row for "no session", "not configured" and "Mac unreachable" alike.
        assertEquals(ClaudeLink.SILENT, before.after(rows(), at).link)
        assertEquals(ClaudeLink.UNKNOWN, ClaudeState().link)
    }

    @Test fun aProviderThatNamesItsLinkIsBelieved() {
        assertEquals(ClaudeLink.UNREACHABLE, ClaudeState().after(rows(link = "unreachable"), at).link)
        assertEquals(ClaudeLink.ONLINE, ClaudeState().after(rows(link = "online"), at).link)
        assertEquals(ClaudeLink.SILENT, ClaudeState().after(rows(link = "not_configured"), at).link)
        assertEquals(ClaudeLink.SILENT, ClaudeState().after(rows(link = "whatever"), at).link)
        // Unreachable wins over stale rows: nothing is shown as live.
        val s = ClaudeState().after(rows(row("a", "working"), link = "unreachable"), at)
        assertEquals(ClaudeLink.UNREACHABLE, s.link)
        assertTrue(s.sessions.isEmpty())
    }

    // --- mood ---------------------------------------------------------------------------------

    @Test fun moodFollowsTheMostUrgentSession() {
        assertEquals(MascotMood.NONE, ClaudeState().mood(at))
        assertEquals(MascotMood.NONE, ClaudeState(ClaudeLink.NOT_INSTALLED).mood(at))
        assertEquals(MascotMood.NONE, ClaudeState(ClaudeLink.DENIED).mood(at))
        assertEquals(MascotMood.NONE, ClaudeState(ClaudeLink.SILENT).mood(at))
        assertEquals(MascotMood.UNREACHABLE, ClaudeState(ClaudeLink.UNREACHABLE).mood(at))
        assertEquals(MascotMood.IDLE, state(row("a", "idle")).mood(at))
        assertEquals(MascotMood.IDLE, state(row("a", "unknown")).mood(at))
        assertEquals(MascotMood.WORKING, state(row("a", "idle"), row("b", "working")).mood(at))
        assertEquals(MascotMood.WAITING, state(row("a", "working"), row("b", "waiting")).mood(at))
        val asking = state(row("a", "waiting"), row("b", "waiting", "pending_seconds" to "20"))
        assertEquals(MascotMood.ASKING, asking.mood(at))
        assertEquals("once the request expires it only waits", MascotMood.WAITING, asking.mood(at.plusSeconds(21)))
    }

    @Test fun finishingATurnIsCelebratedForAFewMinutes() {
        val working = state(row("a", "working"))
        val done = working.after(rows(row("a", "idle")), at)
        assertEquals(at, done.finishedAt)
        assertEquals(MascotMood.DONE, done.mood(at))
        assertEquals(MascotMood.DONE, done.mood(at.plus(CLAUDE_DONE_WINDOW).minusSeconds(1)))
        assertEquals(MascotMood.IDLE, done.mood(at.plus(CLAUDE_DONE_WINDOW)))
        // Later reads of the same idle session keep the moment it finished.
        val later = done.after(rows(row("a", "idle")), at.plusSeconds(60))
        assertEquals(at, later.finishedAt)
        // New work ends the party at once.
        assertEquals(MascotMood.WORKING, done.after(rows(row("a", "working")), at.plusSeconds(5)).mood(at.plusSeconds(5)))
        assertEquals(MascotMood.WAITING, done.after(rows(row("a", "waiting")), at.plusSeconds(5)).mood(at.plusSeconds(5)))
    }

    @Test fun nothingIsCelebratedThatWasNotSeenWorking() {
        assertNull(state(row("a", "idle")).finishedAt)
        assertNull("working -> waiting is not the end", state(row("a", "working")).after(rows(row("a", "waiting")), at).finishedAt)
        assertNull("the session went away", state(row("a", "working")).after(rows(), at).finishedAt)
        val lost = state(row("a", "working")).after(ClaudeRead.Failed, at).after(rows(row("a", "idle")), at)
        assertNull("a read that failed in between breaks the chain", lost.finishedAt)
        assertEquals(CLAUDE_DONE_WINDOW, Duration.ofMinutes(3))
    }

    @Test fun aTurnTheProviderSawEndIsCelebratedEvenIfTheLauncherDidNot() {
        // The screen was off: the launcher never saw "working", but the companion says when it ended.
        val done = state(row("a", "idle", "idle_seconds" to "40"))
        assertEquals(at.minusSeconds(40), done.finishedAt)
        assertEquals(MascotMood.DONE, done.mood(at))
        assertEquals(MascotMood.IDLE, done.mood(at.minusSeconds(40).plus(CLAUDE_DONE_WINDOW)))
        // The newest end among the sessions wins.
        val two = state(row("a", "idle", "idle_seconds" to "500"), row("b", "idle", "idle_seconds" to "20"))
        assertEquals(at.minusSeconds(20), two.finishedAt)
        // Long ago, unknown, nonsense or on a non-idle row: nothing to celebrate.
        assertEquals(MascotMood.IDLE, state(row("a", "idle", "idle_seconds" to "3600")).mood(at))
        assertNull(state(row("a", "idle", "idle_seconds" to null)).finishedAt)
        assertNull(state(row("a", "idle", "idle_seconds" to "-5")).finishedAt)
        assertNull(state(row("a", "idle", "idle_seconds" to "soon")).finishedAt)
        assertEquals(MascotMood.WORKING, state(row("a", "working", "idle_seconds" to "10")).mood(at))
    }

    @Test fun ambientRereadsOnlyWhileSomethingCanGoStale() {
        assertTrue(MascotMood.ASKING.staleInAmbient)
        assertTrue(MascotMood.WAITING.staleInAmbient)
        assertTrue(MascotMood.WORKING.staleInAmbient)
        assertTrue(MascotMood.DONE.staleInAmbient)
        assertFalse(MascotMood.IDLE.staleInAmbient)
        assertFalse(MascotMood.NONE.staleInAmbient)
        assertFalse(MascotMood.UNREACHABLE.staleInAmbient)
    }

    // --- night and the launcher state ---------------------------------------------------------

    @Test fun nightIsFromElevenToSeven() {
        assertTrue(isNight(LocalTime.of(23, 0)))
        assertTrue(isNight(LocalTime.of(2, 30)))
        assertTrue(isNight(LocalTime.of(6, 59)))
        assertFalse(isNight(LocalTime.of(7, 0)))
        assertFalse(isNight(LocalTime.of(22, 59)))
        assertFalse(SampleData.full.night)
        assertTrue(SampleData.full.copy(now = SampleData.now.withHour(23)).night)
    }

    @Test fun theLauncherStateCarriesTheMood() {
        assertEquals(MascotMood.NONE, SampleData.empty.mascotMood)
        assertNull(SampleData.empty.claude)
        assertEquals(MascotMood.IDLE, SampleData.full.mascotMood)
        assertEquals("launcher", SampleData.full.claude!!.title)
        assertEquals("hace 22 min", SampleData.full.claude!!.status)
        MascotMood.entries.forEach { mood ->
            val sample = SampleData.claude(mood)
            assertEquals(mood, sample.mascotMood)
            assertEquals("claude mirrors the urgent session", sample.claudeState.urgent, sample.claude)
        }
    }

    @Test fun theOldTwoFieldSessionStillBuilds() {
        val old = ClaudeSession("launcher", "hace 22 min")
        assertEquals(ClaudeStatus.UNKNOWN, old.state)
        assertNull(old.pendingSecondsLeft(at))
    }

    @Test fun withClaudeFillsBothFields() {
        val read = rows(row("a", "working"))
        val next = SampleData.empty.withClaude(read, at)
        assertEquals("a", next.claude!!.title)
        assertEquals(ClaudeLink.ONLINE, next.claudeState.link)
        assertNull(next.withClaude(ClaudeRead.NotInstalled, at).claude)
    }
}
