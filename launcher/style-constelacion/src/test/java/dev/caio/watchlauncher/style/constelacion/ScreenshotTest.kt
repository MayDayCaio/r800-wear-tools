package dev.caio.watchlauncher.style.constelacion

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performRotaryScrollInput
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherTheme
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.SampleData
import dev.caio.watchlauncher.core.TechState
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage
import java.io.File
import java.time.LocalTime
import javax.imageio.ImageIO

/**
 * Renders the real composables on the watch's screen (360 x 360 px at 300 dpi = 192 dp, round) and
 * writes one PNG per state to `launcher/screenshots/constelacion/`, plus contact sheets. The files
 * are for people to look at: nothing is compared, the assertions only cover the interaction.
 *
 * The apps sky is reached the way the user reaches it, by turning the bezel.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "w192dp-h320dp-300dpi")
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class ScreenshotTest {

    @get:Rule(order = 0)
    val registerActivity = object : TestWatcher() {
        override fun starting(description: Description) {
            val app = ApplicationProvider.getApplicationContext<android.app.Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
        }
    }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val launched = ArrayList<String>()
    private var switcherOpened = 0
    private var permissionsAsked = 0
    private val actions = object : LauncherActions {
        override fun launch(app: AppInfo) { launched += app.label }
        override fun openStyleSwitcher() { switcherOpened++ }
        override fun requestPermissions() { permissionsAsked++ }
        override fun refresh() = Unit
    }

    private var shown by mutableStateOf(SampleData.full)

    private fun show(state: LauncherState, fontScale: Float? = null) {
        shown = state
        compose.setContent {
            // The test window has a title bar; the style gets exactly the watch's 192 dp square.
            Box(Modifier.size(192.dp).testTag("watch")) {
                val density = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides
                        androidx.compose.ui.unit.Density(density.density, fontScale ?: density.fontScale),
                ) {
                    LauncherTheme { ConstelacionStyle.Content(shown, actions, Modifier) }
                }
            }
        }
        compose.waitForIdle()
    }

    /** One bezel click per step: positive is clockwise. */
    private fun bezel(steps: Int) {
        repeat(kotlin.math.abs(steps)) {
            compose.onNodeWithTag("watch").performRotaryScrollInput { rotateToScrollVertically(if (steps > 0) 60f else -60f) }
            compose.mainClock.advanceTimeBy(600)
        }
        compose.waitForIdle()
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val file = File(DIR, "$name.png")
        compose.onNodeWithTag("watch").captureRoboImage(file.path)
        roundOff(file)
        SHOTS += name
    }

    // ---- home ----

    @Test fun home() {
        show(SampleData.full)
        shot("home-full")
    }

    @Test fun homeEmpty() {
        show(SampleData.empty)
        shot("home-empty")
    }

    @Test fun homeNight() {
        show(night)
        shot("home-night")
    }

    @Test fun homeNightEmptyAsOnTheDevice() {
        show(
            SampleData.empty.copy(
                now = SampleData.now.withHour(1).withMinute(37),
                daylight = SampleData.full.daylight,
                battery = Battery(41, false),
                steps = 0,
                events = emptyList(),
                permissions = Permissions(calendar = true, activity = true),
            ),
        )
        shot("home-night-free")
    }

    @Test fun homeAmbient() {
        show(SampleData.full.copy(ambient = true))
        shot("home-ambient")
    }

    @Test fun homeAmbientEmpty() {
        show(SampleData.empty.copy(ambient = true))
        shot("home-ambient-empty")
    }

    @Test fun homeNoCalendarPermission() {
        show(SampleData.full.copy(events = null, permissions = Permissions(calendar = false, activity = true)))
        shot("home-no-calendar-permission")
    }

    @Test fun homeNoStepsPermission() {
        show(SampleData.full.copy(steps = null, permissions = Permissions(calendar = true, activity = false)))
        shot("home-no-steps-permission")
    }

    @Test fun homeNoWeatherNoSteps() {
        show(SampleData.full.copy(weather = null, steps = null))
        shot("home-no-weather-no-steps")
    }

    @Test fun homeFreeDay() {
        show(SampleData.full.copy(events = emptyList()))
        shot("home-free")
    }

    @Test fun homeOngoingEvent() {
        val now = SampleData.now
        show(
            SampleData.full.copy(
                events = listOf(
                    CalendarEvent("Revisión de sprint", now.minusMinutes(10), now.plusMinutes(20)),
                    CalendarEvent("Cena con Lucía", now.withHour(20).withMinute(30), now.withHour(22)),
                ),
            ),
        )
        shot("home-ongoing")
    }

    @Test fun homeLongTitleAndBusyDay() {
        val now = SampleData.now
        show(
            SampleData.full.copy(
                steps = 12480,
                battery = Battery(100, true),
                weather = SampleData.full.weather!!.copy(temperatureC = -11.0),
                events = listOf(
                    CalendarEvent("Reunión trimestral de planificación con todo el equipo", now.plusHours(17).withMinute(0), now.plusHours(18)),
                    CalendarEvent("Dentista", now.plusHours(19), now.plusHours(20)),
                    CalendarEvent("Comida", now.plusHours(21), now.plusHours(22)),
                ),
            ),
        )
        shot("home-long-title")
    }

    @Test fun homeWidestTime() {
        show(SampleData.full.copy(now = SampleData.now.withHour(20).withMinute(8)))
        shot("home-2008")
    }

    @Test fun homeLargeFontScale() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        show(SampleData.full)
        shot("home-font-1_3")
    }

    // ---- sky ----

    @Test fun skyFirstStar() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS))
        bezel(1)
        shot("sky-first")
    }

    @Test fun skyMiddle() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS))
        bezel(6)
        shot("sky-middle")
    }

    @Test fun skyLastIsTheStyleSwitcher() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS))
        bezel(-1)
        shot("sky-last-switcher")
    }

    @Test fun skyMidTurn() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS))
        bezel(3)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("watch").performRotaryScrollInput { rotateToScrollVertically(60f) }
        compose.waitForIdle()
        for ((frames, name) in listOf(4 to "sky-turn-1-start", 4 to "sky-turn-2-mid", 5 to "sky-turn-3-settling")) {
            repeat(frames) { compose.mainClock.advanceTimeByFrame() }
            val file = File(DIR, "$name.png")
            compose.onNodeWithTag("watch").captureRoboImage(file.path)
            roundOff(file)
            SHOTS += name
        }
        compose.mainClock.autoAdvance = true
        shot("sky-turn-4-selected")
    }

    @Test fun skyMidTurnCounterClockwise() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS))
        bezel(3)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("watch").performRotaryScrollInput { rotateToScrollVertically(-60f) }
        compose.waitForIdle()
        repeat(7) { compose.mainClock.advanceTimeByFrame() }
        val file = File(DIR, "sky-turn-back-mid.png")
        compose.onNodeWithTag("watch").captureRoboImage(file.path)
        roundOff(file)
        SHOTS += "sky-turn-back-mid"
        compose.mainClock.autoAdvance = true
    }

    @Test fun homeAllDayEvent() {
        val now = SampleData.now
        show(SampleData.full.copy(events = listOf(CalendarEvent("Puente de diciembre", now.withHour(0).withMinute(0), now.plusDays(1).withHour(0).withMinute(0), allDay = true))))
        shot("home-all-day")
    }

    @Test fun homeNoonAndMidnight() {
        show(SampleData.full.copy(now = SampleData.now.withHour(12).withMinute(0)))
        shot("home-1200")
        shown = night.copy(now = SampleData.now.withHour(0).withMinute(0))
        shot("home-0000")
    }

    @Test fun homeMediumTitle() {
        val now = SampleData.now
        show(SampleData.full.copy(events = listOf(CalendarEvent("Revisión médica de la abuela", now.plusMinutes(95), now.plusMinutes(140)))))
        shot("home-medium-title")
    }

    @Test fun homeNoCalendarOnTheWatch() {
        show(SampleData.full.copy(events = null))
        shot("home-no-calendar-provider")
    }

    @Test fun homeAmbientNight() {
        show(night.copy(ambient = true))
        shot("home-ambient-night")
    }

    @Test fun homeEventsRoundTheClock() {
        val now = SampleData.now
        show(
            SampleData.full.copy(
                steps = 12480,
                battery = Battery(100, true),
                events = listOf(18 to 0, 20 to 50, 21 to 40, 23 to 0, 26 to 30, 27 to 20, 33 to 0, 36 to 0).map { (h, min) ->
                    val start = now.withHour(0).withMinute(0).plusHours(h.toLong()).plusMinutes(min.toLong())
                    CalendarEvent("Cita de las ${Es.time(start.toLocalTime())}", start, start.plusMinutes(30))
                },
            ),
        )
        shot("home-events-round-the-clock")
    }

    @Test fun skyThreeApps() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS.take(3)))
        bezel(1)
        shot("sky-3-apps")
    }

    @Test fun skyNoApps() {
        show(SampleData.full.copy(apps = emptyList()))
        bezel(1)
        shot("sky-0-apps")
    }

    @Test fun skyThirtyApps() {
        show(SampleData.full.copy(apps = ScreenshotData.THIRTY_APPS))
        bezel(1)
        shot("sky-30-first")
        bezel(14)
        shot("sky-30-middle")
        bezel(8)
        shot("sky-30-late")
    }

    @Test fun skyThirtyAppsLast() {
        show(SampleData.full.copy(apps = ScreenshotData.THIRTY_APPS))
        bezel(-1)
        shot("sky-30-last-switcher")
        bezel(-1)
        shot("sky-30-before-last")
    }

    @Test fun skyLongLabel() {
        val apps = ScreenshotData.WATCH_APPS + AppInfo("Administrador de dispositivos de Samsung Galaxy Wearable", "com.samsung.android.app.watchmanager", "Main", 4)
        show(SampleData.full.copy(apps = apps))
        val index = buildSky(apps, "Estilos").stars.indexOfFirst { it.label.startsWith("Administrador") }
        bezel(index + 1)
        shot("sky-long-label")
    }

    @Test fun skyEmptyStates() {
        val bare = SampleData.empty.copy(apps = ScreenshotData.WATCH_APPS, daylight = SampleData.full.daylight)
        val sky = buildSky(ScreenshotData.WATCH_APPS, "Estilos")
        show(bare)
        var at = 0
        for ((label, name) in listOf(
            "Agenda" to "sky-empty-calendar",
            "Tiempo" to "sky-empty-weather",
            "Fit" to "sky-empty-steps",
            "Tailscale" to "sky-empty-tailscale",
            "Root" to "sky-empty-root",
            "Claude" to "sky-empty-claude",
            "Ajustes" to "sky-empty-battery",
        )) {
            val target = sky.stars.indexOfFirst { it.label == label } + 1
            bezel(target - at)
            at = target
            shot(name)
        }
    }

    @Test fun skyLiveData() {
        val sky = buildSky(ScreenshotData.WATCH_APPS, "Estilos")
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS, tech = TechState("192.168.1.42", "100.84.12.7", RootLock.OPEN)))
        var at = 0
        for ((label, name) in listOf(
            "Tiempo" to "sky-live-weather",
            "Fit" to "sky-live-steps",
            "Tailscale" to "sky-live-tailscale",
            "Root" to "sky-live-root-open",
            "Claude" to "sky-live-claude",
            "Ajustes" to "sky-live-battery",
        )) {
            val target = sky.stars.indexOfFirst { it.label == label } + 1
            bezel(target - at)
            at = target
            shot(name)
        }
    }

    @Test fun homeNextEventIsTomorrow() {
        val now = SampleData.now.withHour(19).withMinute(5)
        show(
            SampleData.full.copy(
                now = now,
                events = listOf(
                    CalendarEvent("Vuelo a Lisboa", now.plusDays(1).withHour(7).withMinute(10), now.plusDays(1).withHour(8).withMinute(30)),
                    CalendarEvent("Comida con Ana", now.plusDays(1).withHour(14).withMinute(0), now.plusDays(1).withHour(15).withMinute(0)),
                ),
            ),
        )
        shot("home-next-tomorrow")
    }

    @Test fun homeLongTitleOngoing() {
        val now = SampleData.now
        show(SampleData.full.copy(events = listOf(CalendarEvent("Reunión trimestral de planificación con todo el equipo", now.minusMinutes(40), now.plusMinutes(50)))))
        shot("home-long-title-ongoing")
    }

    @Test fun homeBeforeDawn() {
        show(night.copy(now = SampleData.now.withHour(7).withMinute(40)))
        shot("home-before-dawn")
    }

    @Test fun homeFontScaleSteps() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.15f)
        show(SampleData.full)
        shot("home-font-1_15")
    }

    @Test fun homeLargeFontScaleLongTitle() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        val now = SampleData.now
        show(
            SampleData.full.copy(
                steps = 12480,
                events = listOf(CalendarEvent("Reunión trimestral de planificación con todo el equipo", now.plusMinutes(50), now.plusMinutes(110))),
            ),
        )
        shot("home-font-1_3-long-title")
    }

    @Test fun homeAmbientOngoing() {
        val now = SampleData.now
        show(SampleData.full.copy(ambient = true, events = listOf(CalendarEvent("Revisión de sprint", now.minusMinutes(10), now.plusMinutes(20)))))
        shot("home-ambient-ongoing")
    }

    @Test fun skyAlarm() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val alarms = app.getSystemService(android.content.Context.ALARM_SERVICE) as android.app.AlarmManager
        val sky = buildSky(ScreenshotData.WATCH_APPS, "Estilos")
        val target = sky.stars.indexOfFirst { it.label == "Alarma" } + 1
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS))
        bezel(target)
        shot("sky-empty-alarm")
        bezel(-target)
        val at = SampleData.now.plusDays(1).withHour(7).withMinute(0).toInstant().toEpochMilli()
        val intent = android.app.PendingIntent.getBroadcast(app, 0, android.content.Intent("test.ALARM"), android.app.PendingIntent.FLAG_IMMUTABLE)
        alarms.setAlarmClock(android.app.AlarmManager.AlarmClockInfo(at, intent), intent)
        bezel(target)
        named("07:00 · en 14 h 20")
        shot("sky-live-alarm")
        alarms.cancel(intent)
    }

    @Test fun skyLargeFontScale() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS, tech = TechState("192.168.1.42", "100.84.1.7", RootLock.LOCKED)), fontScale = 1.3f)
        val sky = buildSky(ScreenshotData.WATCH_APPS, "Estilos")
        bezel(sky.stars.indexOfFirst { it.label == "Tailscale" } + 1)
        shot("sky-font-1_3")
    }

    // ---- interaction ----

    @Test fun theBezelWalksHomeEveryStarAndHomeAgain() {
        val apps = ScreenshotData.WATCH_APPS.take(3)
        show(SampleData.full.copy(apps = apps))
        bezel(apps.size + 1)      // 3 apps and the switcher
        named("Estilos")
        bezel(1)                  // then home again
        named("VIE 11 DIC")
        shot("sky-wrapped-home")
        assertEquals(0, switcherOpened)
        assertEquals(emptyList<String>(), launched)
    }

    @Test fun homePressReturnsToTheDay() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS))
        bezel(4)
        named("Contactos")
        shown = shown.copy(homePresses = shown.homePresses + 1)
        settle()
        named("VIE 11 DIC")
        shot("sky-after-home-press")
    }

    @Test fun aSkyLeftAloneGoesBackToTheDay() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS))
        bezel(2)
        compose.mainClock.advanceTimeBy(SKY_IDLE_MILLIS - 5_000)
        named("Alarma")
        bezel(1)                    // a turn starts the wait again
        compose.mainClock.advanceTimeBy(SKY_IDLE_MILLIS - 5_000)
        named("Cronómetro")
        compose.mainClock.advanceTimeBy(6_000)
        compose.waitForIdle()
        named("VIE 11 DIC")
    }

    @Test fun comingBackFromAmbientShowsTheDay() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS))
        bezel(2)
        named("Alarma")
        shown = shown.copy(ambient = true)
        settle()
        named("VIE 11 DIC")
        bezel(1)                    // the bezel does nothing in ambient
        named("VIE 11 DIC")
        shown = shown.copy(ambient = false)
        settle()
        named("VIE 11 DIC")
    }

    @Test fun everyBezelActionHasATouchEquivalent() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS))
        // A tap on the day opens the sky on its first star.
        tap(180f, 150f)
        named("Agenda")
        // A drag to the right is one click clockwise, to the left one back.
        // (The first 30 px of a drag are the system's touch slop; a step is 34 px after that.)
        drag(110f, 120f, 180f, 120f)
        named("Alarma")
        drag(180f, 120f, 110f, 120f)
        named("Agenda")
        // A tap on another star brings it to the meridian.
        val sky = buildSky(ScreenshotData.WATCH_APPS, "Estilos")
        val claude = sky.stars.indexOfFirst { it.label == "Claude" }
        val turned = sky.rotationFor(0)
        tap(SkyGeometry.starX(sky.stars[claude].radius, sky.stars[claude].angle + turned), SkyGeometry.starY(sky.stars[claude].radius, sky.stars[claude].angle + turned))
        named("Claude")
        assertEquals(emptyList<String>(), launched)
        // A tap on the selected star, or anywhere under the horizon, opens it.
        tap(SkyGeometry.POLE_X, SkyGeometry.POLE_Y - sky.stars[claude].radius)
        tap(180f, 300f)
        assertEquals(listOf("Claude", "Claude"), launched)
        // A swipe down goes back to the day.
        drag(180f, 100f, 180f, 190f)
        named("VIE 11 DIC")
        assertEquals(0, switcherOpened)
    }

    @Test fun theStyleSwitcherIsTheLastStarAndOpensByTouch() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS))
        bezel(-1)
        named("Estilos")
        tap(180f, 290f)
        assertEquals(1, switcherOpened)
        assertEquals(emptyList<String>(), launched)
    }

    @Test fun aSwipeOnTheDayOpensTheSkyToo() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS))
        drag(220f, 180f, 140f, 180f)
        named("Agenda")
    }

    @Test fun theMissingPermissionIsAskedWhereItIsOfferedAndNowhereElse() {
        show(SampleData.empty.copy(apps = ScreenshotData.WATCH_APPS))
        tap(180f, 240f)             // "agenda sin permiso / toca para permitir"
        assertEquals(1, permissionsAsked)
        named("VIE 11 DIC")
        tap(180f, 120f)             // the clock still opens the sky
        assertEquals(1, permissionsAsked)
        named("Agenda")
    }

    @Test fun onlyTheStepsRowAsksWhenOnlyTheStepsAreMissing() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS, steps = null, permissions = Permissions(calendar = true, activity = false)))
        tap(180f, 282f)             // "9°  62 %  + pasos"
        assertEquals(1, permissionsAsked)
        named("VIE 11 DIC")
        tap(180f, 226f)             // the event title is not part of that target
        assertEquals(1, permissionsAsked)
        named("Agenda")
    }

    @Test fun aScreenReaderCanTurnTheSkyWithoutTheBezel() {
        show(SampleData.full.copy(apps = ScreenshotData.WATCH_APPS))
        bezel(2)
        named("Alarma")
        skyAction("Siguiente")
        named("Cronómetro")
        skyAction("Anterior")
        named("Alarma")
    }

    @Test fun theBandThatAsksForAPermissionHasAName() {
        show(SampleData.empty.copy(apps = ScreenshotData.WATCH_APPS))
        compose.onNodeWithContentDescription("agenda sin permiso").assertHasClickAction()
        shown = SampleData.full.copy(apps = ScreenshotData.WATCH_APPS, steps = null, permissions = Permissions(calendar = true, activity = false))
        settle()
        compose.onNodeWithContentDescription("pasos sin permiso").assertHasClickAction()
    }

    /** Runs the accessibility action of the sky that is called [label]. */
    private fun skyAction(label: String) {
        val sky = compose.onNode(SemanticsMatcher("has custom actions") { SemanticsActions.CustomActions in it.config })
        val action = sky.fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == label }
        compose.runOnUiThread { action.action() }
        settle()
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
    }

    private fun tap(x: Float, y: Float) {
        compose.onNodeWithTag("watch").performTouchInput { click(Offset(x, y)) }
        settle()
    }

    private fun drag(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        compose.onNodeWithTag("watch").performTouchInput { swipe(Offset(fromX, fromY), Offset(toX, toY), durationMillis = 200) }
        settle()
    }

    private fun onScreen(): String = compose.onAllNodes(hasTextThat(), useUnmergedTree = true)
        .fetchSemanticsNodes().joinToString(" | ") { node -> node.config[SemanticsProperties.Text].joinToString { it.text } }

    private fun hasTextThat() = SemanticsMatcher("has text") { SemanticsProperties.Text in it.config }

    /** Asserts that [text] is on screen: the date on the day, the star's name in the sky. */
    private fun named(text: String) {
        compose.onNodeWithText(text, useUnmergedTree = true).assertExists("on screen: " + onScreen())
    }

    companion object {
        private val DIR = File(System.getProperty("constelacion.screenshots") ?: "build/screenshots").apply {
            mkdirs()
            listFiles { f -> f.extension == "png" }?.forEach { it.delete() }
        }
        private val SHOTS = java.util.Collections.synchronizedList(ArrayList<String>())

        val night: LauncherState = SampleData.full.copy(
            now = SampleData.now.withHour(22).withMinute(15),
            daylight = Daylight(LocalTime.of(8, 28), LocalTime.of(17, 48)),
            events = listOf(
                CalendarEvent("Vuelo a Lisboa", SampleData.now.plusDays(1).withHour(7).withMinute(10), SampleData.now.plusDays(1).withHour(8).withMinute(30)),
                CalendarEvent("Comida con Ana", SampleData.now.plusDays(1).withHour(14).withMinute(0), SampleData.now.plusDays(1).withHour(15).withMinute(0)),
            ),
        )

        /** Blacks out what the round screen does not show, so a clipped pixel is visible as missing. */
        private fun roundOff(file: File) {
            val src = ImageIO.read(file) ?: return
            val out = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_RGB)
            val g = out.createGraphics()
            g.color = Color(0x20, 0x20, 0x28)
            g.fillRect(0, 0, src.width, src.height)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.clip = Ellipse2D.Float(0f, 0f, src.width.toFloat(), src.height.toFloat())
            g.drawImage(src, 0, 0, null)
            g.dispose()
            ImageIO.write(out, "png", file)
        }

        /** Contact sheets, six screens each at twice the size, to look at the whole set at once. */
        @AfterClass
        @JvmStatic
        fun contactSheets() {
            val names = SHOTS.sorted()
            File(DIR, "sheets").apply { deleteRecursively(); mkdirs() }
            names.chunked(6).forEachIndexed { page, chunk ->
                val tile = 540
                val sheet = BufferedImage(tile * 3, (tile + 24) * 2, BufferedImage.TYPE_INT_RGB)
                val g = sheet.createGraphics()
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                g.color = Color(0x20, 0x20, 0x28)
                g.fillRect(0, 0, sheet.width, sheet.height)
                chunk.forEachIndexed { i, name ->
                    val x = i % 3 * tile
                    val y = i / 3 * (tile + 24)
                    g.drawImage(ImageIO.read(File(DIR, "$name.png")), x, y + 24, tile, tile, null)
                    g.color = Color.WHITE
                    g.drawString(name, x + 8, y + 16)
                }
                g.dispose()
                ImageIO.write(sheet, "png", File(DIR, "sheets/sheet-${page + 1}.png"))
            }
        }
    }
}
