package dev.caio.watchlauncher.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AppListTest {
    private fun app(label: String, pkg: String = label.lowercase(), act: String = "Main", count: Int = 0) =
        AppInfo(label, pkg, act, count)

    @Test fun excludesTheLauncherItself() {
        val out = buildAppList(listOf(app("Reloj"), app("Launcher", "dev.caio.watchlauncher")), "dev.caio.watchlauncher")
        assertEquals(listOf("Reloj"), out.map { it.label })
    }

    @Test fun sortsByLabelIgnoringCaseAndAccents() {
        val out = buildAppList(listOf(app("zoom"), app("Ágora"), app("alarma"), app("Brújula")), "self")
        assertEquals(listOf("Ágora", "alarma", "Brújula", "zoom"), out.map { it.label })
    }

    @Test fun dropsBlankLabelsAndTrims() {
        val out = buildAppList(listOf(app("  "), app("  Mapas ", "maps")), "self")
        assertEquals(listOf("Mapas"), out.map { it.label })
    }

    @Test fun keepsTwoActivitiesOfOnePackageButDropsExactDuplicates() {
        val raw = listOf(app("Ajustes", "settings", "A"), app("Ajustes", "settings", "A"), app("Wi-Fi", "settings", "B"))
        assertEquals(listOf("settings/A", "settings/B"), buildAppList(raw, "self").map { it.key })
    }

    @Test fun attachesPersistedLaunchCountsByKey() {
        val out = buildAppList(listOf(app("Mapas", "maps"), app("Reloj", "clock")), "self", mapOf("maps/Main" to 4))
        assertEquals(listOf(4, 0), out.map { it.launchCount })
    }

    @Test fun mostUsedPutsLaunchedAppsFirstAndKeepsTiesAlphabetical() {
        val list = listOf(app("Zoom", count = 2), app("Alarma"), app("Mapas", count = 7), app("Ágora"), app("Brújula", count = 2))
        assertEquals(listOf("Mapas", "Brújula", "Zoom", "Ágora", "Alarma"), list.mostUsed().map { it.label })
    }

    @Test fun alphabeticalDoesNotDependOnLaunchCounts() {
        val list = listOf(app("Zoom", count = 9), app("alarma"))
        assertEquals(listOf("alarma", "Zoom"), list.alphabetical().map { it.label })
    }
}
