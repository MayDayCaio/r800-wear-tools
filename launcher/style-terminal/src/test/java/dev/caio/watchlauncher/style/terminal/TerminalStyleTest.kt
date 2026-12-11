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
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Test copy of the strings.xml texts, so the text decisions can be asserted without Android. */
private val S = TerminalStrings(
    noAgenda = "sin agenda", grantHint = "toca: dar permiso", calendarSilent = "el calendario no responde",
    free = "nada pendiente", freeSub = "24 h libres", today = "hoy", tomorrow = "mañana", allDay = "todo el día",
    now = "ahora", until = "hasta %s", noData = "sin datos", sunset = "ocaso %s", sunrise = "orto %s",
    night = "de noche", charging = "cargando", low = "baja", wifi = "wifi", tailscale = "tailscale",
    noNetwork = "sin red", rootLocked = "bloqueado", rootOpen = "abierto", rootUnknown = "sin respuesta",
    noSession = "sin sesión", up = "up", down = "down", styles = "estilos", styleName = "terminal",
    stylesLine = "cambia el aspecto del inicio", stylesCurrent = "actual: %s", neverOpened = "sin abrir todavía",
    openedOnce = "abierta 1 vez", openedMany = "abierta %d veces", tunnelDown = "túnel caído",
)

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
        assertEquals("en 50 min · Meet", next.sub)
        assertTrue(next.live)
        assertEquals(NextAction.NONE, next.action)
    }

    @Test fun ongoingEventSaysNowAndWhenItEnds() {
        val event = CalendarEvent("Daily", full.now.minusMinutes(10), full.now.plusMinutes(20))
        val next = nextLine(full.copy(events = listOf(event)), S)
        assertEquals("16:30", next.time)
        assertEquals("ahora · hasta 17:00", next.sub)
    }

    @Test fun withoutCalendarPermissionOffersToGrantIt() {
        val next = nextLine(empty, S)
        assertNull(next.time)
        assertEquals("sin agenda", next.title)
        assertEquals("toca: dar permiso", next.sub)
        assertFalse(next.live)
        assertEquals(NextAction.REQUEST_PERMISSIONS, next.action)
    }

    @Test fun withPermissionButNoProviderOffersARefresh() {
        val next = nextLine(empty.copy(permissions = Permissions(calendar = true)), S)
        assertEquals("el calendario no responde", next.sub)
        assertEquals(NextAction.REFRESH, next.action)
    }

    @Test fun freeDayIsAnHonestEmptyState() {
        val next = nextLine(full.copy(events = emptyList()), S)
        assertNull(next.time)
        assertEquals("nada pendiente", next.title)
        assertEquals("24 h libres", next.sub)
        assertFalse(next.live)
    }

    @Test fun allDayEventIsShownWhenNothingIsTimed() {
        val midnight = full.now.toLocalDate().atStartOfDay(full.now.zone)
        val today = CalendarEvent("Festivo", midnight, midnight.plusDays(1), allDay = true)
        assertEquals(NextLine("hoy", "Festivo", "todo el día", true, NextAction.NONE), nextLine(full.copy(events = listOf(today)), S))
        val tomorrow = today.copy(start = midnight.plusDays(1), end = midnight.plusDays(2), location = "Madrid")
        val line = nextLine(full.copy(events = listOf(tomorrow)), S)
        assertEquals("mañana", line.time)
        assertEquals("todo el día · Madrid", line.sub)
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
        assertEquals("9° · orto 08:28", text(skyLine(early, null, S, maxChars = 26)))
        val late = full.copy(now = full.now.withHour(22), daylight = day)
        assertEquals("9° despejado · de noche", text(skyLine(late, "despejado", S, maxChars = 26)))
    }

    @Test fun batteryRow() {
        assertEquals("62 %", text(batteryLine(full, S)))
        assertEquals("62 % · cargando", text(batteryLine(full.copy(battery = Battery(62, true)), S)))
        val low = batteryLine(full.copy(battery = Battery(9, false)), S)
        assertEquals("9 % · baja", text(low))
        assertEquals(Tone.WARN, low.first().tone)
        val none = batteryLine(empty, S)
        assertEquals("sin datos", text(none))
        assertEquals(Tone.FAINT, none.single().tone)
    }

    @Test fun ipRowPrefersWifiThenTailscaleThenSaysOffline() {
        assertEquals("192.168.1.42 · wifi", text(ipLine(full, S)))
        assertEquals("100.84.12.7 · tailscale", text(ipLine(full.copy(tech = TechState(tailscaleIp = "100.84.12.7")), S)))
        assertEquals(listOf(Span("sin red", Tone.FAINT)), ipLine(empty, S))
    }

    @Test fun rootRowColoursTheState() {
        assertEquals(listOf(Span("bloqueado", Tone.OK)), rootLine(full, S))
        assertEquals(listOf(Span("abierto", Tone.WARN)), rootLine(full.copy(tech = TechState(rootLock = RootLock.OPEN)), S))
        assertEquals(listOf(Span("sin respuesta", Tone.FAINT)), rootLine(empty, S))
    }

    @Test fun claudeRow() {
        assertEquals("launcher · hace 22 min", text(claudeLine(full.copy(claude = ClaudeSession("launcher", "hace 22 min")), S)))
        assertEquals(listOf(Span("sin sesión", Tone.FAINT)), claudeLine(empty, S))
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

    @Test fun commandsAreLowercaseAlphabeticalAndIncludeTheStyleSwitcher() {
        assertEquals(listOf("ajustes", "alarma", "cronómetro", "estilos", "mapas", "tailscale"), commands.map { it.name })
        assertNull(commands.single { it.name == "estilos" }.app)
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
        assertEquals(listOf("2048", "estilos", "oca", "óptica", "zeta"), list.map { it.name })
        assertEquals(listOf('#', 'e', 'o', 'z'), ringInitials(list))
    }

    @Test fun notesShowOnlyRealData() {
        fun note(name: String, cmds: List<Command> = commands) = noteOf(cmds.single { it.name == name }, S)
        assertEquals(Span("×3", Tone.DIM), note("ajustes"))
        assertNull(note("alarma"))
        assertEquals(Span("up", Tone.OK), note("tailscale"))
        assertEquals(Span("terminal", Tone.DIM), note("estilos"))
        val down = buildCommands(SampleData.apps, TechState(), S)
        assertEquals(Span("down", Tone.DIM), note("tailscale", down))
    }

    @Test fun detailLines() {
        fun detail(name: String, cmds: List<Command> = commands) = detailOf(cmds.single { it.name == name }, S)
        assertEquals("com.android.settings" to "abierta 3 veces", detail("ajustes"))
        assertEquals("com.google.android.deskclock" to "abierta 1 vez", detail("cronómetro"))
        assertEquals("com.google.android.apps.maps" to "sin abrir todavía", detail("mapas"))
        assertEquals("100.84.12.7" to "abierta 9 veces", detail("tailscale"))
        assertEquals("túnel caído" to "abierta 9 veces", detail("tailscale", buildCommands(SampleData.apps, TechState(), S)))
        assertEquals("cambia el aspecto del inicio" to "actual: terminal", detail("estilos"))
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
        // a a c e m t
        var nav = Nav(Screen.APPS, 0).detent(1, true, commands)
        assertEquals(2, nav.selected)
        assertEquals('c', nav.filter)
        assertEquals('a', nav.trailFrom)
        nav = nav.detent(1, true, commands).detent(1, true, commands)
        assertEquals("mapas", commands[nav.selected].name)
        assertEquals('m', nav.filter)
        assertEquals('a', nav.trailFrom)
        nav = nav.detent(-1, true, commands)
        assertEquals('e', nav.filter)
        assertEquals('m', nav.trailFrom)
        assertFalse(nav.trailClockwise)
    }

    @Test fun fastDetentAtTheLastInitialStaysAndFilters() {
        val nav = Nav(Screen.APPS, commands.lastIndex).detent(1, true, commands)
        assertEquals(commands.lastIndex, nav.selected)
        assertEquals('t', nav.filter)
        val top = Nav(Screen.APPS, 1).detent(-1, true, commands)
        assertEquals(Screen.APPS, top.screen)
        assertEquals(0, top.selected)
        assertEquals('a', top.filter)
    }

    @Test fun slowDetentsInsideAFilterFollowTheInitialAndNeverLeaveApps() {
        var nav = Nav(Screen.APPS, 0, filter = 'a', trailFrom = 'm')
        nav = nav.detent(1, false, commands)
        assertEquals(1, nav.selected)
        assertEquals('a', nav.filter)
        assertNull(nav.trailFrom)
        nav = nav.detent(1, false, commands)
        assertEquals('c', nav.filter)
        nav = Nav(Screen.APPS, 0, filter = 'a').detent(-1, false, commands)
        assertEquals(Nav(Screen.APPS, 0, filter = 'a'), nav)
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
        assertEquals('a', nav.trailFrom)
        assertTrue(nav.trailClockwise)
        assertEquals(Nav(Screen.APPS, 0), Nav(Screen.APPS, 0).jumpTo('x', commands))
    }

    @Test fun selectKeepsTheModeAndIgnoresRowsThatDoNotExist() {
        assertEquals(Nav(Screen.APPS, 3), Nav(Screen.APPS, 1).select(3, commands))
        assertEquals(Nav(Screen.APPS, 1, filter = 'a'), Nav(Screen.APPS, 0, filter = 'a').select(1, commands))
        assertEquals(Nav(Screen.APPS, 1), Nav(Screen.APPS, 1).select(99, commands))
    }

    @Test fun reconcileSurvivesAShrinkingAppList() {
        val nav = Nav(Screen.APPS, 5, filter = 't').reconcile(commands.take(2))
        assertEquals(1, nav.selected)
        assertEquals('a', nav.filter)
        assertEquals(Nav(), Nav(Screen.APPS, 3).reconcile(emptyList()))
    }

    @Test fun counterIsPositionWhenBrowsingAndMatchesWhenFiltering() {
        assertEquals("3/6", counterText(Nav(Screen.APPS, 2), commands))
        assertEquals("2/6", counterText(Nav(Screen.APPS, 0, filter = 'a'), commands))
        assertEquals("1/6", counterText(Nav(Screen.APPS, 5, filter = 't'), commands))
    }

    @Test fun windowAndRestRows() {
        assertEquals(listOf(-1, -1, 0, 1, 2), visibleRows(0, 6).toList())
        assertEquals(listOf(3, 4, 5, -1, -1), visibleRows(5, 6).toList())
        assertEquals(1, restIndex(Nav(Screen.APPS, 0, filter = 'a'), commands))
        assertNull(restIndex(Nav(Screen.APPS, 1, filter = 'a'), commands))
        assertNull(restIndex(Nav(Screen.APPS, 0), commands))
        assertEquals(1f, rowAlpha(0), 0f)
        assertEquals(0.72f, rowAlpha(-1), 0f)
        assertEquals(0.42f, rowAlpha(2), 0f)
    }

    @Test fun thirtyAppsStayOrderedAndReachable() {
        val many = (1..30).map { app("${'a' + it % 13}app $it con un nombre larguísimo") }
        val list = buildCommands(many, TechState(), S)
        assertEquals(31, list.size)
        assertEquals(list.map { it.initial }, list.map { it.initial }.sorted())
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
        // p (180) to t (300) clockwise: the dashed trail runs 195 -> 285.
        assertEquals(ArcSpan(195f, 90f), trailArc(3, 5, 6, clockwise = true))
        assertEquals(ArcSpan(285f, -90f), trailArc(5, 3, 6, clockwise = false))
        assertEquals(ArcSpan(315f, 90f), trailArc(5, 1, 6, clockwise = true))
        assertNull(trailArc(2, 2, 6, clockwise = true))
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

    @Test fun homeTouchZones() {
        val home = Nav()
        assertEquals(Hit.Next, hitTest(180f, 120f, home, false, 48f))
        assertEquals(Hit.Refresh, hitTest(180f, 200f, home, false, 48f))
        assertEquals(Hit.EnterApps, hitTest(180f, 290f, home, false, 48f))
        assertEquals(Hit.None, hitTest(180f, 40f, home, false, 48f))
    }

    @Test fun listTouchZonesKeepA48dpTargetForTheSelectedRow() {
        val list = Nav(Screen.APPS, 2)
        assertEquals(Hit.Row(0), hitTest(180f, 186f, list, false, 48f))
        assertEquals(Hit.Row(-1), hitTest(180f, 140f, list, false, 48f))
        assertEquals(Hit.Row(2), hitTest(180f, 290f, list, false, 48f))
        // On a dense screen 48 dp is 96 units: the launch band grows, the neighbours still select.
        assertEquals(Hit.Row(0), hitTest(180f, 150f, list, false, 96f))
        assertEquals(Hit.Row(-1), hitTest(180f, 130f, list, false, 96f))
        assertEquals(Hit.Row(1), hitTest(180f, 236f, list, false, 96f))
        assertEquals(Hit.Prompt, hitTest(180f, 50f, list, false, 48f))
    }

    @Test fun ringTouchZoneIsTheOuterBand() {
        val hit = hitTest(320f, 100f, Nav(Screen.APPS, 0), false, 48f)
        assertTrue(hit is Hit.Ring)
        assertEquals(60f, (hit as Hit.Ring).angle, 1f)
    }

    @Test fun detailTouchZones() {
        val detail = Nav(Screen.APPS, 0, filter = 'a')
        assertEquals(Hit.Open, hitTest(180f, 90f, detail, true, 48f))
        assertEquals(Hit.Open, hitTest(120f, 180f, detail, true, 48f))
        assertEquals(Hit.Clear, hitTest(240f, 180f, detail, true, 48f))
        assertEquals(Hit.Rest, hitTest(180f, 240f, detail, true, 48f))
        assertEquals(Hit.None, hitTest(180f, 240f, detail, false, 48f))
    }

    // ---- type ----

    @Test fun typeScaleFollowsTheFontScaleWithinTheLayoutLimits() {
        assertEquals(1f, typeScale(1f), 0f)
        assertEquals(1.15f, typeScale(1.15f), 0f)
        assertEquals(1.3f, typeScale(2f), 0f)
        assertEquals(0.85f, typeScale(0.5f), 0f)
        assertEquals(1.1f, displayScale(1.3f), 0f)
        assertEquals(26, monoCapacity(205f, 13f, 1f))
        assertEquals(20, monoCapacity(205f, 13f, 1.3f))
    }
}
