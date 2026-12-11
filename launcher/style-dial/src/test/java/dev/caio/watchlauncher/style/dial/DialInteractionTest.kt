package dev.caio.watchlauncher.style.dial

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performRotaryScrollInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherTheme
import dev.caio.watchlauncher.core.RoundScreen
import dev.caio.watchlauncher.core.SampleData
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Drives the real [DialStyle] with the bezel and the finger, on a 360 px round screen, and checks
 * what the launcher is asked to do. Every bezel action has a touch twin; Home always comes back.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w192dp-h192dp-small-notlong-round-300dpi")
class DialInteractionTest {
    @get:Rule val rule = createEmptyComposeRule()

    private fun app(label: String, pkg: String, count: Int) = AppInfo(label, pkg, "Main", count)

    // Ring: Hoy, Tiempo, Agenda, Mapas, Fit, Estilos.
    private val apps = listOf(
        app("Tiempo", "com.google.android.wearable.weather", 9),
        app("Agenda", "com.google.android.calendar", 7),
        app("Mapas", "com.google.android.apps.maps", 5),
        app("Fit", "com.google.android.apps.fitness", 3),
    )

    private val events = mutableListOf<String>()
    private val actions = object : LauncherActions {
        override fun launch(app: AppInfo) { events += "launch ${app.label}" }
        override fun openStyleSwitcher() { events += "styles" }
        override fun requestPermissions() { events += "permissions" }
        override fun refresh() { events += "refresh" }
    }

    private var state by mutableStateOf(SampleData.full.copy(apps = apps))
    private var scenario: ActivityScenario<ComponentActivity>? = null

    private fun start(initial: LauncherState = state): SemanticsNodeInteraction {
        state = initial
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(context, ComponentActivity::class.java))
        scenario = ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            activity.setContent { LauncherTheme { DialStyle.Content(state, actions, Modifier) } }
        }
        val dial = rule.onNodeWithContentDescription("Dial de apps", substring = true)
        dial.performSemanticsAction(SemanticsActions.RequestFocus)
        return dial
    }

    @After fun close() {
        scenario?.close()
    }

    /** One click of the bezel: the SM-R800 sends one large scroll event per detent. */
    private fun SemanticsNodeInteraction.bezel(clicks: Int) {
        repeat(kotlin.math.abs(clicks)) {
            performRotaryScrollInput { rotateToScrollVertically(if (clicks > 0) 60f else -60f) }
            rule.mainClock.advanceTimeBy(500)
        }
        rule.waitForIdle()
    }

    /**
     * A point of the mockup's 360 x 360 canvas on the node: the test window may be shorter than the
     * watch's screen (system bars), and the dial centres itself in whatever it gets.
     */
    private fun TouchInjectionScope.mock(x: Float, y: Float): Offset {
        val side = minOf(width, height).toFloat()
        val unit = side / DialGeometry.MOCK
        return Offset((width - side) / 2f + x * unit, (height - side) / 2f + y * unit)
    }

    private fun SemanticsNodeInteraction.tap(x: Float, y: Float) {
        performTouchInput { click(mock(x, y)) }
        rule.waitForIdle()
    }

    private fun SemanticsNodeInteraction.swipeAcross(fromX: Float, toX: Float) {
        performTouchInput {
            // The first touch-slop of travel only tells a swipe from a tap; one click needs
            // DRAG_PER_STEP more, so aim for one and a half.
            val travel = (viewConfiguration.touchSlop + 1.5f * DialGeometry.DRAG_PER_STEP * minOf(width, height) / DialGeometry.MOCK) *
                if (toX < fromX) -1f else 1f
            val from = mock(fromX, 180f)
            swipe(from, Offset(from.x + travel, from.y), durationMillis = 200)
        }
        rule.mainClock.advanceTimeBy(1500)
        rule.waitForIdle()
    }

    private fun SemanticsNodeInteraction.tapCentre() = tap(180f, 180f)
    private fun SemanticsNodeInteraction.tapPill() = tap(180f, DialGeometry.PILL_CENTER_Y)

    private fun ring(clockDegrees: Float) = RoundScreen.polar(Offset(180f, 180f), DialGeometry.RING_RADIUS, clockDegrees)

    // --- bezel ---

    @Test fun oneClickClockwiseSelectsTheMostUsedAppAndTheCentreOpensIt() {
        val dial = start()
        dial.bezel(1)
        dial.tapPill()
        assertEquals(listOf("launch Tiempo"), events)
    }

    @Test fun oneClickCounterClockwiseFromHomeIsTheStyleSwitcher() {
        val dial = start()
        dial.bezel(-1)
        dial.tapPill()
        assertEquals(listOf("styles"), events)
    }

    @Test fun theRingNeverStopsAndWrapsBackToHome() {
        val dial = start()
        dial.bezel(6) // six slots: a full turn
        dial.tapCentre()
        assertEquals(listOf("refresh"), events)
        dial.bezel(8)
        dial.tapPill()
        assertEquals(listOf("refresh", "launch Agenda"), events)
    }

    // --- screen reader ---

    @Test fun theDialSaysWhatIsUnderTheIndexAndWhatATapDoes() {
        val dial = start()
        dial.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Hoy, 1 de 6"))
        dial.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertEquals("Actualizar", dial.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        dial.bezel(2)
        dial.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Agenda, 3 de 6"))
        assertEquals("Abrir", dial.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        dial.bezel(-3)
        dial.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Estilos, 6 de 6"))
        assertEquals("Elegir", dial.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
    }

    // --- touch twins of the bezel ---

    @Test fun aTapOnARingIconBringsItUnderTheIndex() {
        val dial = start()
        val third = ring(90f) // a ring of six rests with three slots on the right: Mapas is the furthest
        dial.tap(third.x, third.y)
        rule.mainClock.advanceTimeBy(1500)
        dial.tapPill()
        assertEquals(listOf("launch Mapas"), events)
    }

    @Test fun aTapOnTheIconUnderTheIndexOpensIt() {
        val dial = start()
        dial.bezel(2)
        val top = ring(0f)
        dial.tap(top.x, top.y)
        assertEquals(listOf("launch Agenda"), events)
    }

    @Test fun aSwipeToTheLeftIsOneClickClockwiseAndToTheRightOneBack() {
        val dial = start()
        dial.swipeAcross(230f, 150f) // leftwards
        dial.tapPill()
        assertEquals(listOf("launch Tiempo"), events)
        dial.swipeAcross(150f, 230f) // rightwards
        dial.tapCentre()
        assertEquals(listOf("launch Tiempo", "refresh"), events)
    }

    // --- coming back ---

    @Test fun homeReturnsToTodayFromAnywhere() {
        val dial = start()
        dial.bezel(3)
        state = state.copy(homePresses = state.homePresses + 1)
        rule.mainClock.advanceTimeBy(1500)
        dial.tapCentre()
        assertEquals(listOf("refresh"), events)
        // And again from the other side of the ring, mid-turn.
        dial.bezel(-2)
        state = state.copy(homePresses = state.homePresses + 1)
        rule.mainClock.advanceTimeBy(1500)
        dial.tapCentre()
        assertEquals(listOf("refresh", "refresh"), events)
    }

    @Test fun goingAmbientReturnsToTodayAndTheBezelWorksAgainAfterwards() {
        val dial = start()
        dial.bezel(2)
        state = state.copy(ambient = true)
        rule.mainClock.advanceTimeBy(1500)
        state = state.copy(ambient = false)
        rule.mainClock.advanceTimeBy(1500)
        dial.tapCentre()
        assertEquals(listOf("refresh"), events)
        dial.bezel(1)
        dial.tapPill()
        assertEquals(listOf("refresh", "launch Tiempo"), events)
    }

    @Test fun theSelectionSurvivesAReorderedAppList() {
        val dial = start()
        dial.bezel(3) // Mapas
        // Mapas becomes the most used app: it moves to the first slot, and stays under the index.
        state = state.copy(apps = apps.map { if (it.label == "Mapas") it.copy(launchCount = 99) else it })
        rule.mainClock.advanceTimeBy(1500)
        dial.tapPill()
        assertEquals(listOf("launch Mapas"), events)
    }

    // --- permissions ---

    @Test fun onTodayTheCentreAsksForTheCalendarPermissionWhileItIsMissing() {
        val dial = start(SampleData.empty.copy(apps = apps))
        dial.tapCentre()
        assertEquals(listOf("permissions"), events)
    }

    @Test fun anAppWithoutItsPermissionAsksFromItsCentreAndStillOpensFromItsIcon() {
        val dial = start(SampleData.empty.copy(apps = apps))
        dial.bezel(2) // Agenda: its pill says "Permitir"
        dial.tapPill()
        dial.tap(180f, 150f) // the name: the whole centre is the same target
        val top = ring(0f)
        dial.tap(top.x, top.y)
        assertEquals(listOf("permissions", "permissions", "launch Agenda"), events)
    }

    @Test fun onceGrantedThePillOpensTheApp() {
        val dial = start(SampleData.empty.copy(apps = apps))
        dial.bezel(2)
        dial.tapPill()
        state = SampleData.full.copy(apps = apps)
        rule.waitForIdle()
        dial.tapPill()
        assertEquals(listOf("permissions", "launch Agenda"), events)
    }

    @Test fun theCornersOfThePillLeaveTheCentreDiscAndStillOpen() {
        val dial = start()
        dial.bezel(1)
        dial.tap(DialGeometry.CENTER + DialGeometry.PILL_WIDTH / 2f - 6f, DialGeometry.PILL_CENTER_Y + DialGeometry.PILL_HEIGHT / 2f - 2f)
        assertEquals(listOf("launch Tiempo"), events)
    }

    @Test fun theCounterOfALongRingMovesHalfATurnOn() {
        val many = (1..20).map { app("App %02d".format(it), "pkg.app$it", 100 - it) }
        val dial = start(SampleData.full.copy(apps = many))
        val bottom = ring(180f)
        dial.tap(bottom.x, bottom.y)
        rule.mainClock.advanceTimeBy(1500)
        dial.tapPill()
        assertEquals(listOf("launch App 06"), events)
    }
}
