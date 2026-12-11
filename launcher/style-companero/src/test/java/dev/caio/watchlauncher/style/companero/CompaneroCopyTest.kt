package dev.caio.watchlauncher.style.companero

import android.content.res.Resources
import dev.caio.watchlauncher.core.ClaudeLink
import dev.caio.watchlauncher.core.ClaudeState
import dev.caio.watchlauncher.core.MascotMood
import dev.caio.watchlauncher.core.SampleData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The words as the watch shows them: the logic's answers resolved against the real strings. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
class CompaneroCopyTest {
    private val resources: Resources get() = RuntimeEnvironment.getApplication().resources
    private fun Words.text(): String = raw ?: resources.getString(res, *args.toTypedArray())
    private val full = SampleData.full

    @Test fun theStyleIsCalledCompaneroAndNeverNamesTheAssistant() {
        assertEquals("Compañero", resources.getString(CompaneroStyle.nameRes))
        val all = R.string::class.java.fields.filter { it.name.startsWith("style_companero_") }.map { resources.getString(it.getInt(null)) }
        assertTrue(all.size > 40)
        // "claudewatch" is the companion app's own name; the assistant's name appears nowhere else.
        all.forEach { assertFalse(it, it.replace("claudewatch", "").contains("claude", ignoreCase = true)) }
    }

    /** The fitting of long lines relies on the width axis: narrower must measure narrower. */
    @Test fun theCondensedWidthReallyIsNarrower() {
        val density = androidx.compose.ui.unit.Density(1.875f)
        val measurer = androidx.compose.ui.text.TextMeasurer(
            androidx.compose.ui.text.font.createFontFamilyResolver(RuntimeEnvironment.getApplication()), density, androidx.compose.ui.unit.LayoutDirection.Ltr,
        )
        val metrics = Metrics(360f, density)
        fun width(axis: Float) = measurer.measure("pide permiso para Bash", metrics.type("rowSub", Ink.Clay, width = axis), maxLines = 1, softWrap = false).size.width
        assertTrue("${width(90f)} vs ${width(75f)}", width(75f) < width(90f) * 0.95f)
    }

    @Test fun whatMattersNowInPlainSpanish() {
        fun lines(mood: MascotMood) = nowCard(SampleData.claude(mood)).let { it.headline.text() to it.detail.text() }
        assertEquals("launcher del reloj" to "pide permiso · Bash", lines(MascotMood.ASKING))
        assertEquals("launcher del reloj" to "te espera · ¿Sigo con el tema nuevo?", lines(MascotMood.WAITING))
        assertEquals("Revisión de sprint" to "17:30 · en 50 min", lines(MascotMood.WORKING))
        val free = SampleData.claude(MascotMood.WORKING).copy(events = emptyList())
        assertEquals("Nada pendiente" to "launcher del reloj: trabajando", nowCard(free).let { it.headline.text() to it.detail.text() })
        assertEquals("Sin acceso" to "toca para ver tu agenda", nowCard(SampleData.empty).let { it.headline.text() to it.detail.text() })
        val silent = SampleData.empty.copy(permissions = dev.caio.watchlauncher.core.Permissions(calendar = true))
        assertEquals("Sin agenda" to "el calendario no responde", nowCard(silent).let { it.headline.text() to it.detail.text() })
        assertEquals("el Mac no responde", homeStatus(SampleData.claude(MascotMood.UNREACHABLE))!!.text())
        assertEquals("launcher del reloj: trabajando", homeStatus(SampleData.claude(MascotMood.WORKING))!!.text())
        assertEquals("notas del viaje ha terminado", homeStatus(SampleData.claude(MascotMood.DONE))!!.text())
    }

    @Test fun theAmbientLine() {
        assertEquals("pide permiso · launcher del reloj", ambientLine(SampleData.claude(MascotMood.ASKING)).text())
        assertEquals("17:30 Revisión de sprint", ambientLine(full).text())
        assertEquals("Nada pendiente", ambientLine(full.copy(events = emptyList())).text())
        assertEquals("el Mac no responde", ambientLine(SampleData.claude(MascotMood.UNREACHABLE).copy(events = emptyList())).text())
        val now = SampleData.now
        val ongoing = dev.caio.watchlauncher.core.CalendarEvent("Standup", now.minusMinutes(10), now.plusMinutes(20))
        assertEquals("ahora · Standup", ambientLine(full.copy(events = listOf(ongoing))).text())
        val train = dev.caio.watchlauncher.core.CalendarEvent("Tren a Valencia", now.plusDays(1).withHour(9).withMinute(10), now.plusDays(1).withHour(10))
        assertEquals("mañana 09:10 Tren a Valencia", ambientLine(full.copy(events = listOf(train))).text())
    }

    @Test fun emptyStatesSayWhy() {
        fun empty(link: ClaudeLink) = sessionsEmpty(ClaudeState(link))!!.let { it.headline.text() to it.detail.text() }
        assertEquals("Falta claudewatch" to "la app no está en el reloj", empty(ClaudeLink.NOT_INSTALLED))
        assertEquals("Mac sin conexión" to "reintento cada minuto", empty(ClaudeLink.UNREACHABLE))
        assertEquals("Sin sesiones" to "o el Mac no contesta", empty(ClaudeLink.SILENT))
        assertEquals("Sin permiso" to "para leer claudewatch", empty(ClaudeLink.DENIED))
        assertEquals("Sin datos" to "aún no hay respuesta", empty(ClaudeLink.UNKNOWN))
    }

    @Test fun sessionAndDayRows() {
        assertEquals(listOf("pide permiso · Bash", "en reposo"), sessionRows(SampleData.claude(MascotMood.ASKING)).map { it.status.text() })
        assertEquals(listOf("trabajando · Edit", "en reposo"), sessionRows(SampleData.claude(MascotMood.WORKING)).map { it.status.text() })
        assertEquals(listOf("ha terminado"), sessionRows(SampleData.claude(MascotMood.DONE)).map { it.status.text() })
        // Too narrow for the tool or the name: the state is said whole, never cut.
        assertEquals(listOf("pide permiso", null), sessionRows(SampleData.claude(MascotMood.ASKING)).map { it.short?.text() })
        assertEquals(listOf("trabajando", null), sessionRows(SampleData.claude(MascotMood.WORKING)).map { it.short?.text() })
        assertEquals("una sesión trabajando", sessionLineShort(SampleData.claude(MascotMood.WORKING))?.text())
        assertEquals("una sesión ha terminado", sessionLineShort(SampleData.claude(MascotMood.DONE))?.text())
        assertEquals(null, sessionLineShort(SampleData.claude(MascotMood.ASKING)))
        assertEquals(listOf("despejado", "batería", "pasos"), dayRows(full, "despejado").map { it.label.text() })
        assertEquals(listOf("sin previsión", "batería sin datos", "toca para activar"), dayRows(SampleData.empty, null).map { it.label.text() })
    }
}
