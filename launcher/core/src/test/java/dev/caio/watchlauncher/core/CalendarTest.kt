package dev.caio.watchlauncher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarTest {
    private val now = SampleData.now // Friday 16:40

    private fun event(title: String, startH: Int, startM: Int, minutes: Long = 60, allDay: Boolean = false) =
        now.withHour(startH).withMinute(startM).let { CalendarEvent(title, it, it.plusMinutes(minutes), allDay) }

    @Test fun sortsByStartAcrossProviders() {
        val out = mergeEvents(listOf(listOf(event("Cena", 20, 30)), listOf(event("Revisión", 17, 30))), now)
        assertEquals(listOf("Revisión", "Cena"), out.map { it.title })
    }

    @Test fun dropsTheSameEventReportedByTwoProviders() {
        val out = mergeEvents(listOf(listOf(event("Revisión", 17, 30)), listOf(event(" revisión ", 17, 30))), now)
        assertEquals(1, out.size)
    }

    @Test fun dropsFinishedEventsButKeepsTheOneGoingOn() {
        val out = mergeEvents(listOf(listOf(event("Comida", 14, 0), event("Daily", 16, 30, minutes = 30))), now)
        assertEquals(listOf("Daily"), out.map { it.title })
        assertTrue(out[0].isOngoing(now))
    }

    @Test fun dropsEventsBeyondTheNext24Hours() {
        val tomorrowEvening = event("Concierto", 20, 0).let { it.copy(start = it.start.plusDays(1), end = it.end.plusDays(1)) }
        val tomorrowMorning = event("Dentista", 9, 0).let { it.copy(start = it.start.plusDays(1), end = it.end.plusDays(1)) }
        val out = mergeEvents(listOf(listOf(tomorrowEvening, tomorrowMorning)), now)
        assertEquals(listOf("Dentista"), out.map { it.title })
    }

    @Test fun noEventsIsAnEmptyListNotNull() {
        assertEquals(emptyList<CalendarEvent>(), mergeEvents(listOf(emptyList()), now))
    }

    @Test fun nextTimedPrefersTheOngoingEventAndSkipsAllDayOnes() {
        val festivo = CalendarEvent("Festivo", now.withHour(0).withMinute(0), now.plusDays(1).withHour(0).withMinute(0), allDay = true)
        val list = mergeEvents(listOf(listOf(festivo, event("Cena", 20, 30), event("Daily", 16, 30, minutes = 30))), now)
        assertEquals("Daily", list.nextTimed(now)?.title)
        assertEquals("Cena", list.nextTimed(now.withHour(17).withMinute(5))?.title)
        assertNull(listOf(festivo).nextTimed(now))
    }
}
