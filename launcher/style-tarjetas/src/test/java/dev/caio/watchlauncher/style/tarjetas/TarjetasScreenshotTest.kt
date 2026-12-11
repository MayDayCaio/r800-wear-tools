package dev.caio.watchlauncher.style.tarjetas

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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.ClaudeSession
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.HourForecast
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherTheme
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.SampleData
import dev.caio.watchlauncher.core.TechState
import dev.caio.watchlauncher.core.Weather
import dev.caio.watchlauncher.core.WeatherCondition
import dev.caio.watchlauncher.core.mostUsed
import org.junit.Assert.assertTrue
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
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.cos

/**
 * Renders the style off-device at the watch's real geometry (360 x 360 px, 300 dpi, round) and
 * writes one PNG per scenario to `launcher/screenshots/tarjetas/`, plus contact sheets of six in
 * `sheets/`. The images are for eyes, next to the mock-up; the one thing asserted is that the
 * always-on screen stays sparse. Everything outside
 * the round screen is painted grey, so anything the bezel would clip is plain to see.
 *
 * The data is [SampleData] and variations of it: invented, for these pictures only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w192dp-h192dp-round-300dpi")
class TarjetasScreenshotTest {
    private companion object {
        const val SCREEN_PX = 360
        const val SHEET_COLUMNS = 3
        const val SHEET_ROWS = 2
        const val CAPTION_PX = 26
        /** Measured on a capture of the real watch: its type runs about 6 % over the renders at scale 1. */
        const val WATCH_FONT_SCALE = 1.06f
    }

    private val dir = File(System.getProperty("tarjetas.screenshots.dir") ?: "build/screenshots").apply { mkdirs() }

    private val noActions = object : LauncherActions {
        override fun launch(app: AppInfo) = Unit
        override fun openStyleSwitcher() = Unit
        override fun requestPermissions() = Unit
        override fun refresh() = Unit
    }

    // --- invented states ----------------------------------------------------------------------

    private val now = SampleData.now
    private val empty = SampleData.empty

    /**
     * A believable day: the temperature follows one curve (coldest before dawn, warmest mid
     * afternoon), so the figure of now, the minimum and the coming hours agree with each other.
     */
    private fun weatherOf(
        at: ZonedDateTime,
        mid: Double,
        swing: Double,
        condition: WeatherCondition,
        isDay: Boolean,
        windKmh: Double = 8.0,
        rainAtHour: Int? = 18,
    ): Weather {
        fun curve(hour: Double) = mid + swing * cos((hour - 15.0) / 24.0 * 2.0 * PI)
        return Weather(
            temperatureC = curve(at.hour + at.minute / 60.0),
            condition = condition,
            isDay = isDay,
            windKmh = windKmh,
            minC = mid - swing,
            maxC = mid + swing,
            hourly = (0..47).map {
                HourForecast(at.toLocalDate().atStartOfDay().plusHours(it.toLong()), curve(it % 24.0), if (it == rainAtHour) 70 else 5, condition)
            },
            fetchedAt = Instant.from(at.minusMinutes(12)),
        )
    }

    private val full = SampleData.full.copy(weather = weatherOf(now, 6.0, 3.2, WeatherCondition.CLEAR, isDay = true))

    private val nightTime = now.withHour(23).withMinute(12)
    private val night = full.copy(
        now = nightTime,
        events = emptyList(),
        weather = weatherOf(nightTime, 6.0, 3.2, WeatherCondition.CLEAR, isDay = false),
        battery = Battery(38, charging = false),
        steps = 9340,
    )

    private val dawnTime = now.withHour(6).withMinute(5)
    private val dawn = full.copy(
        now = dawnTime,
        weather = weatherOf(dawnTime, 5.0, 3.2, WeatherCondition.FOG, isDay = false, rainAtHour = null),
        steps = 0,
        events = listOf(CalendarEvent("Dentista", now.withHour(9).withMinute(15), now.withHour(10).withMinute(0))),
    )

    private val rainy = full.copy(
        weather = weatherOf(now, -7.0, 4.4, WeatherCondition.THUNDERSTORM, isDay = true, windKmh = 112.0),
        tech = TechState(wlanIp = "192.168.100.142", tailscaleIp = "100.124.112.207", rootLock = RootLock.OPEN),
        battery = Battery(9, charging = false),
        steps = 12480,
    )

    private fun apps(count: Int): List<AppInfo> {
        val names = listOf(
            "Ajustes", "Alarma", "Brújula", "Calculadora", "Calendario", "Cámara", "Claude", "Contactos",
            "Cronómetro", "Entreno", "Fotos", "Grabadora", "Linterna", "Mapas", "Mensajes", "Música",
            "Notas", "Pagos", "Play Store", "Pulso", "Recordatorios", "Reloj mundial", "Root", "Salud",
            "Sueño", "Tailscale", "Teléfono", "Temporizador", "Tiempo", "Traductor",
        )
        return names.take(count).mapIndexed { i, name ->
            AppInfo(name, if (name == "Tailscale") "com.tailscale.ipn" else "app.sample$i", "Main", launchCount = (count - i) % 7)
        }
    }

    private val longLabel = listOf(
        AppInfo("Autenticador de Google para relojes", "app.long", "Main", launchCount = 9),
        AppInfo("Ajustes", "app.settings", "Main", launchCount = 2),
        AppInfo("Mapas", "app.maps", "Main"),
    )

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
        position: Float = nav.card.toFloat(),
        fontScale: Float = 1f,
        icons: Boolean = false,
    ) {
        RuntimeEnvironment.setFontScale(fontScale)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val apps = state.apps.mostUsed()
        if (icons) {
            val pm = shadowOf(activity.packageManager)
            // Every third app keeps no icon, to show the initial-letter fallback next to real ones.
            apps.forEachIndexed { i, app ->
                if (i % 3 != 2) {
                    pm.addActivityIcon(ComponentName(app.packageName, app.activityName), FakeIcon(iconColors[i % iconColors.size], app.label.take(1)))
                }
            }
        }
        val stack = mutableFloatStateOf(position)
        val view = ComposeView(activity).apply {
            setContent {
                LauncherTheme {
                    Box(Modifier.fillMaxSize()) {
                        TarjetasScreen(state, apps, nav, stack, noActions, onMove = {})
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
        repeat(if (icons) 12 else 2) {
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(32))
            layoutSquare()
            if (icons) Thread.sleep(30)
        }
        shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(32))
        layoutSquare()
        val raw = Bitmap.createBitmap(SCREEN_PX, SCREEN_PX, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(raw))
        save(roundMasked(raw), File(dir, "$name.png"))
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

    // --- scenarios ----------------------------------------------------------------------------

    /**
     * One test on purpose: Compose binds its frame clock to the first Robolectric environment it
     * sees, and a second test method would get no recompositions (so no icons, which load async).
     */
    @Test fun screenshots() {
        dir.listFiles { f -> f.extension == "png" }?.forEach { it.delete() }
        home()
        cards()
        transitions()
        appViews()
        ambient()
        sheets()
    }

    private fun event(title: String, fromMinutes: Long, toMinutes: Long) =
        CalendarEvent(title, now.plusMinutes(fromMinutes), now.plusMinutes(toMinutes))

    private fun home() {
        shot("home-full", full)
        shot("home-empty", empty)
        shot("home-night", night)
        shot("home-dawn", dawn)
        shot("home-free-day", full.copy(events = emptyList()))
        shot("home-no-calendar-permission", full.copy(events = null, permissions = Permissions(calendar = false, activity = true)))
        shot("home-no-calendar-provider", full.copy(events = null))
        shot("home-ongoing", full.copy(events = listOf(event("Comida con el equipo de plataforma", -40, 35))))
        shot("home-all-day", full.copy(events = listOf(CalendarEvent("Cumpleaños de Lucía", now.withHour(0).withMinute(0), now.plusDays(1).withHour(0).withMinute(0), allDay = true))))
        shot("home-long-title", full.copy(events = listOf(event("Reunión trimestral de planificación", 110, 170))))
        shot("home-endless-title", full.copy(events = listOf(event("Presentación de resultados del tercer trimestre a la dirección general", 190, 250))))
        shot("home-no-weather", full.copy(weather = null))
        shot("home-no-steps", full.copy(steps = null, permissions = Permissions(calendar = true, activity = false)))
        shot("home-no-battery", full.copy(battery = null))
        shot("home-warnings", rainy)
        shot("home-soon", full.copy(events = listOf(event("Revisión de sprint", 8, 50))))
        shot("home-long-condition", full.copy(weather = weatherOf(now, 20.0, 4.0, WeatherCondition.PARTLY_CLOUDY, isDay = true, rainAtHour = null), daylight = Daylight(LocalTime.of(6, 45), LocalTime.of(21, 48))))
        // The owner's watch runs a step above the default scale, under the one where the tight rows adapt.
        val longCondition = full.copy(weather = weatherOf(now, 20.0, 4.0, WeatherCondition.PARTLY_CLOUDY, isDay = true, rainAtHour = null), daylight = Daylight(LocalTime.of(6, 45), LocalTime.of(21, 48)))
        shot("home-watch-scale", full, fontScale = WATCH_FONT_SCALE)
        shot("home-watch-scale-no-weather", full.copy(weather = null), fontScale = WATCH_FONT_SCALE)
        shot("home-watch-scale-long-condition", longCondition, fontScale = WATCH_FONT_SCALE)
        shot("home-watch-scale-mostly-clear", full.copy(weather = weatherOf(now, 20.0, 4.0, WeatherCondition.MOSTLY_CLEAR, isDay = true, rainAtHour = null)), fontScale = WATCH_FONT_SCALE)
        shot("home-watch-scale-cold", full.copy(weather = weatherOf(now, -12.0, 3.0, WeatherCondition.MOSTLY_CLEAR, isDay = true, rainAtHour = null)), fontScale = WATCH_FONT_SCALE)
        shot("home-font-small", full, fontScale = 0.85f)
        shot("home-font-large", full, fontScale = 1.3f)
        shot("home-font-large-empty", empty, fontScale = 1.3f)
    }

    private fun cards() {
        shot("weather-full", full, Nav(1))
        shot("weather-empty", empty, Nav(1))
        shot("weather-no-forecast", full.copy(weather = null), Nav(1))
        shot("weather-night", night, Nav(1))
        shot("weather-dawn", dawn, Nav(1))
        shot("weather-extreme", rainy, Nav(1))
        shot("weather-hot", full.copy(weather = weatherOf(now, 31.0, 6.0, WeatherCondition.PARTLY_CLOUDY, isDay = true, windKmh = 14.0, rainAtHour = null)), Nav(1))
        shot("weather-font-large", full, Nav(1), fontScale = 1.3f)
        shot("weather-font-small", full, Nav(1), fontScale = 0.85f)
        shot("body-full", full, Nav(2))
        shot("body-empty", empty, Nav(2))
        shot("body-no-steps-permission", full.copy(steps = null, permissions = Permissions(calendar = true, activity = false)), Nav(2))
        shot("body-no-steps-sensor", full.copy(steps = null), Nav(2))
        shot("body-no-battery", full.copy(battery = null), Nav(2))
        shot("body-low", rainy, Nav(2))
        shot("body-charging", full.copy(battery = Battery(47, charging = true), steps = 1), Nav(2))
        shot("body-charged", full.copy(battery = Battery(100, charging = true), steps = 23781), Nav(2))
        shot("body-font-large", full, Nav(2), fontScale = 1.3f)
        shot("notices-full", full, Nav(3))
        shot("notices-empty", empty, Nav(3))
        shot("notices-no-claude", full.copy(claude = null), Nav(3))
        shot("notices-calm", night.copy(claude = null), Nav(3))
        shot("notices-warnings", rainy, Nav(3))
        shot("notices-font-large", rainy, Nav(3), fontScale = 1.3f)
        shot("notices-long-session", full.copy(claude = ClaudeSession("r800-wear-tools launcher polish", "hace 2 h 05 min")), Nav(3))
    }

    private fun transitions() {
        shot("turn-0-to-1-a", full, Nav(1), position = 0.25f)
        shot("turn-0-to-1-b", full, Nav(1), position = 0.5f)
        shot("turn-0-to-1-c", full, Nav(1), position = 0.75f)
        shot("turn-1-to-2-a", full, Nav(2), position = 1.25f)
        shot("turn-1-to-2-b", full, Nav(2), position = 1.5f)
        shot("turn-1-to-2-c", full, Nav(2), position = 1.75f)
        shot("turn-2-to-3-a", rainy, Nav(3), position = 2.25f)
        shot("turn-2-to-3-b", rainy, Nav(3), position = 2.5f)
        shot("turn-2-to-3-c", rainy, Nav(3), position = 2.75f)
        val thirty = full.copy(apps = apps(30))
        shot("turn-3-to-apps-a", thirty, Nav(APPS_CARD), position = 3.25f, icons = true)
        shot("turn-3-to-apps-b", thirty, Nav(APPS_CARD), position = 3.5f, icons = true)
        shot("turn-3-to-apps-c", thirty, Nav(APPS_CARD), position = 3.75f, icons = true)
    }

    private fun appViews() {
        val thirty = full.copy(apps = apps(30))
        val three = full.copy(apps = apps(3))
        shot("apps-30-first", thirty, Nav(APPS_CARD, 0), icons = true)
        shot("apps-30-middle", thirty, Nav(APPS_CARD, 14), icons = true)
        shot("apps-30-last-page", thirty, Nav(APPS_CARD, 29), icons = true)
        shot("apps-30-switcher", thirty, Nav(APPS_CARD, 30), icons = true)
        shot("apps-30-no-icons", thirty, Nav(APPS_CARD, 4))
        shot("apps-22-last-page", full.copy(apps = apps(22)), Nav(APPS_CARD, 21), icons = true)
        shot("apps-17-last-page", full.copy(apps = apps(17)), Nav(APPS_CARD, 12), icons = true)
        shot("apps-3-first", three, Nav(APPS_CARD, 0), icons = true)
        shot("apps-3-switcher", three, Nav(APPS_CARD, 3), icons = true)
        shot("apps-5-live", full, Nav(APPS_CARD, 0), icons = true)
        shot("apps-6", full.copy(apps = apps(6)), Nav(APPS_CARD, 4), icons = true)
        shot("apps-7", full.copy(apps = apps(7)), Nav(APPS_CARD, 5), icons = true)
        shot("apps-none", empty, Nav(APPS_CARD, 0))
        shot("apps-long-label", full.copy(apps = longLabel), Nav(APPS_CARD, 0), icons = true)
        shot("apps-font-large", thirty, Nav(APPS_CARD, 21), fontScale = 1.3f, icons = true)
    }

    /** Always-on must stay sparse: at most this share of the round screen lit. */
    private val ambientLitLimit = 0.08

    private fun ambient() {
        val states = listOf(
            "ambient-full" to full,
            "ambient-empty" to empty,
            "ambient-night" to night,
            "ambient-soon" to full.copy(events = listOf(event("Revisión de sprint", 8, 50))),
            "ambient-ongoing" to full.copy(events = listOf(event("Comida con el equipo de plataforma", -40, 35))),
            "ambient-long-title" to full.copy(events = listOf(event("Presentación de resultados del tercer trimestre a la dirección general", 190, 250))),
            "ambient-font-large" to full,
        )
        states.forEach { (name, state) ->
            shot(name, state.copy(ambient = true), fontScale = if (name.endsWith("large")) 1.3f else 1f)
            val lit = litShare(File(dir, "$name.png"))
            println("$name: %.1f %% of the round screen lit".format(lit * 100))
            assertTrue("$name lights ${lit * 100} % of the screen", lit < ambientLitLimit)
        }
        // Whatever was open when the screen dimmed, always-on is the same sparse screen.
        shot("ambient-from-notices", rainy.copy(ambient = true), Nav(3))
        shot("ambient-from-apps", full.copy(ambient = true, apps = apps(30)), Nav(APPS_CARD, 4), icons = true)
        // One minute later the block has moved.
        shot("ambient-next-minute", full.copy(ambient = true, now = now.plusMinutes(1)))
    }

    /** Share of the pixels inside the round screen that are lit at all. */
    private fun litShare(file: File): Double {
        val bitmap = BitmapFactory.decodeFile(file.path)
        var inside = 0
        var lit = 0
        val r = bitmap.width / 2.0
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            if ((x + 0.5 - r) * (x + 0.5 - r) + (y + 0.5 - r) * (y + 0.5 - r) > (r - 1) * (r - 1)) continue
            inside++
            val c = bitmap.getPixel(x, y)
            if (maxOf((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF) > 24) lit++
        }
        return lit.toDouble() / inside
    }

    /** Six scenarios per image, captioned, so a whole round can be looked at in a few images. */
    private fun sheets() {
        val sheets = File(dir, "sheets").apply { deleteRecursively(); mkdirs() }
        val files = dir.listFiles { f -> f.extension == "png" }.orEmpty().sortedBy { it.name }
        val caption = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 18f }
        files.groupBy { it.name.substringBefore('-') }.forEach { (group, members) ->
            members.chunked(SHEET_COLUMNS * SHEET_ROWS).forEachIndexed { n, chunk ->
                val cell = SCREEN_PX + CAPTION_PX
                val sheet = Bitmap.createBitmap(SHEET_COLUMNS * SCREEN_PX, SHEET_ROWS * cell, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(sheet)
                canvas.drawColor(0xFF3A3A3A.toInt())
                chunk.forEachIndexed { i, file ->
                    val x = i % SHEET_COLUMNS * SCREEN_PX
                    val y = i / SHEET_COLUMNS * cell
                    val bitmap = BitmapFactory.decodeFile(file.path)
                    canvas.drawBitmap(bitmap, null, Rect(x, y + CAPTION_PX, x + SCREEN_PX, y + cell), null)
                    canvas.drawText(file.nameWithoutExtension, x + 8f, y + 19f, caption)
                }
                save(sheet, File(sheets, "$group-${n + 1}.png"))
            }
        }
    }
}
