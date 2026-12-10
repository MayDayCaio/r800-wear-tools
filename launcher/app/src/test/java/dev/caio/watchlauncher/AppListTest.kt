package dev.caio.watchlauncher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class AppListTest {
    private val es = Locale.forLanguageTag("es-ES")
    private fun app(label: String, pkg: String = label.lowercase(), act: String = "Main") = AppEntry(label, pkg, act)

    @Test fun excludesTheLauncherItself() {
        val out = buildAppList(listOf(app("Reloj"), app("Launcher", "dev.caio.watchlauncher")), "dev.caio.watchlauncher", es)
        assertEquals(listOf("Reloj"), out.map { it.label })
    }

    @Test fun sortsByLabelIgnoringCaseAndAccents() {
        val out = buildAppList(listOf(app("zoom"), app("Ágora"), app("alarma"), app("Brújula")), "self", es)
        assertEquals(listOf("Ágora", "alarma", "Brújula", "zoom"), out.map { it.label })
    }

    @Test fun dropsBlankLabelsAndTrims() {
        val out = buildAppList(listOf(app("  "), app("  Mapas ", "maps")), "self", es)
        assertEquals(listOf("Mapas"), out.map { it.label })
    }

    @Test fun keepsTwoActivitiesOfOnePackageButDropsExactDuplicates() {
        val raw = listOf(app("Ajustes", "settings", "A"), app("Ajustes", "settings", "A"), app("Wi-Fi", "settings", "B"))
        val out = buildAppList(raw, "self", es)
        assertEquals(listOf("settings/A", "settings/B"), out.map { "${it.packageName}/${it.activityName}" })
    }
}
