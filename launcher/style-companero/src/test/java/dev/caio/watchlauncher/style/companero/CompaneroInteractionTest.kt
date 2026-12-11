package dev.caio.watchlauncher.style.companero

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performRotaryScrollInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherTheme
import dev.caio.watchlauncher.core.MascotMood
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
 * Drives the real screen with the bezel and the finger on a round 300 dpi screen and checks which
 * view it shows and what it asks the host to do.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w192dp-h192dp-round-300dpi")
class CompaneroInteractionTest {
    @get:Rule val rule = createEmptyComposeRule()

    private val events = mutableListOf<String>()
    private var state by mutableStateOf(SampleData.full)
    private var scenario: ActivityScenario<ComponentActivity>? = null

    private val actions = object : LauncherActions {
        override fun launch(app: AppInfo) { events += "launch ${app.packageName}" }
        override fun openStyleSwitcher() { events += "switcher" }
        override fun requestPermissions() { events += "permissions" }
        override fun refresh() = Unit
    }

    private val claudewatch = AppInfo("Claude Watch", CLAUDEWATCH_PACKAGE, "$CLAUDEWATCH_PACKAGE.MainActivity")

    private fun open(initial: LauncherState): SemanticsNodeInteraction {
        state = initial
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(context, ComponentActivity::class.java))
        scenario = ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            activity.setContent { LauncherTheme { CompaneroStyle.Content(state, actions, Modifier) } }
        }
        val screen = rule.onNodeWithTag(COMPANERO_TAG)
        screen.performSemanticsAction(SemanticsActions.RequestFocus)
        return screen
    }

    @After fun close() {
        scenario?.close()
    }

    private fun SemanticsNodeInteraction.view(): String = fetchSemanticsNode().config[SemanticsProperties.PaneTitle]

    /** One click of the bezel: the SM-R800 sends one large scroll event per detent. */
    private fun SemanticsNodeInteraction.bezel(clicks: Int) {
        repeat(kotlin.math.abs(clicks)) {
            performRotaryScrollInput { rotateToScrollVertically(if (clicks > 0) 60f else -60f) }
            rule.mainClock.advanceTimeBy(500)
        }
        rule.waitForIdle()
    }

    /** A tap at [y] design units (of 360) from the top, in the middle of the screen. */
    private fun SemanticsNodeInteraction.tap(y: Float) {
        performTouchInput { click(Offset(width / 2f, height * y / CompaneroLayout.DESIGN)) }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    @Test fun theBezelWalksThroughTheViewsAndStopsAtBothEnds() {
        val screen = open(SampleData.full)
        assertEquals("Compañero", screen.view())
        val seen = (1..4).map { screen.bezel(1); screen.view() }
        assertEquals(listOf("Sesiones", "Agenda", "Hoy", "Apps"), seen)
        screen.bezel(40)
        assertEquals("Apps", screen.view())
        screen.bezel(-60)
        assertEquals("Compañero", screen.view())
    }

    @Test fun draggingUpAndDownChangesViewLikeTheBezel() {
        val screen = open(SampleData.full)
        fun drag(up: Boolean) {
            screen.performTouchInput {
                val travel = viewConfiguration.touchSlop + 1.5f * 56f * height / CompaneroLayout.DESIGN
                val from = Offset(width / 2f, height / 2f)
                swipe(from, Offset(from.x, from.y + if (up) -travel else travel), durationMillis = 200)
            }
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
        }
        drag(up = true)
        assertEquals("Sesiones", screen.view())
        drag(up = false)
        assertEquals("Compañero", screen.view())
        assertEquals(emptyList<String>(), events)
    }

    @Test fun aTapOpensTheCompanionAppWhenASessionNeedsTheUser() {
        val asking = SampleData.claude(MascotMood.ASKING)
        val screen = open(asking.copy(apps = asking.apps + claudewatch))
        screen.tap(260f)
        assertEquals(listOf("launch $CLAUDEWATCH_PACKAGE"), events)
        assertEquals("Compañero", screen.view())
    }

    @Test fun withoutTheCompanionAppTheTapShowsTheSessionsInstead() {
        val screen = open(SampleData.claude(MascotMood.WAITING))
        screen.tap(150f)
        assertEquals(emptyList<String>(), events)
        assertEquals("Sesiones", screen.view())
    }

    @Test fun aTapOnTheNextEventOpensTheAgendaAndOnAMissingCalendarAsksForIt() {
        val screen = open(SampleData.full)
        screen.tap(150f)
        assertEquals("Agenda", screen.view())
        close()
        open(SampleData.empty).tap(150f)
        assertEquals(listOf("permissions"), events)
    }

    @Test fun theSingleSessionOpensTheCompanionApp() {
        val working = SampleData.claude(MascotMood.DONE)
        val screen = open(working.copy(apps = working.apps + claudewatch))
        screen.bezel(1)
        screen.tap(200f)
        assertEquals(listOf("launch $CLAUDEWATCH_PACKAGE"), events)
    }

    @Test fun theAppListLaunchesWhatIsTappedAndEndsWithTheStyleSwitcher() {
        val screen = open(SampleData.full)
        screen.bezel(4)
        // Most used first: Tailscale is selected, Ajustes is the row below.
        screen.tap(186f)
        screen.tap(254f)
        assertEquals(listOf("launch com.tailscale.ipn", "launch com.android.settings"), events)
        screen.bezel(SampleData.full.apps.size)
        screen.tap(186f)
        assertEquals("switcher", events.last())
    }

    @Test fun twoBezelClicksInsideOneFrameAreTwoSteps() {
        val screen = open(SampleData.full)
        screen.performRotaryScrollInput {
            rotateToScrollVertically(60f)
            rotateToScrollVertically(60f)
        }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        assertEquals("Agenda", screen.view())
    }

    @Test fun theBezelReachesEveryPageOfTheAgenda() {
        val now = SampleData.now
        val five = List(5) { CalendarEvent("Cita ${it + 1}", now.plusHours(1L + it), now.plusHours(2L + it)) }
        val screen = open(SampleData.full.copy(events = five))
        fun place() = screen.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        screen.bezel(2)
        assertEquals("Agenda" to "1 de 2", screen.view() to place())
        rule.onNodeWithText("Cita 3").assertExists()
        screen.bezel(1)
        assertEquals("Agenda" to "2 de 2", screen.view() to place())
        rule.onNodeWithText("Cita 5").assertExists()
        screen.bezel(1)
        assertEquals("Hoy" to null, screen.view() to place())
    }

    @Test fun aListOfSessionsIsOneButtonThatOpensTheCompanionApp() {
        val asking = SampleData.claude(MascotMood.ASKING)
        val screen = open(asking.copy(apps = asking.apps + claudewatch))
        screen.bezel(1)
        // Two rows, one honest target: neither row pretends to open its own session.
        rule.onAllNodes(hasClickAction()).assertCountEquals(1)
        rule.onNodeWithContentDescription("Sesiones").assertHasClickAction()
        screen.tap(150f)
        screen.tap(230f)
        assertEquals(listOf("launch $CLAUDEWATCH_PACKAGE", "launch $CLAUDEWATCH_PACKAGE"), events)
    }

    @Test fun theHomeButtonSaysWhatItIsAboutAndTheMascotWhatItDoes() {
        open(SampleData.claude(MascotMood.UNREACHABLE))
        // The state of the link is in words, on the button a screen reader lands on.
        rule.onNodeWithContentDescription("Revisión de sprint, 17:30 · en 50 min, el Mac no responde").assertHasClickAction()
        rule.onNodeWithContentDescription("Compañero: sin conexión").assertExists()
        // ...and the lines under the button are not read a second time.
        rule.onAllNodesWithText("Revisión de sprint").assertCountEquals(0)
        rule.onNodeWithText("16:40").assertExists()
        close()
        // With nothing to tap the lines speak for themselves.
        open(SampleData.full.copy(events = emptyList()))
        rule.onNodeWithText("Nada pendiente").assertExists()
        rule.onNodeWithContentDescription("Compañero: a lo suyo").assertExists()
    }

    @Test fun homeAndTheAlwaysOnScreenGoBackToTheFirstView() {
        val screen = open(SampleData.full)
        screen.bezel(2)
        assertEquals("Agenda", screen.view())
        state = state.copy(homePresses = state.homePresses + 1)
        rule.waitForIdle()
        assertEquals("Compañero", screen.view())
        screen.bezel(3)
        state = state.copy(ambient = true)
        rule.waitForIdle()
        assertEquals("Compañero", screen.view())
        // The bezel does nothing while the screen is always-on, and waking up stays on the first view.
        screen.bezel(2)
        state = state.copy(ambient = false)
        rule.waitForIdle()
        assertEquals("Compañero", screen.view())
    }
}
