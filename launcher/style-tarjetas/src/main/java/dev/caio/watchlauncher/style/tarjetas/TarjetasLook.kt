package dev.caio.watchlauncher.style.tarjetas

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.R as CoreR
import kotlin.math.roundToInt

/** The colours of the mock-up: navy cards on true black, one amber accent. */
internal object TarjetasColors {
    val Text = LauncherColors.Chalk
    /** The clock: the one pure white, for sunlight. */
    val Clock = Color(0xFFFFFFFF)
    /** The line that answers "when". */
    val Bone = Color(0xFFD8D5CC)
    val Soft = Color(0xFFB9B7C9)
    /** The peeking lines: soft, at 80 %. */
    val Peek = Color(0xCCB9B7C9)
    val Steps = Color(0xFFC9C7D6)
    val Muted = Color(0xFF8F93A8)
    /** Unknown values recede. */
    val Faint = Color(0xFF6E7286)
    val Amber = LauncherColors.Amber
    val Warn = LauncherColors.Vermilion
    val Ok = Color(0xFF7FD6A0)
    val CardTop = Color(0xFF0D1433)
    val CardBottom = Color(0xFF070B1D)
    val CardBorder = Color(0x29B9B7C9)
    val FocusBorder = Color(0x8CFFB21E)
    val Glow = Color(0xFFFF8A3D)
    val Track = Color(0x38B9B7C9)
    val BarTrack = Color(0x4DB9B7C9)
    val Ticks = Color(0x66B9B7C9)
    val TileFill = Color(0xFF0A1028)
    val TileBorder = Color(0x2EB9B7C9)
    val IconRing = Color(0x2EFFFFFF)
    val SelectedFill = LauncherColors.AmberDeep
    val SelectedText = Color(0xFFFFF1C9)
    // Always-on: three greys, no accent.
    val AmbientClock = Color(0xFFD8D5CC)
    val AmbientEvent = Color(0xFF9A9AA6)
    val AmbientFoot = Color(0xFF7A7C88)
}

/**
 * Cormorant as this style sets it. The bundled files are variable fonts whose default instance is
 * Light (300): fine for a poster, hairlines of a pixel and a half on a wrist. Figures are drawn at
 * 400, the clock at 500 so it holds in sunlight, and the italic that carries titles at 500.
 */
@OptIn(ExperimentalTextApi::class)
internal val TarjetasSerif = FontFamily(
    Font(CoreR.font.cormorant, FontWeight.Normal, FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(CoreR.font.cormorant, FontWeight.Medium, FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(CoreR.font.cormorant_italic, FontWeight.Normal, FontStyle.Italic, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
)

/** JetBrains Mono, regular and the semibold of the one figure that answers "when". */
@OptIn(ExperimentalTextApi::class)
internal val TarjetasMono = FontFamily(
    Font(CoreR.font.jetbrains_mono, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(CoreR.font.jetbrains_mono, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
)

/**
 * The type of the style. Every size is a number of design pixels times the (capped) system font
 * scale, applied here in a straight line: the scale reaches all the text, the figures included.
 *
 * Cormorant's own ascent and descent are far taller than its letters (a 60 px line measures 72),
 * and Compose does not shrink a line below that: every serif line is therefore laid out through
 * [lineBox], which gives it the line height of its style with the glyphs centred, as CSS does.
 * Figures are lining ("lnum"): the font's default old-style 1 and 0 read as the letters I and o,
 * and their descenders collide with the line below.
 */
internal class TarjetasType(val fontScale: Float) {
    /** The tight rows drop their least important item from here on. */
    val large: Boolean = fontScale >= LARGE_FONT_SCALE

    /** A design pixel times the font scale. Not sp: the platform scales large sp sizes less, or not at all. */
    private val Int.s get() = (this * fontScale).sp

    private val box = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    private val base = TextStyle(lineHeightStyle = box, platformStyle = PlatformTextStyle(includeFontPadding = false))
    private val serif = base.copy(fontFamily = TarjetasSerif, fontFeatureSettings = "lnum")
    private val italic = serif.copy(fontStyle = FontStyle.Italic)

    val mono = base.copy(fontFamily = TarjetasMono, fontSize = 13.s, lineHeight = 17.s, letterSpacing = 0.02.em)
    val mono14 = mono.copy(fontSize = 14.s, lineHeight = 18.s)
    /** The time-to-event line of the first card. */
    val mono15 = mono.copy(fontSize = 15.s, lineHeight = 19.s, letterSpacing = 0.em)

    val clock = serif.copy(fontSize = 64.s, lineHeight = 58.s, fontWeight = FontWeight.Medium, letterSpacing = (-0.01).em, fontFeatureSettings = "lnum, tnum")
    /** The same clock in a shorter line box, when the title under it takes two lines. */
    val clockTight = clock.copy(lineHeight = 50.s)
    /** The time on the chip above every open card. */
    val chip = serif.copy(fontSize = 29.s, lineHeight = 30.s, fontWeight = FontWeight.Medium, fontFeatureSettings = "lnum, tnum")
    val degrees = serif.copy(fontSize = 58.s, lineHeight = 56.s)
    val battery = serif.copy(fontSize = 56.s, lineHeight = 52.s)
    val percent = serif.copy(fontSize = 28.s, lineHeight = 30.s)
    val steps = serif.copy(fontSize = 34.s, lineHeight = 36.s)
    val event = italic.copy(fontSize = 23.s, lineHeight = 26.s)
    val eventSmall = italic.copy(fontSize = 20.s, lineHeight = 22.s)
    /** A long title steps down a size before it wraps. */
    val eventSizes = listOf(event, eventSmall)
    /** The italic of the open cards: the sky, the headline notice, the empty states. */
    val title = italic.copy(fontSize = 22.s, lineHeight = 24.s)
    val titleSmall = italic.copy(fontSize = 19.s, lineHeight = 22.s)
    val titleSizes = listOf(title, titleSmall)
    val weatherRow = serif.copy(fontSize = 24.s, lineHeight = 28.s)
    val condition = italic.copy(fontSize = 19.s, lineHeight = 28.s)
    val conditionSmall = italic.copy(fontSize = 17.s, lineHeight = 28.s)
    val conditionSizes = listOf(condition, conditionSmall)
    val appName = italic.copy(fontSize = 27.s, lineHeight = 30.s)
    val appNameSmall = italic.copy(fontSize = 22.s, lineHeight = 26.s)
    val appNameTwo = italic.copy(fontSize = 20.s, lineHeight = 22.s)
    val appNameSizes = listOf(appName, appNameSmall)
    val initial = italic.copy(fontSize = 28.s, lineHeight = 30.s)
    val ambientClock = serif.copy(fontSize = 84.s, lineHeight = 68.s, letterSpacing = (-0.01).em, fontFeatureSettings = "lnum, tnum")
    val ambientEvent = italic.copy(fontSize = 22.s, lineHeight = 26.s)
}

/**
 * Lays a text out in the line box of [style]: exactly [lines] times `lineHeight` tall, with the
 * text's natural box centred on it (and free to overflow it, as in CSS). Baselines are passed on.
 */
internal fun Modifier.lineBox(style: TextStyle, lines: Int = 1): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    val height = style.lineHeight.roundToPx() * lines
    val y = (height - placeable.height) / 2
    val first = placeable[FirstBaseline]
    val alignment: Map<AlignmentLine, Int> = if (first == AlignmentLine.Unspecified) {
        emptyMap()
    } else {
        mapOf(FirstBaseline to first + y, LastBaseline to placeable[LastBaseline] + y)
    }
    layout(placeable.width, height, alignment) { placeable.place(0, y) }
}

/** A string that fits its place: possibly a size down, on two lines, or cut at a word. */
internal class Fitted(val text: String, val style: TextStyle, val lines: Int)

/**
 * Fits [text] in [width]: the first of the [oneLine] styles that holds it on one line; failing
 * that two lines of [twoLines] when given; and only then an ellipsis, at a word boundary.
 */
@Composable
internal fun rememberFitted(text: String, width: Dp, oneLine: List<TextStyle>, twoLines: TextStyle? = null): Fitted {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    return remember(text, width, oneLine, twoLines, density) {
        val px = with(density) { width.roundToPx() }
        fun wide(candidate: String, style: TextStyle): Int =
            measurer.measure(candidate, style, softWrap = false, maxLines = 1).size.width
        val single = oneLine.firstOrNull { wide(text, it) <= px }
        when {
            single != null -> Fitted(text, single, 1)
            twoLines != null -> {
                val box = Constraints(maxWidth = px)
                Fitted(ellipsizeWords(text) { !measurer.measure(it, twoLines, maxLines = 2, constraints = box).hasVisualOverflow }, twoLines, 2)
            }
            else -> oneLine.last().let { last -> Fitted(ellipsizeWords(text) { wide(it, last) <= px }, last, 1) }
        }
    }
}

/** Height of Cormorant's lining figures over its font size: where the degree ring hangs from. */
private const val FIGURE_HEIGHT = 0.64f

/**
 * A temperature figure with a drawn degree: Cormorant's own sign is a large raised ring that
 * reads as the ordinal "9º". This one is a thin ring of [ring] diameter hung from the top of the
 * figures, the way a degree is written.
 */
@Composable
internal fun Degrees(number: String, style: TextStyle, color: Color, ring: Dp, stroke: Dp, modifier: Modifier = Modifier) {
    Layout(
        content = {
            Text(number, Modifier.lineBox(style), style = style, color = color, maxLines = 1, softWrap = false)
            Spacer(Modifier.drawBehind { drawCircle(color, (size.minDimension - stroke.toPx()) / 2f, style = Stroke(stroke.toPx())) })
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val text = measurables[0].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val side = ring.roundToPx()
        val mark = measurables[1].measure(Constraints.fixed(side, side))
        val gap = (side * 0.3f).roundToInt().coerceAtLeast(2)
        val baseline = text[FirstBaseline]
        val top = if (baseline == AlignmentLine.Unspecified) 0 else (baseline - style.fontSize.toPx() * FIGURE_HEIGHT).roundToInt()
        val lines: Map<AlignmentLine, Int> = if (baseline == AlignmentLine.Unspecified) emptyMap() else mapOf(FirstBaseline to baseline, LastBaseline to baseline)
        layout(text.width + gap + side, text.height, lines) {
            text.place(0, 0)
            mark.place(text.width + gap, top)
        }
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
            grantPermission = s(R.string.style_tarjetas_grant),
            noProviderTitle = s(R.string.style_tarjetas_no_provider_title),
            retry = s(R.string.style_tarjetas_retry),
            nothingPending = s(R.string.style_tarjetas_nothing),
            freeDay = s(R.string.style_tarjetas_free),
            allDay = s(R.string.style_tarjetas_all_day),
            nowWord = s(R.string.style_tarjetas_now_word),
            until = s(R.string.style_tarjetas_until),
            inTime = s(R.string.style_tarjetas_in_time),
            noWeather = s(R.string.style_tarjetas_no_weather),
            minimum = s(R.string.style_tarjetas_min),
            wind = s(R.string.style_tarjetas_wind),
            rainChance = s(R.string.style_tarjetas_rain_chance),
            sunset = s(R.string.style_tarjetas_sunset),
            sunrise = s(R.string.style_tarjetas_sunrise),
            hour = s(R.string.style_tarjetas_hour),
            battery = s(R.string.style_tarjetas_battery),
            charging = s(R.string.style_tarjetas_charging),
            charged = s(R.string.style_tarjetas_charged),
            batteryLowNote = s(R.string.style_tarjetas_battery_low_note),
            noBattery = s(R.string.style_tarjetas_no_battery),
            noBatteryShort = s(R.string.style_tarjetas_no_battery_short),
            stepsGoal = s(R.string.style_tarjetas_steps_goal),
            noSteps = s(R.string.style_tarjetas_no_steps),
            noStepsShort = s(R.string.style_tarjetas_no_steps_short),
            noStepsSensor = s(R.string.style_tarjetas_no_steps_sensor),
            noBody = s(R.string.style_tarjetas_no_body),
            noBodyShort = s(R.string.style_tarjetas_no_body_short),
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
            noticesUnknown = s(R.string.style_tarjetas_notices_unknown),
            warnRoot = s(R.string.style_tarjetas_warn_root),
            warnRain = s(R.string.style_tarjetas_warn_rain),
            warnBattery = s(R.string.style_tarjetas_warn_battery),
            appsTitle = s(R.string.style_tarjetas_apps_title),
            appsSummary = s(R.string.style_tarjetas_apps_summary),
            appsSummaryEmpty = s(R.string.style_tarjetas_apps_summary_empty),
            switcher = s(R.string.style_tarjetas_switcher),
            switcherLabel = s(R.string.style_tarjetas_switcher_label),
            noApps = s(R.string.style_tarjetas_no_apps),
            position = s(R.string.style_tarjetas_apps_position),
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
        Glyph.OFFLINE -> {
            cloud(0f)
            segment(5f, 23f, 21f, 3f)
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
