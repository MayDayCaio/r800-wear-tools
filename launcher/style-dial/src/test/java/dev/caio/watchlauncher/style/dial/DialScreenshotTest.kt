package dev.caio.watchlauncher.style.dial

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.ClaudeSession
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherTheme
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.SampleData
import dev.caio.watchlauncher.core.TechState
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalTime

/**
 * Renders every state of the Dial to PNG files, at the watch's real size (360 x 360 px, 300 dpi,
 * round), so the look can be reviewed without a device. Run `./gradlew :style-dial:testDebugUnitTest`
 * and open `launcher/screenshots/dial/`. Outside the round screen the files are dark red: anything
 * that would be clipped by the bezel shows up cut against it.
 *
 * These tests assert nothing about pixels: they only fail when a state cannot be drawn at all.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w192dp-h192dp-small-notlong-round-300dpi")
class DialScreenshotTest {

    private val dir = directory

    private companion object {
        val directory = File(System.getProperty("dial.screenshots.dir") ?: "build/dial-screenshots")

        /** A scenario that was renamed or dropped must not leave its old picture behind. */
        @JvmStatic @BeforeClass fun clear() {
            directory.mkdirs()
            directory.listFiles { file -> file.extension == "png" }?.forEach { it.delete() }
        }
    }

    // --- data -------------------------------------------------------------------------------

    private fun app(label: String, pkg: String, count: Int = 0) = AppInfo(label, pkg, "Main", count)

    /** What a watch like the owner's has installed, with a believable use history. */
    private val deviceApps = listOf(
        app("Tiempo", "com.google.android.wearable.weather", 14),
        app("Agenda", "com.google.android.calendar", 11),
        app("Claude", "dev.caio.claudewatch", 9),
        app("Mapas", "com.google.android.apps.maps", 7),
        app("Cronómetro", "com.google.android.deskclock.stopwatch", 6),
        app("Alarma", "com.google.android.deskclock.alarm", 5),
        app("Tailscale", "com.tailscale.ipn", 4),
        app("rootctl", "dev.caio.rootctl", 3),
        app("Ajustes", "com.android.settings", 2),
        app("Play Store", "com.android.vending", 1),
    )

    private val threeApps = deviceApps.take(3)

    private val thirtyApps = deviceApps + listOf(
        "Teléfono", "Contactos", "Mensajes", "Temporizador", "Fit", "Lavado de manos", "Linterna", "Cartera", "Asistente",
        "Buscar mi teléfono", "Reloj mundial", "Correo", "Notas", "Fotos", "Brújula", "Calculadora", "Música",
        "Cámara", "Grabadora", "Navegador",
    ).mapIndexed { i, label -> app(label, "com.example.app$i") }

    /** A ring where half the apps are unknown to the dial and show their monogram. */
    private val mixedApps = listOf(
        app("Tiempo", "com.google.android.wearable.weather", 14),
        app("Lavado de manos", "com.google.android.wearable.handwash", 12),
        app("Agenda", "com.google.android.calendar", 11),
        app("Respiración", "com.example.breathe", 9),
        app("Teléfono", "com.google.android.dialer", 8),
        app("Traductor", "com.example.translate", 6),
        app("Ajustes", "com.android.settings", 5),
        app("Samsung Health", "com.sec.android.app.shealth", 4),
        app("Contactos", "com.google.android.contacts", 3),
        app("Podcasts", "com.example.podcasts", 2),
    )

    private val longLabel = app("Recordatorios y notas de voz compartidas", "com.example.longest", 99)

    private fun full(apps: List<AppInfo> = deviceApps) = SampleData.full.copy(
        apps = apps,
        // The mockup's own data: next event at 17:30, rain at 18.
        events = listOf(
            CalendarEvent("Revisión PR", SampleData.now.withHour(17).withMinute(30), SampleData.now.withHour(18).withMinute(0), location = "Meet"),
        ),
    )

    private fun empty(apps: List<AppInfo> = deviceApps) = SampleData.empty.copy(apps = apps)

    // --- harness ----------------------------------------------------------------------------

    /**
     * [index] is the slot under the index; [position] where the ring is drawn (differs mid-turn);
     * [wake] how lit the ring's icons are (0 at rest on "Hoy", 1 while browsing).
     */
    private fun shoot(
        name: String,
        state: LauncherState,
        index: Int = 0,
        position: Float = index.toFloat(),
        wake: Float = if (index == 0 && position == 0f) 0f else 1f,
        fontScale: Float = 1f,
    ) {
        val slots = buildSlots(state.apps)
        captureRoboImage(File(dir, "$name.png").path) {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                LauncherTheme {
                    Box(Modifier.fillMaxSize().background(Color(0xFF400000))) {
                        DialFace(
                            state = state, slots = slots, target = index, position = { position }, wake = { wake },
                            modifier = Modifier.fillMaxSize().clip(CircleShape).background(Color.Black),
                        )
                    }
                }
            }
        }
    }

    private fun slotOf(state: LauncherState, label: String): Int =
        buildSlots(state.apps).indexOfFirst { it is DialSlot.App && it.app.label == label }

    // --- home -------------------------------------------------------------------------------

    @Test fun home() {
        shoot("home-full", full())
        shoot("home-empty", empty())
        shoot("home-empty-calendar-granted", empty().copy(permissions = Permissions(calendar = true, activity = true)))
        shoot("home-device-first-minutes", empty().copy(
            daylight = SampleData.full.daylight, battery = Battery(41, charging = true), events = emptyList(),
            permissions = Permissions(calendar = true, activity = true), now = SampleData.now.withHour(1).withMinute(37),
        ))
        shoot("home-night", full().copy(now = SampleData.now.withHour(1).withMinute(37)))
        shoot("home-night-evening", full().copy(now = SampleData.now.withHour(21).withMinute(15)))
        shoot("home-dawn-soon", full().copy(now = SampleData.now.withHour(7).withMinute(41)))
        shoot("home-morning", full().copy(now = SampleData.now.withHour(9).withMinute(5)))
        shoot("home-ambient", full().copy(ambient = true))
        shoot("home-ambient-event-far", full().copy(ambient = true, now = SampleData.now.withHour(12).withMinute(10)))
        shoot("home-ambient-night", full().copy(ambient = true, now = SampleData.now.withHour(1).withMinute(37)))
        shoot("home-ambient-empty", empty().copy(ambient = true))
        shoot("home-no-calendar-permission", full().copy(events = null, permissions = Permissions(calendar = false, activity = true)))
        shoot("home-no-calendar-provider", full().copy(events = null))
        shoot("home-free-day", full().copy(events = emptyList()))
        shoot("home-no-weather", full().copy(weather = null))
        shoot("home-event-now", full().copy(now = SampleData.now.withHour(17).withMinute(41)))
        shoot("home-long-event", full().copy(events = listOf(
            CalendarEvent("Reunión trimestral de planificación con todo el equipo", SampleData.now.withHour(17).withMinute(30), SampleData.now.withHour(18)),
        )))
        shoot("home-low-battery", full().copy(battery = Battery(9, charging = false)))
        shoot("home-charging", full().copy(battery = Battery(100, charging = true)))
        shoot("home-no-battery", full().copy(battery = null))
        shoot("home-widest-time", full().copy(
            now = SampleData.now.withHour(20).withMinute(48),
            daylight = Daylight(LocalTime.of(8, 28), LocalTime.of(17, 48)),
        ))
        shoot("home-zeros-time", full().copy(now = SampleData.now.withHour(0).withMinute(0)))
        shoot("home-descenders-time", full().copy(now = SampleData.now.withHour(13).withMinute(59)))
        shoot("home-font-scale-1.3", full(), fontScale = 1.3f)
        shoot("home-font-scale-1.3-long-event", full().copy(events = listOf(
            CalendarEvent("Reunión trimestral de planificación", SampleData.now.withHour(17).withMinute(30), SampleData.now.withHour(18)),
        )), fontScale = 1.3f)
        shoot("home-font-scale-0.85", full(), fontScale = 0.85f)
        shoot("home-no-apps", full(emptyList()))
        // What the ring looks like for the second after coming back to "Hoy", before it steps back.
        shoot("home-ring-awake", full(), wake = 1f)
    }

    // --- apps -------------------------------------------------------------------------------

    @Test fun apps() {
        val s = full()
        shoot("apps-first", s, index = 1)
        shoot("apps-middle", s, index = slotOf(s, "Cronómetro"))
        shoot("apps-last-styles", s, index = buildSlots(s.apps).lastIndex)
        // Ambient always shows "Hoy", whatever was under the index.
        shoot("apps-ambient", s.copy(ambient = true), index = 1)

        // Half of these are unknown to the dial: they show a monogram.
        val mixed = full(mixedApps)
        shoot("apps-monograms-home", mixed)
        shoot("apps-monograms-selected", mixed, index = slotOf(mixed, "Lavado de manos"))
        shoot("apps-monograms-turning", mixed, index = 3, position = 2.3f)

        val three = full(threeApps)
        shoot("apps-3-home", three)
        shoot("apps-3-first", three, index = 1)
        shoot("apps-3-last-styles", three, index = 4)
        // A short ring has a seam at the bottom: the slot that crosses it fades instead of jumping.
        shoot("apps-3-turning-seam", three, index = 3, position = 2.5f)
        shoot("apps-3-turning", three, index = 2, position = 1.3f)
        shoot("apps-1-home", full(deviceApps.take(1)))
        shoot("apps-1-selected", full(deviceApps.take(1)), index = 1)

        val thirty = full(thirtyApps)
        shoot("apps-30-home", thirty)
        shoot("apps-30-first", thirty, index = 1)
        shoot("apps-30-middle", thirty, index = 16)
        shoot("apps-30-last-styles", thirty, index = 31)
        shoot("apps-30-turning", thirty, index = 16, position = 15.4f)
        // Every glyph the dial can draw, eleven at a time.
        shoot("glyphs-1", thirty, index = 5)
        shoot("glyphs-2", thirty, index = 15)
        shoot("glyphs-3", thirty, index = 25)

        val long = full(deviceApps + longLabel + app("Recordatorios y notas", "com.example.reminders", 98) + app("Samsung Health Monitor", "com.example.monitor", 97))
        shoot("apps-long-label", long, index = slotOf(long, "Recordatorios y notas"))
        shoot("apps-longest-label", long, index = slotOf(long, longLabel.label))
        shoot("apps-two-line-label", long, index = slotOf(long, "Samsung Health Monitor"))
        val work = full(deviceApps.drop(2) + app("Calendario de trabajo", "com.example.calendar.work", 50))
        shoot("apps-two-line-label-with-data", work, index = slotOf(work, "Calendario de trabajo"))
        shoot("apps-two-line-label-with-data-font-scale-1.3", work, index = slotOf(work, "Calendario de trabajo"), fontScale = 1.3f)
        shoot("apps-medium-label", thirty, index = slotOf(thirty, "Lavado de manos"))
        shoot("apps-44-label", thirty, index = slotOf(thirty, "Cronómetro"))
        shoot("apps-36-label", thirty, index = slotOf(thirty, "Temporizador"))
        shoot("apps-font-scale-1.3", s, index = 1, fontScale = 1.3f)
        shoot("apps-font-scale-1.3-calendar", s, index = slotOf(s, "Agenda"), fontScale = 1.3f)
    }

    // --- bezel ------------------------------------------------------------------------------

    @Test fun bezel() {
        val s = full()
        shoot("bezel-1-rest", s)
        shoot("bezel-2-leaving-home", s, index = 1, position = 0.45f, wake = 0.6f)
        shoot("bezel-3-mid-turn", s, index = 2, position = 1.27f)
        shoot("bezel-4-just-landed", s, index = 2)
        shoot("bezel-5-selected", s, index = 2)
        shoot("bezel-6-mid-turn-back", s, index = 1, position = 1.7f)
        shoot("bezel-7-returning-home", s, index = 0, position = 0.5f, wake = 1f)
    }

    // --- empty states of the apps the dial has live data for --------------------------------------

    @Test fun emptyStates() {
        val e = empty()
        shoot("empty-weather", e, index = slotOf(e, "Tiempo"))
        shoot("empty-calendar-no-permission", e, index = slotOf(e, "Agenda"))
        shoot("empty-calendar-no-provider", e.copy(permissions = Permissions(true, true)), index = slotOf(e, "Agenda"))
        shoot("empty-calendar-free", e.copy(events = emptyList(), permissions = Permissions(true, true)), index = slotOf(e, "Agenda"))
        shoot("empty-claude-no-session", e, index = slotOf(e, "Claude"))
        shoot("empty-root-no-shell", e, index = slotOf(e, "rootctl"))
        shoot("empty-tailscale-down", e, index = slotOf(e, "Tailscale"))
        shoot("empty-settings", e, index = slotOf(e, "Ajustes"))
        val fit = empty(deviceApps + app("Fit", "com.google.android.apps.fitness", 20))
        shoot("empty-steps", fit, index = slotOf(fit, "Fit"))
        shoot("empty-steps-granted", fit.copy(permissions = Permissions(true, true)), index = slotOf(fit, "Fit"))
    }

    @Test fun liveData() {
        val s = full(deviceApps + app("Fit", "com.google.android.apps.fitness", 20))
        shoot("data-calendar", s, index = slotOf(s, "Agenda"))
        shoot("data-calendar-now", s.copy(now = SampleData.now.withHour(17).withMinute(41)), index = slotOf(s, "Agenda"))
        shoot("data-claude", s, index = slotOf(s, "Claude"))
        shoot("data-claude-long", s.copy(claude = ClaudeSession("refactor del launcher del reloj", "esperando tu respuesta desde hace 22 min")), index = slotOf(s, "Claude"))
        shoot("data-root-locked", s, index = slotOf(s, "rootctl"))
        shoot("data-root-open", s.copy(tech = TechState("192.168.1.42", "100.84.12.7", RootLock.OPEN)), index = slotOf(s, "rootctl"))
        shoot("data-tailscale", s, index = slotOf(s, "Tailscale"))
        shoot("data-settings", s, index = slotOf(s, "Ajustes"))
        shoot("data-settings-low-charging", s.copy(battery = Battery(9, true)), index = slotOf(s, "Ajustes"))
        shoot("data-steps", s, index = slotOf(s, "Fit"))
        shoot("data-other-app", s, index = slotOf(s, "Mapas"))
    }
}
