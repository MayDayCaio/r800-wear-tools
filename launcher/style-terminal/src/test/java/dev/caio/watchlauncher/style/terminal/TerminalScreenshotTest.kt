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
import dev.caio.watchlauncher.core.ClaudeLink
import dev.caio.watchlauncher.core.ClaudeState
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LocalMascotChoice
import dev.caio.watchlauncher.core.MascotChoice
import dev.caio.watchlauncher.core.LauncherTheme
import dev.caio.watchlauncher.core.MascotMood
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.SampleData
import dev.caio.watchlauncher.core.TechState
import dev.caio.watchlauncher.core.WeatherCondition
import java.awt.RenderingHints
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
 * Renders every screen of the Terminal style to launcher/screenshots/style-terminal/ as the
 * watch draws it: 360 x 360 physical pixels at 300 dpi (density 1.875, 192 dp), round. Everything
 * outside the round screen is painted grey, so anything the edge would clip is plain to see.
 *
 * The pictures are for a person (or a model) to look at. What a machine can judge is asserted on
 * every one of them: nothing lit in the last pixels before the round edge, and in ambient a
 * small share of dim pixels. Contact sheets (full size and half size) go to `sheets/`.
 * Run with `./gradlew :style-terminal:testDebugUnitTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w192dp-h192dp-round-watch-xhdpi")
class TerminalScreenshotTest {

    private val dir = File(System.getProperty("terminal.screenshots.dir") ?: "build/screenshots/style-terminal")
    private val shots = ArrayList<Pair<String, BufferedImage>>()

    private object NoActions : LauncherActions {
        override fun launch(app: AppInfo) = Unit
        override fun openStyleSwitcher() = Unit
        override fun requestPermissions() = Unit
        override fun refresh() = Unit
    }

    /** [frame] is the frame of the 6 fps clock the cursor and the mascot are stopped on. */
    private fun shot(name: String, state: LauncherState, nav: Nav = Nav(), fontScale: Float = 1f, frame: Int = 0, mascot: MascotChoice = MascotChoice.Tic) {
        val file = File(dir, "$name.png")
        captureRoboImage(file.path) {
            CompositionLocalProvider(LocalDensity provides Density(WATCH_DENSITY, fontScale), LocalMascotChoice provides mascot) {
                Box(Modifier.size(192.dp).background(OUTSIDE)) {
                    Box(Modifier.fillMaxSize().clip(CircleShape)) {
                        LauncherTheme { TerminalScreen(state, NoActions, initialNav = nav, frozenFrame = frame) }
                    }
                }
            }
        }
        val image = ImageIO.read(file)
        shots += name to image
        assertEquals("$name: width", SIDE, image.width)
        assertEquals("$name: height", SIDE, image.height)
        assertEquals("$name: lit pixels in the last $EDGE_MARGIN px before the round edge", 0, litNearTheEdge(image))
        if (state.ambient) {
            val lit = litFraction(image)
            // The everyday face (the event, or less) keeps the tight budget; a third line is the
            // exception: something needs the owner, or the watch is on its charger.
            val budget = if (ambientLines(state, STRINGS).size < AMBIENT_LINES) AMBIENT_MAX_LIT else AMBIENT_MAX_LIT_BUSY
            assertTrue("$name: ambient lights ${"%.2f".format(lit * 100)} % of the screen, budget ${budget * 100} %", lit < budget)
            val brightest = brightest(image)
            println("AMBIENT $name: ${"%.2f".format(lit * 100)} % lit, brightest level $brightest")
            assertTrue("$name: ambient has a pixel as bright as $brightest", brightest <= AMBIENT_MAX_LEVEL)
        }
    }

    /** Every picture taken so far whose name starts with [prefix], on sheets of nine at full size and one at half size. */
    private fun sheets(prefix: String) {
        val group = shots.filter { it.first.startsWith(prefix) }
        val out = File(dir, "sheets").apply { mkdirs() }
        group.chunked(9).forEachIndexed { page, tiles -> ImageIO.write(sheet(tiles, 3, SIDE), "png", File(out, "$prefix-${page + 1}.png")) }
        ImageIO.write(sheet(group, 5, SIDE / 2), "png", File(out, "$prefix-half.png"))
    }

    private fun sheet(tiles: List<Pair<String, BufferedImage>>, columns: Int, tile: Int): BufferedImage {
        val rows = (tiles.size + columns - 1) / columns
        val caption = 16
        val image = BufferedImage(columns * tile, rows * (tile + caption), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.color = java.awt.Color(0x3A, 0x3D, 0x46)
        g.fillRect(0, 0, image.width, image.height)
        g.color = java.awt.Color.WHITE
        tiles.forEachIndexed { i, (name, picture) ->
            val x = i % columns * tile
            val y = i / columns * (tile + caption)
            g.drawImage(picture, x, y, tile, tile, null)
            g.drawString(name, x + 4, y + tile + 12)
        }
        g.dispose()
        return image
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
    private fun page(page: Page) = Nav(page = page.ordinal)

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
    private fun numbered(count: Int) = full.copy(apps = List(count) { AppInfo("App %04d".format(it + 1), "com.example.app$it", "Main") })
    private val hundred = numbered(104)
    private val thousand = numbered(1234)
    private val longLabels = full.copy(
        apps = apps("Mapas", "Recordatorios y listas de la compra compartidas", "Reloj mundial y temporizadores") +
            AppInfo("Registro de actividad física", "com.samsung.android.wear.shealth.tracker.exercise", "Main", launchCount = 2),
    )

    private fun commandsOf(state: LauncherState) = buildCommands(state.apps, STRINGS)
    private fun list(state: LauncherState, name: String) = Nav(Screen.APPS, Page.entries.lastIndex, commandsOf(state).indexOfFirst { it.name == name })
    private fun last(state: LauncherState) = Nav(Screen.APPS, Page.entries.lastIndex, commandsOf(state).lastIndex)

    private val longEvent = CalendarEvent(
        "Reunión trimestral de planificación con todo el equipo",
        full.now.plusMinutes(20), full.now.plusMinutes(80), location = "Sala Picasso, planta 3",
    )

    // One method for every scenario: Compose binds its frame clock to the first Robolectric
    // environment, and a second test method would get no recompositions (see SCREENSHOTS.md).
    @Test fun everyScreen() {
        dir.mkdirs()
        dir.listFiles { file -> file.extension == "png" }?.forEach { it.delete() }
        File(dir, "sheets").deleteRecursively()

        // ---- $ hoy ----
        shot("today_full", full)
        shot("today_cursor_off", full, frame = CURSOR_FRAMES)
        shot("today_empty", empty)
        shot("today_free", full.copy(events = emptyList()))
        shot("today_free_night", at(22, 50).copy(events = emptyList()))
        shot("today_no_calendar_permission", full.copy(events = null, permissions = Permissions(calendar = false, activity = true)))
        shot("today_calendar_silent", full.copy(events = null))
        shot("today_long_title", full.copy(events = listOf(longEvent)))
        shot("today_long_title_urgent", full.copy(events = listOf(longEvent), battery = Battery(9, false)))
        shot("today_ongoing", full.copy(events = listOf(CalendarEvent("Daily", full.now.minusMinutes(10), full.now.plusMinutes(20), location = "Meet"))))
        shot("today_soon", full.copy(events = listOf(CalendarEvent("Daily", full.now.plusMinutes(9), full.now.plusMinutes(30)))))
        val late = at(22, 50)
        shot("today_tomorrow", late.copy(events = listOf(CalendarEvent("Daily", late.now.plusDays(1).withHour(9).withMinute(0), late.now.plusDays(1).withHour(9).withMinute(15)))))
        val midnight = full.now.toLocalDate().atStartOfDay(full.now.zone)
        shot("today_all_day", full.copy(events = listOf(CalendarEvent("Festivo en Madrid", midnight, midnight.plusDays(1), allDay = true))))
        shot("today_low_battery", full.copy(battery = Battery(9, false)))
        shot("today_charging", full.copy(battery = Battery(62, true)))
        shot("today_root_open", full.copy(tech = full.tech.copy(rootLock = RootLock.OPEN)))
        shot("today_asking_low_battery", SampleData.claude(MascotMood.ASKING).copy(battery = Battery(9, false)), frame = 2)
        shot("today_no_weather", full.copy(weather = null))
        shot("today_long_status", full.copy(weather = full.weather?.copy(temperatureC = -12.4, condition = WeatherCondition.PARTLY_CLOUDY), battery = Battery(100, false)))
        shot("today_claude_working", SampleData.claude(MascotMood.WORKING), frame = 2)
        shot("today_claude_waiting", SampleData.claude(MascotMood.WAITING), frame = 4)
        shot("today_claude_asking", SampleData.claude(MascotMood.ASKING), frame = 2)
        shot("today_claude_done", SampleData.claude(MascotMood.DONE), frame = 3)
        shot("today_claude_none", SampleData.claude(MascotMood.NONE), frame = 0)
        shot("today_empty_night", empty.copy(now = empty.now.withHour(23).withMinute(30)), frame = 12)
        shot("today_claude_unreachable", SampleData.claude(MascotMood.UNREACHABLE))
        shot("today_font_scale_130", full, fontScale = 1.3f)
        sheets("today")

        // ---- $ tiempo ----
        val dry = full.copy(weather = full.weather?.let { w -> w.copy(hourly = w.hourly.map { it.copy(precipitationProbability = 5) }) })
        shot("weather_full", dry, page(Page.WEATHER))
        shot("weather_rain", full, page(Page.WEATHER))
        shot("weather_empty", empty, page(Page.WEATHER))
        shot("weather_no_forecast_with_sun", full.copy(weather = null), page(Page.WEATHER))
        shot("weather_night", at(22, 50), page(Page.WEATHER))
        shot("weather_sunset_soon", dry.copy(now = dry.now.withHour(17).withMinute(10)), page(Page.WEATHER))
        shot("weather_before_dawn", at(6, 10).let { it.copy(weather = dry.weather) }, page(Page.WEATHER))
        shot(
            "weather_long",
            dry.copy(weather = dry.weather?.copy(temperatureC = -12.4, condition = WeatherCondition.PARTLY_CLOUDY, minC = -14.0, maxC = -3.0, windKmh = 38.0)),
            page(Page.WEATHER),
        )
        shot("weather_font_scale_130", full, page(Page.WEATHER), fontScale = 1.3f)
        sheets("weather")

        // ---- $ estado ----
        shot("status_full", full, page(Page.STATUS))
        shot("status_empty", empty, page(Page.STATUS))
        shot("status_charging_full", full.copy(battery = Battery(100, true)), page(Page.STATUS))
        shot("status_low_battery", full.copy(battery = Battery(9, false)), page(Page.STATUS))
        shot("status_no_steps_sensor", full.copy(steps = null), page(Page.STATUS))
        shot("status_night", at(22, 50), page(Page.STATUS))
        shot("status_before_dawn", at(6, 10), page(Page.STATUS))
        shot("status_font_scale_130", full.copy(battery = Battery(100, true)), page(Page.STATUS), fontScale = 1.3f)
        sheets("status")

        // ---- $ red ----
        shot("net_full", full, page(Page.NET))
        shot("net_empty", empty, page(Page.NET))
        shot("net_long_address", full.copy(tech = TechState(wlanIp = "192.168.100.148", tailscaleIp = "100.108.212.147", rootLock = RootLock.LOCKED)), page(Page.NET))
        shot("net_tunnel_down", full.copy(tech = full.tech.copy(tailscaleIp = null)), page(Page.NET))
        shot("net_no_tailscale", three.copy(tech = TechState(wlanIp = "192.168.1.42", rootLock = RootLock.LOCKED)), page(Page.NET))
        shot("net_root_open", full.copy(tech = full.tech.copy(rootLock = RootLock.OPEN)), page(Page.NET))
        shot("net_font_scale_130", full.copy(tech = full.tech.copy(wlanIp = "192.168.100.148")), page(Page.NET), fontScale = 1.3f)
        shot("net_short_font_scale_130", full, page(Page.NET), fontScale = 1.3f)
        sheets("net")

        // ---- $ claude ----
        shot("claude_idle", SampleData.claude(MascotMood.IDLE), page(Page.CLAUDE))
        shot("claude_working", SampleData.claude(MascotMood.WORKING), page(Page.CLAUDE), frame = 2)
        shot("claude_waiting", SampleData.claude(MascotMood.WAITING), page(Page.CLAUDE), frame = 4)
        shot("claude_asking", SampleData.claude(MascotMood.ASKING), page(Page.CLAUDE), frame = 2)
        shot("claude_done", SampleData.claude(MascotMood.DONE), page(Page.CLAUDE), frame = 3)
        shot("claude_none", SampleData.claude(MascotMood.NONE), page(Page.CLAUDE), frame = 0)
        shot("claude_unreachable", SampleData.claude(MascotMood.UNREACHABLE), page(Page.CLAUDE))
        shot("claude_never_read", empty, page(Page.CLAUDE))
        shot("claude_not_installed", full.copy(claude = null, claudeState = ClaudeState(ClaudeLink.NOT_INSTALLED)), page(Page.CLAUDE))
        shot("claude_denied", full.copy(claude = null, claudeState = ClaudeState(ClaudeLink.DENIED)), page(Page.CLAUDE))
        shot("claude_none_font_scale_130", SampleData.claude(MascotMood.NONE), page(Page.CLAUDE), fontScale = 1.3f, frame = 12)
        shot("claude_asking_font_scale_130", SampleData.claude(MascotMood.ASKING), page(Page.CLAUDE), fontScale = 1.3f, frame = 2)
        // What today's companion sends: one session, a title and a status, nothing else.
        shot("claude_today_provider", full, page(Page.CLAUDE))
        shot("claude_long_title", full.copy(claude = full.claude?.copy(title = "Migración del launcher del reloj a Wear OS 5")), page(Page.CLAUDE))
        shot("claude_night", SampleData.claude(MascotMood.IDLE).let { it.copy(now = it.now.withHour(23).withMinute(30)) }, page(Page.CLAUDE), frame = 20)
        shot("claude_font_scale_130", SampleData.claude(MascotMood.WAITING), page(Page.CLAUDE), fontScale = 1.3f, frame = 4)
        sheets("claude")

        // ---- apps ----
        shot("apps_first", full, Nav.Apps)
        shot("apps_middle", full, list(full, "cronómetro"))
        shot("apps_last_styles", full, last(full))
        shot("apps_three", three, list(three, "mapas"))
        shot("apps_loading", full.copy(apps = emptyList()), Nav.Apps)
        shot("apps_thirty_first", thirty, Nav.Apps)
        shot("apps_thirty_middle", thirty, list(thirty, "mapas"))
        shot("apps_thirty_last", thirty, last(thirty))
        shot("apps_long_label", longLabels, list(longLabels, "recordatorios y listas de la compra compartidas"))
        shot("apps_long_neighbours", longLabels, list(longLabels, "mapas"))
        shot("apps_font_scale_130", thirty, list(thirty, "cronómetro"), fontScale = 1.3f)
        shot("apps_long_label_font_scale_130", longLabels, list(longLabels, "registro de actividad física"), fontScale = 1.3f)
        shot("apps_hundred_last", hundred, last(hundred))
        shot("apps_hundred_last_font_scale_130", hundred, last(hundred), fontScale = 1.3f)
        shot("apps_thousand_last_font_scale_130", thousand, last(thousand), fontScale = 1.3f)
        sheets("apps")

        // ---- ambient ----
        shot("ambient_full", full.copy(ambient = true))
        shot("ambient_empty", empty.copy(ambient = true))
        shot("ambient_night_low_battery", at(23, 59).copy(ambient = true, events = emptyList(), battery = Battery(9, false)))
        shot("ambient_charging", full.copy(ambient = true, battery = Battery(80, true)))
        shot("ambient_long_title", full.copy(ambient = true, events = listOf(longEvent)))
        shot("ambient_claude_working", SampleData.claude(MascotMood.WORKING).copy(ambient = true))
        shot("ambient_claude_waiting", SampleData.claude(MascotMood.WAITING).copy(ambient = true))
        shot("ambient_claude_asking", SampleData.claude(MascotMood.ASKING).copy(ambient = true))
        shot("ambient_claude_waiting_alone", SampleData.claude(MascotMood.WAITING).copy(ambient = true, events = emptyList()))
        shot("ambient_everything", SampleData.claude(MascotMood.WAITING).copy(ambient = true, battery = Battery(9, false)))
        shot("ambient_long_title_charging", full.copy(ambient = true, events = listOf(longEvent), battery = Battery(100, true)))
        // Whatever was open when the wrist went down, always-on is the day.
        shot("ambient_from_apps", thirty.copy(ambient = true), list(thirty, "mapas"))
        sheets("ambient")

        // ---- a custom mascot pack in Tic's place (an original test pack: coloured blocks) ----
        val pack = TestMascotPack.choice
        shot("pack_today_working", SampleData.claude(MascotMood.WORKING), mascot = pack)
        shot("pack_today_waiting", SampleData.claude(MascotMood.WAITING), mascot = pack)
        shot("pack_today_none_night", empty.copy(now = empty.now.withHour(23).withMinute(30)), mascot = pack)
        shot("pack_claude_page", SampleData.claude(MascotMood.ASKING), page(Page.CLAUDE), mascot = pack)
        shot("pack_ambient_working", SampleData.claude(MascotMood.WORKING).copy(ambient = true), mascot = pack)
        shot("pack_ambient_waiting_alone", SampleData.claude(MascotMood.WAITING).copy(ambient = true, events = emptyList()), mascot = pack)
        sheets("pack")
    }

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
         * Far under the 15 % Wear OS asks of an always-on screen. With three lines under the clock
         * (a line of dim text is about 1.5 % of the screen) the face may go up to [AMBIENT_MAX_LIT_BUSY].
         */
        const val AMBIENT_MAX_LIT = 0.08
        const val AMBIENT_MAX_LIT_BUSY = 0.11
        const val AMBIENT_MAX_LEVEL = 0xDC
    }
}
