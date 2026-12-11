package dev.caio.watchlauncher.style.atlas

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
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
import java.time.ZonedDateTime

/**
 * Renders the style off-device at the watch's real geometry (360 x 360 px, 300 dpi, round) and
 * writes one PNG per scenario to `launcher/screenshots/atlas/`, plus contact sheets of six in
 * `sheets/`. Nothing is asserted: the images are for eyes. Everything outside the round screen is
 * painted grey, so anything the glass would clip is plain to see. See `style-atlas/SCREENSHOTS.md`.
 *
 * The data is [SampleData] and variations of it: invented, for these pictures only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w192dp-h192dp-round-300dpi")
class AtlasScreenshotTest {
    private companion object {
        const val SCREEN_PX = 360
        const val SHEET_COLUMNS = 3
        const val SHEET_ROWS = 2
        const val CAPTION_PX = 26
    }

    private val dir = File(System.getProperty("atlas.screenshots.dir") ?: "build/screenshots").apply { mkdirs() }
    private val taken = ArrayList<String>()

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
    /** Permissions granted, but no source has answered yet. */
    private val waiting = empty.copy(permissions = Permissions(calendar = true, activity = true))

    private fun event(title: String, hour: Int, minute: Int, minutes: Long, location: String? = null, plusDays: Long = 0) =
        now.plusDays(plusDays).withHour(hour).withMinute(minute).let { CalendarEvent(title, it, it.plusMinutes(minutes), location = location) }

    private val busyDay = listOf(
        CalendarEvent("Puente de diciembre", now.toLocalDate().atStartOfDay(now.zone), now.toLocalDate().plusDays(1).atStartOfDay(now.zone), allDay = true),
        event("Revisión de sprint con el equipo de plataforma", 17, 30, 30, "Meet"),
        event("Dentista", 18, 30, 60, "C/ Alcalá 112"),
        event("Cena con Lucía", 20, 30, 150, "Casa Dani"),
        event("Tren a Valencia", 9, 10, 100, "Chamartín", plusDays = 1),
    )

    private val night = full.copy(
        now = ZonedDateTime.of(2026, 9, 30, 23, 48, 0, 0, SampleData.zone),
        weather = full.weather!!.copy(isDay = false, temperatureC = -3.4),
        battery = Battery(12, charging = false),
        steps = 12345,
        events = listOf(CalendarEvent("Tren a Valencia", ZonedDateTime.of(2026, 10, 1, 7, 5, 0, 0, SampleData.zone), ZonedDateTime.of(2026, 10, 1, 8, 45, 0, 0, SampleData.zone))),
    )

    private fun apps(count: Int, prefix: String = "pkg"): List<AppInfo> = listOf(
        "Ajustes", "Alarma", "Brújula", "Calculadora", "Calendario", "Cámara remota", "Clima", "Contactos", "Cronómetro",
        "Encontrar mi teléfono", "Fit", "Google Play Store", "Grabadora", "Linterna", "Mapas", "Mensajes", "Monedero",
        "Música", "Notas de Keep", "Recordatorios", "Reloj mundial", "Salud", "Spotify", "Tailscale", "Teléfono",
        "Temporizador", "Termux", "Traductor", "Wear OS", "YouTube Music",
    ).take(count).mapIndexed { i, label -> AppInfo(label, "$prefix.$i", "Main", launchCount = if (i % 7 == 2) 10 - i / 7 else 0) }

    private val thirty = full.copy(apps = apps(30))
    private val allApps = AtlasNav(AtlasTab.APPS, allApps = true, selected = 0)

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
        nav: AtlasNav = AtlasNav(),
        frozen: AtlasFrozen? = null,
        fontScale: Float = 1f,
        icons: Boolean = true,
    ) {
        RuntimeEnvironment.setFontScale(fontScale)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        if (icons) {
            val pm = shadowOf(activity.packageManager)
            // Every fourth app keeps no icon, to show the two-letter stand-in next to real ones.
            state.apps.forEachIndexed { i, app ->
                if (i % 4 != 3) pm.addActivityIcon(ComponentName(app.packageName, app.activityName), FakeIcon(iconColors[i % iconColors.size], app.label.take(1)))
            }
        }
        val view = ComposeView(activity).apply {
            setContent {
                LauncherTheme {
                    Box(Modifier.fillMaxSize()) { AtlasScreen(state, noActions, Modifier.fillMaxSize(), initialNav = nav, frozen = frozen) }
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
        val loadsIcons = icons && state.apps.isNotEmpty() && nav.tab == AtlasTab.APPS
        repeat(if (loadsIcons) 12 else 2) {
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(32))
            layoutSquare()
            if (loadsIcons) Thread.sleep(30)
        }
        shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(32))
        layoutSquare()
        val raw = Bitmap.createBitmap(SCREEN_PX, SCREEN_PX, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(raw))
        save(roundMasked(raw), File(dir, "$name.png"))
        taken += name
        controller.pause().stop().destroy()
        RuntimeEnvironment.setFontScale(1f)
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
        home()
        ambient()
        turns()
        agenda()
        day()
        appLeaf()
        appWheel()
        claude()
        sheets()
    }

    private fun home() {
        shot("home-full", full)
        shot("home-short-event", full.copy(events = listOf(event("Dentista", 18, 58, 60))))
        shot("home-long-event", full.copy(events = busyDay))
        shot("home-imminent", full.copy(events = listOf(event("Standup", 16, 50, 15))))
        shot("home-ongoing", full.copy(events = listOf(event("Revisión de sprint", 16, 30, 60))))
        shot("home-free-day", full.copy(events = emptyList()))
        shot("home-empty", empty)
        shot("home-empty-with-permissions", waiting)
        shot("home-battery-only", waiting.copy(battery = Battery(80, charging = false)))
        shot("home-night", night)
        shot("home-charging", full.copy(battery = Battery(100, charging = true), steps = 0))
        shot("home-wide-figures", full.copy(battery = Battery(100, charging = false), steps = 23456, weather = full.weather!!.copy(temperatureC = -12.0)))
        shot("home-long-date", full.copy(now = ZonedDateTime.of(2026, 9, 30, 9, 5, 0, 0, SampleData.zone), events = emptyList()))
        shot("home-just-chosen", full, frozen = AtlasFrozen(justChosen = true))
        shot("home-font-scale-1.15", full, fontScale = 1.15f)
        shot("home-font-scale-1.3", full, fontScale = 1.3f)
        shot("home-font-scale-1.3-wide", night, fontScale = 1.3f)
    }

    private fun ambient() {
        shot("ambient-full", full.copy(ambient = true))
        shot("ambient-empty", empty.copy(ambient = true))
        shot("ambient-long-event-low-battery", full.copy(ambient = true, events = busyDay, battery = Battery(12, charging = false)))
        shot("ambient-night", night.copy(ambient = true))
        shot("ambient-font-scale-1.3", full.copy(ambient = true), fontScale = 1.3f)
    }

    private fun turns() {
        val hoy = AtlasView(AtlasTab.HOY)
        shot("turn-hoy-to-agenda-25", full, AtlasNav(AtlasTab.AGENDA), AtlasFrozen(turnFrom = hoy, turnProgress = 0.25f))
        shot("turn-hoy-to-agenda-50", full, AtlasNav(AtlasTab.AGENDA), AtlasFrozen(turnFrom = hoy, turnProgress = 0.5f))
        shot("turn-hoy-to-agenda-75", full, AtlasNav(AtlasTab.AGENDA), AtlasFrozen(turnFrom = hoy, turnProgress = 0.75f))
        shot("turn-agenda-back-to-hoy-50", full, AtlasNav(), AtlasFrozen(turnFrom = AtlasView(AtlasTab.AGENDA), turnProgress = 0.5f, turnDirection = -1, justChosen = true))
        shot("turn-dia-page-50", full, AtlasNav(AtlasTab.DIA, page = 1), AtlasFrozen(turnFrom = AtlasView(AtlasTab.DIA), turnProgress = 0.5f))
        shot("turn-apps-to-all-50", thirty, allApps, AtlasFrozen(turnFrom = AtlasView(AtlasTab.APPS), turnProgress = 0.5f))
    }

    private fun agenda() {
        val tab = AtlasNav(AtlasTab.AGENDA)
        shot("agenda-full", full, tab)
        shot("agenda-busy", full.copy(events = busyDay), tab)
        shot("agenda-imminent", full.copy(events = listOf(event("Standup", 16, 50, 15, "Sala 2"), event("Dentista", 18, 30, 60))), tab)
        shot("agenda-one", full.copy(events = listOf(event("Dentista", 18, 30, 60))), tab)
        shot("agenda-free", full.copy(events = emptyList()), tab)
        shot("agenda-no-permission", empty, tab)
        shot("agenda-no-provider", waiting, tab)
        shot("agenda-font-scale-1.3", full.copy(events = busyDay), tab, fontScale = 1.3f)
    }

    private fun day() {
        val sky = AtlasNav(AtlasTab.DIA)
        val steps = AtlasNav(AtlasTab.DIA, page = 1)
        shot("dia-sky-full", full, sky)
        shot("dia-sky-night", full.copy(now = now.withHour(22), weather = full.weather!!.copy(isDay = false)), sky)
        shot(
            "dia-sky-before-sunrise",
            full.copy(now = now.withHour(7).withMinute(20), weather = full.weather!!.copy(condition = WeatherCondition.PARTLY_CLOUDY, temperatureC = -2.0, minC = -4.0, maxC = 11.0)),
            sky,
        )
        shot("dia-sky-long-day", full.copy(now = now.withHour(9).withMinute(0), weather = full.weather!!.copy(condition = WeatherCondition.THUNDERSTORM, temperatureC = -12.0, minC = -14.0, maxC = -10.0)), sky)
        shot("dia-sky-empty", empty, sky)
        shot("dia-sky-font-scale-1.3", full, sky, fontScale = 1.3f)
        shot("dia-steps-full", full, steps)
        shot("dia-steps-zero", full.copy(steps = 0), steps)
        shot("dia-steps-goal-reached", full.copy(steps = 23456), steps)
        shot("dia-steps-no-permission", empty, steps)
        shot("dia-steps-waiting", waiting, steps)
    }

    private fun appLeaf() {
        val tab = AtlasNav(AtlasTab.APPS)
        shot("apps-frequent", full, tab)
        shot("apps-30", thirty, tab)
        shot("apps-2", full.copy(apps = apps(2)), tab)
        shot("apps-1", full.copy(apps = apps(1)), tab)
        shot("apps-no-icons", full.copy(apps = apps(30, prefix = "bare")), tab, icons = false)
        shot("apps-loading", empty, tab)
        shot("apps-none", empty, tab, AtlasFrozen(appsTimedOut = true))
        shot("apps-font-scale-1.3", thirty, tab, fontScale = 1.3f)
    }

    private fun appWheel() {
        shot("all-apps-first", thirty, allApps)
        shot("all-apps-second", thirty, allApps.copy(selected = 1))
        shot("all-apps-middle", thirty, allApps.copy(selected = 15))
        shot("all-apps-long-label", thirty, allApps.copy(selected = 9))
        shot("all-apps-last-style-switcher", thirty, allApps.copy(selected = 30))
        shot("all-apps-fast-spin", thirty, allApps.copy(selected = 14), AtlasFrozen(fastSpin = true))
        shot("all-apps-no-icons", full.copy(apps = apps(30, prefix = "bare")), allApps.copy(selected = 1), icons = false)
        shot("all-apps-3", full.copy(apps = apps(3)), allApps)
        shot("all-apps-loading", empty, allApps)
        shot("all-apps-none", empty, allApps, AtlasFrozen(appsTimedOut = true))
        shot("all-apps-font-scale-1.3", thirty, allApps.copy(selected = 9), fontScale = 1.3f)
    }

    private fun claude() {
        val tab = AtlasNav(AtlasTab.CLAUDE)
        shot("claude-session", full, tab)
        shot("claude-empty", empty, tab)
        shot(
            "claude-root-open",
            full.copy(claude = null, tech = TechState(wlanIp = "192.168.100.142", tailscaleIp = null, rootLock = RootLock.OPEN)),
            tab,
        )
        shot("claude-font-scale-1.3", full.copy(tech = TechState(wlanIp = "192.168.100.142", tailscaleIp = "100.124.112.207", rootLock = RootLock.OPEN)), tab, fontScale = 1.3f)
    }
}
