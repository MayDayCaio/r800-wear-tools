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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DialTextTest {
    private val full = SampleData.full
    private val empty = SampleData.empty
    private val now = SampleData.now

    private fun plain(vararg values: String) = values.map { DialText.Plain(it) }
    private fun res(id: Int, vararg args: String) = DialText.Res(id, args.toList())
    private fun emptyState(id: Int) = DialLine(res(id), DialTone.DIM)

    // --- home ---

    @Test fun todayShowsDateTimeLightNextEventWeatherAndBattery() {
        val today = todayModel(full)
        assertEquals("VIE 11 DIC", today.date)
        assertEquals("16:40", today.time)
        assertEquals(DialLine(DialText.Plain("queda 1 h 08 de luz")), today.light)
        assertEquals(DialLine(plain("Revisión de sprint"), lead = DialText.Plain("17:30")), today.agenda)
        assertEquals(DialLine(listOf(DialText.Plain("9°"), res(R.string.style_dial_rain_at, "18"))), today.weather)
        assertEquals(DialLine(plain("62 %"), tone = DialTone.DIM), today.battery)
    }

    @Test fun todayWithNothingAnsweredIsAllEmptyStatesAndNoNumbers() {
        val today = todayModel(empty)
        assertEquals("16:40", today.time)
        assertEquals(emptyState(R.string.style_dial_no_light), today.light)
        assertEquals(emptyState(R.string.style_dial_calendar_permission_tap), today.agenda)
        assertEquals(emptyState(R.string.style_dial_no_weather), today.weather)
        assertEquals(emptyState(R.string.style_dial_no_battery), today.battery)
    }

    // --- agenda ---

    @Test fun agendaWithZeroEventsSaysTheDayIsFree() {
        assertEquals(emptyState(R.string.style_dial_free), agendaLine(full.copy(events = emptyList()), true))
    }

    @Test fun agendaWithPermissionButNoProviderSaysUnavailable() {
        val state = empty.copy(permissions = Permissions(calendar = true))
        assertEquals(emptyState(R.string.style_dial_no_calendar), agendaLine(state, true))
    }

    @Test fun agendaWithoutPermissionOffersTheTapOnlyOnTheHomeScreen() {
        assertEquals(emptyState(R.string.style_dial_calendar_permission_tap), agendaLine(empty, offerPermission = true))
        assertEquals(emptyState(R.string.style_dial_calendar_permission), agendaLine(empty, offerPermission = false))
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

    // --- battery ---

    @Test fun batteryWarnsWhenLowUnlessCharging() {
        assertEquals(DialTone.WARN, batteryLine(Battery(15, charging = false), DialTone.DIM).tone)
        assertEquals(DialTone.DIM, batteryLine(Battery(16, charging = false), DialTone.DIM).tone)
        assertEquals(
            DialLine(listOf(DialText.Plain("9 %"), res(R.string.style_dial_charging)), tone = DialTone.DIM),
            batteryLine(Battery(9, charging = true), DialTone.DIM),
        )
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

    @Test fun anOrdinaryAppShowsHowOftenItWasOpened() {
        assertEquals(emptyState(R.string.style_dial_never_opened), usageLine(app("Mapas", "maps")))
        assertEquals(DialLine(res(R.string.style_dial_opened_once), DialTone.DIM), usageLine(app("Mapas", "maps", 1)))
        assertEquals(DialLine(res(R.string.style_dial_opened_times, "1.204"), DialTone.DIM), usageLine(app("Mapas", "maps", 1204)))
        val model = slotModel(DialSlot.App(app("Mapas", "maps", 2)), full)!!
        assertEquals(DialText.Plain("Mapas"), model.title)
        assertEquals(DialLine(res(R.string.style_dial_opened_times, "2"), DialTone.DIM), model.primary)
        assertNull(model.secondary)
        assertEquals(res(R.string.style_dial_open), model.action)
    }

    private fun model(label: String, pkg: String, state: LauncherState) = slotModel(DialSlot.App(app(label, pkg)), state)!!

    @Test fun theWeatherAppShowsTheForecastAndTheRange() {
        val m = model("Tiempo", "com.weather", full)
        assertEquals(weatherLine(full), m.primary)
        assertEquals(weatherRangeLine(full), m.secondary)
        val offline = model("Tiempo", "com.weather", empty)
        assertEquals(emptyState(R.string.style_dial_no_weather), offline.primary)
        assertEquals(emptyState(R.string.style_dial_never_opened), offline.secondary)
    }

    @Test fun theCalendarAppShowsTheNextEvent() {
        val m = model("Agenda", "com.calendar", full)
        assertEquals(DialLine(plain("Revisión de sprint"), lead = DialText.Plain("17:30")), m.primary)
        assertEquals(DialLine(plain("en 50 min", "Meet"), tone = DialTone.DIM), m.secondary)
        assertEquals(emptyState(R.string.style_dial_calendar_permission), model("Agenda", "com.calendar", empty).primary)
    }

    @Test fun tailscaleShowsTheTunnel() {
        val up = model("Tailscale", "com.tailscale.ipn", full)
        assertEquals(DialLine(res(R.string.style_dial_tunnel_up), DialTone.OK), up.primary)
        assertEquals(DialLine(DialText.Plain("100.84.12.7"), DialTone.DIM), up.secondary)
        assertEquals(emptyState(R.string.style_dial_tunnel_down), model("Tailscale", "com.tailscale.ipn", empty).primary)
    }

    @Test fun rootShowsTheLockAndWarnsWhenOpen() {
        assertEquals(DialLine(res(R.string.style_dial_root_locked), DialTone.OK), model("Root", "dev.caio.rootctl", full).primary)
        val open = full.copy(tech = TechState(rootLock = RootLock.OPEN))
        val m = model("Root", "dev.caio.rootctl", open)
        assertEquals(DialLine(res(R.string.style_dial_root_open), DialTone.WARN), m.primary)
        assertEquals(emptyState(R.string.style_dial_no_wifi), m.secondary)
        assertEquals(emptyState(R.string.style_dial_root_unknown), model("Root", "dev.caio.rootctl", empty).primary)
    }

    @Test fun settingsShowBatteryAndWifi() {
        val m = model("Ajustes", "com.android.settings", full)
        assertEquals(DialLine(plain("62 %")), m.primary)
        assertEquals(DialLine(DialText.Plain("192.168.1.42"), DialTone.DIM), m.secondary)
        assertEquals(emptyState(R.string.style_dial_no_battery), model("Ajustes", "com.android.settings", empty).primary)
    }

    @Test fun claudeAndStepsHaveEmptyStatesToo() {
        assertEquals(DialLine(DialText.Plain("launcher")), model("Claude", "com.anthropic.claude", full).primary)
        assertEquals(emptyState(R.string.style_dial_no_session), model("Claude", "com.anthropic.claude", empty).primary)
        assertEquals(DialLine(DialText.Plain("4.812 pasos")), model("Fit", "com.fitness", full).primary)
        assertEquals(emptyState(R.string.style_dial_no_steps), model("Fit", "com.fitness", empty).primary)
    }

    // --- the other slots ---

    @Test fun theStyleSwitcherSlotInvitesToChoose() {
        val m = slotModel(DialSlot.Styles, empty)
        assertNotNull(m)
        assertEquals(res(R.string.style_dial_styles), m!!.title)
        assertEquals(res(R.string.style_dial_choose), m.action)
    }

    @Test fun todayHasNoSlotModelBecauseItHasItsOwnScreen() {
        assertNull(slotModel(DialSlot.Today, full))
    }
}
