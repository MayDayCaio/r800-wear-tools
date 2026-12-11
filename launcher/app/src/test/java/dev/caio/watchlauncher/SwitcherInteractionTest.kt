package dev.caio.watchlauncher

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performRotaryScrollInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dev.caio.watchlauncher.core.LauncherTheme
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.resolveMascotPack
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Drives the real [StyleSwitcher] with the bezel and the finger on a round 300 dpi screen and
 * checks which page it shows and what it asks the host to do. Every bezel action has a touch twin.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w192dp-h192dp-round-300dpi")
class SwitcherInteractionTest {
    @get:Rule val rule = createEmptyComposeRule()

    private val events = mutableListOf<String>()
    private var permissions by mutableStateOf(Permissions(calendar = true, activity = true))
    private var scenario: ActivityScenario<ComponentActivity>? = null

    private var mascot by mutableStateOf<SwitcherEntry.Mascot?>(null)

    private fun open(currentKey: String): SemanticsNodeInteraction {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(context, ComponentActivity::class.java))
        scenario = ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            activity.setContent {
                LauncherTheme {
                    StyleSwitcher(
                        styles = StyleRegistry.styles,
                        currentKey = currentKey,
                        permissions = permissions,
                        onPick = { events += "pick ${it.key}" },
                        onRequestPermissions = { events += "permissions" },
                        mascot = mascot,
                        onNextMascot = { events += "next mascot" },
                    )
                }
            }
        }
        // The page says where it is: "Dial, 3 de 6".
        val switcher = rule.onNodeWithContentDescription(" de ", substring = true)
        switcher.performSemanticsAction(SemanticsActions.RequestFocus)
        return switcher
    }

    @After fun close() {
        scenario?.close()
    }

    private fun SemanticsNodeInteraction.page(): String =
        fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()

    private fun SemanticsNodeInteraction.clickLabel(): String? =
        fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.label

    private fun SemanticsNodeInteraction.state(): String? =
        fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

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
        performTouchInput { click(Offset(width / 2f, height * y / SwitcherLayout.DESIGN)) }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    /** A vertical drag of [pages] and a half steps: up (positive) goes to the next page. */
    private fun SemanticsNodeInteraction.drag(pages: Int) {
        performTouchInput {
            val unit = height / SwitcherLayout.DESIGN
            val travel = viewConfiguration.touchSlop + (kotlin.math.abs(pages) + 0.5f) * SwitcherLayout.DRAG_PER_STEP * unit
            val from = Offset(width / 2f, height / 2f)
            swipe(from, Offset(from.x, from.y - travel * if (pages > 0) 1f else -1f), durationMillis = 200)
        }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    @Test fun opensOnTheStyleInUseAndSaysSo() {
        val switcher = open("dial")
        assertEquals("Dial, 3 de 6", switcher.page())
        assertEquals("EN USO", switcher.state())
    }

    @Test fun oneBezelClickIsOnePageAndTheMiddleUsesIt() {
        val switcher = open("dial")
        switcher.bezel(1)
        assertEquals("Terminal, 4 de 6", switcher.page())
        assertNull(switcher.state())
        switcher.tap(180f)
        assertEquals(listOf("pick terminal"), events)
    }

    @Test fun theBezelStopsAtBothEnds() {
        val switcher = open("dial")
        switcher.bezel(-6)
        assertEquals("Pila de tarjetas, 1 de 6", switcher.page())
        switcher.bezel(9)
        assertEquals("Compañero, 6 de 6", switcher.page())
    }

    @Test fun tappingTheNamesAboveAndBelowChangesPageWithoutPicking() {
        val switcher = open("dial")
        switcher.tap(330f)
        assertEquals("Terminal, 4 de 6", switcher.page())
        switcher.tap(30f)
        switcher.tap(30f)
        assertEquals("Constelación, 2 de 6", switcher.page())
        assertEquals(emptyList<String>(), events)
    }

    @Test fun draggingUpAndDownChangesPageLikeTheBezel() {
        val switcher = open("dial")
        switcher.drag(1)
        assertEquals("Terminal, 4 de 6", switcher.page())
        switcher.drag(-2)
        assertEquals("Constelación, 2 de 6", switcher.page())
        assertEquals(emptyList<String>(), events)
    }

    @Test fun tappingTheStyleInUseKeepsIt() {
        val switcher = open("atlas")
        switcher.tap(250f)
        assertEquals(listOf("pick atlas"), events)
    }

    @Test fun theLastPageAsksForPermissionsWhileOneIsMissingAndGoesAwayOnceGranted() {
        permissions = Permissions(calendar = true, activity = false)
        val switcher = open("companero")
        assertEquals("Compañero, 6 de 7", switcher.page())
        switcher.bezel(1)
        assertEquals("Permisos, 7 de 7", switcher.page())
        switcher.tap(180f)
        assertEquals(listOf("permissions"), events)
        permissions = Permissions(calendar = true, activity = true)
        rule.waitForIdle()
        assertEquals("Compañero, 6 de 6", switcher.page())
    }

    private val bloque = resolveMascotPack("bloque", listOf("idle.png"), "{\"name\": \"Bloque\"}")

    @Test fun theMascotPageSaysWhichMascotAndATapGoesToTheNextWithoutClosing() {
        mascot = SwitcherEntry.Mascot(null, canChange = true)
        val switcher = open("companero")
        switcher.bezel(1)
        assertEquals("Mascota: Tic, 7 de 7", switcher.page())
        // A screen reader says what a double tap does here.
        assertEquals("cambiar", switcher.clickLabel())
        switcher.tap(180f)
        switcher.tap(250f)
        assertEquals(listOf("next mascot", "next mascot"), events)
        // The host saved the next one: the page now names it, and it is still open on it.
        mascot = SwitcherEntry.Mascot(bloque, canChange = true)
        rule.waitForIdle()
        assertEquals("Mascota: Bloque, 7 de 7", switcher.page())
    }

    @Test fun withoutPacksTheMascotPageIsAStatementAndATapDoesNothing() {
        mascot = SwitcherEntry.Mascot(null, canChange = false)
        val switcher = open("companero")
        switcher.bezel(1)
        assertEquals("Mascota: Tic, 7 de 7", switcher.page())
        assertEquals("sin paquetes", switcher.state())
        assertNull(switcher.clickLabel())
        switcher.tap(180f)
        assertEquals(emptyList<String>(), events)
    }

    @Test fun anIncompletePackIsNamedSo() {
        mascot = SwitcherEntry.Mascot(resolveMascotPack("medio", listOf("waving.gif"), null), canChange = true)
        val switcher = open("companero")
        switcher.bezel(1)
        assertEquals("Mascota: medio · sin archivo idle, 7 de 7", switcher.page())
    }
}
