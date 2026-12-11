package dev.caio.watchlauncher.style.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherTheme
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.SampleData
import dev.caio.watchlauncher.core.TechState
import dev.caio.watchlauncher.core.WeatherCondition
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders every state of the Terminal style to launcher/screenshots/terminal/ as the watch
 * draws it: 360 x 360 physical pixels at 300 dpi (density 1.875, 192 dp), round. Everything
 * outside the round screen is painted grey, so anything the edge would clip is plain to see.
 *
 * The pictures are for a person (or a model) to look at next to the mockup. What a machine can
 * judge is asserted on every one of them: nothing lit in the last pixels before the round
 * edge, and in ambient a small share of dim pixels. Run them with
 * `./gradlew :style-terminal:testDebugUnitTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w192dp-h192dp-round-watch-xhdpi")
class TerminalScreenshotTest {

    private val dir = File(System.getProperty("terminal.screenshots.dir") ?: "build/screenshots/terminal").apply { mkdirs() }

    private object NoActions : LauncherActions {
        override fun launch(app: AppInfo) = Unit
        override fun openStyleSwitcher() = Unit
        override fun requestPermissions() = Unit
        override fun refresh() = Unit
    }

    private fun shot(name: String, state: LauncherState, nav: Nav = Nav(), fontScale: Float = 1f) {
        val file = File(dir, "$name.png")
        captureRoboImage(file.path) {
            CompositionLocalProvider(LocalDensity provides Density(WATCH_DENSITY, fontScale)) {
                Box(Modifier.size(192.dp).background(OUTSIDE)) {
                    Box(Modifier.fillMaxSize().clip(CircleShape)) {
                        LauncherTheme { TerminalScreen(state, NoActions, initialNav = nav) }
                    }
                }
            }
        }
        val image = ImageIO.read(file)
        assertEquals("$name: width", SIDE, image.width)
        assertEquals("$name: height", SIDE, image.height)
        assertEquals("$name: lit pixels in the last $EDGE_MARGIN px before the round edge", 0, litNearTheEdge(image))
        if (state.ambient) {
            val lit = litFraction(image)
            assertTrue("$name: ambient lights ${"%.2f".format(lit * 100)} % of the screen", lit < AMBIENT_MAX_LIT)
            val brightest = brightest(image)
            println("AMBIENT $name: ${"%.2f".format(lit * 100)} % lit, brightest level $brightest")
            assertTrue("$name: ambient has a pixel as bright as $brightest", brightest <= AMBIENT_MAX_LEVEL)
        }
    }

    /** Channel values (0..255) of the pixel at ([x], [y]). */
    private fun level(image: BufferedImage, x: Int, y: Int): Int {
        val rgb = image.getRGB(x, y)
        return maxOf((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)
    }

    private inline fun forEachPixelInside(image: BufferedImage, from: Float, to: Float, block: (Int, Int) -> Unit) {
        val c = (SIDE - 1) / 2f
        for (y in 0 until SIDE) for (x in 0 until SIDE) {
            val r = hypot(x - c, y - c)
            if (r >= from && r < to) block(x, y)
        }
    }

    /** Pixels that are not black in the band next to the round edge: anything there risks the bezel. */
    private fun litNearTheEdge(image: BufferedImage): Int {
        var lit = 0
        forEachPixelInside(image, SIDE / 2f - EDGE_MARGIN, SIDE / 2f - 1f) { x, y -> if (level(image, x, y) > 12) lit++ }
        return lit
    }

    private fun litFraction(image: BufferedImage): Double {
        var lit = 0
        var all = 0
        forEachPixelInside(image, 0f, SIDE / 2f - 1f) { x, y -> all++; if (level(image, x, y) > 24) lit++ }
        return lit.toDouble() / all
    }

    private fun brightest(image: BufferedImage): Int {
        var top = 0
        forEachPixelInside(image, 0f, SIDE / 2f - 1f) { x, y -> top = maxOf(top, level(image, x, y)) }
        return top
    }

    private val full = SampleData.full
    private val empty = SampleData.empty
    private fun at(hour: Int, minute: Int) = full.copy(now = full.now.withHour(hour).withMinute(minute))

    private fun apps(vararg labels: String) = labels.map { AppInfo(it, "com.example." + it.lowercase().filter(Char::isLetter), "Main") }

    private val three = full.copy(apps = apps("Ajustes", "Mapas", "Tiempo"))
    private val thirty = full.copy(
        apps = apps(
            "Ajustes", "Alarma", "Asistente", "Brújula", "Calculadora", "Calendario", "Cámara", "Claude", "Contactos",
            "Cronómetro", "Entreno", "Fit", "Gmail", "Grabadora", "Keep", "Linterna", "Mapas", "Mensajes", "Música",
            "Notas", "Pagos", "Play Store", "Recordatorios", "Reloj mundial", "Salud", "Spotify", "Teléfono",
            "Temporizador", "Tiempo",
        ) + AppInfo("Tailscale", "com.tailscale.ipn", "Main", launchCount = 9),
    )
    private val longLabels = full.copy(
        apps = apps("Mapas", "Recordatorios y listas de la compra compartidas", "Reloj mundial y temporizadores") +
            AppInfo("Registro de actividad física", "com.samsung.android.wear.shealth.tracker.exercise", "Main", launchCount = 2),
    )

    private fun commandsOf(state: LauncherState) = buildCommands(state.apps, state.tech, STRINGS)
    private fun indexOf(state: LauncherState, name: String) = commandsOf(state).indexOfFirst { it.name == name }
    private fun list(state: LauncherState, name: String) = Nav(Screen.APPS, indexOf(state, name))
    private fun card(state: LauncherState, name: String): Nav {
        val commands = commandsOf(state)
        val index = commands.indexOfFirst { it.name == name }
        return Nav(Screen.APPS, index, filter = commands[index].initial)
    }
    /** A fast spin caught mid-turn: the group listed, the trail from where it started. */
    private fun spin(state: LauncherState, name: String, from: Char, clockwise: Boolean = true): Nav =
        card(state, name).copy(trailFrom = from, trailClockwise = clockwise, settled = false)

    // ---- home ----

    @Test fun home_full() = shot("home_full", full)
    @Test fun home_empty() = shot("home_empty", empty)
    @Test fun home_night() = shot("home_night", at(22, 50).copy(events = emptyList()))
    @Test fun home_before_dawn() = shot("home_before_dawn", at(6, 10))
    @Test fun home_midday() = shot("home_midday", at(12, 58))
    @Test fun home_ambient() = shot("home_ambient", full.copy(ambient = true))
    @Test fun home_ambient_empty() = shot("home_ambient_empty", empty.copy(ambient = true))
    @Test fun home_ambient_night_low_battery() =
        shot("home_ambient_night_low_battery", at(23, 59).copy(ambient = true, events = emptyList(), battery = Battery(9, false)))

    @Test fun home_no_calendar_permission() =
        shot("home_no_calendar_permission", full.copy(events = null, permissions = Permissions(calendar = false, activity = true)))
    @Test fun home_calendar_silent() = shot("home_calendar_silent", full.copy(events = null))
    @Test fun home_free_day() = shot("home_free_day", full.copy(events = emptyList()))
    @Test fun home_no_weather() = shot("home_no_weather", full.copy(weather = null))
    @Test fun home_no_steps() = shot("home_no_steps", full.copy(steps = null, permissions = Permissions(calendar = true, activity = false)))
    @Test fun home_no_root_shell() = shot("home_no_root_shell", full.copy(tech = full.tech.copy(rootLock = null)))
    @Test fun home_root_open() = shot("home_root_open", full.copy(tech = full.tech.copy(rootLock = RootLock.OPEN)))
    @Test fun home_no_claude_session() = shot("home_no_claude_session", full.copy(claude = null))
    @Test fun home_no_network() = shot("home_no_network", full.copy(tech = TechState(rootLock = RootLock.LOCKED), weather = null))
    @Test fun home_tailscale_only() = shot("home_tailscale_only", full.copy(tech = full.tech.copy(wlanIp = null)))
    @Test fun home_low_battery() = shot("home_low_battery", full.copy(battery = Battery(9, false)))
    @Test fun home_charging() = shot("home_charging", full.copy(battery = Battery(100, true)))

    @Test fun home_long_texts() = shot(
        "home_long_texts",
        full.copy(
            events = listOf(
                CalendarEvent(
                    "Reunión trimestral de planificación con todo el equipo",
                    full.now.minusMinutes(10), full.now.plusMinutes(50), location = "Sala Picasso, planta 3",
                ),
            ),
            weather = full.weather?.copy(temperatureC = -12.4, condition = WeatherCondition.PARTLY_CLOUDY),
            tech = TechState(wlanIp = "192.168.100.148", tailscaleIp = "100.84.12.7", rootLock = RootLock.LOCKED),
            claude = full.claude?.copy(title = "r800-wear-tools", status = "hace 3 h 12"),
        ),
    )

    @Test fun home_all_day_event() {
        val midnight = full.now.toLocalDate().atStartOfDay(full.now.zone)
        shot("home_all_day_event", full.copy(events = listOf(CalendarEvent("Festivo en Madrid", midnight, midnight.plusDays(1), allDay = true))))
    }

    @Test fun home_font_scale_130() = shot("home_font_scale_130", full, fontScale = 1.3f)

    // ---- apps ----

    @Test fun apps_first() = shot("apps_first", full, Nav(Screen.APPS, 0))
    @Test fun apps_middle() = shot("apps_middle", full, list(full, "cronómetro"))
    @Test fun apps_last_styles() = shot("apps_last_styles", full, Nav(Screen.APPS, commandsOf(full).lastIndex))
    @Test fun apps_three() = shot("apps_three", three, list(three, "mapas"))
    @Test fun apps_loading() = shot("apps_loading", full.copy(apps = emptyList()), Nav(Screen.APPS, 0))
    @Test fun apps_thirty_first() = shot("apps_thirty_first", thirty, Nav(Screen.APPS, 0))
    @Test fun apps_thirty_middle() = shot("apps_thirty_middle", thirty, list(thirty, "mapas"))
    @Test fun apps_thirty_tunnel() = shot("apps_thirty_tunnel", thirty, list(thirty, "tailscale"))
    @Test fun apps_thirty_last() = shot("apps_thirty_last", thirty, Nav(Screen.APPS, commandsOf(thirty).lastIndex))
    @Test fun apps_long_label() = shot("apps_long_label", longLabels, list(longLabels, "recordatorios y listas de la compra compartidas"))
    @Test fun apps_font_scale_130() = shot("apps_font_scale_130", thirty, list(thirty, "cronómetro"), fontScale = 1.3f)

    // ---- bezel: at rest, mid-turn, selected ----

    @Test fun bezel_1_rest() = shot("bezel_1_rest", thirty, list(thirty, "cronómetro"))
    @Test fun bezel_2_mid_turn() = shot("bezel_2_mid_turn", thirty, spin(thirty, "tailscale", from = 'c'))
    @Test fun bezel_3_selected() = shot("bezel_3_selected", thirty, card(thirty, "tailscale"))
    @Test fun bezel_mid_turn_backwards() =
        shot("bezel_mid_turn_backwards", thirty, spin(thirty, "calculadora", from = 'p', clockwise = false))

    // ---- detail card ----

    @Test fun detail_app() = shot("detail_app", full, card(full, "cronómetro"))
    @Test fun detail_tunnel_up() = shot("detail_tunnel_up", full, card(full, "tailscale"))
    @Test fun detail_tunnel_down() = shot("detail_tunnel_down", full.copy(tech = full.tech.copy(tailscaleIp = null)), card(full, "tailscale"))
    @Test fun detail_styles() = shot("detail_styles", full, card(full, "estilos"))
    @Test fun detail_long_label() = shot("detail_long_label", longLabels, card(longLabels, "registro de actividad física"))
    @Test fun detail_font_scale_130() = shot("detail_font_scale_130", thirty, card(thirty, "tailscale"), fontScale = 1.3f)

    private companion object {
        /** 300 dpi: what the SM-R800 reports. */
        const val WATCH_DENSITY = 1.875f
        const val SIDE = 360
        val OUTSIDE = Color(0xFF3A3D46)

        /** Nothing may be drawn this close to the round edge: the raised bezel shades it. */
        const val EDGE_MARGIN = 4f

        /**
         * Always-on budget: at most this share of the screen lit, and nothing brighter than this
         * level (the clock's #d9d6cf: it is read all day, outdoors too, so it is not dimmed further).
         * The share was 3 % with the hairline serif clock; the mono's light cut has sturdier strokes
         * and the lines under it are SemiBold. They were then raised from 15-16 px to 20-22 px so
         * they can be read on the wrist, and the fullest face (clock, date, event) lights 4.2 %:
         * still far under the 15 % Wear OS asks of an always-on screen.
         */
        const val AMBIENT_MAX_LIT = 0.045
        const val AMBIENT_MAX_LEVEL = 0xDC
    }
}
