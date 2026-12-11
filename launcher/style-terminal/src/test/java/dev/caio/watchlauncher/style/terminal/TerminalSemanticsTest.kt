package dev.caio.watchlauncher.style.terminal

import android.content.ComponentName
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherTheme
import dev.caio.watchlauncher.core.MascotMood
import dev.caio.watchlauncher.core.SampleData
import org.junit.Assert.assertEquals
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.robolectric.Shadows.shadowOf
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What a screen reader is offered: every band a finger can hit is a button with its own action,
 * and the mascot says what the Claude sessions are doing. One method per screen: each gets its
 * own composition, and nothing here waits on the animation clock.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w192dp-h192dp-round-watch-xhdpi")
class TerminalSemanticsTest {

    /** The compose rule starts a bare ComponentActivity, which no manifest of this library module declares. */
    @get:Rule(order = 0) val host = object : ExternalResource() {
        override fun before() {
            val context = ApplicationProvider.getApplicationContext<Context>()
            shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(context.packageName, ComponentActivity::class.java.name))
        }
    }

    @get:Rule(order = 1) val rule = createComposeRule()

    private class Recorder : LauncherActions {
        val calls = ArrayList<String>()
        override fun launch(app: AppInfo) { calls += "launch ${app.label}" }
        override fun openStyleSwitcher() { calls += "styles" }
        override fun requestPermissions() { calls += "permissions" }
        override fun refresh() { calls += "refresh" }
    }

    private fun button(description: String, action: String) = SemanticsMatcher("button '$description' that does '$action'") { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(description) == true &&
            node.config.getOrNull(SemanticsActions.OnClick)?.label == action
    }

    private fun show(state: LauncherState, actions: LauncherActions, nav: Nav = Nav()) {
        rule.setContent { LauncherTheme { TerminalScreen(state, actions, initialNav = nav, frozenFrame = 0) } }
    }

    @Test fun aPageOffersItsRemedyAndTheWayToTheApps() {
        val actions = Recorder()
        show(SampleData.empty, actions)
        rule.onNode(button("hoy", "pedir permiso")).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("permissions"), actions.calls)
        rule.onAllNodes(button("apps", "ver las apps")).assertCountEquals(1)
        // The mascot is not a blank: it says what the Claude sessions are doing.
        rule.onAllNodes(hasContentDescription("claude: sin datos")).assertCountEquals(1)
    }

    @Test fun thePromptBandEntersTheApps() {
        show(SampleData.claude(MascotMood.WORKING), Recorder())
        rule.onAllNodes(hasContentDescription("claude: trabajando")).assertCountEquals(1)
        rule.onNode(button("apps", "ver las apps")).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        // In the list every line is a button named after its app; only the selected one opens.
        rule.onAllNodes(button("ajustes", "abrir")).assertCountEquals(1)
        rule.onAllNodes(button("alarma", "seleccionar")).assertCountEquals(1)
        rule.onAllNodes(button("claude", "volver a las páginas")).assertCountEquals(1)
        rule.onAllNodes(button("hoy", "volver a hoy")).assertCountEquals(1)
    }

    @Test fun theSelectedLineOpensItsApp() {
        val actions = Recorder()
        show(SampleData.full, actions, Nav.Apps)
        rule.onNode(button("ajustes", "abrir")).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("launch Ajustes"), actions.calls)
    }
}
