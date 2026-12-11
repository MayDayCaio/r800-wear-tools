package dev.caio.watchlauncher.style.terminal

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.ClaudeSession
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.SampleData
import dev.caio.watchlauncher.core.TechState
import java.time.Duration
import java.time.LocalTime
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
    noData = "sin datos", sunset = "ocaso %s", sunrise = "alba %s", sunriseNext = "alba ~%s",
    charging = "cargando", low = "baja", wifi = "wifi", tailscale = "tailscale", noNetwork = "sin red",
    noPermissionShort = "sin permiso", rootOpen = "abierto", rootUnknown = "sin respuesta",
    labelSky = "cielo", labelBattery = "bat", labelSteps = "pasos", labelNet = "red", labelRoot = "root", labelClaude = "claude",
    without = "sin", nor = "ni", agoPrefix = "hace ", yesterday = "ayer",
    up = "activo", down = "caído", styles = "estilos", styleName = "terminal",
    stylesLine = "cambia el aspecto", stylesCurrent = "actual: %s", neverOpened = "sin abrir todavía",
    openedOnce = "abierta 1 vez", openedMany = "abierta %d veces", tunnelDown = "sin IP asignada",
    open = "abrir", change = "cambiar", matches = "%1\$d con %2\$s", end = "fin · %d en total",
)
private val S = STRINGS

private fun text(spans: List<Span>): String = spans.joinToString("") { it.text }

private fun app(label: String, pkg: String = "pkg.${label.lowercase()}", count: Int = 0) =
    AppInfo(label, pkg, "Main", launchCount = count)

class TerminalStyleTest {

    private val full = SampleData.full
    private val empty = SampleData.empty
    private val commands = buildCommands(SampleData.apps, full.tech, S)

    @Test fun keyIsStableBecauseTheChoiceIsPersistedByKey() {
        assertEquals("terminal", TerminalStyle.key)
    }

    // ---- home: next event ----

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

    @Test fun skyRowHasTemperatureConditionAndSunsetInAmber() {
        val spans = skyLine(full, "despejado", S, maxChars = 26)
        assertEquals("9° despejado · ocaso 17:48", text(spans))
        assertEquals(Tone.AMBER, spans.last().tone)
    }

    @Test fun skyRowDropsTheSunWhenItDoesNotFit() {
        assertEquals("9° nubes y claros", text(skyLine(full, "nubes y claros", S, maxChars = 26)))
        assertEquals("9° despejado", text(skyLine(full, "despejado", S, maxChars = 20)))
    }

    @Test fun skyRowWithoutWeatherNeverInventsATemperature() {
        val spans = skyLine(full.copy(weather = null), null, S, maxChars = 26)
        assertEquals("sin datos · ocaso 17:48", text(spans))
        assertEquals(Tone.FAINT, spans.first().tone)
        assertEquals("sin datos", text(skyLine(empty, null, S, maxChars = 26)))
    }

    @Test fun skyRowFollowsTheSun() {
        val day = Daylight(LocalTime.of(8, 28), LocalTime.of(17, 48))
        val early = full.copy(now = full.now.withHour(6), daylight = day)
        assertEquals("9° · alba 08:28", text(skyLine(early, null, S, maxChars = 26)))
        // After sunset the next dawn is tomorrow's: today's time, marked as approximate.
        val late = full.copy(now = full.now.withHour(22), daylight = day)
        val spans = skyLine(late, "despejado", S, maxChars = 26)
        assertEquals("9° despejado · alba ~08:28", text(spans))
        assertEquals(Tone.DIM, spans.last().tone)
    }

    @Test fun batteryRow() {
        assertEquals("62 %", text(batteryLine(full, S)))
        assertEquals("62 % · cargando", text(batteryLine(full.copy(battery = Battery(62, true)), S)))
        val low = batteryLine(full.copy(battery = Battery(20, false)), S)
        assertEquals("20 % · baja", text(low))
        assertEquals(Tone.WARN, low.first().tone)
        assertEquals("21 %", text(batteryLine(full.copy(battery = Battery(21, false)), S)))
        val none = batteryLine(empty, S)
        assertEquals("sin datos", text(none))
        assertEquals(Tone.FAINT, none.single().tone)
    }

    @Test fun stepsRowShowsTheCountOrWhyThereIsNone() {
        assertEquals(listOf(Span("4.812", Tone.PRIMARY)), stepsLine(full, S))
        assertEquals(listOf(Span("sin datos", Tone.FAINT)), stepsLine(full.copy(steps = null), S))
        // Without the permission it asks for it, in the accent...
        val denied = full.copy(steps = null, permissions = Permissions(calendar = true, activity = false))
        assertEquals(listOf(Span("toca para permitir", Tone.AMBER)), stepsLine(denied, S))
        // ...unless the calendar block is already asking for the same tap.
        assertEquals(listOf(Span("sin permiso", Tone.FAINT)), stepsLine(empty, S))
    }

    @Test fun netRowPrefersWifiThenTailscaleAndNeverCutsTheAddress() {
        val wifi = netLine(full, S)
        assertEquals("wifi · 192.168.1.42", wifi.text)
        assertEquals("wifi", wifi.flex?.text)
        assertEquals("192.168.1.42", wifi.tail.last().text)
        assertEquals("tailscale · 100.84.12.7", netLine(full.copy(tech = TechState(tailscaleIp = "100.84.12.7")), S).text)
        assertEquals(FitLine(listOf(Span("sin red", Tone.FAINT))), netLine(empty, S))
    }

    @Test fun rootRowExistsOnlyWhenItIsNotLocked() {
        assertNull(rootLine(full, S))
        assertEquals(listOf(Span("abierto", Tone.WARN)), rootLine(full.copy(tech = TechState(rootLock = RootLock.OPEN)), S))
        assertEquals(listOf(Span("sin respuesta", Tone.WARN)), rootLine(empty, S))
    }

    @Test fun claudeRowCutsTheTitleNeverTheAge() {
        val line = claudeLine(full.copy(claude = ClaudeSession("r800-wear-tools", "hace 3 h 12")), S)!!
        assertEquals("r800-wear-tools · 3 h", line.text)
        assertEquals("r800-wear-tools", line.flex?.text)
        assertEquals(listOf(Span(" · ", Tone.DIM), Span("3 h", Tone.PRIMARY)), line.tail)
        assertNull(claudeLine(empty, S))
    }

    @Test fun sessionAgeIsCompact() {
        assertEquals("22 min", compactAge("hace 22 min", S))
        assertEquals("3 h", compactAge("hace 3 h 12", S))
        assertEquals("3 h", compactAge("hace 3 h 12 min", S))
        assertEquals("2 h", compactAge("hace 2 h", S))
        assertEquals("ayer", compactAge("hace 26 h", S))
        assertEquals("3 d", compactAge("hace 80 h 05", S))
        assertEquals("ahora", compactAge("ahora", S))
        assertEquals("en curso", compactAge("en curso", S))
    }

    @Test fun statusBlockShowsOnlyRowsWithSomethingToSay() {
        fun kinds(state: dev.caio.watchlauncher.core.LauncherState, max: Int = HOME_MAX_ROWS) =
            statusRows(state, "despejado", S, 26, max).map { it.kind }
        // Root locked is the normal state and says nothing.
        assertEquals(listOf(RowKind.SKY, RowKind.BATTERY, RowKind.STEPS, RowKind.NET, RowKind.CLAUDE), kinds(full))
        assertEquals(listOf(RowKind.SKY, RowKind.BATTERY, RowKind.STEPS, RowKind.NET), kinds(full.copy(claude = null)))
        val open = full.copy(tech = full.tech.copy(rootLock = RootLock.OPEN))
        assertEquals(listOf(RowKind.SKY, RowKind.BATTERY, RowKind.STEPS, RowKind.NET, RowKind.ROOT), kinds(open.copy(claude = null)))
        // More than fit: the network goes first, then the steps.
        assertEquals(listOf(RowKind.SKY, RowKind.BATTERY, RowKind.STEPS, RowKind.ROOT, RowKind.CLAUDE), kinds(open))
        assertEquals(listOf(RowKind.SKY, RowKind.BATTERY, RowKind.ROOT, RowKind.CLAUDE), kinds(open, HOME_MAX_ROWS_LARGE))
        assertEquals(listOf(RowKind.SKY, RowKind.BATTERY, RowKind.STEPS, RowKind.CLAUDE), kinds(full, HOME_MAX_ROWS_LARGE))
    }

    @Test fun threeSilentSourcesFoldIntoOneLine() {
        // Everything silent: one line instead of five times "sin datos".
        val nothing = statusRows(empty, null, S, 26, HOME_MAX_ROWS)
        assertEquals(listOf(RowKind.MISSING), nothing.map { it.kind })
        assertEquals("sin datos · sin red", nothing.single().value.text)
        // Some silent: the ones that answered keep their rows, the rest are named.
        val offline = full.copy(weather = null, steps = null, tech = TechState(rootLock = RootLock.LOCKED), claude = null)
        val rows = statusRows(offline, null, S, 26, HOME_MAX_ROWS)
        assertEquals(listOf(RowKind.BATTERY, RowKind.MISSING), rows.map { it.kind })
        assertEquals("sin cielo, pasos ni red", rows.last().value.text)
        // Two are not enough to fold.
        val two = statusRows(full.copy(weather = null, steps = null, claude = null), null, S, 26, HOME_MAX_ROWS)
        assertEquals(listOf(RowKind.SKY, RowKind.BATTERY, RowKind.STEPS, RowKind.NET), two.map { it.kind })
        assertEquals(listOf(false, true, false, true), two.map { it.known })
    }

    // ---- home: layout ----

    @Test fun homeLayoutStacksWithoutOverlapAndStaysOnTheScreen() {
        for (scale in listOf(1f, 1.15f)) for (rows in 1..homeMaxRows(scale)) for (titleLines in 1..2) {
            val l = homeLayout(rows, titleLines, scale)
            val what = "rows=$rows title=$titleLines scale=$scale"
            assertTrue(what, l.dateTop >= 28f)
            assertTrue(what, l.clockTop >= l.dateTop + l.dateHeight)
            assertTrue(what, l.eventTop >= l.clockTop + l.clockBox)
            assertEquals(what, l.subTop, l.titleTop + l.titleHeight, 0.001f)
            assertTrue(what, l.statusTop >= l.eventBottom)
            assertTrue(what, l.bottom <= 304f)
        }
    }

    @Test fun homeLayoutCentresWhatThereIsAndGivesSpareRoomToTheClock() {
        val usual = homeLayout(rows = 4, titleLines = 1, scale = 1f)
        assertFalse(usual.bigClock)
        // Four rows leave the fifth line to the prompt.
        assertEquals(usual.statusTop + 4 * HOME_ROW, usual.promptTop!!, 0.001f)
        assertNull(homeLayout(rows = 5, titleLines = 1, scale = 1f).promptTop)
        val bare = homeLayout(rows = 1, titleLines = 1, scale = 1f)
        assertTrue(bare.bigClock)
        assertTrue(bare.dateTop > usual.dateTop + 20f)
        // Above 1 the rows are taller and there is no prompt.
        val large = homeLayout(rows = 4, titleLines = 2, scale = 1.15f)
        assertEquals(HOME_ROW_LARGE, large.rowHeight, 0f)
        assertNull(large.promptTop)
        assertEquals(2 * 20f * 1.15f, large.titleHeight, 0.001f)
    }

    @Test fun homeModelWrapsALongTitleAndCapsTheRows() {
        val home = homeModel(full, "despejado", S, scale = 1f, valueChars = 26, titleChars = 26)
        assertEquals(1, home.titleLines)
        assertEquals(5, home.rows.size)
        val long = full.copy(events = listOf(CalendarEvent("Reunión trimestral de planificación", full.now.plusHours(1), full.now.plusHours(2))))
        assertEquals(2, homeModel(long, null, S, 1f, 26, 26).titleLines)
        assertEquals(4, homeModel(full, "despejado", S, scale = 1.15f, valueChars = 23, titleChars = 23).rows.size)
        assertEquals(1, lineCount("a".repeat(26), 26))
        assertEquals(2, lineCount("a".repeat(27), 26))
    }

    @Test fun linesEndWhereTheRoundScreenDoes() {
        // In the middle of the screen the limit is the column's; low down it is the circle's.
        assertEquals(330f, rightEdge(170f, 190f, 330f), 0f)
        assertTrue(rightEdge(280f, 303f, 330f) < 310f)
        assertTrue(rightEdge(280f, 303f, 330f) > 290f)
        assertEquals(180f, rightEdge(350f, 360f, 330f), 0f)
    }

    @Test fun sunPhases() {
        val day = Daylight(LocalTime.of(8, 0), LocalTime.of(18, 0))
        assertEquals(SunPhase.BEFORE_DAWN, sunPhase(LocalTime.of(6, 0), day))
        assertEquals(SunPhase.DAY, sunPhase(LocalTime.of(8, 0), day))
        assertEquals(SunPhase.NIGHT, sunPhase(LocalTime.of(18, 0), day))
        assertNull(sunPhase(LocalTime.of(12, 0), null))
    }

    // ---- ambient ----

    @Test fun ambientFaceNeverStaysPut() {
        val shifts = (0..59).map { ambientShift(it) }
        assertTrue(shifts.all { it.first in -2..2 && it.second in -2..2 })
        assertEquals(25, shifts.toSet().size)
        assertTrue((0..58).all { shifts[it] != shifts[it + 1] })
    }

    @Test fun ambientShowsTheBatteryOnlyWhenItMatters() {
        assertNull(ambientBattery(full, S))
        assertNull(ambientBattery(empty, S))
        assertEquals("9 % · baja", text(ambientBattery(full.copy(battery = Battery(9, false)), S)!!))
        assertEquals("80 % · cargando", text(ambientBattery(full.copy(battery = Battery(80, true)), S)!!))
    }

    @Test fun sunProgressAlongTheDaylightArc() {
        val day = Daylight(LocalTime.of(8, 0), LocalTime.of(18, 0))
        assertEquals(0.5f, sunProgress(LocalTime.of(13, 0), day)!!, 0.001f)
        assertEquals(0f, sunProgress(LocalTime.of(8, 0), day)!!, 0.001f)
        assertNull(sunProgress(LocalTime.of(18, 0), day))
        assertNull(sunProgress(LocalTime.of(3, 0), day))
        assertNull(sunProgress(LocalTime.of(13, 0), null))
    }

    // ---- commands ----

    @Test fun commandsAreLowercaseAlphabeticalAndTheStyleSwitcherIsTheLastEntry() {
        assertEquals(listOf("ajustes", "alarma", "cronómetro", "mapas", "tailscale", "estilos"), commands.map { it.name })
        assertNull(commands.last().app)
        assertEquals(STYLES_INITIAL, commands.last().initial)
        assertEquals(SampleData.apps.size + 1, commands.size)
    }

    @Test fun switcherIsThereEvenWithoutApps() {
        assertEquals(listOf("estilos"), buildCommands(emptyList(), TechState(), S).map { it.name })
    }

    @Test fun initialsIgnoreAccentsAndGroupNonLetters() {
        assertEquals('a', initialOf("Álbum"))
        assertEquals('n', initialOf("ñu"))
        assertEquals('#', initialOf("1Password"))
        assertEquals('#', initialOf("¡!"))
        assertEquals('p', initialOf(" (Play Store)"))
        val list = buildCommands(listOf(app("Zeta"), app("Óptica"), app("2048"), app("oca")), TechState(), S)
        assertEquals(listOf("2048", "oca", "óptica", "zeta", "estilos"), list.map { it.name })
        assertEquals(listOf('#', 'o', 'z', '~'), ringInitials(list))
    }

    @Test fun notesShowOnlyRealData() {
        fun note(name: String, cmds: List<Command> = commands) = noteOf(cmds.single { it.name == name }, S)
        // A launch count is not worth a glance: it stays in the detail card.
        assertNull(note("ajustes"))
        assertNull(note("alarma"))
        assertEquals(Span("activo", Tone.OK), note("tailscale"))
        assertEquals(Span("terminal", Tone.DIM), note("estilos"))
        val down = buildCommands(SampleData.apps, TechState(), S)
        // Down is a failure: louder than up, not quieter.
        assertEquals(Span("caído", Tone.WARN), note("tailscale", down))
    }

    @Test fun detailLines() {
        fun detail(name: String, cmds: List<Command> = commands) = detailOf(cmds.single { it.name == name }, S)
        assertEquals("com.android.settings" to "abierta 3 veces", detail("ajustes"))
        assertEquals("com.google.android.deskclock" to "abierta 1 vez", detail("cronómetro"))
        assertEquals("com.google.android.apps.maps" to "sin abrir todavía", detail("mapas"))
        assertEquals("100.84.12.7" to "abierta 9 veces", detail("tailscale"))
        assertEquals("sin IP asignada" to "abierta 9 veces", detail("tailscale", buildCommands(SampleData.apps, TechState(), S)))
        assertEquals("cambia el aspecto" to "actual: terminal", detail("estilos"))
    }

    @Test fun theCardButtonSaysWhatTheTapDoes() {
        assertEquals("abrir", actionLabel(commands.first(), S))
        assertEquals("cambiar", actionLabel(commands.last(), S))
    }

    @Test fun longPackageNamesLoseTheirLeadingSegments() {
        assertEquals("com.android.settings", fitPackage("com.android.settings", 25))
        assertEquals("…google.android.deskclock", fitPackage("com.google.android.deskclock", 25))
        assertEquals("…shealth.tracker.exercise", fitPackage("com.samsung.android.wear.shealth.tracker.exercise", 25))
        assertEquals("…ngsegmentwithoutanydots", fitPackage("averyveryverylongsegmentwithoutanydots", 24))
        val settings = commands.single { it.name == "ajustes" }
        assertEquals("…settings", detailOf(settings, S, maxChars = 12).first)
    }

    // ---- navigation ----

    @Test fun clockwiseFromHomeEntersAppsAndCounterClockwiseDoesNothing() {
        assertEquals(Nav(Screen.APPS, 0), Nav().detent(1, false, commands))
        assertEquals(Nav(), Nav().detent(-1, false, commands))
    }

    @Test fun slowDetentsMoveOneLineAndStopAtTheEnd() {
        var nav = Nav(Screen.APPS, 0)
        nav = nav.detent(1, false, commands)
        assertEquals(1, nav.selected)
        assertNull(nav.filter)
        repeat(20) { nav = nav.detent(1, false, commands) }
        assertEquals(commands.lastIndex, nav.selected)
    }

    @Test fun counterClockwiseAtTheTopGoesHome() {
        assertEquals(Nav(), Nav(Screen.APPS, 0).detent(-1, false, commands))
    }

    @Test fun fastDetentsJumpByInitialAndFilter() {
        // a a c m t ~
        var nav = Nav(Screen.APPS, 0).detent(1, true, commands)
        assertEquals(2, nav.selected)
        assertEquals('c', nav.filter)
        assertEquals('a', nav.trailFrom)
        nav = nav.detent(1, true, commands).detent(1, true, commands)
        assertEquals("tailscale", commands[nav.selected].name)
        assertEquals('t', nav.filter)
        assertEquals('a', nav.trailFrom)
        nav = nav.detent(-1, true, commands)
        assertEquals('m', nav.filter)
        assertEquals('t', nav.trailFrom)
        assertFalse(nav.trailClockwise)
    }

    @Test fun aFastSpinListsTheGroupAndOpensTheCardOnlyOnceItStops() {
        val spinning = Nav(Screen.APPS, 0).detent(1, true, commands)
        assertTrue(spinning.spinning)
        assertFalse(spinning.settled)
        val stopped = spinning.settle()
        assertTrue(stopped.settled)
        assertFalse(stopped.spinning)
        assertEquals(spinning.selected, stopped.selected)
        assertEquals(spinning.trailFrom, stopped.trailFrom)
        // Everything that is not a fast click leaves the spin at once.
        assertTrue(spinning.detent(1, false, commands).settled)
        assertTrue(spinning.select(spinning.selected, commands).settled)
        assertTrue(spinning.jumpTo('t', commands).settled)
        assertTrue(spinning.back().settled)
        assertFalse(Nav(Screen.APPS, 3).spinning)
        assertFalse(Nav().spinning)
        assertEquals(Nav(Screen.APPS, 3), Nav(Screen.APPS, 3).settle())
    }

    @Test fun fastDetentAtTheLastInitialStaysAndFilters() {
        val nav = Nav(Screen.APPS, commands.lastIndex).detent(1, true, commands)
        assertEquals(commands.lastIndex, nav.selected)
        assertEquals('~', nav.filter)
        assertEquals("estilos", commands[nav.selected].name)
        val top = Nav(Screen.APPS, 1).detent(-1, true, commands)
        assertEquals(Screen.APPS, top.screen)
        assertEquals(0, top.selected)
        assertEquals('a', top.filter)
    }

    @Test fun slowDetentsInsideAFilterFollowTheInitialAndLeaveItOnlyAtTheTop() {
        var nav = Nav(Screen.APPS, 0, filter = 'a', trailFrom = 'm')
        nav = nav.detent(1, false, commands)
        assertEquals(1, nav.selected)
        assertEquals('a', nav.filter)
        assertNull(nav.trailFrom)
        nav = nav.detent(1, false, commands)
        assertEquals('c', nav.filter)
        // Counter-clockwise from the first card: the whole list, then the day. Never stuck.
        nav = Nav(Screen.APPS, 0, filter = 'a').detent(-1, false, commands)
        assertEquals(Nav(Screen.APPS, 0), nav)
        assertEquals(Nav(), nav.detent(-1, false, commands))
        // Clockwise at the last card stays on it.
        val last = Nav(Screen.APPS, commands.lastIndex, filter = '~')
        assertEquals(last, last.detent(1, false, commands))
    }

    @Test fun backClearsTheFilterFirstThenGoesHome() {
        val filtered = Nav(Screen.APPS, 2, filter = 'c', trailFrom = 'a')
        assertEquals(Nav(Screen.APPS, 2), filtered.back())
        assertEquals(Nav(), Nav(Screen.APPS, 2).back())
        assertEquals(Nav(), Nav().back())
    }

    @Test fun jumpToAnInitialFromTheRing() {
        val nav = Nav(Screen.APPS, 0).jumpTo('t', commands)
        assertEquals("tailscale", commands[nav.selected].name)
        assertEquals('t', nav.filter)
        // Nothing turned: the card opens at once, with no trail.
        assertNull(nav.trailFrom)
        assertTrue(nav.detail)
        assertEquals(Nav(Screen.APPS, 0), Nav(Screen.APPS, 0).jumpTo('x', commands))
    }

    @Test fun selectKeepsTheModeAndIgnoresRowsThatDoNotExist() {
        assertEquals(Nav(Screen.APPS, 3), Nav(Screen.APPS, 1).select(3, commands))
        assertEquals(Nav(Screen.APPS, 1, filter = 'a'), Nav(Screen.APPS, 0, filter = 'a').select(1, commands))
        assertEquals(Nav(Screen.APPS, 1), Nav(Screen.APPS, 1).select(99, commands))
    }

    @Test fun reconcileSurvivesAShrinkingAppList() {
        val nav = Nav(Screen.APPS, 5, filter = '~').reconcile(commands.take(2))
        assertEquals(1, nav.selected)
        assertEquals('a', nav.filter)
        assertEquals(Nav(), Nav(Screen.APPS, 3).reconcile(emptyList()))
    }

    @Test fun thePromptAndItsCounterHaveOneMeaningEach() {
        val browsing = Nav(Screen.APPS, 2)
        assertEquals("c", promptText(browsing, 'c'))
        assertEquals(Span("3/6", Tone.DIM), counter(browsing, commands, loading = false, S))
        // A fast spin: the prompt globs, the counter says how many are left, in the accent.
        val spinning = Nav(Screen.APPS, 0, filter = 'a', settled = false)
        assertEquals("a*", promptText(spinning, 'a'))
        assertEquals(Span("2 con a", Tone.AMBER), counter(spinning, commands, loading = false, S))
        // The card counts nothing.
        val card = Nav(Screen.APPS, 4, filter = 't')
        assertTrue(card.detail)
        assertEquals("t*", promptText(card, 't'))
        assertNull(counter(card, commands, loading = false, S))
        // And a list that has not arrived claims no position.
        assertEquals(Span("…", Tone.DIM), counter(Nav(Screen.APPS, 0), commands.takeLast(1), loading = true, S))
    }

    @Test fun rowsRecedeButStayLegible() {
        assertEquals(1f, rowAlpha(0), 0f)
        assertEquals(1f, rowAlpha(-1), 0f)
        assertEquals(0.8f, rowAlpha(2), 0f)
    }

    @Test fun thirtyAppsStayOrderedAndReachable() {
        val many = (1..30).map { app("${'a' + it % 13}app $it con un nombre larguísimo") }
        val list = buildCommands(many, TechState(), S)
        assertEquals(31, list.size)
        assertEquals(list.map { it.initial }, list.map { it.initial }.sorted())
        assertEquals("estilos", list.last().name)
        var nav = Nav(Screen.APPS, 0)
        repeat(40) { nav = nav.detent(1, true, list) }
        assertEquals(ringInitials(list).last(), nav.filter)
        repeat(40) { nav = nav.detent(1, false, list) }
        assertEquals(30, nav.selected)
    }

    // ---- bezel speed ----

    @Test fun spinIsFastOnlyForQuickDetentsInTheSameDirection() {
        val spin = SpinDetector(fastGapMillis = 80)
        assertFalse(spin.isFast(1, 1_000))
        assertTrue(spin.isFast(1, 1_050))
        assertTrue(spin.isFast(1, 1_130))
        assertFalse(spin.isFast(-1, 1_150))
        assertFalse(spin.isFast(-1, 1_400))
    }

    // ---- ring geometry ----

    @Test fun ringMatchesTheMockupForSixInitials() {
        assertEquals(60f, ringAngle(1, 6), 0.001f)
        assertEquals(300f, ringAngle(5, 6), 0.001f)
        assertEquals(15f, ringHalfSweep(6), 0.001f)
        assertEquals(15f, ringHalfSweep(1), 0.001f)
        assertEquals(4f, ringHalfSweep(27), 0.001f)
    }

    @Test fun theTrailRunsFromWhereTheSpinStartedTheWayItTurned() {
        // p (180) to t (300) clockwise, and back.
        assertEquals(ArcSpan(180f, 120f), trailArc(3, 5, 6, clockwise = true))
        assertEquals(ArcSpan(300f, -120f), trailArc(5, 3, 6, clockwise = false))
        // Across 12 o'clock, and the long way round when that is the way it went.
        assertEquals(ArcSpan(300f, 120f), trailArc(5, 1, 6, clockwise = true))
        assertEquals(ArcSpan(300f, -240f), trailArc(5, 1, 6, clockwise = false))
        assertNull(trailArc(2, 2, 6, clockwise = true))
        assertNull(trailArc(0, 0, 1, clockwise = true))
    }

    @Test fun onlyTheLettersAroundTheCurrentOneAreAtFullStrength() {
        assertEquals(0, ringDistance(3, 3, 16))
        assertEquals(2, ringDistance(1, 15, 16))
        assertEquals(8, ringDistance(0, 8, 16))
        assertEquals(1f, ringLetterAlpha(2), 0f)
        assertEquals(0.9f, ringLetterAlpha(3), 0f)
    }

    @Test fun tapAngleFindsTheNearestInitial() {
        assertEquals(0f, clockAngle(0f, -10f), 0.001f)
        assertEquals(90f, clockAngle(10f, 0f), 0.001f)
        assertEquals(270f, clockAngle(-10f, 0f), 0.001f)
        assertEquals(1, nearestRingIndex(75f, 6))
        assertEquals(0, nearestRingIndex(340f, 6))
        assertEquals(5, nearestRingIndex(310f, 6))
    }

    // ---- touch ----

    private val zones = homeZones(homeLayout(rows = 4, titleLines = 1, scale = 1f))
    private val card = cardLayout(titleLines = 1, scale = 1f)
    private fun hit(x: Float, y: Float, nav: Nav) = hitTest(x, y, nav, zones, card.bottom)

    @Test fun homeTouchZonesCoverTheWholeScreenInBandsAFingerCanHit() {
        val home = Nav()
        assertEquals(Hit.Next, hit(180f, 40f, home))
        assertEquals(Hit.Next, hit(180f, zones.statusTop - 1f, home))
        assertEquals(Hit.Status, hit(180f, zones.statusTop, home))
        assertEquals(Hit.Status, hit(180f, zones.appsTop - 1f, home))
        assertEquals(Hit.EnterApps, hit(180f, zones.appsTop, home))
        assertEquals(Hit.EnterApps, hit(180f, 350f, home))
        // Whatever the screen holds, each band is at least a finger tall.
        for (scale in listOf(1f, 1.15f)) for (rows in 1..homeMaxRows(scale)) for (titleLines in 1..2) {
            val z = homeZones(homeLayout(rows, titleLines, scale))
            val what = "rows=$rows title=$titleLines scale=$scale"
            assertTrue(what, z.statusTop >= MIN_TOUCH)
            assertTrue(what, z.appsTop - z.statusTop >= MIN_TOUCH)
            assertTrue(what, 360f - z.appsTop >= MIN_TOUCH)
        }
    }

    @Test fun onlyTheBandOfTheSelectedRowLaunchesAndItIsTallerThan64Units() {
        val list = Nav(Screen.APPS, 2)
        assertTrue(LAUNCH_BAND >= MIN_TOUCH)
        assertEquals(Hit.Row(0), hit(180f, LIST_CENTER, list))
        assertEquals(Hit.Row(0), hit(180f, LIST_CENTER - LAUNCH_BAND / 2f, list))
        assertEquals(Hit.Row(0), hit(180f, LIST_CENTER + LAUNCH_BAND / 2f, list))
        assertEquals(Hit.Row(-1), hit(180f, LIST_CENTER - 37f, list))
        assertEquals(Hit.Row(-1), hit(180f, LIST_CENTER - ROW_PITCH, list))
        assertEquals(Hit.Row(-2), hit(180f, LIST_CENTER - 2 * ROW_PITCH, list))
        assertEquals(Hit.Row(1), hit(180f, LIST_CENTER + 37f, list))
        assertEquals(Hit.Row(2), hit(180f, LIST_CENTER + 100f, list))
        assertEquals(Hit.Prompt, hit(180f, PROMPT_BOTTOM - 1f, list))
    }

    @Test fun whileSpinningTheGroupListTakesTheSameTouchesAsTheList() {
        val spinning = Nav(Screen.APPS, 0, filter = 'a', settled = false)
        assertEquals(Hit.Row(0), hit(180f, LIST_CENTER, spinning))
        assertEquals(Hit.Row(1), hit(180f, LIST_CENTER + ROW_PITCH, spinning))
    }

    @Test fun ringTouchZoneIsTheOuterBand() {
        val hit = hit(320f, 100f, Nav(Screen.APPS, 0))
        assertTrue(hit is Hit.Ring)
        assertEquals(60f, (hit as Hit.Ring).angle, 1f)
    }

    @Test fun theWholeCardOpensAndUnderItGoesBack() {
        val detail = Nav(Screen.APPS, 0, filter = 'a')
        assertEquals(Hit.Open, hit(180f, CARD_TOP + 5f, detail))
        assertEquals(Hit.Open, hit(120f, card.buttonTop + 20f, detail))
        assertEquals(Hit.Open, hit(240f, card.buttonTop + 20f, detail))
        assertEquals(Hit.Open, hit(180f, card.bottom, detail))
        assertEquals(Hit.Clear, hit(180f, card.bottom + 20f, detail))
        assertEquals(Hit.Prompt, hit(180f, 60f, detail))
        // One target far bigger than a finger, and a button that looks the part.
        assertTrue(card.bottom - CARD_TOP >= 2 * MIN_TOUCH)
        assertTrue(CARD_BUTTON >= 52f)
    }

    @Test fun theCardGrowsForATwoLineNameAndStaysClearOfTheRing() {
        val tall = cardLayout(titleLines = 2, scale = 1f)
        assertTrue(tall.bottom > card.bottom)
        assertEquals(card.buttonTop - card.linesTop, tall.buttonTop - tall.linesTop, 0.001f)
        // Room under it for the hint, inside the ring letters, even at the largest type.
        assertTrue(cardLayout(titleLines = 2, scale = 1.15f).bottom + 8f + 18f <= 290f)
    }

    // ---- type ----

    @Test fun typeScaleFollowsTheFontScaleWithinTheLayoutLimits() {
        assertEquals(1f, typeScale(1f), 0f)
        assertEquals(1.15f, typeScale(1.15f), 0f)
        assertEquals(1.15f, typeScale(2f), 0f)
        assertEquals(0.85f, typeScale(0.5f), 0f)
        assertEquals(1f, displayScale(1.3f), 0f)
        assertEquals(0.85f, displayScale(0.5f), 0f)
        // 15 px Atkinson Hyperlegible Mono tracked -0.09 em advances 15 x (0.632 - 0.09) = 8.13 px: the 26
        // characters of the longest status value ("9° despejado · ocaso 17:48") still fit in its 213 px.
        assertEquals(26, monoCapacity(213f, 8.13f))
        assertEquals(26, monoCapacity(213f, 8f))
        assertEquals(25, monoCapacity(205f, 8f))
        assertEquals(20, monoCapacity(213f, 10.4f))
        assertEquals(0, monoCapacity(213f, 0f))
    }
}
