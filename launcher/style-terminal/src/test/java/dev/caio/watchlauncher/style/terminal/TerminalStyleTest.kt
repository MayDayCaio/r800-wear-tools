package dev.caio.watchlauncher.style.terminal

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.ClaudeLink
import dev.caio.watchlauncher.core.ClaudeState
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.MASCOT_GRID
import dev.caio.watchlauncher.core.MascotMood
import dev.caio.watchlauncher.core.MascotPose
import dev.caio.watchlauncher.core.mascotFrame
import dev.caio.watchlauncher.core.mascotPeriod
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.SampleData
import dev.caio.watchlauncher.core.TechState
import java.time.Duration
import java.time.LocalTime
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Test copy of the strings.xml texts, so the text decisions can be asserted without Android. */
internal val STRINGS = TerminalStrings(
    noPermission = "agenda sin permiso", grantHint = "toca para permitir",
    calendarSilent = "agenda sin respuesta", retryHint = "toca para reintentar",
    free = "nada pendiente", freeRest = "resto del día libre", freeNight = "sin citas en 24 h",
    today = "hoy", tomorrow = "mañana", allDay = "todo el día", now = "ahora", until = "hasta %s", inTime = "en %s",
    noData = "sin datos", weatherNone = "tiempo sin datos", sunset = "ocaso %s", sunrise = "alba %s",
    charging = "cargando", chargingShort = "carga", low = "baja", noNetwork = "sin red", noPermissionShort = "sin permiso",
    range = "%1\$s a %2\$s", wind = "%d km/h", rainAt = "lluvia a las %s",
    rootLocked = "cerrado", rootOpen = "abierto", rootUnknown = "sin respuesta", down = "caída",
    labelBattery = "bat", labelSteps = "pasos", labelLight = "luz", labelWifi = "wifi", labelVpn = "vpn", labelRoot = "root",
    labelClaude = "claude",
    cmdToday = "hoy", cmdWeather = "tiempo", cmdStatus = "estado", cmdNet = "red", cmdClaude = "claude",
    claudeNone = "sin sesión", claudeNoneHint = "abre claude en el mac",
    claudeDenied = "sin permiso", claudeDeniedHint = "para leer claudewatch",
    claudeMissing = "no instalado", claudeMissingHint = "falta la app claudewatch",
    claudeUnreachable = "sin conexión", claudeUnreachableHint = "el mac no responde",
    claudeDone = "ha terminado", more = "+%d más",
    styles = "estilos", appsOne = "%d app", appsMany = "%d apps", end = "fin · %s", endShort = "fin",
)
private val S = STRINGS

/** What a line holds on the watch at font scale 1, as measured by the screenshot run. */
private const val CHARS = 20
/** And what it holds of the focal size. */
private const val FOCAL_CHARS = 18

private fun app(label: String, pkg: String = "pkg.${label.lowercase()}", count: Int = 0) =
    AppInfo(label, pkg, "Main", launchCount = count)

class TerminalStyleTest {

    private val full = SampleData.full
    private val empty = SampleData.empty
    private val commands = buildCommands(SampleData.apps, S)
    private val lastPage = Page.entries.lastIndex

    private fun page(
        page: Page,
        state: dev.caio.watchlauncher.core.LauncherState = full,
        condition: String? = "despejado",
        chars: Int = CHARS,
        focalChars: Int = FOCAL_CHARS,
        baseChars: Int = chars,
    ) = pageModel(page, state, condition, S, chars, focalChars, baseChars)

    private fun texts(model: PageModel) = model.lines.map { (if (it.label.isEmpty()) "" else it.label.padEnd(model.labelChars)) + it.value.text }

    @Test fun keyIsStableBecauseTheChoiceIsPersistedByKey() {
        assertEquals("terminal", TerminalStyle.key)
    }

    // ---- the next event ----

    @Test fun nextEventShowsTimeTitleCountdownAndPlace() {
        val next = nextLine(full, S)
        assertEquals("17:30", next.time)
        assertEquals("Revisión de sprint", next.title)
        assertEquals("en 50 min · Meet", next.sub.text)
        // The countdown is what must never be cut; the place is what gives way.
        assertEquals(listOf(Span("en 50 min", Tone.PRIMARY)), next.sub.lead)
        assertEquals(Span(" · Meet", Tone.DIM), next.sub.flex)
        assertTrue(next.live)
        assertEquals(NextAction.NONE, next.action)
    }

    @Test fun countdownTurnsAmberInTheLastQuarterOfAnHour() {
        fun lead(minutes: Long) =
            nextLine(full.copy(events = listOf(CalendarEvent("Daily", full.now.plusMinutes(minutes), full.now.plusMinutes(minutes + 30)))), S).sub.lead
        assertEquals(listOf(Span("en 14 min", Tone.AMBER)), lead(14))
        assertEquals(listOf(Span("en 15 min", Tone.PRIMARY)), lead(15))
    }

    @Test fun countdownAlwaysCarriesItsUnits() {
        fun inMinutes(minutes: Long) = countdown(Duration.ofMinutes(minutes), S)
        assertEquals("ahora", countdown(Duration.ofSeconds(40), S))
        assertEquals("en 1 min", inMinutes(1))
        assertEquals("en 50 min", inMinutes(50))
        assertEquals("en 2 h", inMinutes(120))
        assertEquals("en 4 h 32 min", inMinutes(272))
        assertEquals("en 5 h 59 min", inMinutes(359))
        // From six hours on the minutes are noise: whole hours, rounded.
        assertEquals("en 6 h", inMinutes(360))
        assertEquals("en 11 h", inMinutes(680))
        assertEquals("en 12 h", inMinutes(700))
    }

    @Test fun anEventTomorrowSaysSo() {
        val late = full.copy(now = full.now.withHour(22).withMinute(50))
        val event = CalendarEvent("Daily", late.now.plusDays(1).withHour(9).withMinute(0), late.now.plusDays(1).withHour(9).withMinute(15))
        val next = nextLine(late.copy(events = listOf(event)), S)
        assertEquals("09:00", next.time)
        assertEquals("mañana · en 10 h", next.sub.text)
    }

    @Test fun ongoingEventSaysNowAndWhenItEnds() {
        val event = CalendarEvent("Daily", full.now.minusMinutes(10), full.now.plusMinutes(20))
        val next = nextLine(full.copy(events = listOf(event)), S)
        assertEquals("16:30", next.time)
        assertEquals("ahora · hasta 17:00", next.sub.text)
        assertEquals(Tone.AMBER, next.sub.lead.first().tone)
    }

    @Test fun withoutCalendarPermissionSaysSoAndOffersToGrantItInTheAccent() {
        val next = nextLine(empty, S)
        assertNull(next.time)
        assertEquals("agenda sin permiso", next.title)
        assertEquals(listOf(Span("toca para permitir", Tone.AMBER)), next.sub.lead)
        assertEquals(NextKind.NO_PERMISSION, next.kind)
        assertFalse(next.live)
        assertEquals(NextAction.REQUEST_PERMISSIONS, next.action)
    }

    @Test fun withPermissionButNoProviderSaysSoAndOffersARetry() {
        val next = nextLine(empty.copy(permissions = Permissions(calendar = true)), S)
        assertEquals("agenda sin respuesta", next.title)
        assertEquals("toca para reintentar", next.sub.text)
        assertEquals(NextKind.SILENT, next.kind)
        assertEquals(NextAction.REFRESH, next.action)
    }

    @Test fun freeDayNeverClaimsMoreThanTheCalendarKnows() {
        val next = nextLine(full.copy(events = emptyList()), S)
        assertNull(next.time)
        assertEquals("nada pendiente", next.title)
        assertEquals("resto del día libre", next.sub.text)
        assertEquals(NextKind.FREE, next.kind)
        assertFalse(next.live)
        // Late, "the rest of the day" says nothing; the calendar answers for 24 hours, not for all of tomorrow.
        val night = nextLine(full.copy(now = full.now.withHour(21).withMinute(0), events = emptyList()), S)
        assertEquals("sin citas en 24 h", night.sub.text)
        assertEquals("resto del día libre", nextLine(full.copy(now = full.now.withHour(20).withMinute(59), events = emptyList()), S).sub.text)
    }

    @Test fun allDayEventIsShownWhenNothingIsTimed() {
        val midnight = full.now.toLocalDate().atStartOfDay(full.now.zone)
        val today = CalendarEvent("Festivo", midnight, midnight.plusDays(1), allDay = true)
        val line = nextLine(full.copy(events = listOf(today)), S)
        assertEquals("hoy", line.time)
        assertEquals("Festivo", line.title)
        assertEquals("todo el día", line.sub.text)
        assertTrue(line.live)
        val tomorrow = today.copy(start = midnight.plusDays(1), end = midnight.plusDays(2), location = "Madrid")
        val next = nextLine(full.copy(events = listOf(tomorrow)), S)
        assertEquals("mañana", next.time)
        assertEquals("todo el día · Madrid", next.sub.text)
    }

    // ---- home: status rows ----

    // ---- $ hoy ----

    @Test fun todayAnswersHowIsMyDayInThreeLines() {
        val today = page(Page.TODAY)
        assertEquals("hoy", today.command)
        // The date rides on the command line.
        assertEquals("vie 11 dic", today.aside)
        assertEquals(listOf("Revisión de sprint", "17:30 en 50 min", "9° despejado · 62 %"), texts(today))
        assertTrue(today.lines[0].strong)
        assertEquals(listOf(Span("17:30 ", Tone.AMBER), Span("en 50 min", Tone.PRIMARY)), today.lines[1].value.lead)
        // The event leads; a status that asks for nothing is secondary text, one that warns keeps its colour.
        assertEquals(listOf(Span("9°", Tone.SOFT)), today.lines[2].value.lead)
        assertEquals(Tone.WARN, page(Page.TODAY, full.copy(battery = Battery(9, false))).lines[2].value.lead.single().tone)
        assertEquals(Span("+80 %", Tone.AMBER), page(Page.TODAY, full.copy(battery = Battery(80, true))).lines[2].value.tail.last())
        // The place shows when the line has room for it, and is the part that may end in an ellipsis.
        val roomy = page(Page.TODAY, chars = 24).lines[1].value
        assertEquals("17:30 en 50 min · Meet", roomy.text)
        assertEquals(Span(" · Meet", Tone.DIM), roomy.flex)
    }

    @Test fun aPlaceThatWouldBeCutToNothingIsLeftOut() {
        assertEquals("17:30 en 50 min", page(Page.TODAY, chars = 18).lines[1].value.text)
        val line = FitLine(listOf(Span("0123456789", Tone.PRIMARY)), Span(" · Sala Picasso", Tone.DIM))
        assertEquals(line, line.fitted(25))
        assertEquals(line, line.fitted(18))
        assertNull(line.fitted(17).flex)
    }

    @Test fun todayNeverShowsMoreThanThreeLinesAndEveryEmptyStateIsHonest() {
        // The third line names what it is about: under the calendar's two, "sin datos" alone would not.
        assertEquals(listOf("agenda sin permiso", "toca para permitir", "tiempo sin datos"), texts(page(Page.TODAY, empty, null)))
        assertEquals(
            listOf("nada pendiente", "resto del día libre", "9° despejado · 62 %"),
            texts(page(Page.TODAY, full.copy(events = emptyList()))),
        )
        assertEquals(
            listOf("agenda sin respuesta", "toca para reintentar", "9° despejado · 62 %"),
            texts(page(Page.TODAY, full.copy(events = null))),
        )
        for (state in listOf(full, empty, full.copy(events = emptyList()))) {
            val rows = page(Page.TODAY, state).lines.sumOf { it.rows }
            assertTrue(rows <= PAGE_LINES)
        }
    }

    @Test fun anOngoingEventDropsItsStartAndOneTomorrowItsCountdown() {
        val ongoing = full.copy(events = listOf(CalendarEvent("Daily", full.now.minusMinutes(10), full.now.plusMinutes(20))))
        assertEquals("ahora · hasta 17:00", page(Page.TODAY, ongoing).lines[1].value.text)
        val late = full.copy(now = full.now.withHour(22).withMinute(50))
        val event = CalendarEvent("Daily", late.now.plusDays(1).withHour(9).withMinute(0), late.now.plusDays(1).withHour(9).withMinute(15))
        assertEquals("09:00 mañana", page(Page.TODAY, late.copy(events = listOf(event))).lines[1].value.text)
        // With room for it the countdown stays.
        assertEquals("09:00 mañana · en 10 h", page(Page.TODAY, late.copy(events = listOf(event)), chars = 24).lines[1].value.text)
    }

    @Test fun aLongTitleTakesTwoLinesAndTheStatusMakesRoomUnlessItIsUrgent() {
        val long = CalendarEvent("Reunión trimestral de planificación", full.now.plusMinutes(20), full.now.plusMinutes(80))
        val calm = page(Page.TODAY, full.copy(events = listOf(long)))
        assertEquals(2, calm.lines[0].rows)
        assertEquals(listOf("Reunión trimestral de planificación", "17:00 en 20 min"), texts(calm))
        val urgent = page(Page.TODAY, full.copy(events = listOf(long), battery = Battery(9, false)))
        assertEquals(1, urgent.lines[0].rows)
        assertEquals("bat 9 % · baja", urgent.lines[2].value.text)
    }

    @Test fun theStatusLineIsTheSkyAndTheBatteryUnlessSomethingNeedsTheOwner() {
        fun status(state: dev.caio.watchlauncher.core.LauncherState, condition: String? = "despejado") = statusLine(state, condition, S, CHARS)
        assertEquals("9° despejado · 62 %", status(full).line.text)
        assertFalse(status(full).urgent)
        // Too long: the battery goes first, it has its own page.
        val cold = full.copy(weather = full.weather?.copy(temperatureC = -12.4), battery = Battery(100, false))
        assertEquals("−12° nubes y claros", status(cold, "nubes y claros").line.text)
        assertEquals("9°", status(full.copy(battery = null), null).line.text)
        assertEquals("bat 62 %", status(full.copy(weather = null)).line.text)
        assertEquals(listOf(Span("tiempo sin datos", Tone.FAINT)), status(empty, null).line.lead)
        // Charging is not urgent, and it is never told by the accent alone: the level carries a sign.
        assertEquals("9° despejado · +62 %", status(full.copy(battery = Battery(62, true))).line.text)
        assertEquals(Span("+62 %", Tone.AMBER), status(full.copy(battery = Battery(62, true))).line.tail.last())
        // "9° despejado · +100 %" is one character too long: the battery goes, as it would uncharged.
        assertEquals("9° despejado", status(full.copy(battery = Battery(100, true))).line.text)
        assertEquals("bat 62 % cargando", status(full.copy(weather = null, battery = Battery(62, true))).line.text)

        val open = status(full.copy(tech = full.tech.copy(rootLock = RootLock.OPEN), battery = Battery(9, false)))
        assertEquals(listOf(Span("root abierto", Tone.WARN)), open.line.lead)
        assertTrue(open.urgent)
        assertEquals(listOf(Span("bat 9 % · baja", Tone.WARN)), status(full.copy(battery = Battery(9, false))).line.lead)
        assertFalse(status(full.copy(battery = Battery(9, true))).urgent)
        val waiting = status(SampleData.claude(MascotMood.WAITING))
        assertEquals("claude te espera", waiting.line.text)
        assertTrue(waiting.urgent)
        assertEquals("claude pide permiso", status(SampleData.claude(MascotMood.ASKING)).line.text)
        assertFalse(status(SampleData.claude(MascotMood.WORKING)).urgent)
        // A root shell nobody could ask about is told on its own page, not here.
        assertFalse(status(full.copy(tech = full.tech.copy(rootLock = null))).urgent)
    }

    @Test fun aPermissionRequestGoesBeforeWhatWillStillBeThereLater() {
        fun status(state: dev.caio.watchlauncher.core.LauncherState) = statusLine(state, "despejado", S, CHARS)
        val asking = SampleData.claude(MascotMood.ASKING)
        val waiting = SampleData.claude(MascotMood.WAITING)
        val open = full.tech.copy(rootLock = RootLock.OPEN)
        // The request runs out; the open shell and the low battery do not.
        assertEquals("claude pide permiso", status(asking.copy(battery = Battery(9, false))).line.text)
        assertEquals("claude pide permiso", status(asking.copy(tech = open)).line.text)
        assertTrue(status(asking.copy(tech = open, battery = Battery(9, false))).urgent)
        // A session that merely waits does not jump that queue.
        assertEquals("root abierto", status(waiting.copy(tech = open)).line.text)
        assertEquals("bat 9 % · baja", status(waiting.copy(battery = Battery(9, false))).line.text)
    }

    @Test fun aMacOutOfReachIsSaidInWordsOnTheFirstPage() {
        val lost = statusLine(SampleData.claude(MascotMood.UNREACHABLE), "despejado", S, CHARS)
        assertEquals(listOf(Span("claude sin conexión", Tone.WARN)), lost.line.lead)
        // It asks for nothing now: a long title may still take its line.
        assertFalse(lost.urgent)
        assertEquals("claude sin conexión", texts(page(Page.TODAY, SampleData.claude(MascotMood.UNREACHABLE)))[2])
        // Working and done stay with the mascot.
        assertEquals("9° despejado · 62 %", statusLine(SampleData.claude(MascotMood.WORKING), "despejado", S, CHARS).line.text)
        assertEquals("9° despejado · 62 %", statusLine(SampleData.claude(MascotMood.DONE), "despejado", S, CHARS).line.text)
    }

    @Test fun theLineAPageIsAboutIsSetLargerWhenItFitsAndHasNews() {
        assertTrue(page(Page.TODAY).lines[0].focal)
        assertTrue(page(Page.WEATHER).lines[0].focal)
        assertFalse(page(Page.TODAY).lines[1].focal)
        // 19 characters fit the line at the reading size only: it stays there, whole.
        val nineteen = CalendarEvent("Revisión del sprint", full.now.plusMinutes(20), full.now.plusMinutes(80))
        val snug = page(Page.TODAY, full.copy(events = listOf(nineteen))).lines[0]
        assertFalse(snug.focal)
        assertEquals(1, snug.rows)
        // One that wraps is the news of the page on two lines.
        val long = CalendarEvent("Reunión trimestral de planificación", full.now.plusMinutes(20), full.now.plusMinutes(80))
        assertTrue(page(Page.TODAY, full.copy(events = listOf(long))).lines[0].focal)
        assertTrue(page(Page.TODAY, full.copy(events = emptyList())).lines[0].focal)
        // An empty state is not news: its remedy, in the accent, is what leads.
        assertFalse(page(Page.TODAY, empty, null).lines[0].focal)
        assertFalse(page(Page.TODAY, full.copy(events = null)).lines[0].focal)
        assertFalse(page(Page.WEATHER, empty, null).lines[0].focal)
        assertFalse(page(Page.WEATHER, full, "nubes y claros con viento").lines[0].focal)
        assertTrue(FOCAL_SIZE >= 28f && FOCAL_SIZE > TEXT_SIZE)
    }

    @Test fun everyLineThatAsksForATapIsInTheAccent() {
        assertEquals(Tone.AMBER, nextLine(empty, S).sub.lead.single().tone)
        assertEquals(Tone.AMBER, nextLine(full.copy(events = null), S).sub.lead.single().tone)
        assertEquals(Span("toca para reintentar", Tone.AMBER), page(Page.WEATHER, empty, null).lines[1].value.lead.single())
        assertEquals(Span("toca para reintentar", Tone.AMBER), claudePage(empty, S).detail)
    }

    // ---- $ tiempo ----

    @Test fun weatherPageShowsNowTheRangeAndWhatIsComing() {
        val weather = page(Page.WEATHER)
        assertEquals("tiempo", weather.command)
        assertEquals("2/6", weather.aside)
        // The sample has rain at 18:00: it takes the last line from the sun.
        assertEquals(listOf("9° despejado", "3° a 14° · 8 km/h", "lluvia a las 18:00"), texts(weather))
        assertEquals(Tone.AMBER, weather.lines[2].value.lead.single().tone)
        val dry = full.copy(weather = full.weather?.let { w -> w.copy(hourly = w.hourly.map { it.copy(precipitationProbability = 5) }) })
        assertEquals(listOf("9° despejado", "3° a 14° · 8 km/h", "ocaso 17:48"), texts(page(Page.WEATHER, dry)))
        // Tomorrow's sunrise is written like today's: no sign nobody explains.
        assertEquals("alba 08:28", page(Page.WEATHER, dry.copy(now = dry.now.withHour(22))).lines[2].value.text)
        assertEquals("alba 08:28", page(Page.WEATHER, dry.copy(now = dry.now.withHour(6))).lines[2].value.text)
    }

    @Test fun theSunsetTakesTheAccentOnlyWhenItIsClose() {
        val dry = full.copy(weather = full.weather?.let { w -> w.copy(hourly = w.hourly.map { it.copy(precipitationProbability = 5) }) })
        fun sun(hour: Int, minute: Int) = page(Page.WEATHER, dry.copy(now = dry.now.withHour(hour).withMinute(minute))).lines[2].value.lead.single()
        // Sunset is at 17:48.
        assertEquals(Span("ocaso 17:48", Tone.SOFT), sun(16, 40))
        assertEquals(Span("ocaso 17:48", Tone.SOFT), sun(16, 48))
        assertEquals(Span("ocaso 17:48", Tone.AMBER), sun(16, 49))
        assertEquals(Span("alba 08:28", Tone.SOFT), sun(22, 50))
    }

    @Test fun weatherPageDropsTheWindBeforeCuttingTheRangeAndNeverInventsATemperature() {
        val cold = full.copy(weather = full.weather?.copy(temperatureC = -12.4, minC = -14.0, maxC = -3.0, windKmh = 138.0))
        assertEquals("−14° a −3°", page(Page.WEATHER, cold, chars = 18).lines[1].value.text)
        assertEquals("−14° a −3° · 138 km/h", page(Page.WEATHER, cold, chars = 21).lines[1].value.text)
        assertEquals("9°", page(Page.WEATHER, full, condition = null).lines[0].value.text)
        assertEquals(listOf("sin datos", "toca para reintentar"), texts(page(Page.WEATHER, empty, null)))
        // The sun does not need the network.
        assertEquals(listOf("sin datos", "toca para reintentar", "ocaso 17:48"), texts(page(Page.WEATHER, full.copy(weather = null), null)))
        assertFalse(texts(page(Page.WEATHER, empty, null)).any { '°' in it })
    }

    // ---- $ estado ----

    @Test fun statusPageHasOneKeyPerLine() {
        val status = page(Page.STATUS)
        assertEquals("estado", status.command)
        assertEquals(6, status.labelChars)
        assertEquals(listOf("bat   62 %", "pasos 4.812", "luz   1 h 8 min"), texts(status))
        assertEquals(listOf("bat   sin datos", "pasos sin permiso"), texts(page(Page.STATUS, empty)))
    }

    @Test fun batteryValue() {
        assertEquals(listOf(Span("sin datos", Tone.FAINT)), batteryValue(empty, S).lead)
        val charging = full.copy(battery = Battery(100, true))
        assertEquals(listOf(Span("100 % cargando", Tone.AMBER)), batteryValue(charging, S).lead)
        // Where the word does not fit a shorter one does: the accent is never left to say it alone.
        assertEquals(listOf(Span("100 % carga", Tone.AMBER)), batteryValue(charging, S, chars = 11).lead)
        assertEquals("bat   100 % carga", texts(page(Page.STATUS, charging, chars = 17))[0])
        assertEquals("bat   100 % cargando", texts(page(Page.STATUS, charging))[0])
        // A short word is no reason to shrink the table.
        assertFalse(page(Page.STATUS, charging, chars = 17, baseChars = 20).compact)
        assertEquals(listOf(Span("20 % · baja", Tone.WARN)), batteryValue(full.copy(battery = Battery(20, false)), S).lead)
        assertEquals(listOf(Span("21 %", Tone.PRIMARY)), batteryValue(full.copy(battery = Battery(21, false)), S).lead)
    }

    @Test fun stepsValueShowsTheCountOrWhyThereIsNone() {
        assertEquals(listOf(Span("4.812", Tone.PRIMARY)), stepsValue(full, S).lead)
        assertEquals(listOf(Span("sin datos", Tone.FAINT)), stepsValue(full.copy(steps = null), S).lead)
        // Without the permission it is in the accent: the page's tap asks for it.
        assertEquals(listOf(Span("sin permiso", Tone.AMBER)), stepsValue(empty, S).lead)
    }

    @Test fun lightFollowsTheSun() {
        val daylight = Daylight(LocalTime.of(8, 28), LocalTime.of(17, 48))
        assertEquals("1 h 8 min", lightValue(LocalTime.of(16, 40), daylight, S)?.text)
        assertEquals("48 min", lightValue(LocalTime.of(17, 0), daylight, S)?.text)
        assertEquals("alba 08:28", lightValue(LocalTime.of(6, 10), daylight, S)?.text)
        // After sunset the row says when the light comes back, exactly as before dawn.
        assertEquals(listOf(Span("alba 08:28", Tone.SOFT)), lightValue(LocalTime.of(22, 50), daylight, S)?.lead)
        assertNull(lightValue(LocalTime.of(12, 0), null, S))
    }

    @Test fun aLengthOfTimeAlwaysCarriesItsUnits() {
        assertEquals("0 min", span(-5))
        assertEquals("50 min", span(50))
        assertEquals("2 h", span(120))
        assertEquals("1 h 8 min", span(68))
    }

    // ---- $ red ----

    @Test fun netPageShowsBothAddressesAndAlwaysAnswersAboutRoot() {
        val net = page(Page.NET)
        assertEquals("red", net.command)
        assertEquals(listOf("wifi 192.168.1.42", "vpn  100.84.12.7", "root cerrado"), texts(net))
        assertEquals(Tone.OK, net.lines[2].value.lead.single().tone)
        val open = page(Page.NET, full.copy(tech = full.tech.copy(rootLock = RootLock.OPEN)))
        assertEquals(Span("abierto", Tone.WARN), open.lines[2].value.lead.single())
    }

    @Test fun netPageIsHonestAboutWhatIsMissing() {
        // Nothing answered and Tailscale is not installed: no line pretends to know about a tunnel.
        assertEquals(listOf("wifi sin red", "root sin respuesta"), texts(page(Page.NET, empty)))
        // Installed and without an address, it is down, and that is a warning.
        val down = page(Page.NET, full.copy(tech = full.tech.copy(tailscaleIp = null)))
        assertEquals("vpn  caída", texts(down)[1])
        assertEquals(Tone.WARN, down.lines[1].value.lead.single().tone)
    }

    @Test fun anAddressIsNeverCutItsKeyGoesInstead() {
        val long = full.copy(tech = TechState(wlanIp = "192.168.100.148", tailscaleIp = "100.84.12.7", rootLock = RootLock.LOCKED))
        assertEquals("wifi 192.168.100.148", texts(page(Page.NET, long))[0])
        // At a bigger type a line holds 17 characters: the whole table is set at the base size, keys and all.
        val table = page(Page.NET, long, chars = 17, baseChars = 20)
        assertTrue(table.compact)
        assertEquals(listOf("wifi 192.168.100.148", "vpn  100.84.12.7", "root cerrado"), texts(table))
        // A table that fits keeps the bigger type.
        assertFalse(page(Page.NET, full, chars = 17, baseChars = 20).compact)
        // Only an address too long even for the base size loses its key; it is still never cut.
        val v6 = long.copy(tech = long.tech.copy(wlanIp = "fe80::1ff:fe23:4567:890a"))
        assertEquals(listOf("fe80::1ff:fe23:4567:890a", "vpn  100.84.12.7", "root cerrado"), texts(page(Page.NET, v6, chars = 17, baseChars = 20)))
    }

    // ---- $ claude ----

    @Test fun claudePageShowsTheMostUrgentSession() {
        val waiting = claudePage(SampleData.claude(MascotMood.WAITING), S)
        assertEquals(Span("te espera", Tone.AMBER), waiting.status)
        assertEquals(Span("launcher del reloj", Tone.PRIMARY), waiting.detail)
        assertEquals("¿Sigo con el tema nuevo? · +1 más", waiting.extra?.text)
        assertEquals(Tone.OK, claudePage(SampleData.claude(MascotMood.WORKING), S).status.tone)
        assertEquals(Span("en reposo", Tone.SOFT), claudePage(SampleData.claude(MascotMood.IDLE), S).status)
        // A turn that has just ended says so while the mascot celebrates.
        assertEquals(Span("ha terminado", Tone.OK), claudePage(SampleData.claude(MascotMood.DONE), S).status)
        // What today's companion sends: a title and a status. Nothing is added to it.
        val today = claudePage(full, S)
        assertEquals("launcher", today.detail?.text)
        assertNull(today.extra)
    }

    @Test fun claudeExtraLineLeadsWithWhatItRunsAndAlwaysCountsTheOtherSessions() {
        val working = SampleData.claude(MascotMood.WORKING)
        // While it works, what it is running leads; the older message follows and is what gives way.
        val whole = claudePage(working, S).extra!!
        assertEquals("Edit · Ajusto el tema Terminal. · +1 más", whole.text)
        assertEquals(listOf(Span("Edit", Tone.SOFT)), whole.lead)
        assertEquals(Span(" · Ajusto el tema Terminal.", Tone.DIM), whole.flex)
        // On the watch's line the message is cut, or left out when next to nothing of it would show; the count stays.
        assertEquals("Edit · +1 más", claudePage(working, S, CHARS).extra?.text)
        val asking = claudePage(SampleData.claude(MascotMood.ASKING), S, CHARS).extra!!
        assertEquals(listOf(Span("Bash", Tone.SOFT)), asking.lead)
        assertEquals(listOf(Span(" · +1 más", Tone.DIM)), asking.tail)
        // A message cut next to the count ends on a letter, with no hole before the count.
        assertEquals("¿Sigo con… · +1 más", claudePage(SampleData.claude(MascotMood.WAITING), S, CHARS).extra?.text)
        assertEquals("Listo: tres opcione…", claudePage(SampleData.claude(MascotMood.IDLE), S, CHARS).extra?.text)
        // At rest there is nothing running to tell: the last message leads.
        assertEquals("Listo: tres opciones de ruta.", claudePage(SampleData.claude(MascotMood.IDLE), S).extra?.text)
        val plain = working.claudeState.sessions.map { it.copy(lastMessage = null, activity = null) }
        assertEquals("+1 más", claudePage(working.copy(claudeState = ClaudeState(ClaudeLink.ONLINE, plain), claude = plain.first()), S).extra?.text)
        val alone = working.copy(claudeState = ClaudeState(ClaudeLink.ONLINE, plain.take(1)), claude = plain.first())
        assertNull(claudePage(alone, S).extra)
    }

    @Test fun claudePageSaysWhyThereIsNoSessionAndWhatToDo() {
        fun none(link: ClaudeLink) = claudePage(full.copy(claude = null, claudeState = ClaudeState(link)), S)
        assertEquals(Span("sin sesión", Tone.FAINT), none(ClaudeLink.SILENT).status)
        assertEquals(Span("abre claude en el mac", Tone.DIM), none(ClaudeLink.SILENT).detail)
        // A missing companion is not a quiet day.
        assertEquals(Span("no instalado", Tone.FAINT), none(ClaudeLink.NOT_INSTALLED).status)
        assertEquals("falta la app claudewatch", none(ClaudeLink.NOT_INSTALLED).detail?.text)
        assertEquals(Span("sin permiso", Tone.FAINT), none(ClaudeLink.DENIED).status)
        assertEquals("para leer claudewatch", none(ClaudeLink.DENIED).detail?.text)
        // Only what a tap can mend is in the accent.
        assertEquals(Span("sin datos", Tone.FAINT), none(ClaudeLink.UNKNOWN).status)
        assertEquals(Span("toca para reintentar", Tone.AMBER), none(ClaudeLink.UNKNOWN).detail)
        assertEquals(Tone.DIM, none(ClaudeLink.DENIED).detail?.tone)
        assertEquals(Tone.DIM, none(ClaudeLink.NOT_INSTALLED).detail?.tone)
        val unreachable = none(ClaudeLink.UNREACHABLE)
        assertEquals(Span("sin conexión", Tone.WARN), unreachable.status)
        assertEquals("el mac no responde", unreachable.detail?.text)
        for (link in ClaudeLink.entries) assertNull(none(link).extra)
        // Every status fits beside the mascot at the focal size, at any type scale.
        for (link in ClaudeLink.entries) assertTrue(none(link).status.text.length <= 12)
    }

    // ---- the mascot ----

    @Test fun ticSleepsOnlyWhenThatIsKnownOrItIsNight() {
        fun pose(link: ClaudeLink, hour: Int = 16) = ticPose(full.copy(now = full.now.withHour(hour), claude = null, claudeState = ClaudeState(link)))
        assertEquals(MascotPose.SLEEPING, pose(ClaudeLink.SILENT))
        // Never read, not installed, not allowed: by day he stands around, he is not asleep.
        assertEquals(MascotPose.IDLE, pose(ClaudeLink.UNKNOWN))
        assertEquals(MascotPose.IDLE, pose(ClaudeLink.NOT_INSTALLED))
        assertEquals(MascotPose.IDLE, pose(ClaudeLink.DENIED))
        assertEquals(MascotPose.IDLE, ticPose(empty))
        assertEquals(MascotPose.SLEEPING, pose(ClaudeLink.UNKNOWN, hour = 23))
        assertEquals(MascotPose.UNPLUGGED, pose(ClaudeLink.UNREACHABLE))
        // With sessions he does what :core says.
        assertEquals(MascotPose.TYPING, ticPose(SampleData.claude(MascotMood.WORKING)))
        assertEquals(MascotPose.ASKING, ticPose(SampleData.claude(MascotMood.ASKING)))
        assertEquals(MascotPose.SLEEPING, ticPose(SampleData.claude(MascotMood.IDLE).let { it.copy(now = it.now.withHour(23)) }))
    }

    @Test fun asleepEveryFrameHasAZ() {
        val drawn = (0 until 200).map { ticFrame(MascotPose.SLEEPING, it) }.toSet()
        assertTrue(drawn.all { it in 0 until mascotPeriod(MascotPose.SLEEPING) })
        // The accent only draws the z's in that pose: every frame he is shown in has some.
        for (f in drawn) assertTrue("frame $f", mascotFrame(MascotPose.SLEEPING, f).rows.any { 'A' in it })
        assertEquals(ticFrame(MascotPose.SLEEPING, 0), ticFrame(MascotPose.SLEEPING, 24))
        assertEquals(ticFrame(MascotPose.SLEEPING, -1), ticFrame(MascotPose.SLEEPING, 23))
        // Every other pose runs on the clock as it is.
        for (pose in MascotPose.entries - MascotPose.SLEEPING) assertEquals(37, ticFrame(pose, 37))
    }

    @Test fun ticIsSpokenAsWhatClaudeIsDoing() {
        assertEquals("claude: trabajando", ticDescription(SampleData.claude(MascotMood.WORKING), S))
        assertEquals("claude: pide permiso", ticDescription(SampleData.claude(MascotMood.ASKING), S))
        assertEquals("claude: sin sesión", ticDescription(SampleData.claude(MascotMood.NONE), S))
        assertEquals("claude: sin conexión", ticDescription(SampleData.claude(MascotMood.UNREACHABLE), S))
    }

    // ---- what a tap on a page does ----

    @Test fun aTapMendsWhatThePageIsMissing() {
        assertEquals(PageAction.RequestPermissions, pageAction(Page.TODAY, empty, S))
        assertEquals(PageAction.Refresh, pageAction(Page.TODAY, full.copy(events = null), S))
        assertEquals(PageAction.Refresh, pageAction(Page.WEATHER, empty, S))
        assertEquals(PageAction.RequestPermissions, pageAction(Page.STATUS, empty, S))
        assertEquals(PageAction.Refresh, pageAction(Page.STATUS, full, S))
    }

    @Test fun aTapOpensTheAppThePageIsAboutWhenTheWatchHasOne() {
        // The sample has Tailscale and none of the others: nothing is guessed.
        assertEquals(PageAction.Refresh, pageAction(Page.TODAY, full, S))
        assertEquals(PageAction.Refresh, pageAction(Page.WEATHER, full, S))
        assertEquals(PageAction.Refresh, pageAction(Page.CLAUDE, full, S))
        assertEquals(PageAction.Launch(SampleData.apps.last()), pageAction(Page.NET, full, S))
        val calendar = app("Calendario", "com.google.android.calendar")
        val weather = app("Tiempo", "com.google.android.wearable.weather")
        val companion = app("Claude", "dev.caio.claudewatch")
        val rich = full.copy(apps = listOf(calendar, weather, companion))
        assertEquals(PageAction.Launch(calendar), pageAction(Page.TODAY, rich, S))
        assertEquals(PageAction.Launch(weather), pageAction(Page.WEATHER, rich, S))
        assertEquals(PageAction.Launch(companion), pageAction(Page.CLAUDE, rich, S))
        assertEquals(PageAction.Refresh, pageAction(Page.NET, rich, S))
        // "toca para reintentar" reads again even with the companion on the watch.
        assertEquals(PageAction.Refresh, pageAction(Page.CLAUDE, rich.copy(claude = null, claudeState = ClaudeState(ClaudeLink.UNKNOWN)), S))
        assertEquals(PageAction.Launch(companion), pageAction(Page.CLAUDE, rich.copy(claude = null, claudeState = ClaudeState(ClaudeLink.SILENT)), S))
    }

    // ---- commands ----

    @Test fun commandsAreLowercaseAlphabeticalAndTheStyleSwitcherIsTheLastEntry() {
        assertEquals(listOf("ajustes", "alarma", "cronómetro", "mapas", "tailscale", "estilos"), commands.map { it.name })
        assertNull(commands.last().app)
        assertEquals(STYLES_INITIAL, commands.last().initial)
        assertEquals(commands.size, commands.map { it.key }.toSet().size)
    }

    @Test fun switcherIsThereEvenWithoutApps() {
        assertEquals(listOf("estilos"), buildCommands(emptyList(), S).map { it.name })
    }

    @Test fun initialsIgnoreAccentsAndGroupNonLetters() {
        assertEquals('a', initialOf("Álbum"))
        assertEquals('n', initialOf("ñu"))
        assertEquals('#', initialOf("1Password"))
        assertEquals('#', initialOf("¡!"))
        assertEquals('p', initialOf(" (Play Store)"))
        val list = buildCommands(listOf(app("Zeta"), app("Óptica"), app("2048"), app("oca")), S)
        assertEquals(listOf("2048", "oca", "óptica", "zeta", "estilos"), list.map { it.name })
        assertEquals(listOf('#', 'o', 'o', 'z', '~'), list.map { it.initial })
    }

    // ---- navigation ----

    @Test fun theBezelWalksThePagesThenTheApps() {
        var nav = Nav()
        assertEquals(nav, nav.detent(-1, fast = false, commands))
        for (index in 1..lastPage) {
            nav = nav.detent(1, fast = false, commands)
            assertEquals(Nav(Screen.DAY, index), nav)
            assertEquals(index, nav.position)
        }
        nav = nav.detent(1, fast = false, commands)
        assertEquals(Nav.Apps, nav)
        assertEquals(Screen.APPS, nav.screen)
        assertEquals(0, nav.selected)
        assertEquals(POSITIONS - 1, nav.position)
        // And back the same way: the first app, then the last page.
        assertEquals(Nav(Screen.DAY, lastPage), nav.detent(-1, fast = false, commands))
    }

    @Test fun aFastSpinStillTurnsOnePageAtATime() {
        assertEquals(Nav(Screen.DAY, 1), Nav().detent(1, fast = true, commands))
        assertEquals(Nav(Screen.DAY, 0), Nav(Screen.DAY, 1).detent(-3, fast = true, commands))
    }

    @Test fun slowDetentsMoveOneLineAndStopAtTheEnd() {
        var nav = Nav.Apps
        repeat(3) { nav = nav.detent(1, fast = false, commands) }
        assertEquals(3, nav.selected)
        repeat(10) { nav = nav.detent(1, fast = false, commands) }
        assertEquals(commands.lastIndex, nav.selected)
    }

    @Test fun fastDetentsJumpByInitialAndNeverLeaveTheList() {
        // a(justes, alarma) c(ronómetro) m(apas) t(ailscale) ~(estilos)
        var nav = Nav.Apps.detent(1, fast = true, commands)
        assertEquals("cronómetro", commands[nav.selected].name)
        nav = nav.detent(1, fast = true, commands)
        assertEquals("mapas", commands[nav.selected].name)
        nav = nav.detent(-1, fast = true, commands)
        assertEquals("cronómetro", commands[nav.selected].name)
        nav = nav.detent(-1, fast = true, commands)
        assertEquals("ajustes", commands[nav.selected].name)
        assertEquals(nav, nav.detent(-1, fast = true, commands))
        // From the second "a" a fast spin back lands on the first.
        assertEquals(0, Nav.Apps.copy(selected = 1).detent(-1, fast = true, commands).selected)
        val end = Nav.Apps.copy(selected = commands.lastIndex)
        assertEquals(end, end.detent(1, fast = true, commands))
    }

    @Test fun backAndReconcile() {
        assertEquals(Nav(), Nav.Apps.copy(selected = 3).back())
        assertEquals(Nav(), Nav(Screen.DAY, 3).back())
        assertEquals(2, Nav.Apps.copy(selected = 9).reconcile(commands.take(3)).selected)
        assertEquals(Nav(), Nav.Apps.reconcile(emptyList()))
        assertEquals(Nav(Screen.DAY, 2), Nav(Screen.DAY, 2).reconcile(emptyList()))
        assertEquals(Nav(Screen.DAY, lastPage), Nav(Screen.DAY, 40).reconcile(commands))
    }

    @Test fun selectIgnoresRowsThatDoNotExist() {
        assertEquals(2, Nav.Apps.select(2, commands).selected)
        assertEquals(Nav.Apps, Nav.Apps.select(99, commands))
        assertEquals(Nav(), Nav().select(2, commands))
    }

    @Test fun theAppsPromptSaysHowManyThereAreAndNeverLooksLikeAPageNumber() {
        // Five apps and the style switcher, which is a command and not an app.
        assertEquals("5 apps", appsAside(commands, loading = false, S))
        assertEquals("1 app", appsAside(buildCommands(listOf(app("Mapas")), S), loading = false, S))
        assertEquals("…", appsAside(buildCommands(emptyList(), S), loading = true, S))
        assertFalse('/' in appsAside(commands, loading = false, S))
    }

    @Test fun theEndOfTheListIsNeverCut() {
        assertEquals("fin · 5 apps", endLine(commands, S, 16))
        val many = buildCommands((1..1234).map { app("App $it", "pkg.app$it") }, S)
        assertEquals("fin · 1234 apps", endLine(many, S, 16))
        assertEquals("fin · 1234 apps", endLine(many, S, 15))
        // Where even that does not fit it says less, whole.
        assertEquals("fin", endLine(many, S, 14))
        assertEquals("fin", endLine(commands, S, 3))
    }

    @Test fun thirtyAppsStayOrderedAndReachable() {
        val many = buildCommands(('a'..'z').flatMap { c -> listOf(app("${c}uno"), app("${c}dos")) }, S)
        assertEquals(53, many.size)
        var nav = Nav.Apps
        var clicks = 0
        while (nav.selected < many.lastIndex && clicks < 100) {
            nav = nav.detent(1, fast = true, many)
            clicks++
        }
        // One fast click per initial: the whole list in 26 clicks, not 52.
        assertEquals(26, clicks)
        assertEquals("estilos", many[nav.selected].name)
    }

    @Test fun spinIsFastOnlyForQuickDetentsInTheSameDirection() {
        val spin = SpinDetector(fastGapMillis = 80)
        assertFalse(spin.isFast(1, 1_000))
        assertTrue(spin.isFast(1, 1_050))
        assertTrue(spin.isFast(1, 1_130))
        assertFalse(spin.isFast(-1, 1_150))
        assertFalse(spin.isFast(-1, 1_400))
    }

    @Test fun aSpinThatIsResetStartsANewBurst() {
        val spin = SpinDetector(fastGapMillis = 80)
        assertFalse(spin.isFast(1, 1_000))
        assertTrue(spin.isFast(1, 1_040))
        // Crossing from the pages into the apps: the next click lands on the first app.
        spin.reset()
        assertFalse(spin.isFast(1, 1_080))
        assertTrue(spin.isFast(1, 1_120))
    }

    @Test fun aSwipeTurnsOnePageButScrollsTheListLineByLine() {
        val gate = SwipeGate()
        gate.begin(Screen.DAY)
        assertEquals(0, gate.take(0))
        assertEquals(1, gate.take(1))
        // The rest of the same swipe turns nothing more, in either direction.
        assertEquals(0, gate.take(1))
        assertEquals(0, gate.take(-1))
        gate.begin(Screen.DAY)
        assertEquals(-1, gate.take(-1))
        gate.begin(Screen.APPS)
        assertEquals(listOf(1, 1, 1, -1), listOf(1, 1, 1, -1).map(gate::take))
    }

    // ---- ring geometry ----

    @Test fun aLongNameTakesTwoLines() {
        assertEquals(1, nameRows("cronómetro", 13))
        assertEquals(1, nameRows("recordatorios", 13))
        assertEquals(2, nameRows("reloj mundial y temporizadores", 13))
    }

    // ---- layout ----

    /** True when the box is inside the round screen, [margin] units clear of its edge. */
    private fun inside(left: Float, top: Float, right: Float, bottom: Float, margin: Float = 4f): Boolean =
        listOf(left to top, right to top, left to bottom, right to bottom).all { (x, y) -> hypot(x - 180f, y - 180f) <= 180f - margin }

    @Test fun everyTextMeetsTheLegibilityFloors() {
        val px = LauncherType.PX_PER_SP
        // Reading text is 14 sp or more, the one thing that matters 18 sp or more.
        assertTrue(TEXT_SIZE / px >= LauncherType.READING_TEXT_SP - 0.2f)
        assertTrue(SELECTED_SIZE / px >= 18f)
        assertTrue(TEXT_SIZE >= 26f)
        // The mascot is never drawn under 3 pixels a cell.
        assertTrue(TIC_CELL >= 3)
    }

    @Test fun linesStackUnderTheClockWithoutOverlapAndInsideTheRoundScreen() {
        for (scale in listOf(1f, 1.15f)) {
            assertTrue(CLOCK_TOP + CLOCK_BOX < RULE_Y)
            assertTrue(RULE_Y < lineTop(0, scale))
            val pitch = linePitch(scale)
            // The type is never taller than the line it sits on.
            assertTrue(TEXT_SIZE * scale <= pitch)
            for (index in 0..PAGE_LINES) {
                val top = lineTop(index, scale)
                val left = leftEdge(top, top + pitch, TEXT_LEFT)
                val right = rightEdge(top, top + pitch, TEXT_RIGHT)
                assertTrue("line $index at scale $scale", inside(left, top, right, top + pitch))
                // The round edge never eats into a line: they all start and end together.
                assertEquals(TEXT_LEFT, left, 0.001f)
                assertEquals(TEXT_RIGHT, right, 0.001f)
            }
            // The output ends over the mascot's lamp (three empty rows top his box).
            assertTrue(lineTop(PAGE_LINES + 1, scale) <= TIC_TOP + 3 * TIC_CELL)
        }
        assertEquals(LINE_PITCH, linePitch(0.85f), 0.001f)
    }

    @Test fun theFootOfThePageIsInsideTheRoundScreen() {
        val side = MASCOT_GRID * TIC_CELL.toFloat()
        assertTrue(inside(TIC_LEFT, TIC_TOP, TIC_LEFT + side, TIC_TOP + side))
        assertTrue(inside(PROMPT_LEFT, PROMPT_TOP, TIC_LEFT, PROMPT_TOP + 30f))
        // On the Claude page he stands at the left; under him there is still a line and the prompt.
        val top = lineTop(1, 1.15f)
        assertTrue(inside(TIC_SIDE_LEFT, top, TIC_SIDE_LEFT + side, top + side))
        assertTrue(top + side + 6f + linePitch(1.15f) <= PROMPT_TOP + 2f)
        assertTrue(inside(PROMPT_LEFT_ALONE, PROMPT_TOP, PROMPT_LEFT_ALONE + 44f, PROMPT_TOP + 30f))
    }

    @Test fun edgesFollowTheRoundScreen() {
        assertEquals(322f, rightEdge(150f, 180f, 322f), 0.001f)
        assertTrue(rightEdge(300f, 330f, 322f) < 270f)
        assertEquals(180f, rightEdge(350f, 370f, 322f), 0.001f)
        // The left edge is the mirror of the right one.
        assertEquals(360f - rightEdge(300f, 330f, 330f), leftEdge(300f, 330f, 30f), 0.001f)
        assertEquals(30f, leftEdge(150f, 180f, 30f), 0.001f)
    }

    @Test fun thePositionArcHasOneMarkPerStopAndStaysOffTheBezelLip() {
        val marks = positionMarks(POSITIONS)
        assertEquals(6, marks.size)
        assertEquals(ARC_CENTER - ARC_SPAN / 2f, marks.first().start, 0.001f)
        assertEquals(ARC_CENTER + ARC_SPAN / 2f, marks.last().let { it.start + it.sweep }, 0.001f)
        for (i in 1 until marks.size) assertEquals(ARC_GAP, marks[i].start - (marks[i - 1].start + marks[i - 1].sweep), 0.001f)
        assertTrue(marks.all { it.sweep > 4f })
        // A 4-unit stroke on this radius ends 8 units from the edge.
        assertTrue(ARC_RADIUS + 2f <= 176f)
        assertTrue(emptyList<ArcSpan>() == positionMarks(0))
    }

    @Test fun inTheAppsTheArcIsAScrollBar() {
        val top = scrollThumb(0, 31)
        val bottom = scrollThumb(30, 31)
        assertEquals(ARC_CENTER - ARC_SPAN / 2f, top.start, 0.001f)
        assertEquals(ARC_CENTER + ARC_SPAN / 2f, bottom.start + bottom.sweep, 0.001f)
        assertTrue(top.sweep >= 8f)
        assertTrue(scrollThumb(15, 31).start > top.start)
        // Three apps and the switcher: a thumb a quarter of the track.
        assertEquals(ARC_SPAN / 4f, scrollThumb(0, 4).sweep, 0.001f)
        assertEquals(ARC_SPAN, scrollThumb(0, 1).sweep, 0.001f)
    }

    @Test fun theListRowsStackAndTheSelectedOneIsAFingerTall() {
        assertEquals(rowTop(0), rowTop(-1) + ROW_HEIGHT, 0.001f)
        assertEquals(rowTop(1), rowTop(0) + SELECTED_ROW_HEIGHT, 0.001f)
        assertTrue(SELECTED_ROW_HEIGHT >= MIN_TOUCH)
        // Under the prompt line, and inside the round screen: the last line by its text, at the biggest type.
        assertTrue(rowTop(-1) >= lineTop(1, 1f) - 0.001f)
        val middle = rowTop(1) + ROW_HEIGHT / 2f
        val half = TEXT_SIZE * 1.15f / 2f
        assertTrue(inside(LIST_TEXT_X, middle - half, rightEdge(rowTop(1), rowTop(1) + ROW_HEIGHT, TEXT_RIGHT), middle + half))
        assertTrue(inside(LIST_BOX_X, rowTop(0), TEXT_RIGHT, rowTop(0) + SELECTED_ROW_HEIGHT))
        // Two lines of the reading size fit the selected box.
        assertTrue(2 * 30f * 1.15f <= SELECTED_ROW_HEIGHT + 2f)
    }

    // ---- touch ----

    @Test fun dayTouchZonesAreTwoBandsAFingerCanHit() {
        assertEquals(Hit.Body, hitTest(10f, Nav()))
        assertEquals(Hit.Body, hitTest(DAY_PROMPT_TOP - 1f, Nav(Screen.DAY, 3)))
        assertEquals(Hit.EnterApps, hitTest(DAY_PROMPT_TOP, Nav()))
        assertEquals(Hit.EnterApps, hitTest(359f, Nav(Screen.DAY, 2)))
        assertTrue(360f - DAY_PROMPT_TOP >= MIN_TOUCH)
        // The band of the prompt holds the prompt and the mascot.
        assertTrue(DAY_PROMPT_TOP <= TIC_TOP)
    }

    @Test fun onTheClaudePageTheLineUnderTheMascotBelongsToThePage() {
        val claude = Nav(Screen.DAY, Page.CLAUDE.ordinal)
        val side = MASCOT_GRID * TIC_CELL.toFloat()
        for (scale in listOf(1f, 1.15f)) {
            val extra = lineTop(1, scale) + side + CLAUDE_EXTRA_GAP
            // A tap on the middle of that line opens the companion, not the list of apps.
            assertEquals(Hit.Body, hitTest(extra + linePitch(scale) / 2f, claude))
        }
        assertEquals(Hit.Body, hitTest(CLAUDE_PROMPT_TOP - 1f, claude))
        assertEquals(Hit.EnterApps, hitTest(CLAUDE_PROMPT_TOP, claude))
        assertEquals(Hit.EnterApps, hitTest(PROMPT_TOP, claude))
        assertTrue(360f - CLAUDE_PROMPT_TOP >= MIN_TOUCH)
        assertEquals(DAY_PROMPT_TOP, promptTop(Page.TODAY.ordinal), 0.001f)
        // The text beside him is clear of his box.
        assertTrue(CLAUDE_TEXT_LEFT >= TIC_SIDE_LEFT + side + 8f)
    }

    @Test fun onlyTheBandOfTheSelectedRowLaunches() {
        val nav = Nav.Apps.copy(selected = 2)
        val top = rowTop(0)
        assertEquals(Hit.Row(0), hitTest(LIST_CENTER, nav))
        assertEquals(Hit.Row(0), hitTest(top, nav))
        assertEquals(Hit.Row(0), hitTest(top + SELECTED_ROW_HEIGHT, nav))
        assertEquals(Hit.Row(-1), hitTest(top - 1f, nav))
        assertEquals(Hit.Row(1), hitTest(top + SELECTED_ROW_HEIGHT + 1f, nav))
        assertEquals(Hit.Row(1), hitTest(359f, nav))
        // The band over the list is as tall as a finger; over it, the clock goes back.
        assertEquals(Hit.Row(-1), hitTest(top - MIN_TOUCH, nav))
        assertEquals(Hit.Prompt, hitTest(top - MIN_TOUCH - 1f, nav))
        assertEquals(Hit.Prompt, hitTest(0f, nav))
        // A finger on the middle of the prompt line goes back; it does not pick the line under it.
        assertEquals(Hit.Prompt, hitTest(lineTop(0, 1f) + linePitch(1f) / 2f, nav))
        assertTrue(top - MIN_TOUCH >= MIN_TOUCH)
        assertTrue(360f - (top + SELECTED_ROW_HEIGHT) >= MIN_TOUCH)
    }

    // ---- ambient, cursor, type ----

    @Test fun ambientFaceNeverStaysPut() {
        val shifts = (0..59).map { ambientShift(it) }
        assertTrue(shifts.all { it.first in -2..2 && it.second in -2..2 })
        assertEquals(25, shifts.toSet().size)
        assertTrue((0..58).all { shifts[it] != shifts[it + 1] })
    }

    @Test fun ambientShowsTheBatteryOnlyWhenItMatters() {
        assertNull(ambientBattery(full, S))
        assertNull(ambientBattery(empty, S))
        assertEquals("100 % cargando", ambientBattery(full.copy(battery = Battery(100, true)), S)?.text)
        assertEquals("9 % · baja", ambientBattery(full.copy(battery = Battery(9, false)), S)?.text)
    }

    @Test fun ambientKeepsTheEventOnTwoLinesAndAddsOnlyWhatMatters() {
        fun lines(state: dev.caio.watchlauncher.core.LauncherState) = ambientLines(state, S).map { it.text }
        assertEquals(listOf("Revisión de sprint", "17:30 en 50 min"), lines(full))
        // Charging does not change the rhythm: the battery is a third line.
        assertEquals(listOf("Revisión de sprint", "17:30 en 50 min", "bat 80 % cargando"), lines(full.copy(battery = Battery(80, true))))
        assertEquals(emptyList<String>(), lines(empty))
        assertEquals(listOf("bat 9 % · baja"), lines(full.copy(events = emptyList(), battery = Battery(9, false))))
        // A session that needs the owner is said in words, in the accent, not by a raised arm alone.
        val waiting = SampleData.claude(MascotMood.WAITING)
        assertEquals(listOf("Revisión de sprint", "17:30 en 50 min", "claude te espera"), lines(waiting))
        assertTrue(ambientLines(waiting, S).last().let { (it.lead + listOfNotNull(it.flex)).all { span -> span.tone == Tone.AMBER } })
        assertEquals("claude pide permiso", lines(SampleData.claude(MascotMood.ASKING)).last())
        assertEquals(listOf("claude te espera"), lines(waiting.copy(events = emptyList())))
        // Working, done and idle stay with the mascot.
        assertEquals(2, lines(SampleData.claude(MascotMood.WORKING)).size)
        // All three at once: the event gives up a line, nothing is dropped.
        assertEquals(
            listOf("17:30 Revisión de sprint", "claude te espera", "bat 9 % · baja"),
            lines(waiting.copy(battery = Battery(9, false))),
        )
        for (state in listOf(full, empty, waiting, waiting.copy(battery = Battery(9, false)))) assertTrue(ambientLines(state, S).size <= AMBIENT_LINES)
    }

    @Test fun theCursorBlinksAboutOnceASecondOnTheMascotClock() {
        assertEquals(listOf(true, true, true, false, false, false, true), (0..6).map(::cursorOn))
        assertTrue(cursorOn(-6))
    }

    @Test fun typeScaleFollowsTheFontScaleWithinTheLayoutLimits() {
        assertEquals(1f, typeScale(1f), 0.0001f)
        assertEquals(1.15f, typeScale(1.3f), 0.0001f)
        // A smaller system font never takes the type under the legibility floor.
        assertEquals(1f, typeScale(0.85f), 0.0001f)
        assertEquals(20, monoCapacity(292f, 14.5f))
        assertEquals(0, monoCapacity(100f, 0f))
    }
}
