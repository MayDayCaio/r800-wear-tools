package dev.caio.watchlauncher.style.companero

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.ClaudeLink
import dev.caio.watchlauncher.core.ClaudeSession
import dev.caio.watchlauncher.core.ClaudeState
import dev.caio.watchlauncher.core.ClaudeStatus
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherTheme
import dev.caio.watchlauncher.core.LocalMascotChoice
import dev.caio.watchlauncher.core.MascotChoice
import dev.caio.watchlauncher.core.MascotMood
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.SampleData
import dev.caio.watchlauncher.core.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import kotlin.math.hypot

/**
 * Renders the style off-device at the watch's real geometry (360 x 360 px, 300 dpi, round) and
 * writes one PNG per scenario to `launcher/screenshots/style-companero/`, plus contact sheets of
 * six in `sheets/`. The look is for eyes; two properties are asserted on every picture: nothing
 * lit in the last 4 px before the round edge, and in ambient a small share of lit pixels.
 * See `style-companero/SCREENSHOTS.md`.
 *
 * The data is [SampleData] and variations of it: invented, for these pictures only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w192dp-h192dp-round-300dpi")
class CompaneroScreenshotTest {
    private companion object {
        const val SCREEN_PX = 360
        const val SHEET_COLUMNS = 3
        const val SHEET_ROWS = 2
        const val CAPTION_PX = 26
        const val EDGE_MARGIN = 4f
        const val AMBIENT_MAX_LIT = 0.08
    }

    private val dir = File(System.getProperty("companero.screenshots.dir") ?: "build/screenshots").apply { mkdirs() }
    private val taken = ArrayList<String>()
    /** Collected and asserted at the end, so one bad picture does not hide the rest. */
    private val problems = ArrayList<String>()

    private val noActions = object : LauncherActions {
        override fun launch(app: AppInfo) = Unit
        override fun openStyleSwitcher() = Unit
        override fun requestPermissions() = Unit
        override fun refresh() = Unit
    }

    // --- invented states ----------------------------------------------------------------------

    private val full = SampleData.full
    private val empty = SampleData.empty
    private val now = SampleData.now
    private fun mood(mood: MascotMood) = SampleData.claude(mood)
    private fun link(link: ClaudeLink) = full.copy(claudeState = ClaudeState(link), claude = null)
    private fun LauncherState.at(hour: Int, minute: Int) = copy(now = now.withHour(hour).withMinute(minute))
    private val free = emptyList<CalendarEvent>()

    private fun event(title: String, hour: Int, minute: Int, minutes: Long, plusDays: Long = 0) =
        now.plusDays(plusDays).withHour(hour).withMinute(minute).let { CalendarEvent(title, it, it.plusMinutes(minutes)) }

    private val busyDay = listOf(
        CalendarEvent("Puente de diciembre", now.toLocalDate().atStartOfDay(now.zone), now.toLocalDate().plusDays(1).atStartOfDay(now.zone), allDay = true),
        event("Revisión de sprint con el equipo de plataforma", 16, 30, 60),
        event("Dentista", 18, 30, 60),
        event("Cena con Lucía", 20, 30, 150),
        event("Tren a Valencia", 9, 10, 100, plusDays = 1),
    )

    private fun session(title: String, state: ClaudeStatus, activity: String? = null, message: String? = null, pending: Long? = null) =
        ClaudeSession(title, "", state = state, activity = activity, lastMessage = message, pendingUntil = pending?.let { Instant.from(now).plusSeconds(it) })

    private fun sessions(vararg list: ClaudeSession) = full.copy(claudeState = ClaudeState(ClaudeLink.ONLINE, list.toList()), claude = list.firstOrNull())

    private val longSession = sessions(
        session("migración de la base de datos de facturación", ClaudeStatus.WAITING, activity = "mcp__postgres__execute_sql", pending = 40),
        session("documentación de la API pública v2", ClaudeStatus.WORKING, activity = "WebFetch"),
        session("experimento con el tema Compañero del reloj", ClaudeStatus.IDLE),
    )

    private val eight = sessions(
        session("launcher del reloj", ClaudeStatus.WAITING, activity = "Bash", pending = 40),
        session("blog", ClaudeStatus.WAITING),
        session("api de pagos", ClaudeStatus.WORKING, activity = "Edit"),
        session("dotfiles", ClaudeStatus.WORKING),
        session("notas del viaje", ClaudeStatus.IDLE),
        session("tesis", ClaudeStatus.IDLE),
        session("scratch", ClaudeStatus.IDLE),
        session("???", ClaudeStatus.UNKNOWN),
    )

    private fun apps(count: Int): List<AppInfo> = listOf(
        "Ajustes", "Alarma", "Brújula", "Calculadora", "Calendario", "Cámara remota", "Clima", "Contactos", "Cronómetro",
        "Encontrar mi teléfono", "Fit", "Google Play Store", "Grabadora", "Linterna", "Mapas", "Mensajes", "Monedero",
        "Música", "Notas de Keep", "Recordatorios", "Reloj mundial", "Salud", "Spotify", "Tailscale", "Teléfono",
        "Temporizador", "Termux", "Traductor", "Wear OS", "YouTube Music",
    ).take(count).mapIndexed { i, label -> AppInfo(label, "pkg.$i", "Main", launchCount = if (i % 7 == 2) 10 - i / 7 else 0) }

    private val three = full.copy(apps = apps(3))
    private val thirty = full.copy(apps = apps(30))

    // --- harness ------------------------------------------------------------------------------

    /** A flat coloured disc with a letter: stands in for a real launcher icon. */
    private class FakeIcon(private val color: Int, private val letter: String) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(canvas: Canvas) {
            val b = bounds
            paint.color = color
            canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), b.width() / 2f, paint)
            paint.color = 0xFFFFFFFF.toInt()
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = b.height() * 0.5f
            paint.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText(letter, b.exactCenterX(), b.exactCenterY() + paint.textSize * 0.35f, paint)
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private val iconColors = intArrayOf(0xFF1A73E8.toInt(), 0xFFD93025.toInt(), 0xFF188038.toInt(), 0xFFF9AB00.toInt(), 0xFF5F6368.toInt(), 0xFF9334E6.toInt(), 0xFFEEEEEE.toInt())

    private fun shot(
        name: String,
        state: LauncherState,
        nav: Nav = Nav(),
        frame: Int = 0,
        fontScale: Float = 1f,
        icons: Boolean = true,
        mascot: MascotChoice = MascotChoice.Tic,
    ) {
        RuntimeEnvironment.setFontScale(fontScale)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        if (icons) {
            val pm = shadowOf(activity.packageManager)
            // Every fourth app keeps no icon, to show the initial that stands in for it.
            state.apps.forEachIndexed { i, app ->
                if (i % 4 != 3) pm.addActivityIcon(ComponentName(app.packageName, app.activityName), FakeIcon(iconColors[i % iconColors.size], app.label.take(1)))
            }
        }
        val view = ComposeView(activity).apply {
            setContent {
                LauncherTheme {
                    CompositionLocalProvider(LocalMascotChoice provides mascot) {
                        Box(Modifier.fillMaxSize()) { CompaneroScreen(state, noActions, Modifier.fillMaxSize(), initialNav = nav, frozenFrame = frame) }
                    }
                }
            }
        }
        activity.setContentView(view)
        // The test activity has window decorations; the watch does not. Force the real 360 x 360 px.
        fun layoutSquare() {
            val exact = View.MeasureSpec.makeMeasureSpec(SCREEN_PX, View.MeasureSpec.EXACTLY)
            view.measure(exact, exact)
            view.layout(0, 0, SCREEN_PX, SCREEN_PX)
        }
        // Let the icon loads (Dispatchers.IO) land and recompose: frames need the clock to move.
        val loadsIcons = icons && state.apps.isNotEmpty() && nav.section == Section.APPS
        repeat(if (loadsIcons) 12 else 2) {
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(32))
            layoutSquare()
            if (loadsIcons) Thread.sleep(30)
        }
        shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(32))
        layoutSquare()
        val raw = Bitmap.createBitmap(SCREEN_PX, SCREEN_PX, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(raw))
        judge(name, raw, state.ambient)
        save(roundMasked(raw), File(dir, "$name.png"))
        taken += name
        controller.pause().stop().destroy()
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun level(pixel: Int): Int = maxOf(pixel shr 16 and 0xFF, pixel shr 8 and 0xFF, pixel and 0xFF)

    /** The two things a picture must satisfy whatever it shows. */
    private fun judge(name: String, image: Bitmap, ambient: Boolean) {
        val half = SCREEN_PX / 2f
        var nearEdge = 0
        var lit = 0
        var inside = 0
        for (y in 0 until SCREEN_PX) for (x in 0 until SCREEN_PX) {
            val r = hypot(x + 0.5f - half, y + 0.5f - half)
            if (r > half - 1f) continue
            inside++
            val value = level(image.getPixel(x, y))
            if (value > 24) lit++
            if (r > half - EDGE_MARGIN && value > 12) nearEdge++
        }
        if (nearEdge > 0) problems += "$name: $nearEdge lit pixels in the last ${EDGE_MARGIN.toInt()} px before the round edge"
        if (ambient) {
            val share = lit.toDouble() / inside
            println("AMBIENT $name: ${"%.2f".format(share * 100)} % lit")
            if (share >= AMBIENT_MAX_LIT) problems += "$name: ambient lights ${"%.2f".format(share * 100)} % of the screen"
        }
    }

    private fun save(bitmap: Bitmap, file: File) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Greys out what the round screen does not have. */
    private fun roundMasked(source: Bitmap): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val corners = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), Path.Direction.CW)
            addCircle(out.width / 2f, out.height / 2f, out.width / 2f, Path.Direction.CW)
        }
        Canvas(out).drawPath(corners, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A3A3A.toInt() })
        return out
    }

    /** Contact sheets: the scenarios in the order they were taken, six to a sheet, each with its name. */
    private fun sheets() {
        val sheetDir = File(dir, "sheets").apply { mkdirs() }
        sheetDir.listFiles { f -> f.extension == "png" }?.forEach { it.delete() }
        val caption = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 17f; typeface = Typeface.MONOSPACE }
        taken.chunked(SHEET_COLUMNS * SHEET_ROWS).forEachIndexed { n, names ->
            val sheet = Bitmap.createBitmap(SHEET_COLUMNS * SCREEN_PX, SHEET_ROWS * (SCREEN_PX + CAPTION_PX), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(sheet)
            canvas.drawColor(0xFF161616.toInt())
            names.forEachIndexed { i, name ->
                val x = (i % SHEET_COLUMNS) * SCREEN_PX
                val y = (i / SHEET_COLUMNS) * (SCREEN_PX + CAPTION_PX)
                val picture = BitmapFactory.decodeFile(File(dir, "$name.png").path) ?: return@forEachIndexed
                canvas.drawBitmap(picture, null, Rect(x, y + CAPTION_PX, x + SCREEN_PX, y + CAPTION_PX + SCREEN_PX), null)
                canvas.drawText(name, x + 8f, y + 19f, caption)
            }
            save(sheet, File(sheetDir, "sheet-%02d.png".format(n + 1)))
        }
    }

    // --- scenarios ----------------------------------------------------------------------------

    /**
     * One test on purpose: Compose binds its frame clock to the first Robolectric environment it
     * sees, and a second test method would get no recompositions (so no icons, which load async).
     */
    @Test fun screenshots() {
        dir.listFiles { f -> f.extension == "png" }?.forEach { it.delete() }
        homeMoods()
        homeStates()
        ambient()
        sessions()
        agenda()
        day()
        apps()
        pack()
        sheets()
        assertEquals(problems.joinToString("\n"), 0, problems.size)
    }

    /** A custom mascot pack in Tic's place: an original test pack of coloured blocks, one colour per pose. */
    private fun pack() {
        val pack = TestMascotPack.choice
        shot("pack-home-working", mood(MascotMood.WORKING), mascot = pack)
        shot("pack-home-waiting", mood(MascotMood.WAITING), mascot = pack)
        shot("pack-home-asking", mood(MascotMood.ASKING), mascot = pack)
        shot("pack-home-night-none", mood(MascotMood.NONE).at(2, 10).copy(events = free), mascot = pack)
        shot("pack-sessions-header", longSession, Nav(Section.SESSIONS), mascot = pack)
        shot("pack-hero-empty", empty, Nav(Section.SESSIONS), mascot = pack)
        shot("pack-day", full, Nav(Section.DAY), mascot = pack)
        shot("pack-ambient-working", mood(MascotMood.WORKING).copy(ambient = true), mascot = pack)
        shot("pack-ambient-asking", mood(MascotMood.ASKING).copy(ambient = true), mascot = pack)
    }

    /** Every mood, with the calendar's next event unless a session needs the user. */
    private fun homeMoods() {
        shot("home-idle", mood(MascotMood.IDLE))
        shot("home-idle-reading", mood(MascotMood.IDLE), frame = 60)
        shot("home-idle-stretching", mood(MascotMood.IDLE), frame = 86)
        shot("home-working", mood(MascotMood.WORKING), frame = 21)
        shot("home-working-thinking", mood(MascotMood.WORKING), frame = 38)
        shot("home-waiting", mood(MascotMood.WAITING))
        shot("home-asking", mood(MascotMood.ASKING))
        shot("home-done", mood(MascotMood.DONE), frame = 2)
        shot("home-unreachable", mood(MascotMood.UNREACHABLE))
        shot("home-none", mood(MascotMood.NONE), frame = 60)
        shot("home-night-sleeping", mood(MascotMood.IDLE).at(23, 48).copy(events = listOf(event("Tren a Valencia", 9, 10, 100, plusDays = 1))), frame = 24)
        shot("home-night-none", mood(MascotMood.NONE).at(2, 10).copy(events = free), frame = 12)
        shot("home-night-working", mood(MascotMood.WORKING).at(1, 5).copy(events = free), frame = 21)
    }

    private fun homeStates() {
        shot("home-free", mood(MascotMood.IDLE).copy(events = free))
        shot("home-free-working", mood(MascotMood.WORKING).copy(events = free), frame = 12)
        shot("home-free-done", mood(MascotMood.DONE).copy(events = free), frame = 3)
        shot("home-free-unreachable", mood(MascotMood.UNREACHABLE).copy(events = free))
        shot("home-empty", empty)
        shot("home-empty-calendar-silent", empty.copy(permissions = Permissions(calendar = true, activity = true)))
        shot("home-no-claudewatch", link(ClaudeLink.NOT_INSTALLED), frame = 40)
        shot("home-denied", link(ClaudeLink.DENIED))
        shot("home-all-day-only", full.copy(events = busyDay.take(1)))
        shot(
            "home-done-two-idle",
            mood(MascotMood.DONE).let { it.copy(claudeState = it.claudeState.copy(sessions = it.claudeState.sessions + session("blog", ClaudeStatus.IDLE))) },
            frame = 2,
        )
        shot("home-working-long-name", sessions(session("migración de la base de datos de facturación", ClaudeStatus.WORKING, activity = "Edit")), frame = 21)
        shot("home-ongoing-event", full.copy(events = listOf(event("Revisión de sprint", 16, 30, 60))))
        shot("home-long-event", full.copy(events = busyDay.drop(1)))
        shot("home-long-session-asking", longSession)
        shot(
            "home-long-message-waiting",
            sessions(session("launcher del reloj", ClaudeStatus.WAITING, message = "¿Quieres que también actualice las capturas de pantalla de todos los temas?")),
        )
        shot("home-widest-time", full.at(20, 0).copy(now = ZonedDateTime.of(2026, 9, 30, 20, 0, 0, 0, SampleData.zone)))
        shot("home-font-1_15-asking", longSession, fontScale = 1.15f)
        shot("home-font-1_15-event", full.copy(events = busyDay.drop(1)), fontScale = 1.15f)
        shot("home-font-1_3-capped", mood(MascotMood.WAITING), fontScale = 1.3f)
    }

    private fun ambient() {
        shot("ambient-idle", mood(MascotMood.IDLE).copy(ambient = true))
        shot("ambient-working", mood(MascotMood.WORKING).copy(ambient = true))
        shot("ambient-asking", mood(MascotMood.ASKING).copy(ambient = true))
        shot("ambient-waiting-next-minute", mood(MascotMood.WAITING).at(16, 41).copy(ambient = true))
        shot("ambient-done", mood(MascotMood.DONE).copy(ambient = true))
        shot("ambient-unreachable", mood(MascotMood.UNREACHABLE).copy(ambient = true, events = free))
        shot("ambient-night", mood(MascotMood.IDLE).at(23, 48).copy(ambient = true, events = free))
        shot("ambient-none", mood(MascotMood.NONE).copy(ambient = true))
        shot("ambient-long", longSession.copy(ambient = true))
        shot("ambient-from-apps", thirty.copy(ambient = true), nav = Nav(Section.APPS, 12))
        shot("ambient-font-1_15", full.copy(ambient = true, events = busyDay.drop(1)), fontScale = 1.15f)
        shot("ambient-tomorrow", full.at(22, 30).copy(ambient = true, events = listOf(event("Tren a Valencia", 9, 10, 100, plusDays = 1))))
        shot("ambient-free-done", mood(MascotMood.DONE).copy(ambient = true, events = free))
        shot("ambient-permission-needed", empty.copy(ambient = true))
        // The most the always-on screen ever lights: wide numerals, a full line, the busiest pose.
        shot("ambient-worst-case", longSession.copy(ambient = true, now = ZonedDateTime.of(2026, 9, 30, 20, 0, 0, 0, SampleData.zone)))
    }

    private fun sessions() {
        val view = Nav(Section.SESSIONS)
        shot("sessions-one-working", sessions(session("launcher del reloj", ClaudeStatus.WORKING, activity = "Edit")), view, frame = 21)
        shot("sessions-one-asking", sessions(session("launcher del reloj", ClaudeStatus.WAITING, activity = "Bash", pending = 40)), view)
        shot("sessions-one-waiting", sessions(session("launcher del reloj", ClaudeStatus.WAITING)), view)
        shot("sessions-one-idle", full, view)
        shot("sessions-one-done", mood(MascotMood.DONE), view, frame = 2)
        shot("sessions-one-long-title", sessions(session("migración de la base de datos de facturación", ClaudeStatus.WAITING, activity = "mcp__postgres__execute_sql", pending = 40)), view)
        shot("sessions-two", mood(MascotMood.ASKING), view)
        shot("sessions-three-long", longSession, view)
        shot("sessions-eight-page-1", eight, view)
        shot("sessions-eight-page-2", eight, Nav(Section.SESSIONS, 1))
        shot("sessions-eight-page-3", eight, Nav(Section.SESSIONS, 2))
        shot("sessions-empty-silent", link(ClaudeLink.SILENT), view, frame = 60)
        shot("sessions-empty-silent-night", link(ClaudeLink.SILENT).at(2, 10), view, frame = 12)
        shot("sessions-empty-not-installed", link(ClaudeLink.NOT_INSTALLED), view)
        shot("sessions-empty-unreachable", link(ClaudeLink.UNREACHABLE), view)
        shot("sessions-empty-denied", link(ClaudeLink.DENIED), view)
        shot("sessions-empty-unknown", empty, view)
        shot("sessions-empty-online", link(ClaudeLink.ONLINE), view)
        shot("sessions-font-1_15", longSession, view, fontScale = 1.15f)
        shot("sessions-one-font-1_15", sessions(session("migración de la base de datos", ClaudeStatus.WORKING, activity = "WebFetch")), view, frame = 21, fontScale = 1.15f)
    }

    private fun agenda() {
        val view = Nav(Section.AGENDA)
        shot("agenda-two", full, view)
        shot("agenda-one", full.copy(events = listOf(event("Dentista", 18, 30, 60))), view)
        shot("agenda-busy-long", full.copy(events = busyDay), view)
        shot("agenda-busy-page-2", full.copy(events = busyDay), Nav(Section.AGENDA, 1))
        shot("agenda-while-asking", mood(MascotMood.ASKING), view)
        shot("agenda-one-ongoing", full.copy(events = listOf(event("Revisión de sprint con el equipo de plataforma", 16, 30, 60))), view)
        shot("agenda-tomorrow", full.at(22, 30).copy(events = listOf(event("Tren a Valencia", 9, 10, 100, plusDays = 1))), view)
        shot("agenda-free", full.copy(events = free), view, frame = 60)
        shot("agenda-no-permission", empty, view)
        shot("agenda-silent", empty.copy(permissions = Permissions(calendar = true, activity = true)), view, frame = 40)
        shot("agenda-font-1_15", full.copy(events = busyDay), view, fontScale = 1.15f)
        shot("agenda-one-font-1_15", full.copy(events = listOf(event("Revisión de sprint con el equipo de plataforma", 18, 30, 60))), view, fontScale = 1.15f)
    }

    private fun day() {
        val view = Nav(Section.DAY)
        shot("day-full", full, view)
        shot("day-empty", empty, view)
        shot("day-empty-granted", empty.copy(permissions = Permissions(calendar = true, activity = true)), view)
        shot("day-charging-one-step", full.copy(battery = Battery(100, charging = true), steps = 1), view)
        shot(
            "day-wide-figures",
            full.copy(battery = Battery(100, charging = false), steps = 23456, weather = full.weather!!.copy(temperatureC = -12.0, condition = WeatherCondition.THUNDERSTORM)),
            view,
        )
        shot(
            "day-night-low",
            full.at(23, 48).copy(battery = Battery(7, charging = false), steps = 0, weather = full.weather!!.copy(isDay = false, condition = WeatherCondition.PARTLY_CLOUDY)),
            view,
        )
        WeatherCondition.entries.filter { it != WeatherCondition.CLEAR }.forEach {
            shot("day-weather-${it.name.lowercase()}", full.copy(weather = full.weather!!.copy(condition = it)), view)
        }
        shot("day-while-asking", mood(MascotMood.ASKING), view)
        shot("day-while-waiting", mood(MascotMood.WAITING), view)
        shot("day-night-sleeping", full.at(2, 10), view, frame = 12)
        shot("day-font-1_15", full.copy(battery = Battery(100, charging = true), steps = 23456, weather = full.weather!!.copy(condition = WeatherCondition.PARTLY_CLOUDY)), view, fontScale = 1.15f)
    }

    private fun apps() {
        shot("apps-3-first", three, Nav(Section.APPS, 0))
        shot("apps-3-last", three, Nav(Section.APPS, 2))
        shot("apps-3-switcher", three, Nav(Section.APPS, 3))
        shot("apps-30-first", thirty, Nav(Section.APPS, 0))
        shot("apps-30-middle", thirty, Nav(Section.APPS, 14))
        shot("apps-30-long-label", thirty, Nav(Section.APPS, 12))
        shot("apps-30-last", thirty, Nav(Section.APPS, 29))
        shot("apps-30-switcher", thirty, Nav(Section.APPS, 30))
        shot("apps-30-no-icons", thirty, Nav(Section.APPS, 5), icons = false)
        shot("apps-none", full.copy(apps = emptyList()), Nav(Section.APPS, 0))
        shot("apps-30-long-selected", thirty, Nav(Section.APPS, 13))
        shot("apps-while-asking", mood(MascotMood.ASKING).copy(apps = apps(30)), Nav(Section.APPS, 3))
        shot("apps-font-1_15", thirty, Nav(Section.APPS, 12), fontScale = 1.15f)
        shot("apps-font-1_15-long-selected", thirty, Nav(Section.APPS, 13), fontScale = 1.15f)
    }
}
