package dev.caio.watchlauncher.style.tarjetas

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherType

/** The colours of the mock-up: navy cards on true black, one amber accent. */
internal object TarjetasColors {
    val Text = LauncherColors.Chalk
    val Muted = Color(0xFF8F93A8)
    val Soft = Color(0xFFB9B7C9)
    val Amber = LauncherColors.Amber
    val Warn = LauncherColors.Vermilion
    val Ok = Color(0xFF7FD6A0)
    val CardTop = Color(0xFF0D1433)
    val CardBottom = Color(0xFF070B1D)
    val CardBorder = Color(0x29B9B7C9)
    val FocusBorder = Color(0x8CFFB21E)
    val FocusRing = Color(0x1FFFB21E)
    val Glow = Color(0xFFFF8A3D)
    val Track = Color(0x38B9B7C9)
    val BarTrack = Color(0x4DB9B7C9)
    val Ticks = Color(0x66B9B7C9)
    val TileFill = Color(0xFF0A1028)
    val TileBorder = Color(0x2EB9B7C9)
    val SelectedFill = LauncherColors.AmberDeep
    val SelectedText = Color(0xFFFFF1C9)
}

/**
 * The type of the mock-up. Inside the style one sp is one design pixel times the (capped) font
 * scale; the two display sizes are fixed in dp because their boxes cannot grow.
 */
internal class TarjetasType(density: Density) {
    val mono = TextStyle(fontFamily = LauncherType.Mono, fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = 0.02.em)
    val clock = with(density) {
        TextStyle(fontFamily = LauncherType.Serif, fontSize = 60.dp.toSp(), lineHeight = 58.dp.toSp(), letterSpacing = (-0.01).em)
    }
    val degrees = with(density) {
        TextStyle(fontFamily = LauncherType.Serif, fontSize = 58.dp.toSp(), lineHeight = 56.dp.toSp())
    }
    val event = TextStyle(fontFamily = LauncherType.Serif, fontStyle = FontStyle.Italic, fontSize = 23.sp, lineHeight = 26.sp)
    val eventSmall = TextStyle(fontFamily = LauncherType.Serif, fontStyle = FontStyle.Italic, fontSize = 22.sp, lineHeight = 24.sp)
    val gone = TextStyle(fontFamily = LauncherType.Serif, fontStyle = FontStyle.Italic, fontSize = 17.sp, lineHeight = 20.sp)
    val weatherRow = TextStyle(fontFamily = LauncherType.Serif, fontSize = 24.sp, lineHeight = 28.sp)
    val appName = TextStyle(fontFamily = LauncherType.Serif, fontStyle = FontStyle.Italic, fontSize = 27.sp, lineHeight = 30.sp)
    val initial = with(density) {
        TextStyle(fontFamily = LauncherType.Serif, fontStyle = FontStyle.Italic, fontSize = 28.dp.toSp(), lineHeight = 30.dp.toSp())
    }
}

/** The module's Spanish words, read once per configuration. */
@Composable
internal fun rememberLabels(): Labels {
    val resources = LocalContext.current.resources
    return remember(resources, LocalConfiguration.current) {
        fun s(id: Int): String = resources.getString(id)
        Labels(
            noCalendar = s(R.string.style_tarjetas_no_calendar),
            noCalendarShort = s(R.string.style_tarjetas_no_calendar_short),
            grantPermission = s(R.string.style_tarjetas_grant),
            noProvider = s(R.string.style_tarjetas_no_provider),
            nothingPending = s(R.string.style_tarjetas_nothing),
            nothingPendingShort = s(R.string.style_tarjetas_nothing_short),
            freeDay = s(R.string.style_tarjetas_free),
            allDay = s(R.string.style_tarjetas_all_day),
            nowWord = s(R.string.style_tarjetas_now_word),
            ongoingUntil = s(R.string.style_tarjetas_ongoing),
            noWeather = s(R.string.style_tarjetas_no_weather),
            noWeatherShort = s(R.string.style_tarjetas_no_weather_short),
            minimum = s(R.string.style_tarjetas_min),
            wind = s(R.string.style_tarjetas_wind),
            sunset = s(R.string.style_tarjetas_sunset),
            sunrise = s(R.string.style_tarjetas_sunrise),
            hour = s(R.string.style_tarjetas_hour),
            battery = s(R.string.style_tarjetas_battery),
            charging = s(R.string.style_tarjetas_charging),
            batteryLow = s(R.string.style_tarjetas_battery_low),
            noBattery = s(R.string.style_tarjetas_no_battery),
            noBatteryShort = s(R.string.style_tarjetas_no_battery_short),
            noStepsShort = s(R.string.style_tarjetas_no_steps_short),
            noBody = s(R.string.style_tarjetas_no_body),
            root = s(R.string.style_tarjetas_root),
            rootLocked = s(R.string.style_tarjetas_root_locked),
            rootOpen = s(R.string.style_tarjetas_root_open),
            rootUnknown = s(R.string.style_tarjetas_root_unknown),
            tailscale = s(R.string.style_tarjetas_tailscale),
            tailscaleDown = s(R.string.style_tarjetas_tailscale_down),
            wifi = s(R.string.style_tarjetas_wifi),
            wifiDown = s(R.string.style_tarjetas_wifi_down),
            rain = s(R.string.style_tarjetas_rain),
            rainAt = s(R.string.style_tarjetas_rain_at),
            rainNone = s(R.string.style_tarjetas_rain_none),
            rainUnknown = s(R.string.style_tarjetas_rain_unknown),
            claude = s(R.string.style_tarjetas_claude),
            noticesNone = s(R.string.style_tarjetas_notices_none),
            noticesMany = s(R.string.style_tarjetas_notices_many),
            warnRoot = s(R.string.style_tarjetas_warn_root),
            warnRain = s(R.string.style_tarjetas_warn_rain),
            warnBattery = s(R.string.style_tarjetas_warn_battery),
            appsTitle = s(R.string.style_tarjetas_apps_title),
            appsSummary = s(R.string.style_tarjetas_apps_summary),
            appsSummaryEmpty = s(R.string.style_tarjetas_apps_summary_empty),
            switcher = s(R.string.style_tarjetas_switcher),
            switcherLabel = s(R.string.style_tarjetas_switcher_label),
            position = s(R.string.style_tarjetas_position),
            condition = { s(it.labelRes) },
        )
    }
}

// --- line glyphs, drawn in the 26 x 26 box of the mock-up's SVG icons ------------------------

private const val GLYPH_BOX = 26f

/** The cloud outline; [dy] lifts it to leave room for rain underneath. */
private fun Path.cloud(dy: Float) {
    moveTo(7.5f, 19f + dy)
    lineTo(19f, 19f + dy)
    arcTo(Rect(15f, 11f + dy, 23f, 19f + dy), 90f, -180f, false)
    arcTo(Rect(7f, 5.5f + dy, 19f, 17.5f + dy), -5f, -170f, false)
    arcTo(Rect(3.5f, 11f + dy, 11.5f, 19f + dy), -97f, -173f, false)
    close()
}

private fun Path.segment(x1: Float, y1: Float, x2: Float, y2: Float) {
    moveTo(x1, y1)
    lineTo(x2, y2)
}

/** The stroked part of [glyph]. SNOW's flakes are dots and are filled separately. */
private fun strokePath(glyph: Glyph): Path = Path().apply {
    when (glyph) {
        Glyph.SUN -> {
            addOval(Rect(8.5f, 8.5f, 17.5f, 17.5f))
            segment(13f, 2.5f, 13f, 5.5f); segment(13f, 20.5f, 13f, 23.5f)
            segment(2.5f, 13f, 5.5f, 13f); segment(20.5f, 13f, 23.5f, 13f)
            segment(5.6f, 5.6f, 7.7f, 7.7f); segment(18.3f, 18.3f, 20.4f, 20.4f)
            segment(5.6f, 20.4f, 7.7f, 18.3f); segment(18.3f, 7.7f, 20.4f, 5.6f)
        }
        Glyph.MOON -> {
            // A crescent: the outer disc minus a disc shifted up and to the right.
            moveTo(21.1f, 15.5f)
            arcTo(Rect(4.5f, 4.5f, 21.5f, 21.5f), 17f, 236f, false)
            arcTo(Rect(9.3f, 1.3f, 24.7f, 16.7f), 212.4f, -154.6f, false)
            close()
        }
        Glyph.CLOUD -> cloud(0f)
        Glyph.FOG -> {
            segment(4f, 8f, 22f, 8f); segment(6f, 13f, 20f, 13f); segment(4f, 18f, 22f, 18f)
        }
        Glyph.RAIN -> {
            cloud(-4f)
            segment(9f, 18.5f, 7.8f, 22.5f); segment(13.5f, 18.5f, 12.3f, 22.5f); segment(18f, 18.5f, 16.8f, 22.5f)
        }
        Glyph.SNOW -> cloud(-4f)
        Glyph.STORM -> {
            cloud(-4f)
            moveTo(14.5f, 16.5f); lineTo(11f, 20.5f); lineTo(14f, 20.5f); lineTo(11.5f, 24f)
        }
    }
}

/** One weather line drawing in [color], 1.4 px strokes like the mock-up. Size it with [modifier]. */
@Composable
internal fun GlyphIcon(glyph: Glyph, color: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier.drawWithCache {
            val path = strokePath(glyph)
            val stroke = Stroke(width = 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val k = size.minDimension / GLYPH_BOX
            onDrawBehind {
                scale(k, k, pivot = Offset.Zero) {
                    drawPath(path, color, style = stroke)
                    if (glyph == Glyph.SNOW) {
                        drawCircle(color, 1.1f, Offset(8.5f, 20.5f), style = Fill)
                        drawCircle(color, 1.1f, Offset(13f, 22.5f), style = Fill)
                        drawCircle(color, 1.1f, Offset(17.5f, 20.5f), style = Fill)
                    }
                }
            }
        },
    )
}

/** The style switcher tile: a small pile of cards. */
@Composable
internal fun SwitcherGlyph(color: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier.drawWithCache {
            val path = Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(4f, 8.5f, 22f, 17.5f, 3f, 3f))
                segment(7f, 5f, 19f, 5f)
                segment(7f, 21f, 19f, 21f)
            }
            val stroke = Stroke(width = 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val k = size.minDimension / GLYPH_BOX
            onDrawBehind { scale(k, k, pivot = Offset.Zero) { drawPath(path, color, style = stroke) } }
        },
    )
}

internal val GlyphSize = 26.dp
