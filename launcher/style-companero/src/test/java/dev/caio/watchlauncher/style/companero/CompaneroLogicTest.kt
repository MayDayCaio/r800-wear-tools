package dev.caio.watchlauncher.style.companero

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.ClaudeLink
import dev.caio.watchlauncher.core.ClaudeSession
import dev.caio.watchlauncher.core.ClaudeState
import dev.caio.watchlauncher.core.ClaudeStatus
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.MascotMood
import dev.caio.watchlauncher.core.MascotPose
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.SampleData
import dev.caio.watchlauncher.core.mascotMood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CompaneroLogicTest {
    private val full = SampleData.full
    private val now = SampleData.now

    private fun claude(mood: MascotMood) = SampleData.claude(mood)
    private fun raw(text: String) = Words(raw = text)
    private fun res(id: Int, vararg args: String) = Words(id, args.toList())

    // --- the one thing that matters now -------------------------------------------------------

    @Test fun aPermissionRequestBeatsEverything() {
        val card = nowCard(claude(MascotMood.ASKING))
        assertEquals(NowKind.PERMISSION, card.kind)
        assertEquals(raw("launcher del reloj"), card.headline)
        assertEquals(res(R.string.style_companero_status_asking_for, "Bash"), card.detail)
        assertEquals(NowAction.OPEN_CLAUDE, card.action)
    }

    @Test fun aPermissionRequestWithoutAToolJustSaysSo() {
        val asking = claude(MascotMood.ASKING)
        val bare = asking.claudeState.copy(sessions = asking.claudeState.sessions.map { it.copy(activity = null) })
        assertEquals(res(R.string.style_companero_asks_permission), nowCard(asking.copy(claudeState = bare)).detail)
    }

    @Test fun anExpiredPermissionRequestIsAPlainWait() {
        val later = claude(MascotMood.ASKING).copy(now = now.plusMinutes(2))
        assertEquals(NowKind.WAITING, nowCard(later).kind)
    }

    @Test fun aWaitingSessionBeatsTheCalendarAndSaysWhatItAsks() {
        val card = nowCard(claude(MascotMood.WAITING))
        assertEquals(NowKind.WAITING, card.kind)
        assertEquals(raw("launcher del reloj"), card.headline)
        // The state stays in words; the message follows it and is what gets cut when the line is short.
        assertEquals(res(R.string.style_companero_waits_with, "¿Sigo con el tema nuevo?"), card.detail)
        assertEquals(NowAction.OPEN_CLAUDE, card.action)
    }

    @Test fun aWaitingSessionWithoutAMessageSaysItWaits() {
        val waiting = ClaudeSession("api", "te espera", state = ClaudeStatus.WAITING)
        val state = full.copy(claudeState = ClaudeState(ClaudeLink.ONLINE, listOf(waiting)))
        assertEquals(res(R.string.style_companero_waits), nowCard(state).detail)
    }

    @Test fun thePermissionRequestWinsOverAnEarlierWaitingSession() {
        val at = Instant.from(now)
        val waits = ClaudeSession("docs", "te espera", state = ClaudeStatus.WAITING)
        val asks = ClaudeSession("api", "pide permiso", state = ClaudeStatus.WAITING, activity = "Edit", pendingUntil = at.plusSeconds(30))
        val state = full.copy(claudeState = ClaudeState(ClaudeLink.ONLINE, listOf(waits, asks)))
        assertEquals(raw("api"), nowCard(state).headline)
    }

    @Test fun withNobodyWaitingTheNextEventMatters() {
        for (mood in listOf(MascotMood.WORKING, MascotMood.IDLE, MascotMood.DONE, MascotMood.NONE, MascotMood.UNREACHABLE)) {
            val card = nowCard(claude(mood))
            assertEquals(mood.name, NowKind.EVENT, card.kind)
            assertEquals(raw("Revisión de sprint"), card.headline)
            assertEquals(res(R.string.style_companero_event_at, "17:30", "en 50 min"), card.detail)
            assertEquals(NowAction.OPEN_AGENDA, card.action)
        }
    }

    @Test fun anOngoingEventSaysUntilWhen() {
        val ongoing = CalendarEvent("Standup", now.minusMinutes(10), now.plusMinutes(20))
        val card = nowCard(full.copy(events = listOf(ongoing)))
        assertEquals(res(R.string.style_companero_event_ongoing, "17:00"), card.detail)
    }

    @Test fun anEventTomorrowSaysTomorrow() {
        val train = CalendarEvent("Tren", now.plusDays(1).withHour(9).withMinute(10), now.plusDays(1).withHour(10).withMinute(0))
        assertEquals(res(R.string.style_companero_event_tomorrow, "09:10"), nowCard(full.copy(events = listOf(train))).detail)
    }

    @Test fun aFreeDaySaysNothingIsPending() {
        val card = nowCard(full.copy(events = emptyList()))
        assertEquals(NowKind.FREE, card.kind)
        assertEquals(res(R.string.style_companero_free), card.headline)
        assertEquals(res(R.string.style_companero_free_scope), card.detail)
        assertEquals(NowAction.NONE, card.action)
    }

    @Test fun aFreeDayTellsWhatTheSessionsDo() {
        fun detail(mood: MascotMood) = nowCard(claude(mood).copy(events = emptyList())).detail
        assertEquals(res(R.string.style_companero_free_working, "launcher del reloj"), detail(MascotMood.WORKING))
        assertEquals(res(R.string.style_companero_free_done, "notas del viaje"), detail(MascotMood.DONE))
        assertEquals(res(R.string.style_companero_free_unreachable), detail(MascotMood.UNREACHABLE))
        assertEquals(res(R.string.style_companero_free_scope), detail(MascotMood.IDLE))
        assertEquals(res(R.string.style_companero_free_scope), detail(MascotMood.NONE))
    }

    @Test fun withoutCalendarAccessItOffersThePermissionAndNeverInventsAnEvent() {
        val card = nowCard(SampleData.empty)
        assertEquals(NowKind.NO_CALENDAR, card.kind)
        assertEquals(res(R.string.style_companero_no_access), card.headline)
        assertEquals(res(R.string.style_companero_grant), card.detail)
        assertEquals(NowAction.GRANT, card.action)
    }

    @Test fun aGrantedButSilentCalendarSaysSoAndOffersNothing() {
        val card = nowCard(SampleData.empty.copy(permissions = Permissions(calendar = true, activity = true)))
        assertEquals(res(R.string.style_companero_no_calendar), card.headline)
        assertEquals(res(R.string.style_companero_calendar_silent), card.detail)
        assertEquals(NowAction.NONE, card.action)
    }

    @Test fun theAmbientLineIsTheSameThingInOneLine() {
        assertEquals(
            res(R.string.style_companero_ambient_session, "launcher del reloj", "pide permiso"),
            ambientLine(claude(MascotMood.ASKING)),
        )
        assertEquals(
            res(R.string.style_companero_ambient_session, "launcher del reloj", "te espera"),
            ambientLine(claude(MascotMood.WAITING)),
        )
        assertEquals(res(R.string.style_companero_ambient_event, "17:30", "Revisión de sprint"), ambientLine(full))
        assertEquals(res(R.string.style_companero_free), ambientLine(full.copy(events = emptyList())))
        assertEquals(res(R.string.style_companero_no_access), ambientLine(SampleData.empty))
    }

    // --- opening claudewatch ------------------------------------------------------------------

    @Test fun theCompanionAppIsFoundByItsPackage() {
        val app = AppInfo("Claude Watch", "dev.caio.claudewatch", "dev.caio.claudewatch.MainActivity")
        assertEquals(app, claudeApp(full.apps + app))
        assertNull(claudeApp(full.apps))
    }

    // --- paging -------------------------------------------------------------------------------

    private val shape = NavShape(sessionPages = 1, appEntries = 4)

    @Test fun oneClickIsOneStopThroughEverySection() {
        var nav = Nav()
        val seen = ArrayList<Nav>()
        repeat(7) { nav = nav.moved(1, shape); seen += nav }
        assertEquals(
            listOf(
                Nav(Section.SESSIONS, 0), Nav(Section.AGENDA, 0), Nav(Section.DAY, 0),
                Nav(Section.APPS, 0), Nav(Section.APPS, 1), Nav(Section.APPS, 2), Nav(Section.APPS, 3),
            ),
            seen,
        )
    }

    @Test fun theBezelStopsAtBothEnds() {
        assertEquals(Nav(), Nav().moved(-1, shape))
        val last = Nav(Section.APPS, 3)
        assertEquals(last, last.moved(1, shape))
        assertEquals(last, Nav().moved(99, shape))
        assertEquals(Nav(), last.moved(-99, shape))
    }

    @Test fun turningBackLeavesTheAppsFromTheirFirstEntry() {
        assertEquals(Nav(Section.APPS, 0), Nav(Section.APPS, 1).moved(-1, shape))
        assertEquals(Nav(Section.DAY, 0), Nav(Section.APPS, 0).moved(-1, shape))
    }

    @Test fun manySessionsTakeOnePagePerThree() {
        fun sessions(n: Int) = full.copy(
            claudeState = ClaudeState(ClaudeLink.ONLINE, List(n) { ClaudeSession("s$it", "", state = ClaudeStatus.IDLE) }),
        )
        assertEquals(1, navShape(sessions(0)).sessionPages)
        assertEquals(1, navShape(sessions(3)).sessionPages)
        assertEquals(2, navShape(sessions(4)).sessionPages)
        assertEquals(3, navShape(sessions(8)).sessionPages)
        val two = NavShape(sessionPages = 2, appEntries = 1)
        assertEquals(Nav(Section.SESSIONS, 1), Nav(Section.SESSIONS, 0).moved(1, two))
        assertEquals(Nav(Section.AGENDA, 0), Nav(Section.SESSIONS, 1).moved(1, two))
        assertEquals(listOf("s3", "s4", "s5"), sessionRows(sessions(8), page = 1).map { it.title.raw })
        assertEquals(listOf("s6", "s7"), sessionRows(sessions(8), page = 2).map { it.title.raw })
    }

    @Test fun theAppsViewAlwaysEndsWithTheStyleSwitcher() {
        assertEquals(full.apps.size + 1, navShape(full).appEntries)
        assertEquals(1, navShape(SampleData.empty).appEntries)
        val entries = appEntries(full)
        assertEquals(AppEntry.Switcher, entries.last())
        // Most used first, then alphabetical.
        assertEquals(listOf("Tailscale", "Ajustes", "Cronómetro", "Alarma", "Mapas"), entries.filterIsInstance<AppEntry.App>().map { it.app.label })
    }

    @Test fun aShrinkingListPullsThePositionBackInside() {
        assertEquals(Nav(Section.APPS, 1), Nav(Section.APPS, 7).clamped(NavShape(1, 2)))
        assertEquals(Nav(Section.SESSIONS, 0), Nav(Section.SESSIONS, 2).clamped(NavShape(1, 2)))
        assertEquals(Nav(Section.DAY, 0), Nav(Section.DAY, 0).clamped(NavShape(1, 2)))
    }

    @Test fun theIndicatorHasOnePipPerSection() {
        assertEquals(5, Section.entries.size)
        assertEquals(3, Section.DAY.ordinal)
    }

    // --- sessions -----------------------------------------------------------------------------

    @Test fun sessionRowsSayTheStatusInPlainWords() {
        val asking = sessionRows(claude(MascotMood.ASKING))
        assertEquals(raw("launcher del reloj"), asking[0].title)
        assertEquals(res(R.string.style_companero_status_asking_for, "Bash"), asking[0].status)
        assertEquals(Tone.URGENT, asking[0].tone)
        assertEquals(res(R.string.style_companero_status_idle), asking[1].status)
        assertEquals(Tone.QUIET, asking[1].tone)

        val working = sessionRows(claude(MascotMood.WORKING))
        assertEquals(res(R.string.style_companero_status_working_on, "Edit"), working[0].status)
        assertEquals(Tone.BUSY, working[0].tone)

        assertEquals(res(R.string.style_companero_waits), sessionRows(claude(MascotMood.WAITING))[0].status)
        assertEquals(Tone.URGENT, sessionRows(claude(MascotMood.WAITING))[0].tone)
        assertEquals(res(R.string.style_companero_status_done), sessionRows(claude(MascotMood.DONE))[0].status)
    }

    @Test fun theLegacyStatusTextIsNeverShownAsIfItWereFresh() {
        // SampleData.full carries "hace 22 min" as status: nothing on the watch can know that.
        assertEquals(res(R.string.style_companero_status_idle), sessionRows(full)[0].status)
    }

    @Test fun everyReasonForNoSessionsHasItsOwnHonestWords() {
        fun empty(link: ClaudeLink) = sessionsEmpty(ClaudeState(link))
        assertEquals(res(R.string.style_companero_not_installed), empty(ClaudeLink.NOT_INSTALLED)!!.headline)
        assertEquals(res(R.string.style_companero_denied), empty(ClaudeLink.DENIED)!!.headline)
        assertEquals(res(R.string.style_companero_unreachable), empty(ClaudeLink.UNREACHABLE)!!.headline)
        assertEquals(MascotPose.UNPLUGGED, empty(ClaudeLink.UNREACHABLE)!!.pose)
        assertEquals(res(R.string.style_companero_none), empty(ClaudeLink.SILENT)!!.headline)
        assertEquals(res(R.string.style_companero_none_silent), empty(ClaudeLink.SILENT)!!.detail)
        assertEquals(res(R.string.style_companero_none_online), empty(ClaudeLink.ONLINE)!!.detail)
        assertEquals(res(R.string.style_companero_unknown), empty(ClaudeLink.UNKNOWN)!!.headline)
        assertNull(sessionsEmpty(full.claudeState))
        val headlines = ClaudeLink.entries.map { empty(it)!!.headline to empty(it)!!.detail }
        assertEquals(headlines.size, headlines.toSet().size)
    }

    // --- agenda and day -----------------------------------------------------------------------

    @Test fun theAgendaListsWhenAndWhat() {
        val allDay = CalendarEvent("Puente", now.toLocalDate().atStartOfDay(now.zone), now.toLocalDate().plusDays(1).atStartOfDay(now.zone), allDay = true)
        val ongoing = CalendarEvent("Standup", now.minusMinutes(10), now.plusMinutes(20))
        val tomorrow = CalendarEvent("Tren", now.plusDays(1).withHour(9).withMinute(10), now.plusDays(1).withHour(10).withMinute(0))
        val agenda = agenda(full.copy(events = listOf(allDay, ongoing) + full.events!! + tomorrow))
        assertEquals(listOf("Puente", "Standup", "Revisión de sprint"), agenda.rows.map { it.title })
        assertEquals(res(R.string.style_companero_all_day), agenda.rows[0].time)
        assertEquals(res(R.string.style_companero_agenda_now), agenda.rows[1].time)
        assertEquals(raw("17:30"), agenda.rows[2].time)
        // Nothing is announced that the bezel cannot reach: five events are two pages.
        assertEquals(2, agenda.pages)
        val second = agenda(full.copy(events = listOf(allDay, ongoing) + full.events!! + tomorrow), page = 1)
        assertEquals(listOf("Cena con Lucía", "Tren"), second.rows.map { it.title })
        assertEquals(res(R.string.style_companero_agenda_tomorrow, "09:10"), second.rows[1].time)
        assertNull(agenda.single)
        assertEquals(res(R.string.style_companero_agenda_tomorrow, "09:10"), agenda(full.copy(events = listOf(tomorrow))).rows[0].time)
    }

    @Test fun anEmptyAgendaIsHonestAboutWhy() {
        assertEquals(res(R.string.style_companero_free), agenda(full.copy(events = emptyList())).empty!!.headline)
        assertEquals(res(R.string.style_companero_no_access), agenda(SampleData.empty).empty!!.headline)
        assertEquals(MascotPose.ASKING, agenda(SampleData.empty).empty!!.pose)
        val silent = agenda(SampleData.empty.copy(permissions = Permissions(calendar = true))).empty!!
        assertEquals(res(R.string.style_companero_no_calendar), silent.headline)
        assertEquals(MascotPose.UNPLUGGED, silent.pose)
        assertTrue(agenda(SampleData.empty).canGrant)
        assertFalse(agenda(SampleData.empty.copy(permissions = Permissions(calendar = true))).canGrant)
        assertNull(agenda(full).empty)
    }

    @Test fun theDayShowsOnlyWhatIsKnown() {
        val day = dayRows(full, conditionLabel = "despejado")
        assertEquals(listOf(DayIcon.SUN, DayIcon.BATTERY, DayIcon.STEPS), day.map { it.icon })
        assertEquals(listOf("9°", "62 %", "4.812"), day.map { it.value })
        assertEquals(raw("despejado"), day[0].label)
        assertEquals(res(R.string.style_companero_battery), day[1].label)
        assertEquals(res(R.string.style_companero_steps), day[2].label)

        val nothing = dayRows(SampleData.empty, conditionLabel = null)
        assertEquals(listOf(null, null, null), nothing.map { it.value })
        assertEquals(res(R.string.style_companero_weather_unknown), nothing[0].label)
        assertEquals(res(R.string.style_companero_battery_unknown), nothing[1].label)
        assertEquals(res(R.string.style_companero_steps_grant), nothing[2].label)
        assertTrue(nothing[2].grants)
        val granted = dayRows(SampleData.empty.copy(permissions = Permissions(activity = true)), null)
        assertEquals(res(R.string.style_companero_steps_unknown), granted[2].label)
        assertFalse(granted[2].grants)
    }

    @Test fun theDaySaysChargingAndCountsOneStep() {
        val day = dayRows(full.copy(battery = Battery(100, charging = true), steps = 1), "lluvia")
        assertEquals(res(R.string.style_companero_battery_charging), day[1].label)
        assertEquals(res(R.string.style_companero_step), day[2].label)
        assertEquals(DayIcon.BOLT, day[1].icon)
    }

    // --- scene --------------------------------------------------------------------------------

    @Test fun theLampIsOnOnlyWhileASessionWorksAndTheMoonIsOutAtNight() {
        assertTrue(scene(claude(MascotMood.WORKING)).lampOn)
        assertFalse(scene(claude(MascotMood.IDLE)).lampOn)
        assertFalse(scene(claude(MascotMood.ASKING)).lampOn)
        assertFalse(scene(full).moon)
        val night = claude(MascotMood.IDLE).copy(now = now.withHour(23).withMinute(30))
        assertTrue(scene(night).moon)
        assertEquals(MascotPose.SLEEPING, scene(night).pose)
        assertEquals(MascotPose.TYPING, scene(claude(MascotMood.WORKING).copy(now = now.withHour(2))).pose)
        assertEquals(MascotPose.ASKING, scene(claude(MascotMood.ASKING)).pose)
    }

    @Test fun theAmbientBlockMovesALittleEachMinuteAndStaysClose() {
        val shifts = (0 until 60).map { ambientShift(it) }
        assertTrue(shifts.toSet().size >= 4)
        assertTrue(shifts.all { (x, y) -> x in -4..4 && y in -4..4 })
        assertTrue((0 until 59).all { shifts[it] != shifts[it + 1] })
    }

    // --- legibility ---------------------------------------------------------------------------

    @Test fun everyTextColourReadsOnBlack() {
        CompaneroColors.text.forEach { (name, colour) ->
            assertTrue("$name: ${contrastOnBlack(colour)}", contrastOnBlack(colour) >= 4.5)
        }
        assertEquals(21.0, contrastOnBlack(0xFFFFFFFF), 0.01)
    }

    @Test fun everyTextSizeRespectsTheFloors() {
        val pxPerSp = LauncherType.PX_PER_SP
        CompaneroType.sizes.forEach { (name, size) ->
            assertTrue("$name is ${size.px} px", size.px >= LauncherType.MIN_TEXT_SP * pxPerSp)
            assertTrue("$name weighs ${size.weight}", size.weight >= 500)
            if (size.reading) assertTrue("$name is ${size.px} px", size.px >= LauncherType.READING_TEXT_SP * pxPerSp)
        }
        assertTrue(CompaneroType.sizes.getValue("headline").px >= 18 * pxPerSp)
        assertTrue(CompaneroType.sizes.getValue("time").px >= 72f)
        assertTrue(CompaneroLayout.TOUCH_MIN >= 64f)
        assertTrue(CompaneroLayout.ROW_HEIGHT >= CompaneroLayout.TOUCH_MIN)
    }

    @Test fun fontScaleGrowsTextAtMostFifteenPercentAndNeverShrinksIt() {
        assertEquals(1f, CompaneroLayout.textScale(0.85f), 0f)
        assertEquals(1.15f, CompaneroLayout.textScale(1.3f), 0f)
        assertEquals(1.1f, CompaneroLayout.textScale(1.1f), 0f)
        assertEquals(1f, CompaneroLayout.textScale(Float.NaN), 0f)
    }

    @Test fun aRowOfTextStaysInsideTheRoundScreen() {
        // The widest row sits at the middle; rows near the top and bottom get narrower.
        assertTrue(CompaneroLayout.safeWidth(170f, 190f) > 300f)
        assertTrue(CompaneroLayout.safeWidth(20f, 50f) < 220f)
        assertEquals(CompaneroLayout.safeWidth(20f, 50f), CompaneroLayout.safeWidth(310f, 340f), 0.01f)
    }

    // --- second pass: words for every state, poses that agree with them ------------------------

    @Test fun aToolNameLosesItsMcpPrefix() {
        assertEquals("Bash", toolLabel("Bash"))
        assertEquals("execute sql", toolLabel("mcp__postgres__execute_sql"))
        assertEquals("postgres", toolLabel("mcp__postgres"))
        assertEquals("MCP", toolLabel("mcp__"))
        assertEquals("WebFetch", toolLabel(" WebFetch "))
        val asks = ClaudeSession("api", "", state = ClaudeStatus.WAITING, activity = "mcp__postgres__execute_sql", pendingUntil = Instant.from(now).plusSeconds(30))
        val state = full.copy(claudeState = ClaudeState(ClaudeLink.ONLINE, listOf(asks)))
        assertEquals(res(R.string.style_companero_status_asking_for, "execute sql"), nowCard(state).detail)
        // The same words on the home view and in the list.
        assertEquals(nowCard(state).detail, sessionRows(state)[0].status)
    }

    @Test fun aSessionWithoutARealNameSaysSo() {
        val odd = ClaudeSession("???", "", state = ClaudeStatus.WAITING)
        val state = full.copy(claudeState = ClaudeState(ClaudeLink.ONLINE, listOf(odd)))
        assertEquals(res(R.string.style_companero_unnamed), sessionRows(state)[0].title)
        assertEquals(res(R.string.style_companero_unnamed), nowCard(state).headline)
        assertEquals(raw("te espera"), ambientLine(state))
    }

    @Test fun theSessionsKeepTheirWordsWhileTheCardTalksAboutTheCalendar() {
        assertEquals(res(R.string.style_companero_free_unreachable), homeStatus(claude(MascotMood.UNREACHABLE)))
        assertEquals(res(R.string.style_companero_free_working, "launcher del reloj"), homeStatus(claude(MascotMood.WORKING)))
        assertEquals(res(R.string.style_companero_free_done, "notas del viaje"), homeStatus(claude(MascotMood.DONE)))
        assertNull(homeStatus(claude(MascotMood.IDLE)))
        assertNull(homeStatus(claude(MascotMood.NONE)))
        // A session that needs the user is the card itself, and "nada pendiente" carries the line as its own.
        assertNull(homeStatus(claude(MascotMood.ASKING)))
        assertNull(homeStatus(claude(MascotMood.UNREACHABLE).copy(events = emptyList())))
        // Without a calendar too.
        assertEquals(res(R.string.style_companero_free_unreachable), homeStatus(claude(MascotMood.UNREACHABLE).copy(events = null)))
        val denied = full.copy(claudeState = ClaudeState(ClaudeLink.DENIED))
        assertEquals(res(R.string.style_companero_free_denied), homeStatus(denied))
    }

    @Test fun aFinishedTurnSpeaksEvenWhenItCannotSayWhose() {
        val done = claude(MascotMood.DONE)
        val two = done.claudeState.copy(sessions = done.claudeState.sessions + ClaudeSession("blog", "", state = ClaudeStatus.IDLE))
        val state = done.copy(claudeState = two)
        assertEquals(MascotMood.DONE, state.mascotMood)
        assertEquals(res(R.string.style_companero_free_done_some), homeStatus(state))
        assertEquals(res(R.string.style_companero_free_done_some), nowCard(state.copy(events = emptyList())).detail)
    }

    @Test fun theAlwaysOnLineNeverHidesTheLinkOrAFinishedTurn() {
        val free = emptyList<CalendarEvent>()
        assertEquals(res(R.string.style_companero_free_unreachable), ambientLine(claude(MascotMood.UNREACHABLE).copy(events = free)))
        assertEquals(res(R.string.style_companero_free_unreachable), ambientLine(claude(MascotMood.UNREACHABLE).copy(events = null)))
        // With an event coming the event stays: it is the one line there is.
        assertEquals(res(R.string.style_companero_ambient_event, "17:30", "Revisión de sprint"), ambientLine(claude(MascotMood.UNREACHABLE)))
        assertEquals(res(R.string.style_companero_free_done, "notas del viaje"), ambientLine(claude(MascotMood.DONE).copy(events = free)))
        assertTrue(ambientKeepsEnd(claude(MascotMood.ASKING)))
        assertFalse(ambientKeepsEnd(full))
        assertEquals("vie 11", ambientDate(full))
    }

    @Test fun theAlwaysOnLineSaysNowAndTomorrowLikeTheHomeView() {
        val ongoing = CalendarEvent("Standup", now.minusMinutes(10), now.plusMinutes(20))
        assertEquals(res(R.string.style_companero_ambient_event_now, "Standup"), ambientLine(full.copy(events = listOf(ongoing))))
        val train = CalendarEvent("Tren", now.plusDays(1).withHour(9).withMinute(10), now.plusDays(1).withHour(10).withMinute(0))
        assertEquals(res(R.string.style_companero_ambient_event_tomorrow, "09:10", "Tren"), ambientLine(full.copy(events = listOf(train))))
    }

    @Test fun allDayEventsAreDatedAndCountAsSomethingPending() {
        val today = now.toLocalDate().atStartOfDay(now.zone)
        val bridge = CalendarEvent("Puente", today, today.plusDays(1), allDay = true)
        val holiday = CalendarEvent("Festivo", today.plusDays(1), today.plusDays(2), allDay = true)
        val both = agenda(full.copy(events = listOf(bridge, holiday)))
        assertEquals(res(R.string.style_companero_all_day), both.rows[0].time)
        assertEquals(res(R.string.style_companero_all_day_tomorrow), both.rows[1].time)
        // The home view and the agenda agree: an all-day event is not "nada pendiente".
        val card = nowCard(full.copy(events = listOf(bridge)))
        assertEquals(NowKind.EVENT, card.kind)
        assertEquals(raw("Puente"), card.headline)
        assertEquals(res(R.string.style_companero_all_day), card.detail)
        assertEquals(NowAction.OPEN_AGENDA, card.action)
        assertEquals(res(R.string.style_companero_all_day_tomorrow), nowCard(full.copy(events = listOf(holiday))).detail)
        // A timed event still comes first.
        assertEquals(raw("Revisión de sprint"), nowCard(full.copy(events = listOf(bridge) + full.events!!)).headline)
    }

    @Test fun theOnlyEventGetsTheWholeAgenda() {
        val dentist = CalendarEvent("Dentista", now.withHour(18).withMinute(30), now.withHour(19).withMinute(30))
        val single = agenda(full.copy(events = listOf(dentist))).single!!
        assertEquals("Dentista", single.title)
        assertEquals(res(R.string.style_companero_event_at, "18:30", "en 1 h 50"), single.time)
        assertNull(agenda(full).single)
    }

    @Test fun theAgendaHasOneBezelStopPerPage() {
        fun events(n: Int) = full.copy(events = List(n) { CalendarEvent("e$it", now.plusHours(1L + it), now.plusHours(2L + it)) })
        assertEquals(1, navShape(events(0)).agendaPages)
        assertEquals(1, navShape(events(3)).agendaPages)
        assertEquals(2, navShape(events(4)).agendaPages)
        assertEquals(1, navShape(SampleData.empty).agendaPages)
        val two = NavShape(sessionPages = 1, appEntries = 1, agendaPages = 2)
        assertEquals(Nav(Section.AGENDA, 1), Nav(Section.AGENDA, 0).moved(1, two))
        assertEquals(Nav(Section.DAY, 0), Nav(Section.AGENDA, 1).moved(1, two))
        assertEquals(2, two.stops(Section.AGENDA))
        assertEquals(listOf("e3"), agenda(events(4), page = 1).rows.map { it.title })
        // Events that are over do not count.
        val past = CalendarEvent("ayer", now.minusHours(3), now.minusHours(2))
        assertEquals(1, navShape(events(3).let { it.copy(events = listOf(past) + it.events!!) }).agendaPages)
    }

    @Test fun thePoseAgreesWithTheWords() {
        // A session's mood first.
        assertEquals(MascotPose.UNPLUGGED, homePose(claude(MascotMood.UNREACHABLE)))
        assertEquals(MascotPose.WAVING, homePose(claude(MascotMood.WAITING)))
        assertEquals(MascotPose.CELEBRATING, homePose(claude(MascotMood.DONE)))
        // By day it is never asleep: with nothing running it keeps busy.
        assertEquals(MascotPose.IDLE, homePose(claude(MascotMood.NONE)))
        assertEquals(MascotPose.IDLE, homePose(full.copy(claudeState = ClaudeState(ClaudeLink.NOT_INSTALLED))))
        assertEquals(MascotPose.SLEEPING, homePose(claude(MascotMood.NONE).copy(now = now.withHour(2))))
        // A permission the user can give is asked for; a source that does not answer puzzles it.
        assertEquals(MascotPose.ASKING, homePose(SampleData.empty))
        assertEquals(MascotPose.UNPLUGGED, homePose(SampleData.empty.copy(permissions = Permissions(calendar = true, activity = true))))
        assertEquals(MascotPose.UNPLUGGED, homePose(full.copy(claudeState = ClaudeState(ClaudeLink.DENIED))))
        assertEquals(MascotPose.ASKING, homePose(SampleData.empty.copy(now = now.withHour(2))))
        assertTrue(scene(claude(MascotMood.WAITING)).bubble)
        assertFalse(scene(claude(MascotMood.ASKING)).bubble)
        // Every pose has words for a screen reader.
        assertEquals(MascotPose.entries.size, MascotPose.entries.map(::poseLabel).toSet().size)
    }

    @Test fun anEmptySessionListSleepsOnlyAtNight() {
        fun pose(link: ClaudeLink, night: Boolean = false) = sessionsEmpty(ClaudeState(link), night)!!.pose
        assertEquals(MascotPose.IDLE, pose(ClaudeLink.SILENT))
        assertEquals(MascotPose.SLEEPING, pose(ClaudeLink.SILENT, night = true))
        assertEquals(MascotPose.IDLE, pose(ClaudeLink.ONLINE))
        for (link in listOf(ClaudeLink.NOT_INSTALLED, ClaudeLink.DENIED, ClaudeLink.UNREACHABLE, ClaudeLink.UNKNOWN)) {
            assertEquals(link.name, MascotPose.UNPLUGGED, pose(link))
            assertEquals(link.name, MascotPose.UNPLUGGED, pose(link, night = true))
        }
    }

    @Test fun theDayMascotLivesInTheWeatherUnlessASessionNeedsIt() {
        fun weather(condition: dev.caio.watchlauncher.core.WeatherCondition?, isDay: Boolean = true) =
            full.copy(weather = full.weather!!.copy(condition = condition, isDay = isDay))
        assertEquals(DayScene(MascotPose.IDLE, DayProp.SUN), dayScene(full))
        assertEquals(DayProp.MOON, dayScene(weather(dev.caio.watchlauncher.core.WeatherCondition.CLEAR, isDay = false)).prop)
        assertEquals(DayProp.UMBRELLA, dayScene(weather(dev.caio.watchlauncher.core.WeatherCondition.RAIN)).prop)
        assertEquals(DayProp.STORM, dayScene(weather(dev.caio.watchlauncher.core.WeatherCondition.THUNDERSTORM)).prop)
        assertEquals(DayProp.SNOW, dayScene(weather(dev.caio.watchlauncher.core.WeatherCondition.SNOW)).prop)
        assertEquals(DayProp.CLOUD, dayScene(weather(dev.caio.watchlauncher.core.WeatherCondition.FOG)).prop)
        assertEquals(DayProp.NONE, dayScene(weather(null)).prop)
        assertEquals(DayScene(MascotPose.IDLE, DayProp.NONE), dayScene(SampleData.empty))
        assertEquals(DayScene(MascotPose.ASKING, DayProp.NONE), dayScene(claude(MascotMood.ASKING)))
        assertEquals(DayScene(MascotPose.SLEEPING, DayProp.NONE), dayScene(full.copy(now = now.withHour(2))))
    }

    @Test fun aLowBatteryIsMarkedUnlessItCharges() {
        fun battery(level: Int, charging: Boolean = false) = dayRows(full.copy(battery = Battery(level, charging)), "despejado")[1]
        assertTrue(battery(7).low)
        assertTrue(battery(14).low)
        assertFalse(battery(15).low)
        assertFalse(battery(7, charging = true).low)
    }

    // --- cutting a line -----------------------------------------------------------------------

    /** A line fits when it has at most [n] characters: enough to test where the cut falls. */
    private fun upTo(n: Int): (String) -> Boolean = { it.length <= n }

    @Test fun aLineThatFitsIsLeftAlone() {
        assertEquals("Dentista", ellipsized("Dentista", upTo(8)))
        assertEquals("Dentista", ellipsized("  Dentista ", upTo(8)))
        assertEquals("Dentista", ellipsizedMiddle("Dentista", upTo(8)))
    }

    @Test fun aCutEndsAWordAndNeverLeavesASpaceOrASeparatorHanging() {
        // "Revisión de sprint c…" would fit, but the cut goes back to the end of "sprint".
        assertEquals("Revisión de sprint…", ellipsized("Revisión de sprint con el equipo", upTo(21)))
        assertEquals("pide permiso…", ellipsized("pide permiso · execute sql", upTo(15)))
        assertEquals("migración de la…", ellipsized("migración de la base de datos", upTo(17)))
        assertEquals("Encontrar mi…", ellipsized("Encontrar mi teléfono perdido", upTo(19)))
        // One long word is cut inside: going back would throw the whole line away.
        assertEquals("supercalifragi…", ellipsized("supercalifragilístico", upTo(15)))
        assertEquals("…", ellipsized("abc", upTo(1)))
        for (n in 2..40) {
            val cut = ellipsized("pide permiso · migración de la base de datos de facturación", upTo(n))
            assertTrue(cut, cut.length <= n && cut.endsWith("…") && !cut.endsWith(" …") && !cut.endsWith("·…"))
            assertEquals(cut, 1, cut.count { it == '…' })
        }
    }

    @Test fun aSessionLineKeepsItsStateAndTheEndOfItsName() {
        val line = "pide permiso · migración de la base de datos de facturación"
        assertEquals("pide permiso · migraci…facturación", ellipsizedMiddle(line, upTo(34)))
        assertEquals("te espera · launcher…reloj", ellipsizedMiddle("te espera · launcher del reloj", upTo(26)))
        // With no room for both ends it is a plain cut.
        assertEquals("pide permiso…", ellipsizedMiddle(line, upTo(16)))
    }

    // --- the mascot on the always-on screen and in the headers ---------------------------------

    @Test fun theAlwaysOnMascotKeepsItsFaceItsArmsAndItsAntenna() {
        for (pose in MascotPose.entries) {
            val rows = ambientSprite(pose)
            val cells = rows.joinToString("")
            assertEquals(pose.name, 22, rows.size)
            assertTrue(pose.name, rows.all { it.length == 22 })
            // A filled visor of 8 x 4 with the eyes in it, a contour and limbs of their own.
            assertEquals(pose.name, 32, cells.count { it == AmbientCell.VISOR || it == AmbientCell.EYE })
            assertTrue(pose.name, cells.count { it == AmbientCell.EYE } in 4..12)
            assertTrue(pose.name, cells.count { it == AmbientCell.LINE } >= 30)
            assertTrue(pose.name, cells.count { it == AmbientCell.LIMB } >= 6)
            // Sparse: under a third of the grid, so the screen stays far below its ambient budget.
            assertTrue(pose.name, cells.count { it != AmbientCell.EMPTY } < 22 * 22 / 3)
        }
        // The square antenna tip is filled while its lamp is on.
        assertTrue(ambientSprite(MascotPose.IDLE).take(6).joinToString("").count { it == AmbientCell.MARK } >= 4)
        // The keyboard is a dashed line of keys, not a box.
        val typing = ambientSprite(MascotPose.TYPING)
        assertTrue(typing.any { row -> Regex("(a\\.){5,}").containsMatchIn(row) })
        assertTrue(typing.none { row -> Regex("[osk]{10,}").containsMatchIn(row) })
        // Each pose is its own drawing.
        assertEquals(MascotPose.entries.size, MascotPose.entries.map(::ambientSprite).toSet().size)
    }

    @Test fun theHeadIsFoundFromTheVisor() {
        for (pose in MascotPose.entries) {
            val crop = headCrop(pose)
            assertEquals(pose.name, 14, crop.columns)
            assertTrue(pose.name, crop.rows in 11..13)
            assertTrue(pose.name, crop.left >= 0 && crop.left + crop.columns <= 22 && crop.top + crop.rows <= 22)
        }
    }

    @Test fun rowsGrowApartWithTheFontScale() {
        assertEquals(72f, CompaneroLayout.rowPitch(1f), 0.01f)
        assertEquals(80f, CompaneroLayout.rowPitch(1.15f), 0.01f)
        assertEquals(80f, CompaneroLayout.rowPitch(1.3f), 0.01f)
        // Two lines of a row (30 and 27 px at 1.1 line pitch) always leave a gap before the next row.
        for (scale in listOf(1f, 1.08f, 1.15f)) assertTrue(CompaneroLayout.rowPitch(scale) - (30f + 27f) * scale * 1.1f >= 7f)
    }

    @Suppress("unused")
    private fun unused(state: LauncherState) = state
}
