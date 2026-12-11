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
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.WeatherCondition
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
    /** The hollow dot of an unknown state. Not for text: under 4.5:1 on the card. */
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
    // Always-on: three greys, no accent. The foot is 6.3:1 on black, to hold on a dimmed panel.
    val AmbientClock = Color(0xFFD8D5CC)
    val AmbientEvent = Color(0xFF9A9AA6)
    val AmbientFoot = Color(0xFF8A8C98)
}

/**
 * The type of the style: Radio Canada throughout, from the core families ([LauncherType.sans]).
 * Every size is a number of design pixels times the (capped) system font scale, applied here in a
 * straight line: the scale reaches all the text, the figures included. One design pixel is one
 * pixel of the watch, so 22.5 here is 12 sp.
 *
 * The layout was drawn for a narrow serif and a 13 px mono. Each line keeps the line height it
 * had, so nothing moves, and takes the largest size its place holds: the width axis (75 to 100)
 * pays for the size. Text under 22.5 px is SemiBold; nothing but the always-on clock is lighter
 * than Medium. Lines taller than their box are laid out through [lineBox], glyphs centred.
 * Figures are tabular and lining everywhere, so a changing digit never shifts a line.
 */
internal class TarjetasType(val fontScale: Float) {
    /** The tight rows drop their least important item from here on. */
    val large: Boolean = fontScale >= LARGE_FONT_SCALE

    /** A design pixel times the font scale. Not sp: the platform scales large sp sizes less, or not at all. */
    private val Int.s get() = (this * fontScale).sp

    /**
     * The same, up to [max] px: for the lines already at the most their box was seen to hold at
     * the large font scale, which gain a size at scale 1 without growing past that.
     */
    private fun Int.upTo(max: Float) = minOf(this * fontScale, max).sp

    private val box = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    private val base = TextStyle(
        lineHeightStyle = box, platformStyle = PlatformTextStyle(includeFontPadding = false),
        fontFeatureSettings = LauncherType.TABULAR_FIGURES,
        // Glyphs sit where the outlines say, not on whole pixels: at 17 to 20 px with a narrowed
        // width axis, rounded advances open gaps inside words ("oca so", "17: 48").
        textMotion = TextMotion.Animated,
    )

    private fun sans(width: Float, weight: FontWeight = FontWeight.SemiBold) =
        base.copy(fontFamily = LauncherType.sans(width), fontWeight = weight)

    /** The words beside a figure and the second lines: "pasos", "ocaso 17:48", "toca para dar permiso". */
    val note = sans(80f).copy(fontSize = 18.s, lineHeight = 17.s, letterSpacing = 0.01.em)
    /** The same line a size up, for the second lines that have the room: the line box does not change. */
    val noteLarge = note.copy(fontSize = 20.s)
    /** Larger when it fits. */
    val noteSizes = listOf(noteLarge, note)
    /** Reading size (12 sp) first, for the notes with a row to themselves: the battery note, the action of an empty card. */
    val noteRoomySizes = listOf(note.copy(fontSize = 23.upTo(READING_MAX))) + noteSizes
    /** The first line of a card. */
    val label = sans(84f).copy(fontSize = 20.s, lineHeight = 18.s, letterSpacing = 0.015.em)
    /**
     * The same line at reading size (12 sp), where nothing stands beside it: the peeking lines,
     * the header of the apps (it carries the time) and the always-on foot. The line box does not change.
     */
    val labelLarge = label.copy(fontSize = 23.upTo(READING_MAX))
    /** A peeking line too long for its card steps back to the label. */
    val peekSizes = listOf(labelLarge, label)
    /**
     * The first line of an open card. Over the clock of the first card there is no room to spare
     * at the large font scale, so there it stays at the size it has at scale 1.
     */
    val header = if (large) label.copy(fontSize = 18.s) else label
    /** Key and value of a notices row; with more than four rows they close up and step down. */
    val row = sans(80f).copy(fontSize = 20.s, lineHeight = 18.s, letterSpacing = 0.01.em)
    val rowTight = row.copy(fontSize = 20.upTo(20f))
    /** The same line at the narrowest width: a value too long for its row narrows before it is cut. */
    fun narrow(style: TextStyle) = style.copy(fontFamily = LauncherType.SansCondensed, letterSpacing = 0.em)
    /** The time-to-event line of the first card. */
    val detail = sans(84f).copy(fontSize = 23.upTo(TITLE_MAX), lineHeight = 19.s)

    val clock = sans(88f).copy(fontSize = 60.s, lineHeight = 58.s, letterSpacing = (-0.01).em)
    /** The same clock in a shorter line box, when the title under it takes two lines. */
    val clockTight = clock.copy(lineHeight = 50.s)
    /** The time on the chip above every open card. */
    val chip = sans(88f).copy(fontSize = 30.s, lineHeight = 30.s)
    val degrees = sans(88f).copy(fontSize = 54.s, lineHeight = 56.s)
    val battery = sans(88f).copy(fontSize = 52.s, lineHeight = 52.s)
    val percent = sans(92f).copy(fontSize = 24.s, lineHeight = 30.s)
    val steps = sans(90f).copy(fontSize = 32.s, lineHeight = 36.s)
    val event = sans(84f).copy(fontSize = 24.s, lineHeight = 26.s)
    /** The same size, narrowed: the width axis gives way before the size does. */
    val eventNarrow = event.copy(fontFamily = LauncherType.SansCondensed)
    val eventSmall = sans(75f).copy(fontSize = 20.s, lineHeight = 22.s)
    private val eventSmallest = eventSmall.copy(fontSize = 18.s)
    /** A long title narrows, then steps down a size, before it wraps. */
    val eventSizes = listOf(event, eventNarrow, eventSmall)
    /** On two lines it steps down once more before it is cut. */
    val eventTwoLines = listOf(eventSmall, eventSmallest)
    /** Large type has no second line: every size is tried on one. */
    val eventOneLineOnly = eventSizes + eventSmallest
    /** The titles of the open cards: the sky, the headline notice, the empty states. */
    val title = sans(84f).copy(fontSize = 23.upTo(TITLE_MAX), lineHeight = 24.s)
    val titleSmall = sans(75f).copy(fontSize = 20.s, lineHeight = 22.s)
    val titleSizes = listOf(title, titleSmall)
    val weatherRow = sans(90f).copy(fontSize = 23.s, lineHeight = 28.s)
    val condition = sans(80f).copy(fontSize = 20.s, lineHeight = 28.s)
    /**
     * The sky gives way to the sun time beside it: narrower and a size down, never smaller. Past
     * that a shorter word is tried, and only then is it cut.
     */
    val conditionSizes = listOf(condition, sans(75f).copy(fontSize = 18.s, lineHeight = 28.s))
    val appName = sans(84f).copy(fontSize = 26.s, lineHeight = 30.s)
    val appNameSmall = sans(75f).copy(fontSize = 23.s, lineHeight = 26.s)
    val appNameTwo = listOf(sans(75f).copy(fontSize = 20.s, lineHeight = 22.s))
    val appNameSizes = listOf(appName, appNameSmall)
    val initial = sans(100f).copy(fontSize = 26.s, lineHeight = 30.s)
    /** Always-on: the one Light in the style, at a size where its strokes are still two pixels. */
    val ambientClock = sans(88f, FontWeight.Light).copy(fontSize = 78.s, lineHeight = 68.s, letterSpacing = (-0.01).em)
    val ambientEvent = sans(80f, FontWeight.Medium).copy(fontSize = 23.s, lineHeight = 26.s)
    /** A long event narrows before it is cut at a word; on the dimmest screen it never steps down a size. */
    val ambientEventSizes = listOf(ambientEvent, ambientEvent.copy(fontFamily = LauncherType.SansCondensed))

    private companion object {
        /** 20 px at the large font scale: what the label and note boxes were seen to hold there. */
        const val READING_MAX = 23f
        /** 22 px at the large font scale, likewise for the detail and title boxes. */
        const val TITLE_MAX = 25.3f
    }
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
 * that the first of [twoLines] that holds it on two; and only then an ellipsis, at a word
 * boundary, in the last style tried.
 */
@Composable
internal fun rememberFitted(text: String, width: Dp, oneLine: List<TextStyle>, twoLines: List<TextStyle> = emptyList()): Fitted {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    return remember(text, width, oneLine, twoLines, density) {
        val px = with(density) { width.roundToPx() }
        fun wide(candidate: String, style: TextStyle): Int =
            measurer.measure(candidate, style, softWrap = false, maxLines = 1).size.width
        val single = oneLine.firstOrNull { wide(text, it) <= px }
        when {
            single != null -> Fitted(text, single, 1)
            twoLines.isNotEmpty() -> {
                val box = Constraints(maxWidth = px)
                fun holds(candidate: String, style: TextStyle): Boolean =
                    !measurer.measure(candidate, style, maxLines = 2, constraints = box).hasVisualOverflow
                val style = twoLines.firstOrNull { holds(text, it) } ?: twoLines.last()
                Fitted(ellipsizeWords(text) { holds(it, style) }, style, 2)
            }
            else -> oneLine.last().let { last -> Fitted(ellipsizeWords(text) { wide(it, last) <= px }, last, 1) }
        }
    }
}

/** The first of [styles] that holds [text] on one line of [width]; the last when none does. */
@Composable
internal fun rememberWidestFit(text: String, width: Dp, styles: List<TextStyle>): TextStyle {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    return remember(text, width, styles, density) {
        val px = with(density) { width.roundToPx() }
        styles.firstOrNull { measurer.measure(text, it, softWrap = false, maxLines = 1).size.width <= px } ?: styles.last()
    }
}

/**
 * The first of [options], each tried in every one of [styles] before the next, that fits one line
 * of [width]: a size down before a shorter wording. The last of both when none does.
 */
@Composable
internal fun rememberFittedWording(options: List<String>, width: Dp, styles: List<TextStyle>): Pair<String, TextStyle> {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    return remember(options, width, styles, density) {
        val px = with(density) { width.roundToPx() }
        options.firstNotNullOfOrNull { option ->
            styles.firstOrNull { measurer.measure(option, it, softWrap = false, maxLines = 1).size.width <= px }?.let { option to it }
        } ?: (options.last() to styles.last())
    }
}

/** Height of Radio Canada's figures over its font size: where a degree ring or a raised unit hangs from. */
internal const val FIGURE_HEIGHT = 0.69f

/**
 * A temperature figure with a drawn degree: a thin ring of [ring] diameter hung from the top of
 * the figures, the way a degree is written, lighter than the font's own sign.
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

/**
 * A sun time with a drawn arrow before it, down for the sunset and up for the sunrise. The arrow
 * is as tall as the figures and stands on their baseline, in strokes of their weight: the type
 * has no arrows of its own, and the system's fallback is a hairline.
 */
@Composable
internal fun SunMark(time: String, rising: Boolean, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    Layout(
        content = {
            Spacer(
                Modifier.drawBehind {
                    val stroke = SUN_ARROW_STROKE.dp.toPx() * style.fontSize.value / SUN_ARROW_SIZE
                    val half = stroke / 2f
                    val middle = size.width / 2f
                    // Drawn pointing down, tip at the bottom; mirrored for the sunrise.
                    val tip = size.height - half
                    val wings = tip - (middle - half)
                    val path = Path().apply {
                        segment(middle, half, middle, tip)
                        moveTo(half, wings); lineTo(middle, tip); lineTo(size.width - half, wings)
                    }
                    scale(1f, if (rising) -1f else 1f) {
                        drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                },
            )
            Text(time, Modifier.lineBox(style), style = style, color = color, maxLines = 1, softWrap = false)
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val text = measurables[1].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val tall = style.fontSize.toPx() * FIGURE_HEIGHT
        val arrow = measurables[0].measure(Constraints.fixed((tall * SUN_ARROW_ASPECT).roundToInt(), tall.roundToInt()))
        val gap = (SUN_ARROW_GAP.dp.toPx() * style.fontSize.value / SUN_ARROW_SIZE).roundToInt()
        val baseline = text[FirstBaseline]
        val top = if (baseline == AlignmentLine.Unspecified) (text.height - arrow.height) / 2 else baseline - arrow.height
        val lines: Map<AlignmentLine, Int> = if (baseline == AlignmentLine.Unspecified) emptyMap() else mapOf(FirstBaseline to baseline, LastBaseline to baseline)
        layout(arrow.width + gap + text.width, text.height, lines) {
            arrow.place(0, top)
            text.place(arrow.width + gap, 0)
        }
    }
}

/** The arrow of [SunMark] at the 18 px of the note: 2 px strokes, 4 px before the figures, two thirds as wide as tall. */
private const val SUN_ARROW_SIZE = 18f
private const val SUN_ARROW_STROKE = 2f
private const val SUN_ARROW_GAP = 4f
private const val SUN_ARROW_ASPECT = 0.66f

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
            conditionShort = {
                when (it) {
                    WeatherCondition.MOSTLY_CLEAR -> s(R.string.style_tarjetas_mostly_clear_short)
                    WeatherCondition.PARTLY_CLOUDY -> s(R.string.style_tarjetas_partly_cloudy_short)
                    else -> null
                }
            },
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
