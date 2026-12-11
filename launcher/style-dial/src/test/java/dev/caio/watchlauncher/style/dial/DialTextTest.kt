package dev.caio.watchlauncher.style.dial

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.HourForecast
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.SampleData
import dev.caio.watchlauncher.core.TechState
import dev.caio.watchlauncher.core.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DialTextTest {
    private val full = SampleData.full
    private val empty = SampleData.empty
    private val now = SampleData.now

    private fun plain(vararg values: String) = values.map { DialText.Plain(it) }
    private fun res(id: Int, vararg args: String) = DialText.Res(id, args.toList())
    private fun quiet(id: Int) = DialLine(res(id), DialTone.DIM)
    private val allowCalendar = DialLine(
        listOf(res(R.string.style_dial_allow_calendar_what)), res(R.string.style_dial_allow_calendar_verb), DialTone.SOFT, leadJoin = " ",
    )

    // --- home ---

    @Test fun todayShowsDateBatteryTimeLightAndTwoRows() {
        val today = todayModel(full)
        assertEquals("VIE 11 DIC", today.date)
        assertEquals("16:40", today.time)
        assertEquals(BatteryBadge(62, charging = false), today.battery)
        assertEquals(DialLine(DialText.Plain("queda 1 h 08 de luz")), today.light)
        assertFalse(today.night)
        assertEquals(
            listOf(
                DialLine(plain("Revisión de sprint"), lead = DialText.Plain("17:30")),
                DialLine(listOf(DialText.Plain("9°"), res(R.string.style_dial_rain_at, "18"))),
            ),
            today.rows,
        )
    }

    @Test fun todayWithNothingAnsweredIsOneQuietLineAndOneOffer() {
        val today = todayModel(empty)
        assertEquals("16:40", today.time)
        assertNull(today.battery)
        assertNull(today.light)
        assertNull(today.ambientLine)
        assertEquals(listOf(quiet(R.string.style_dial_nothing_yet), allowCalendar), today.rows)
        // With the permission granted there is nothing to offer.
        val granted = empty.copy(permissions = Permissions(calendar = true, activity = true))
        assertEquals(listOf(quiet(R.string.style_dial_nothing_yet)), todayModel(granted).rows)
    }

    @Test fun aMissingSourceIsLeftOutInsteadOfApologisedFor() {
        val noWeather = todayModel(full.copy(weather = null))
        assertEquals(listOf(DialLine(plain("Revisión de sprint"), lead = DialText.Plain("17:30"))), noWeather.rows)
        assertNull(todayModel(full.copy(battery = null)).battery)
        assertNull(todayModel(full.copy(daylight = null)).light)
        // The first minutes on the watch: sun times and a free calendar, nothing else yet.
        val early = todayModel(empty.copy(daylight = full.daylight, events = emptyList(), permissions = Permissions(calendar = true)))
        assertEquals(listOf(quiet(R.string.style_dial_free)), early.rows)
    }

    @Test fun theLightLineTurnsToNightAfterSunsetAndBeforeSunrise() {
        assertTrue(todayModel(full.copy(now = now.withHour(21))).night)
        assertTrue(todayModel(full.copy(now = now.withHour(3))).night)
        assertFalse(todayModel(full.copy(now = now.withHour(12))).night)
        assertFalse(todayModel(empty).night)
    }

    @Test fun theBatteryBadgeWarnsWhenLowUnlessCharging() {
        assertTrue(BatteryBadge(15, charging = false).low)
        assertFalse(BatteryBadge(16, charging = false).low)
        assertFalse(BatteryBadge(9, charging = true).low)
    }

    // --- ambient ---

    @Test fun ambientKeepsTheNextEventOnlyWhenItIsNear() {
        // 17:30 is 50 minutes away.
        val near = todayModel(full)
        assertEquals(DialLine(plain("Revisión de sprint"), lead = DialText.Plain("17:30")), near.ambientLine)
        assertFalse(near.ambientIsLight)
        // At noon the same event is more than two hours away: the light line stays instead.
        val far = todayModel(full.copy(now = now.withHour(12).withMinute(10)))
        assertEquals(far.light, far.ambientLine)
        assertTrue(far.ambientIsLight)
        // An event that is on now counts as near.
        val on = todayModel(full.copy(now = now.withHour(17).withMinute(41)))
        assertEquals(DialLine(plain("Revisión de sprint"), lead = res(R.string.style_dial_now)), on.ambientLine)
    }

    @Test fun ambientNeverShowsAPromptOrAnEmptyState() {
        assertNull(todayModel(empty).ambientLine)
        val free = todayModel(full.copy(events = emptyList()))
        assertEquals(free.light, free.ambientLine)
        val noPermission = todayModel(full.copy(events = null, permissions = Permissions()))
        assertEquals(noPermission.light, noPermission.ambientLine)
    }

    // --- agenda ---

    @Test fun agendaWithZeroEventsSaysTheDayIsFree() {
        assertEquals(quiet(R.string.style_dial_free), agendaLine(full.copy(events = emptyList()), true))
    }

    @Test fun agendaWithPermissionButNoProviderSaysThereIsNoCalendar() {
        val state = empty.copy(permissions = Permissions(calendar = true))
        assertEquals(quiet(R.string.style_dial_no_calendar), agendaLine(state, true))
    }

    @Test fun agendaWithoutPermissionIsAnOfferAtHomeAndAStatusUnderItsApp() {
        assertEquals(allowCalendar, agendaLine(empty, home = true))
        assertEquals(quiet(R.string.style_dial_calendar_permission), agendaLine(empty, home = false))
        // With other data on screen the offer takes the agenda's row.
        val today = todayModel(full.copy(events = null, permissions = Permissions(activity = true)))
        assertEquals(allowCalendar, today.rows.first())
        assertEquals(2, today.rows.size)
    }

    @Test fun anOngoingEventLeadsWithNowAndEndsWithItsEndTime() {
        val meeting = CalendarEvent("Daily", now.minusMinutes(10), now.plusMinutes(20), location = " ")
        val state = full.copy(events = listOf(meeting))
        assertEquals(DialLine(plain("Daily"), lead = res(R.string.style_dial_now)), agendaLine(state, true))
        assertEquals(
            DialLine(listOf(res(R.string.style_dial_until, "17:00")), tone = DialTone.DIM),
            agendaDetailLine(state),
        )
    }

    @Test fun anAllDayEventShowsWhenNothingHasATime() {
        val holiday = CalendarEvent("Festivo", now.withHour(0).withMinute(0), now.plusDays(1).withHour(0).withMinute(0), allDay = true)
        val state = full.copy(events = listOf(holiday))
        assertEquals(DialLine(plain("Festivo"), lead = res(R.string.style_dial_all_day)), agendaLine(state, true))
        assertNull(agendaDetailLine(state))
    }

    @Test fun theDetailOfTheNextEventIsHowLongUntilItAndWhere() {
        assertEquals(DialLine(plain("en 50 min", "Meet"), tone = DialTone.DIM), agendaDetailLine(full))
        assertNull(agendaDetailLine(empty))
    }

    // --- weather ---

    private fun withHourly(hours: List<HourForecast>, condition: WeatherCondition? = WeatherCondition.CLEAR) =
        full.copy(weather = full.weather!!.copy(hourly = hours, condition = condition))

    @Test fun weatherWithoutRainAheadNamesTheSky() {
        val state = withHourly(emptyList())
        assertEquals(DialLine(listOf(DialText.Plain("9°"), res(WeatherCondition.CLEAR.labelRes))), weatherLine(state))
    }

    @Test fun weatherWithRainThisHourSaysNow() {
        val state = withHourly(listOf(HourForecast(now.toLocalDateTime().withMinute(0), 9.0, 80, WeatherCondition.RAIN)))
        assertEquals(DialLine(listOf(DialText.Plain("9°"), res(R.string.style_dial_rain_now))), weatherLine(state))
    }

    @Test fun weatherWithAnUnknownSkyIsJustTheTemperature() {
        assertEquals(DialLine(plain("9°")), weatherLine(withHourly(emptyList(), condition = null)))
    }

    @Test fun weatherRangeNeedsBothExtremes() {
        assertEquals(DialLine(res(R.string.style_dial_max_min, "14°", "3°"), DialTone.DIM), weatherRangeLine(full))
        assertNull(weatherRangeLine(full.copy(weather = full.weather!!.copy(minC = null))))
        assertNull(weatherRangeLine(empty))
    }

    @Test fun unknownWeatherIsNoLineAtAll() {
        assertNull(weatherLine(empty))
    }

    // --- battery ---

    @Test fun theBatteryRowOfSettingsIsLabelledAndWarnsWhenLow() {
        assertEquals(DialLine(listOf(res(R.string.style_dial_battery, "62 %"))), batteryLine(Battery(62, charging = false)))
        assertEquals(DialTone.WARN, batteryLine(Battery(15, charging = false))!!.tone)
        assertEquals(
            DialLine(listOf(res(R.string.style_dial_battery, "9 %"), res(R.string.style_dial_charging))),
            batteryLine(Battery(9, charging = true)),
        )
        assertNull(batteryLine(null))
    }

    // --- apps ---

    private fun app(label: String, pkg: String, launches: Int = 0) = AppInfo(label, pkg, "Main", launches)

    @Test fun appsWithLiveDataAreRecognised() {
        assertEquals(AppKind.TAILSCALE, appKind(app("Tailscale", "com.tailscale.ipn")))
        assertEquals(AppKind.ROOT, appKind(app("Root", "dev.caio.rootctl")))
        assertEquals(AppKind.WEATHER, appKind(app("Tiempo", "com.google.android.wearable.weather")))
        assertEquals(AppKind.WEATHER, appKind(app("El tiempo", "es.aemet.app")))
        assertEquals(AppKind.CALENDAR, appKind(app("Agenda", "com.google.android.wearable.app")))
        assertEquals(AppKind.CALENDAR, appKind(app("Calendar", "com.google.android.calendar")))
        assertEquals(AppKind.SETTINGS, appKind(app("Ajustes", "com.android.settings")))
        assertEquals(AppKind.CLAUDE, appKind(app("Claude", "com.anthropic.claude")))
        assertEquals(AppKind.HEALTH, appKind(app("Fit", "com.google.android.apps.fitness")))
        assertEquals(AppKind.OTHER, appKind(app("Mapas", "com.google.android.apps.maps")))
        assertEquals(AppKind.OTHER, appKind(app("Tiempos de vuelta", "com.example.laps")))
    }

    @Test fun anOrdinaryAppShowsItsNameAndItsPillAndNoFiller() {
        val model = slotModel(DialSlot.App(app("Mapas", "maps", 2)), full)!!
        assertEquals(DialText.Plain("Mapas"), model.title)
        assertEquals(emptyList<DialLine>(), model.rows)
        assertEquals(res(R.string.style_dial_open), model.action)
        // However often it was opened: the count says nothing about the day.
        assertEquals(model.rows, slotModel(DialSlot.App(app("Mapas", "maps", 0)), empty)!!.rows)
    }

    private fun model(label: String, pkg: String, state: LauncherState) = slotModel(DialSlot.App(app(label, pkg)), state)!!

    @Test fun theWeatherAppShowsTheForecastAndTheRange() {
        val m = model("Tiempo", "com.weather", full)
        assertEquals(listOf(weatherLine(full), weatherRangeLine(full)), m.rows)
        assertEquals(listOf(quiet(R.string.style_dial_no_weather)), model("Tiempo", "com.weather", empty).rows)
    }

    @Test fun theCalendarAppShowsTheNextEvent() {
        val m = model("Agenda", "com.calendar", full)
        assertEquals(
            listOf(
                DialLine(plain("Revisión de sprint"), lead = DialText.Plain("17:30")),
                DialLine(plain("en 50 min", "Meet"), tone = DialTone.DIM),
            ),
            m.rows,
        )
        val free = model("Agenda", "com.calendar", full.copy(events = emptyList()))
        assertEquals(listOf(quiet(R.string.style_dial_free)), free.rows)
    }

    @Test fun tailscaleShowsTheTunnelAndADownTunnelIsTheLoudState() {
        val up = model("Tailscale", "com.tailscale.ipn", full)
        assertEquals(
            listOf(
                DialLine(res(R.string.style_dial_tunnel_up), DialTone.OK),
                DialLine(DialText.Plain("100.84.12.7"), DialTone.DIM, mono = true),
            ),
            up.rows,
        )
        assertEquals(listOf(DialLine(res(R.string.style_dial_tunnel_down), DialTone.WARN)), model("Tailscale", "com.tailscale.ipn", empty).rows)
    }

    @Test fun rootShowsTheLockAndWarnsWhenOpen() {
        assertEquals(DialLine(res(R.string.style_dial_root_locked), DialTone.OK), model("Root", "dev.caio.rootctl", full).rows[0])
        val open = full.copy(tech = TechState(rootLock = RootLock.OPEN))
        val m = model("Root", "dev.caio.rootctl", open)
        assertEquals(listOf(DialLine(res(R.string.style_dial_root_open), DialTone.WARN), quiet(R.string.style_dial_no_wifi)), m.rows)
        assertEquals(quiet(R.string.style_dial_root_unknown), model("Root", "dev.caio.rootctl", empty).rows[0])
    }

    @Test fun settingsShowTheLabelledBatteryAndTheWifiAddressInMono() {
        val m = model("Ajustes", "com.android.settings", full)
        assertEquals(
            listOf(DialLine(listOf(res(R.string.style_dial_battery, "62 %"))), DialLine(DialText.Plain("192.168.1.42"), DialTone.DIM, mono = true)),
            m.rows,
        )
        // An unknown battery is left out, never drawn as a dash.
        assertEquals(listOf(quiet(R.string.style_dial_no_wifi)), model("Ajustes", "com.android.settings", empty).rows)
    }

    @Test fun aMissingPermissionIsOneStatusLineAndThePillAsksForIt() {
        val fit = model("Fit", "com.fitness", empty)
        assertEquals(listOf(quiet(R.string.style_dial_steps_permission)), fit.rows)
        assertEquals(res(R.string.style_dial_allow), fit.action)
        val agenda = model("Agenda", "com.calendar", empty)
        assertEquals(listOf(quiet(R.string.style_dial_calendar_permission)), agenda.rows)
        assertEquals(res(R.string.style_dial_allow), agenda.action)
        // Granted but still unknown: nothing to ask for, the pill opens the app.
        val granted = empty.copy(permissions = Permissions(calendar = true, activity = true))
        assertEquals(res(R.string.style_dial_open), model("Fit", "com.fitness", granted).action)
        assertEquals(listOf(quiet(R.string.style_dial_no_steps)), model("Fit", "com.fitness", granted).rows)
        assertEquals(listOf(quiet(R.string.style_dial_no_calendar)), model("Agenda", "com.calendar", granted).rows)
    }

    @Test fun claudeAndStepsShowTheirDatum() {
        val claude = model("Claude", "com.anthropic.claude", full)
        assertEquals(DialLine(DialText.Plain("launcher")), claude.rows[0])
        assertEquals(DialLine(DialText.Plain("hace 22 min"), DialTone.DIM), claude.rows[1])
        assertEquals(listOf(quiet(R.string.style_dial_no_session)), model("Claude", "com.anthropic.claude", empty).rows)
        assertEquals(listOf(DialLine(DialText.Plain("4.812 pasos"))), model("Fit", "com.fitness", full).rows)
    }

    @Test fun theStatusOfAClaudeSessionIsSaidInAFixedVocabulary() {
        fun dim(vararg parts: DialText) = DialLine(parts.toList(), tone = DialTone.DIM)
        assertEquals(
            dim(res(R.string.style_dial_claude_waiting), DialText.Plain("hace 22 min")),
            claudeStatus("esperando tu respuesta desde hace 22 min"),
        )
        assertEquals(dim(res(R.string.style_dial_claude_working)), claudeStatus("Trabajando en ello"))
        assertEquals(dim(res(R.string.style_dial_claude_done), DialText.Plain("hace 1 h 05")), claudeStatus("terminado hace 1 h 05"))
        // Anything else is shown as it comes.
        assertEquals(dim(DialText.Plain("sin conexión")), claudeStatus(" sin conexión "))
    }

    // --- the other slots ---

    @Test fun theStyleSwitcherSlotInvitesToChoose() {
        val m = slotModel(DialSlot.Styles, empty)
        assertNotNull(m)
        assertEquals(res(R.string.style_dial_styles), m!!.title)
        assertEquals(1, m.rows.size)
        assertEquals(res(R.string.style_dial_choose), m.action)
    }

    @Test fun todayHasNoSlotModelBecauseItHasItsOwnScreen() {
        assertNull(slotModel(DialSlot.Today, full))
    }
}
