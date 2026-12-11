package dev.caio.watchlauncher.style.atlas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.ClaudeSession
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.rememberAppIcon
import java.time.LocalDate

// What is written on the leaf for each tab. Every leaf takes values already derived from
// LauncherState (see AtlasLogic.kt), so it recomposes only when what it shows changes.

/** Side padding of every leaf, in design px. */
private const val LEAF_PAD = 14f
/** Width left for a line of text on a leaf, in design px. */
private const val LEAF_ROOM = AtlasGeometry.LEAF_WIDTH - 2f * LEAF_PAD

// ---------------------------------------------------------------- Hoy

/**
 * "Hoy": the date, the time, and the next event on two lines that never move (its title, then
 * when); under a hairline, the figures that have a source. With none, the day takes the whole leaf.
 */
@Composable
internal fun HoyLeaf(date: LocalDate, time: String, next: NextUp, stats: HoyStats, type: AtlasType, m: AtlasMetrics) {
    Column(Modifier.fillMaxSize().padding(horizontal = m.d(LEAF_PAD))) {
        FitHeight(Modifier.weight(if (stats.any) AtlasGeometry.HOY_SPLIT else 1f).fillMaxWidth()) {
            // At the largest font scale the "when" line would sit on the hairline: a little more room under it keeps them apart.
            Column(Modifier.fillMaxWidth().padding(top = m.d(10f), bottom = m.d(if (m.fontScale >= 1.3f) 10f else 6f)), horizontalAlignment = Alignment.CenterHorizontally) {
                DateLine(date, LauncherColors.Amber, type, m)
                FigureLine(type.time.fontSize, CLOCK_CAP_RATIO, Modifier.padding(top = m.d(8f), bottom = m.d(11f))) {
                    Text(time, style = type.time, maxLines = 1, softWrap = false)
                }
                NextLines(next, type, m)
            }
        }
        if (stats.any) {
            Hairline()
            Box(Modifier.weight(1f - AtlasGeometry.HOY_SPLIT).fillMaxWidth(), contentAlignment = Alignment.Center) {
                // In order of importance: when all three do not fit, the last one is left out.
                DropToFitRow(spacing = m.s(13f), minScale = 0.9f, Modifier.fillMaxWidth()) {
                    if (stats.battery != null) {
                        val low = stats.batteryTone == BatteryTone.LOW
                        Stat(stats.battery, stringResource(R.string.style_atlas_stat_battery, stats.battery), if (low) LauncherColors.Vermilion else LauncherColors.Chalk, type, m) { color ->
                            drawBattery(color, stats.batteryLevel, charging = stats.batteryTone == BatteryTone.CHARGING)
                        }
                    }
                    if (stats.steps != null) {
                        Stat(stats.steps, stringResource(R.string.style_atlas_stat_steps, stats.steps), LauncherColors.Chalk, type, m) { color -> drawPath(AtlasIcons.steps, color) }
                    }
                    if (stats.temperature != null) {
                        Stat(stats.temperature, stringResource(R.string.style_atlas_stat_temperature, stats.temperature), LauncherColors.Chalk, type, m) { color ->
                            if (stats.night) drawPath(AtlasIcons.moon, color) else drawSun(color)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The date in the atlas's accent voice: in full when that fits, otherwise (a long month, a large system
 * font) in its short form, "Vie 11 dic". [roomPx] is the width it has, in design px.
 */
@Composable
internal fun DateLine(date: LocalDate, color: Color, type: AtlasType, m: AtlasMetrics, roomPx: Float = LEAF_ROOM) {
    val measurer = rememberTextMeasurer(cacheSize = 2)
    val room = with(LocalDensity.current) { m.d(roomPx).toPx() }
    val text = remember(date, type.heading, room, m.fontScale) {
        val long = dateLine(date)
        val fits = m.fontScale < SHORT_DATE_FONT_SCALE &&
            measurer.measure(long, type.heading, softWrap = false, maxLines = 1).size.width * MIN_DATE_SQUEEZE <= room
        if (fits) long else dateLine(date, short = true)
    }
    FitWidth { Text(text, style = type.heading, color = color, maxLines = 1, softWrap = false) }
}

private const val SHORT_DATE_FONT_SCALE = 1.15f
/** The long date is kept while squeezing it leaves it 22.5 px or more ([TEXT_FLOOR]): under that, the short one reads better. */
private const val MIN_DATE_SQUEEZE = 0.94f
/** Rounds of fitting a line to its room; the second is nearly always the last. */
private const val FIT_PASSES = 3

/** A line fitted to its room: its size in sp, and the narrower cut to set it in when the style's own was too wide. */
@Immutable
private class LineFit(val size: Float, val family: FontFamily?)

/**
 * Fits one line of [text] to [room] px without ever going under [least] sp. Two means, in the
 * order [narrowFirst] says: a smaller size, and a narrower cut of the face ([axis] is the style's
 * own width, [LauncherType.WIDTH_CONDENSED] the narrowest there is). Size first for a line that
 * has size to spare; the cut first for one already near the floor, where letters must not shrink.
 * What still does not fit after both is left to the caller (an ellipsis, a squeeze).
 */
private fun fitLine(measurer: TextMeasurer, text: AnnotatedString, style: TextStyle, axis: Float, room: Float, least: Float, narrowFirst: Boolean): LineFit {
    fun width(size: Float, family: FontFamily?) = measurer.lineWidth(text, style, size, family)

    fun shrink(family: FontFamily?): Float {
        // A hair under the room: text does not scale to the exact pixel.
        val target = room * 0.98f
        var size = style.fontSize.value
        // A variable face does not narrow in exact proportion to its size: fit, then check the result.
        for (pass in 0 until FIT_PASSES) {
            val measured = width(size, family)
            if (measured <= (if (pass == 0) target else room) || size <= least) break
            size = fitTextSize(size, measured, target, least)
        }
        return size
    }

    /** The widest cut under the style's own at which the line fits at [size]; the narrowest when none does. */
    fun narrow(size: Float): FontFamily? {
        var family: FontFamily? = null
        var cut = axis
        while (cut > LauncherType.WIDTH_CONDENSED) {
            cut = (cut - AXIS_STEP).coerceAtLeast(LauncherType.WIDTH_CONDENSED)
            family = LauncherType.sans(cut)
            if (width(size, family) <= room) break
        }
        return family
    }

    val full = style.fontSize.value
    if (narrowFirst) {
        if (width(full, null) <= room) return LineFit(full, null)
        val family = narrow(full)
        return LineFit(shrink(family), family)
    }
    val size = shrink(null)
    return if (width(size, null) <= room) LineFit(size, null) else LineFit(size, narrow(size))
}

/** Width in px of [text] on one line in [style] at [size] sp, in [family] when one is given. */
private fun TextMeasurer.lineWidth(text: AnnotatedString, style: TextStyle, size: Float, family: FontFamily? = null): Float =
    measure(text, style.copy(fontSize = size.sp, fontFamily = family ?: style.fontFamily), softWrap = false, maxLines = 1).size.width.toFloat()

/** Units of the width axis between two cuts tried for a line; each cut is a cached family. */
private const val AXIS_STEP = 3f

/**
 * One line at the largest size, between the style's own and [floor] design px, at which it fits
 * [roomPx] design px (the leaf); at the floor it takes a narrower cut than the style's [axis], and
 * only then is it cut with an ellipsis. Its height is always that of the style, so what stands
 * under it stays put.
 */
@Composable
private fun AutoLine(text: AnnotatedString, style: TextStyle, axis: Float, color: Color, m: AtlasMetrics, floor: Float = TEXT_FLOOR, roomPx: Float = LEAF_ROOM) {
    val measurer = rememberTextMeasurer(cacheSize = 2)
    val room = with(LocalDensity.current) { m.d(roomPx).toPx() }
    val fit = remember(text, style, axis, room, floor, m) {
        fitLine(measurer, text, style, axis, room, m.fixed(floor).value, narrowFirst = false)
    }
    Text(
        text,
        style = if (fit.family != null) style.copy(fontFamily = fit.family) else style,
        color = color,
        fontSize = fit.size.sp,
        lineHeight = (style.fontSize.value * style.lineHeight.value).sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
    )
}

/** The two lines under the clock: what, then when (or what to do about an empty calendar). */
@Composable
private fun NextLines(next: NextUp, type: AtlasType, m: AtlasMetrics) {
    val quiet = AtlasColors.Muted
    when (next) {
        is NextUp.Event -> {
            // Amber only when it is about to start; a warning colour here would cry wolf all day.
            val accent = if (next.imminent) LauncherColors.Amber else LauncherColors.Chalk
            val whenColor = if (next.imminent) LauncherColors.Amber else quiet
            val line = remember(next, accent, whenColor) {
                buildAnnotatedString {
                    withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) { append(next.time) }
                    withStyle(SpanStyle(color = whenColor)) { append(" · "); append(next.until) }
                }
            }
            AutoLine(AnnotatedString(next.title), type.title, TITLE_AXIS, LauncherColors.Chalk, m)
            AutoLine(line, type.body, BODY_AXIS, quiet, m)
        }
        NextUp.Free -> {
            AutoLine(AnnotatedString(stringResource(R.string.style_atlas_free)), type.title, TITLE_AXIS, LauncherColors.Chalk, m)
            AutoLine(AnnotatedString(stringResource(R.string.style_atlas_free_scope)), type.body, BODY_AXIS, quiet, m)
        }
        NextUp.NoAccess -> {
            AutoLine(AnnotatedString(stringResource(R.string.style_atlas_no_access)), type.title.copy(fontWeight = FontWeight.Normal), TITLE_AXIS, quiet, m)
            AutoLine(AnnotatedString(stringResource(R.string.style_atlas_grant)), type.body, BODY_AXIS, LauncherColors.Amber, m)
        }
        NextUp.NoData -> {
            AutoLine(AnnotatedString(stringResource(R.string.style_atlas_no_data)), type.title.copy(fontWeight = FontWeight.Normal), TITLE_AXIS, quiet, m)
            AutoLine(AnnotatedString(stringResource(R.string.style_atlas_retry)), type.body, BODY_AXIS, LauncherColors.Amber, m)
        }
    }
}

/** A figure with its drawn mark. A screen reader cannot see the mark, so [description] names the figure for it. */
@Composable
private fun Stat(text: String, description: String, color: Color, type: AtlasType, m: AtlasMetrics, icon: DrawScope.(Color) -> Unit) {
    Row(Modifier.clearAndSetSemantics { contentDescription = description }, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(m.s(20f))) { scale(size.width / 16f, pivot = Offset.Zero) { icon(color) } }
        Spacer(Modifier.width(m.s(4f)))
        Text(text, style = type.stat, color = color, maxLines = 1, softWrap = false)
    }
}

/** The style's 16-unit icons. Shapes are built once; drawing them allocates nothing. */
private object AtlasIcons {
    val steps: Path = PathParser().parsePathString(
        "M5 2c1.6 0 2.2 2.2 1.8 4.4-.3 1.6-1.3 2.6-2.4 2.4S3 7.2 3.2 5.4C3.4 3.6 4 2 5 2z" +
            "M4.1 10.4l2.6.4-.3 2.1c-.2 1-1 1.5-1.8 1.3-.8-.2-1.1-1-.9-1.8z" +
            "M11 5c1 0 1.6 1.6 1.8 3.4.2 1.8-.4 3.2-1.5 3.4s-2.1-.8-2.4-2.4C8.5 7.2 9.4 5 11 5z",
    ).toPath()
    val moon: Path = PathParser().parsePathString("M12.6 9.8A5.3 5.3 0 0 1 6.2 3.4 5.3 5.3 0 1 0 12.6 9.8z").toPath()
    val bolt: Path = PathParser().parsePathString("M8.7 4.6L5.3 8.5h2l-.8 2.9 3.5-3.9H8z").toPath()
    val drop: Path = PathParser().parsePathString("M8 2.2C8 2.2 3.9 7 3.9 10a4.1 4.1 0 0 0 8.2 0C12.1 7 8 2.2 8 2.2z").toPath()
    val warning: Path = PathParser().parsePathString("M8 1.8L15 14H1z").toPath()
    val outline = Stroke(1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val bodyRadius = CornerRadius(2f)
    val fillRadius = CornerRadius(1f)
    val capRadius = CornerRadius(0.5f)

    // The eight rays of the sun, as (inner, outer) end points around (8, 8).
    val sunRays: Array<Offset> = Array(16) { i ->
        val a = (i / 2) * Math.PI / 4
        val r = if (i % 2 == 0) 4.6f else 6.4f
        Offset(8f + r * kotlin.math.cos(a).toFloat(), 8f + r * kotlin.math.sin(a).toFloat())
    }
    val sunCentre = Offset(8f, 8f)
}

private fun DrawScope.drawBattery(color: Color, level: Int?, charging: Boolean) {
    drawRoundRect(color, Offset(1.5f, 3.5f), Size(12f, 9f), AtlasIcons.bodyRadius, style = AtlasIcons.outline)
    drawRoundRect(color, Offset(14f, 6.5f), Size(1.5f, 3f), AtlasIcons.capRadius)
    when {
        // On the charger the cell shows a bolt; the figure beside it says how full.
        charging -> drawPath(AtlasIcons.bolt, color)
        // The charge bar grows with the real level.
        level != null && level > 0 -> drawRoundRect(color, Offset(3.2f, 5.2f), Size(8.6f * level.coerceAtMost(100) / 100f, 5.6f), AtlasIcons.fillRadius)
    }
}

private fun DrawScope.drawSun(color: Color) {
    drawCircle(color, 2.8f, AtlasIcons.sunCentre)
    val rays = AtlasIcons.sunRays
    for (i in 0 until 8) drawLine(color, rays[2 * i], rays[2 * i + 1], 1.3f, StrokeCap.Round)
}

// ---------------------------------------------------------------- always-on

/**
 * The always-on screen: the time, the date and at most one line about what comes next, in greys,
 * centred on the glass. No tabs, no figures, no placeholders: a pixel that says nothing stays off.
 * [shift] moves the block a pixel or two each minute so nothing burns in.
 */
@Composable
internal fun AmbientLeaf(face: AmbientFace, shift: Pair<Int, Int>, type: AtlasType, m: AtlasMetrics, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            Modifier.offset(m.d(shift.first.toFloat()), m.d(shift.second.toFloat())).width(m.d(AMBIENT_ROOM)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DateLine(face.date, AtlasColors.AmbientDate, type, m, roomPx = AMBIENT_ROOM)
            FigureLine(type.time.fontSize, CLOCK_CAP_RATIO, Modifier.padding(top = m.d(8f), bottom = m.d(12f))) {
                Text(face.time, style = type.time, color = AtlasColors.AmbientTime, fontWeight = FontWeight.Normal, maxLines = 1, softWrap = false)
            }
            if (face.event != null) {
                // A narrower cut than the body's, for this line only: a long title keeps more of its letters.
                // Fitted like the lines of "Hoy": a large system font makes it smaller before it loses words.
                val style = remember(type) { type.body.copy(fontFamily = LauncherType.sans(AMBIENT_EVENT_WIDTH)) }
                AutoLine(AnnotatedString(face.event), style, AMBIENT_EVENT_WIDTH, AtlasColors.AmbientText, m, roomPx = AMBIENT_ROOM)
            }
            if (face.batteryLevel != null) {
                Text(
                    stringResource(R.string.style_atlas_ambient_battery, face.batteryLevel),
                    style = type.small, color = AtlasColors.AmbientDate, maxLines = 1,
                    modifier = Modifier.padding(top = m.d(4f)),
                )
            }
        }
    }
}

/** Width of the always-on block, in design px: inside the round glass at the height of its lowest line. */
private const val AMBIENT_ROOM = 276f
/** Width axis of the always-on event line. */
private const val AMBIENT_EVENT_WIDTH = 78f

// ---------------------------------------------------------------- shared pieces

@Composable
private fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(AtlasColors.Hair))
}

/**
 * A leaf whose content may be taller than the leaf: it scrolls by touch inside the leaf's outline,
 * and fades into the leaf at whichever end still hides something, so a cut row is never mistaken
 * for the end.
 */
@Composable
private fun ScrollLeaf(m: AtlasMetrics, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    Column(
        Modifier
            .fillMaxSize()
            .drawWithCache {
                val fade = SCROLL_FADE * size.width / AtlasGeometry.LEAF_WIDTH
                val solid = AtlasColors.Leaf
                val clear = solid.copy(alpha = 0f)
                val top = Brush.verticalGradient(listOf(solid, clear), startY = 0f, endY = fade)
                val bottom = Brush.verticalGradient(listOf(clear, solid), startY = size.height - fade, endY = size.height)
                onDrawWithContent {
                    drawContent()
                    if (scroll.canScrollBackward) drawRect(top, size = Size(size.width, fade))
                    if (scroll.canScrollForward) drawRect(bottom, topLeft = Offset(0f, size.height - fade), size = Size(size.width, fade))
                }
            }
            .verticalScroll(scroll)
            .padding(horizontal = m.d(LEAF_PAD), vertical = m.d(8f)),
    ) { content() }
}

private const val SCROLL_FADE = 30f

/**
 * A leaf with nothing to list: one plain sentence in the middle of it, an optional quieter line
 * under it, and the way out in amber when there is one. The whole leaf is then the touch target.
 */
@Composable
private fun CenterNote(
    text: String,
    type: AtlasType,
    m: AtlasMetrics,
    modifier: Modifier = Modifier,
    sub: String? = null,
    action: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Column(
        modifier
            .fillMaxSize()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = m.d(LEAF_PAD + 4f)),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Balanced lines: "Sin acceso / a la agenda", never a last word alone.
        Text(text, style = type.body.copy(lineBreak = LineBreak.Heading), color = AtlasColors.Muted, textAlign = TextAlign.Center)
        if (sub != null) Text(sub, style = type.small, textAlign = TextAlign.Center, modifier = Modifier.padding(top = m.s(2f)))
        if (action != null) Text(action, style = type.body, color = LauncherColors.Amber, textAlign = TextAlign.Center, modifier = Modifier.padding(top = m.s(6f)))
    }
}

// ---------------------------------------------------------------- Agenda

@Composable
internal fun AgendaLeaf(rows: List<AgendaRow>?, onGrant: (() -> Unit)?, onRetry: () -> Unit, type: AtlasType, m: AtlasMetrics) {
    when {
        rows == null && onGrant != null ->
            CenterNote(stringResource(R.string.style_atlas_no_access), type, m, action = stringResource(R.string.style_atlas_grant), onClick = onGrant)
        rows == null ->
            CenterNote(stringResource(R.string.style_atlas_no_data), type, m, action = stringResource(R.string.style_atlas_retry), onClick = onRetry)
        rows.isEmpty() ->
            CenterNote(stringResource(R.string.style_atlas_free), type, m, sub = stringResource(R.string.style_atlas_free_scope))
        else -> ScrollLeaf(m) {
            rows.forEachIndexed { index, row ->
                // Lines only between events: one after the last would promise another.
                if (index > 0) Hairline()
                AgendaRowView(row, type, m)
            }
        }
    }
}

/**
 * An event: its time, with how long until it on the right when it is the next one; its title in
 * full (two lines if it needs them); its place. One size of mark for all: a ring for an all-day
 * event, a dot for a timed one, amber for the next.
 */
@Composable
private fun AgendaRowView(row: AgendaRow, type: AtlasType, m: AtlasMetrics) {
    Row(Modifier.fillMaxWidth().padding(vertical = m.d(7f)), verticalAlignment = Alignment.Top) {
        val markColor = if (row.next) LauncherColors.Amber else LauncherColors.Chalk
        // Centred on the first line of text.
        val firstLine = type.rowTime.fontSize.value * type.rowTime.lineHeight.value
        Canvas(Modifier.padding(top = ((firstLine * m.fontScale).dp - m.d(AGENDA_MARK)) / 2f).size(m.d(AGENDA_MARK))) {
            val w = size.minDimension * 0.19f
            if (row.time == null) drawCircle(markColor, size.minDimension / 2f - w / 2f, style = Stroke(w)) else drawCircle(markColor)
        }
        Spacer(Modifier.width(m.d(9f)))
        Column(Modifier.weight(1f)) {
            Row {
                if (row.time != null) {
                    Text(row.time, style = type.rowTime, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
                } else {
                    Text(stringResource(R.string.style_atlas_all_day), style = type.rowTime, fontWeight = FontWeight.Normal, color = AtlasColors.Muted, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
                }
                val aside = row.until ?: if (row.tomorrow) stringResource(R.string.style_atlas_tomorrow) else null
                if (aside != null) {
                    Text(
                        aside,
                        style = type.aside,
                        color = if (row.imminent) LauncherColors.Amber else AtlasColors.Muted,
                        maxLines = 1, softWrap = false, textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f).alignByBaseline(),
                    )
                }
            }
            Text(row.title, style = type.rowTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (row.place != null) Text(row.place, style = type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private const val AGENDA_MARK = 8f

// ---------------------------------------------------------------- Día

/** The weather measure's words, resolved from resources by the caller. */
internal data class WeatherWords(val temperature: String, val condition: String?, val range: String?, val rain: String?)

/** "Día", first page: the sky. The weather now, and how much light is left. */
@Composable
internal fun SkyLeaf(weather: WeatherWords?, light: LightMetric?, page: Int, type: AtlasType, m: AtlasMetrics) {
    PagedLeaf(page, m) {
        Measure(stringResource(R.string.style_atlas_weather), weather?.range, type) {
            if (weather == null) {
                Missing(stringResource(R.string.style_atlas_weather_empty), type)
            } else {
                ValueLine(weather.temperature, weather.condition, type.value, type, m)
                if (weather.rain != null) {
                    FitWidth {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Canvas(Modifier.size(m.s(18f))) { scale(size.width / 16f, pivot = Offset.Zero) { drawPath(AtlasIcons.drop, LauncherColors.Chalk) } }
                            Spacer(Modifier.width(m.s(4f)))
                            Text(weather.rain, style = type.small, color = LauncherColors.Chalk, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
        Hairline(Modifier.padding(vertical = m.d(7f)))
        when (light) {
            null -> Measure(stringResource(R.string.style_atlas_light), null, type) {
                Missing(stringResource(R.string.style_atlas_light_empty), type)
            }
            is LightMetric.Day -> Measure(stringResource(R.string.style_atlas_light), stringResource(R.string.style_atlas_light_sunset, light.sunset), type) {
                ValueLine(light.left, stringResource(R.string.style_atlas_light_day), type.value, type, m)
            }
            is LightMetric.BeforeSunrise -> Measure(stringResource(R.string.style_atlas_light), stringResource(R.string.style_atlas_light_sunrise, light.sunrise), type) {
                ValueLine(light.until, stringResource(R.string.style_atlas_light_dark), type.value, type, m)
            }
            is LightMetric.Night -> Measure(stringResource(R.string.style_atlas_light), stringResource(R.string.style_atlas_light_sunrise_about, light.sunrise), type) {
                ValueLine(stringResource(R.string.style_atlas_light_night), null, type.value, type, m)
            }
        }
    }
}

/** "Día", second page: the steps against the daily goal. */
@Composable
internal fun StepsLeaf(steps: StepsMetric?, onGrant: (() -> Unit)?, page: Int, type: AtlasType, m: AtlasMetrics) {
    if (steps == null) {
        Box(Modifier.fillMaxSize()) {
            if (onGrant != null) {
                CenterNote(stringResource(R.string.style_atlas_steps_no_access), type, m, action = stringResource(R.string.style_atlas_grant), onClick = onGrant)
            } else {
                CenterNote(stringResource(R.string.style_atlas_steps_empty), type, m)
            }
            PageDots(page, AtlasTab.DIA.pages, m, Modifier.align(Alignment.BottomCenter))
        }
        return
    }
    PagedLeaf(page, m) {
        Measure(stringResource(R.string.style_atlas_steps), stringResource(R.string.style_atlas_steps_goal, STEPS_GOAL_TEXT), type) {
            ValueLine(steps.value, stringResource(R.string.style_atlas_steps_today), type.hero, type, m)
            Ruler(steps.fraction, m)
            if (steps.remaining != null) {
                Text(stringResource(R.string.style_atlas_steps_left, steps.remaining), style = type.small, maxLines = 1)
            } else {
                Text(stringResource(R.string.style_atlas_steps_reached), style = type.small, color = LauncherColors.Teal, maxLines = 1)
            }
        }
    }
}

/** The goal as it is written: "10.000". */
private val STEPS_GOAL_TEXT: String = Es.thousands(STEPS_GOAL)

/** A page of a tab that has several: its content in the middle, the page dots at the foot. */
@Composable
private fun PagedLeaf(page: Int, m: AtlasMetrics, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        FitHeight(Modifier.fillMaxSize().padding(start = m.d(LEAF_PAD), end = m.d(LEAF_PAD), top = m.d(8f), bottom = m.d(PAGE_DOTS_ROOM))) {
            Column(Modifier.fillMaxWidth()) { content() }
        }
        PageDots(page, AtlasTab.DIA.pages, m, Modifier.align(Alignment.BottomCenter))
    }
}

private const val PAGE_DOTS_ROOM = 20f

/** Which page of the tab this is. A tap on the leaf, or one more click of the bezel, turns it. */
@Composable
private fun PageDots(page: Int, count: Int, m: AtlasMetrics, modifier: Modifier = Modifier) {
    Canvas(modifier.padding(bottom = m.d(9f)).size(m.d(PAGE_DOT * count + PAGE_DOT_GAP * (count - 1)), m.d(PAGE_DOT))) {
        val r = size.height / 2f
        val pitch = (PAGE_DOT + PAGE_DOT_GAP) * size.height / PAGE_DOT
        for (i in 0 until count) {
            drawCircle(if (i == page) LauncherColors.Chalk else AtlasColors.Mark, r, Offset(r + pitch * i, r))
        }
    }
}

private const val PAGE_DOT = 6f
private const val PAGE_DOT_GAP = 7f

/** One measure: its name on the left of a caption line, an optional reference on the right, then its value. */
@Composable
private fun Measure(key: String, reference: String?, type: AtlasType, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row {
            Text(key, style = type.key, maxLines = 1, modifier = Modifier.weight(1f).alignByBaseline())
            if (reference != null) Text(reference, style = type.small, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
        }
        content()
    }
}

/** Where a value would be when its source did not answer: words, never a figure. */
@Composable
private fun Missing(text: String, type: AtlasType) {
    Text(text, style = type.body, color = AtlasColors.Muted)
}

/** The figure with its unit or note beside it on the same baseline. Squeezed, as a picture, if ever too wide. */
@Composable
private fun ValueLine(value: String, small: String?, valueStyle: TextStyle, type: AtlasType, m: AtlasMetrics) {
    FitWidth {
        Row {
            Text(value, style = valueStyle, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
            if (small != null) {
                Text(small, style = type.small, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = m.s(6f)).alignByBaseline())
            }
        }
    }
}

/** A ruler to the goal: a hairline with quarter marks and a teal bar as long as the steps walked. */
@Composable
private fun Ruler(fraction: Float, m: AtlasMetrics) {
    Canvas(Modifier.fillMaxWidth().padding(top = m.d(4f), bottom = m.d(7f)).height(m.d(12f))) {
        val unit = size.height / 12f
        // The scale the bar is read against: a mark, not a separator.
        val hair = AtlasColors.Mark
        drawRect(hair, Offset(0f, 5.5f * unit), Size(size.width, unit.coerceAtLeast(1f)))
        for (i in 1..4) {
            val x = (size.width - 1f) * i / 4f
            drawRect(hair, Offset(x, 0f), Size(unit.coerceAtLeast(1f), size.height))
        }
        val bar = size.width * fraction.coerceIn(0f, 1f)
        if (bar > 0f) drawRoundRect(LauncherColors.Teal, Offset(0f, 3.5f * unit), Size(bar.coerceAtLeast(5f * unit), 5f * unit), CornerRadius(2.5f * unit))
    }
}

// ---------------------------------------------------------------- Apps

private const val GRID_COLUMNS = 2

/**
 * The Apps leaf: a 2 x 2 block of four large targets, the three most used apps and the door to
 * the full list. No heading (the tab says it) and nothing below a scroll.
 */
@Composable
internal fun AppsLeaf(
    apps: List<AppInfo>,
    total: Int,
    timedOut: Boolean,
    onLaunch: (AppInfo) -> Unit,
    onAll: () -> Unit,
    onRetry: () -> Unit,
    onSwitcher: () -> Unit,
    type: AtlasType,
    m: AtlasMetrics,
) {
    if (total == 0) {
        // No apps yet (or none at all): say which, and keep the way to the other styles open.
        Column(Modifier.fillMaxSize()) {
            if (timedOut) {
                CenterNote(stringResource(R.string.style_atlas_apps_none), type, m, Modifier.weight(1f), action = stringResource(R.string.style_atlas_retry), onClick = onRetry)
            } else {
                CenterNote(stringResource(R.string.style_atlas_apps_loading), type, m, Modifier.weight(1f))
            }
            Hairline(Modifier.padding(horizontal = m.d(LEAF_PAD)))
            Box(Modifier.fillMaxWidth().height(m.touch).clickable(onClick = onSwitcher), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.style_atlas_apps_switcher), style = type.body, color = LauncherColors.Chalk, maxLines = 1)
            }
        }
        return
    }
    // One size for the four names, the largest at which all of them fit (never under the floor):
    // a large system font makes the names larger only while that costs none of them its letters.
    val door = stringResource(R.string.style_atlas_apps_all, total)
    val measurer = rememberTextMeasurer(cacheSize = FREQUENT_APPS + 1)
    val room = with(LocalDensity.current) { m.d(CELL_ROOM).toPx() }
    val nameSize = remember(apps, door, type.cell, room, m) {
        (apps.map { it.label } + door).minOf {
            fitLine(measurer, AnnotatedString(it), type.cell, LauncherType.WIDTH_CONDENSED, room, m.fixed(TEXT_FLOOR).value, narrowFirst = false).size
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = m.d(GRID_PAD), vertical = m.d(6f))) {
        val cells: List<AppInfo?> = apps + listOf<AppInfo?>(null)
        cells.chunked(GRID_COLUMNS).forEach { pair ->
            Row(Modifier.weight(1f).fillMaxWidth()) {
                pair.forEach { app ->
                    if (app != null) AppCell(app, nameSize, type, m) { onLaunch(app) } else DoorCell(door, nameSize, type, m, onAll)
                }
                repeat(GRID_COLUMNS - pair.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        // The door keeps its place in the second row even when there are fewer apps than cells.
        repeat((FREQUENT_APPS + 1) / GRID_COLUMNS - (cells.size + GRID_COLUMNS - 1) / GRID_COLUMNS) { Spacer(Modifier.weight(1f)) }
    }
}

private fun Modifier.cell(m: AtlasMetrics, onClick: () -> Unit): Modifier =
    fillMaxHeight().clip(RoundedCornerShape(m.d(22f))).clickable(onClick = onClick).padding(horizontal = m.d(CELL_PAD))

private const val GRID_PAD = 8f
private const val CELL_PAD = 3f
/** Width a name has in its cell, in design px. */
private const val CELL_ROOM = (AtlasGeometry.LEAF_WIDTH - 2f * GRID_PAD) / GRID_COLUMNS - 2f * CELL_PAD

/** The line box of a cell's name: the style's own, whatever size the name was fitted to. */
private fun cellLine(type: AtlasType) = (type.cell.fontSize.value * type.cell.lineHeight.value).sp

@Composable
private fun RowScope.AppCell(app: AppInfo, nameSize: Float, type: AtlasType, m: AtlasMetrics, onClick: () -> Unit) {
    Column(Modifier.weight(1f).cell(m, onClick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        AppIcon(app, m.d(GRID_ICON), type)
        Spacer(Modifier.height(m.d(4f)))
        Text(app.label, style = type.cell, fontSize = nameSize.sp, lineHeight = cellLine(type), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** The door to the full list: a grid of dots where an icon would be, and how many apps there are. */
@Composable
private fun RowScope.DoorCell(label: String, nameSize: Float, type: AtlasType, m: AtlasMetrics, onClick: () -> Unit) {
    Column(Modifier.weight(1f).cell(m, onClick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Canvas(Modifier.size(m.d(GRID_ICON))) {
            drawCircle(AtlasColors.Selected)
            val pitch = size.minDimension * 0.19f
            val r = size.minDimension * 0.052f
            for (row in -1..1) for (column in -1..1) {
                drawCircle(LauncherColors.Chalk, r, Offset(center.x + column * pitch, center.y + row * pitch))
            }
        }
        Spacer(Modifier.height(m.d(4f)))
        FitWidth { Text(label, style = type.cell, fontSize = nameSize.sp, lineHeight = cellLine(type), color = AtlasColors.Muted, maxLines = 1, softWrap = false) }
    }
}

private const val GRID_ICON = 52f

/**
 * The app's icon, cut to a circle. Until it loads, or when the app has none, a disc tinted by the
 * package name with the first two letters of the label: "Aj" and "Al" are told apart, "A" and "A" were not.
 */
@Composable
internal fun AppIcon(app: AppInfo, size: Dp, type: AtlasType) {
    val icon = rememberAppIcon(app, size)
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = Modifier.size(size).clip(CircleShape))
    } else {
        val tint = remember(app.packageName) { Color.hsv(monogramHue(app.packageName), 0.5f, 0.42f) }
        val letters = remember(app.label) { appMonogram(app.label) }
        Box(Modifier.size(size).background(tint, CircleShape), contentAlignment = Alignment.Center) {
            val fontSize = with(LocalDensity.current) { (size * 0.42f).toSp() }
            Text(letters, style = type.app, fontSize = fontSize, lineHeight = fontSize * LINE_BOX, color = LauncherColors.Chalk, maxLines = 1, softWrap = false)
        }
    }
}

// ---------------------------------------------------------------- Claude

/** The developer leaf: the Claude Code session, then the links and the root lock, one per row. */
@Composable
internal fun ClaudeLeaf(session: ClaudeSession?, tech: TechLines, type: AtlasType, m: AtlasMetrics) {
    FitHeight(Modifier.fillMaxSize().padding(horizontal = m.d(LEAF_PAD), vertical = m.d(8f))) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(if (session != null) AtlasColors.Lavender else null, m)
                Text(
                    session?.title ?: stringResource(R.string.style_atlas_claude_none),
                    style = type.app, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (session != null) LauncherColors.Chalk else AtlasColors.Muted,
                )
            }
            FitWidth {
                Text(session?.status ?: stringResource(R.string.style_atlas_claude_none_sub), style = type.small, maxLines = 1, softWrap = false)
            }
            Hairline(Modifier.padding(top = m.d(8f), bottom = m.d(4f)))
            val lines = listOf(
                TechLine(
                    stringResource(R.string.style_atlas_tech_vpn),
                    tech.tailscale ?: stringResource(R.string.style_atlas_tech_vpn_down),
                    if (tech.tailscale != null) TechTone.OK else TechTone.UNKNOWN,
                ),
                TechLine(
                    stringResource(R.string.style_atlas_tech_wifi),
                    tech.wifi ?: stringResource(R.string.style_atlas_tech_wifi_down),
                    if (tech.wifi != null) TechTone.OK else TechTone.UNKNOWN,
                ),
                TechLine(
                    stringResource(R.string.style_atlas_tech_root),
                    stringResource(
                        when (tech.root) {
                            TechTone.OK -> R.string.style_atlas_tech_root_locked
                            TechTone.WARNING -> R.string.style_atlas_tech_root_open
                            TechTone.UNKNOWN -> R.string.style_atlas_tech_root_unknown
                        },
                    ),
                    tech.root,
                ),
            )
            // One size for the three names: when an address has no room left even at the floor
            // (a large system font), the names give way, all of them, before its figures do.
            val measurer = rememberTextMeasurer(cacheSize = 4)
            val room = with(LocalDensity.current) { m.d(LEAF_ROOM).toPx() }
            val gap = with(LocalDensity.current) { m.d(TECH_GAP).toPx() }
            val mark = with(LocalDensity.current) { m.s(WARNING_MARK + WARNING_GAP).toPx() }
            val least = m.fixed(TEXT_FLOOR).value
            val keySize = remember(lines, type, room, m) {
                lines.minOf { line ->
                    val full = type.small.fontSize.value
                    val rest = room - gap - if (line.tone == TechTone.WARNING) mark else 0f
                    val fit = fitLine(measurer, AnnotatedString(line.value), type.tech, TECH_AXIS, rest - measurer.lineWidth(AnnotatedString(line.key), type.small, full), least, narrowFirst = true)
                    val value = measurer.lineWidth(AnnotatedString(line.value), type.tech, fit.size, fit.family)
                    // No narrower cut for the name: its size alone gives way.
                    fitLine(measurer, AnnotatedString(line.key), type.small, LauncherType.WIDTH_CONDENSED, rest - value, least, narrowFirst = false).size
                }
            }
            lines.forEach { line ->
                val rest = room - gap - (if (line.tone == TechTone.WARNING) mark else 0f) - measurer.lineWidth(AnnotatedString(line.key), type.small, keySize)
                val fit = remember(line, type, rest, m) {
                    fitLine(measurer, AnnotatedString(line.value), type.tech, TECH_AXIS, rest, least, narrowFirst = true)
                }
                TechRow(line, keySize, fit, type, m)
            }
        }
    }
}

/** A row of the developer leaf: the name of a link or lock, its state in words, and how that state is doing. */
private data class TechLine(val key: String, val value: String, val tone: TechTone)

/** A filled dot for a live state; a hollow one when there is nothing to report. */
@Composable
private fun Dot(color: Color?, m: AtlasMetrics) {
    Canvas(Modifier.padding(end = m.d(9f)).size(m.d(10f))) {
        val w = size.minDimension * 0.19f
        if (color != null) drawCircle(color) else drawCircle(AtlasColors.Muted, size.minDimension / 2f - w / 2f, style = Stroke(w))
    }
}

/**
 * A link or lock: its name, and its state on the right. A warning is said twice, by colour and by its mark.
 * The row is as tall at every font scale (its text has the room), so three of them never push the session off the leaf.
 * A long state (an address) comes fitted in [fit]: a narrower cut, then a smaller size down to the floor;
 * only past that is it squeezed. The line boxes are the styles' own, so the baselines stay where they were.
 */
@Composable
private fun TechRow(line: TechLine, keySize: Float, fit: LineFit, type: AtlasType, m: AtlasMetrics) {
    Row(Modifier.fillMaxWidth().height(m.d(TECH_ROW)), verticalAlignment = Alignment.CenterVertically) {
        Text(
            line.key, style = type.small, fontSize = keySize.sp,
            lineHeight = (type.small.fontSize.value * type.small.lineHeight.value).sp, maxLines = 1, softWrap = false,
        )
        Box(Modifier.weight(1f).padding(start = m.d(TECH_GAP)), contentAlignment = Alignment.CenterEnd) {
            FitWidth {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val color = when (line.tone) {
                        TechTone.OK -> LauncherColors.Teal
                        TechTone.WARNING -> LauncherColors.Vermilion
                        TechTone.UNKNOWN -> AtlasColors.Muted
                    }
                    if (line.tone == TechTone.WARNING) {
                        Canvas(Modifier.padding(end = m.s(WARNING_GAP)).size(m.s(WARNING_MARK))) {
                            scale(size.width / 16f, pivot = Offset.Zero) {
                                drawPath(AtlasIcons.warning, color, style = Stroke(1.6f, join = StrokeJoin.Round))
                                drawLine(color, Offset(8f, 6.4f), Offset(8f, 9.8f), 1.6f, StrokeCap.Round)
                                drawCircle(color, 0.9f, Offset(8f, 12f))
                            }
                        }
                    }
                    Text(
                        line.value,
                        style = if (fit.family != null) type.tech.copy(fontFamily = fit.family) else type.tech,
                        color = color,
                        fontSize = fit.size.sp,
                        lineHeight = (type.tech.fontSize.value * type.tech.lineHeight.value).sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/** Design px between a row's name and its state. */
private const val TECH_GAP = 8f
private const val WARNING_MARK = 19f
private const val WARNING_GAP = 6f
private const val TECH_ROW = 40f
