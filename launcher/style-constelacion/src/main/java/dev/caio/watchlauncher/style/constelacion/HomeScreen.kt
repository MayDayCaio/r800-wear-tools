package dev.caio.watchlauncher.style.constelacion

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.RoundScreen
import kotlin.math.hypot
import kotlin.math.roundToInt

// Everything below is in mockup units (the 360 x 360 drawing) unless it says dp or px.

private val CENTER = Offset(HomeLayout.CENTER, HomeLayout.CENTER)

private val Hairline = Stroke(width = 1f)
private val Outline = Stroke(width = 1.5f)
/** Daylight still to come: the loudest stroke of the ring, because it is what the lead talks about. */
private val LightLeft = Stroke(width = 4f, cap = StrokeCap.Round)
private val LightGone = Stroke(width = 2f)
private val OngoingEvent = Stroke(width = 3f, cap = StrokeCap.Round)

private val AmberHalo = LauncherColors.Amber.copy(alpha = 0.18f)
private val AmberGone = LauncherColors.Amber.copy(alpha = 0.3f)
/** The day arc while it tells nothing current: at night and in ambient. */
private val AmberAsleep = LauncherColors.Amber.copy(alpha = 0.35f)
private val AmberDim = LauncherColors.Amber.copy(alpha = 0.7f)
private val BackStar = SkyColors.Soft.copy(alpha = 0.3f)
private val EventLine = LauncherColors.Chalk.copy(alpha = 0.25f)
private val FaintStar = LauncherColors.Chalk.copy(alpha = 0.45f)

// Sizes of the ring's marks.
private const val SUN = 6f
private const val SUN_HALO = 12f
private const val NEXT_STAR = 4f
private const val NEXT_RETICLE = 9f
private const val OTHER_STAR = 2f
private const val RULE_HALF = 12f

/**
 * A few specks of sky beside the clock: x, y, radius. They stay inside the text circle, off every
 * row of text and off the lane of the event stars, where a dot means an appointment.
 */
private val BACK_STARS = floatArrayOf(
    60f, 128f, 1f, 298f, 124f, 0.9f, 66f, 202f, 0.9f, 296f, 206f, 1f,
)

/** The side of the smallest thing that can be tapped: 64 physical pixels on the 360 px screen. */
internal const val MIN_TOUCH = 64f

// The two things the home screen can ask for, as bands across the whole screen (top and height).
// Each is 90 px tall, the 48 dp of a comfortable target: a quarter of this screen.
private const val ASK_CALENDAR_TOP = 192f
private const val ASK_STEPS_TOP = 262f
private const val ASK_HEIGHT = 90f

/** The day at a glance: the 24 h ring with the light and today's events, and the day's text inside it. */
@Composable
internal fun HomeScreen(
    state: LauncherState,
    words: Words,
    m: Metrics,
    onOpenSky: () -> Unit,
    onAskPermission: () -> Unit,
) {
    val text = remember(state, words) { homeText(state, words) }
    val ring = remember(state.now, state.daylight, state.events) { dayRing(state) }
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val rows = remember(text, m) { layoutHome(text, m.type, measurer.widthOf()) }
    val ambient = state.ambient
    val openSky by rememberUpdatedState(onOpenSky)
    val openSkyLabel = stringResource(R.string.style_constelacion_a11y_open_sky)
    // In ambient the whole picture walks a few pixels every minute.
    val shift = if (ambient) burnInShift(state.now.hour * 60 + state.now.minute) else NO_SHIFT

    Box(
        Modifier
            .fillMaxSize()
            .offset { IntOffset((shift.first * m.px).roundToInt(), (shift.second * m.px).roundToInt()) }
            .pointerInput(Unit) { detectTapGestures(onTap = { openSky() }) }
            .pointerInput(m) {
                // Any swipe opens the sky, once per gesture.
                val threshold = 28f * m.px
                var travelled = Offset.Zero
                var fired = false
                detectDragGestures(
                    onDragStart = {
                        travelled = Offset.Zero
                        fired = false
                    },
                ) { change, drag ->
                    change.consume()
                    travelled += drag
                    if (!fired && travelled.getDistance() > threshold) {
                        fired = true
                        openSky()
                    }
                }
            }
            .semantics(mergeDescendants = true) {
                onClick(label = openSkyLabel) {
                    openSky()
                    true
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            scale(m.px, m.px, pivot = Offset.Zero) { drawRing(ring, ambient, rows.ruleY) }
        }

        if (rows.showLabels) {
            val label = faceStyle(Face.LABEL, m.sp(HomeLayout.LABEL_SIZE))
            if (ring.showNoonLabel) RowText(stringResource(R.string.style_constelacion_noon), HomeLayout.NOON_Y, label, SkyColors.Dim, m)
            if (ring.showMidnightLabel) RowText(stringResource(R.string.style_constelacion_midnight), HomeLayout.MIDNIGHT_Y, label, SkyColors.Dim, m)
        }

        RowText(
            remember(text.kicker) { tracked(text.kicker, KICKER_TRACKING) }, rows.kickerY,
            faceStyle(Face.KICKER, m.sp(rows.kickerSize)),
            if (ambient) SkyColors.Dim else SkyColors.Soft, m,
        )
        RowText(
            remember(text.time) { clockString(text.time) }, rows.timeY,
            // Light in ambient: the largest thing on a screen that stays lit should light the fewest pixels.
            faceStyle(if (ambient) Face.CLOCK_AMBIENT else Face.CLOCK, m.sp(rows.timeSize), letterSpacingEm = CLOCK_TRACKING),
            if (ambient) SkyColors.Soft else LauncherColors.Chalk, m,
        )
        RowText(
            text.light.text, rows.lightY,
            // The accent voice: what was an italic is told apart by its weight and its amber.
            faceStyle(rows.lightFace, m.sp(rows.lightSize)),
            text.light.tone.color(ambient), m,
        )
        val title = faceStyle(rows.titleFace, m.sp(rows.titleSize))
        rows.titleLines.forEachIndexed { line, string ->
            RowText(string, rows.titleY + line * rows.titleSize, title, text.eventTitle.tone.color(ambient), m)
        }
        RowText(
            rows.detail, rows.detailY,
            faceStyle(rows.detailFace, m.sp(rows.detailSize)),
            text.detailTone.color(ambient), m,
        )
        rows.stats?.let { stats ->
            RowText(
                remember(stats) { statsString(stats) }, rows.statsY,
                faceStyle(rows.statsFace, m.sp(rows.statsSize)),
                SkyColors.Soft, m,
            )
        }

        // What is missing for lack of a permission is asked for where it would be shown, on a band
        // across the whole screen: nobody aims at a word on a watch. Everything else opens the sky.
        if (text.asksCalendar) AskBand(ASK_CALENDAR_TOP, ASK_HEIGHT, stringResource(R.string.style_constelacion_calendar_no_permission), m, onAskPermission)
        if (text.asksSteps) AskBand(ASK_STEPS_TOP, ASK_HEIGHT, stringResource(R.string.style_constelacion_a11y_steps_no_permission), m, onAskPermission)
    }
}

private val NO_SHIFT = Pair(0, 0)

/** A band that asks for a permission. It shows nothing itself, so [name] is what a screen reader calls it. */
@Composable
private fun BoxScope.AskBand(top: Float, height: Float, name: String, m: Metrics, onAsk: () -> Unit) {
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .offset(y = m.dp(top))
            .fillMaxWidth()
            .height(m.dp(maxOf(MIN_TOUCH, height)))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = stringResource(R.string.style_constelacion_a11y_allow),
                role = Role.Button,
                onClick = onAsk,
            )
            .semantics { contentDescription = name },
    )
}

/** Tracking of the clock, in em. */
private const val CLOCK_TRACKING = -0.01f
/** How far the colon is raised, in em: it is drawn for lower case and the figures are taller. */
private const val COLON_RISE = 0.085f

/** The clock with its colon raised to the middle of the figures. */
private fun clockString(time: String): AnnotatedString = buildAnnotatedString {
    val colon = time.indexOf(':')
    if (colon <= 0) {
        append(time)
        return@buildAnnotatedString
    }
    append(time, 0, colon)
    withStyle(SpanStyle(baselineShift = BaselineShift(COLON_RISE))) { append(':') }
    append(time, colon + 1, time.length)
}

/** [text] letter-spaced by [em], except after its last character: trailing space would push a centred line off centre. */
internal fun tracked(text: String, em: Float, color: Color = Color.Unspecified): AnnotatedString = buildAnnotatedString {
    if (text.isEmpty()) return@buildAnnotatedString
    withStyle(SpanStyle(color = color, letterSpacing = em.em)) { append(text, 0, text.length - 1) }
    withStyle(SpanStyle(color = color)) { append(text[text.length - 1]) }
}

/** The day figures, with the action that may follow them in amber. */
private fun statsString(stats: StatsRow): AnnotatedString = buildAnnotatedString {
    append(stats.figures)
    stats.action?.let { action ->
        if (stats.figures.isNotEmpty()) append(STATS_SEPARATOR)
        withStyle(SpanStyle(color = LauncherColors.Amber)) { append(action) }
    }
}

private fun DrawScope.drawRing(ring: DayRing, ambient: Boolean, ruleY: Float?) {
    if (!ambient) {
        var i = 0
        while (i < BACK_STARS.size) {
            drawCircle(BackStar, BACK_STARS[i + 2], Offset(BACK_STARS[i], BACK_STARS[i + 1]))
            i += 3
        }
        ruleY?.let {
            drawLine(SkyColors.Rule, Offset(HomeLayout.CENTER - RULE_HALF, it), Offset(HomeLayout.CENTER + RULE_HALF, it), strokeWidth = 1.5f)
        }
    }
    // In ambient the ring is a little smaller: the picture shifts every minute and must stay on the screen.
    val k = if (ambient) HomeLayout.AMBIENT_RING_SCALE else 1f
    val rim = HomeLayout.RING_RADIUS * k
    val lane = HomeLayout.EVENT_RADIUS * k
    if (!ambient) drawCircle(SkyColors.Rim, rim, CENTER, style = Hairline)

    // The light of the day. Compose arcs start at 3 o'clock, clock angles at 12.
    val sunrise = ring.sunriseAngle
    val sweep = ring.daySweep
    if (sunrise != null && sweep != null) {
        val topLeft = Offset(HomeLayout.CENTER - rim, HomeLayout.CENTER - rim)
        val size = Size(rim * 2f, rim * 2f)
        val elapsed = ring.elapsedSweep
        if (elapsed != null && !ambient) {
            // What is gone is faint and what is left is bright, so the stub of bright arc IS the remaining light.
            drawArc(AmberGone, sunrise - 90f, elapsed, false, topLeft, size, style = LightGone)
            drawArc(LauncherColors.Amber, sunrise + elapsed - 90f, sweep - elapsed, false, topLeft, size, style = LightLeft)
        } else {
            // At night and in ambient the arc tells nothing current: a thin trace of where the day is.
            drawArc(AmberAsleep, sunrise - 90f, sweep, false, topLeft, size, style = Outline)
        }
    }

    // The events of the next 24 h are stars on their own lane. Only the sun is amber and filled.
    val events = ring.events
    if (!ambient) {
        for (e in events.indices) {
            val star = events[e]
            val at = RoundScreen.polar(CENTER, lane, star.angle)
            if (star.linked) {
                val from = RoundScreen.polar(CENTER, lane, events[e - 1].angle)
                // The line stops short of a star's dot and of the reticle of the next one.
                drawLink(from, at, if (events[e - 1].next) NEXT_RETICLE + 3f else 5f, if (star.next) NEXT_RETICLE + 3f else 5f)
            }
            if (star.sweep > 0f) {
                drawArc(
                    LauncherColors.Chalk, star.angle - 90f, star.sweep, false,
                    Offset(HomeLayout.CENTER - lane, HomeLayout.CENTER - lane), Size(lane * 2f, lane * 2f), style = OngoingEvent,
                )
            }
        }
    }
    for (star in events) {
        val at = RoundScreen.polar(CENTER, lane, star.angle)
        when {
            ambient -> if (star.next) drawCircle(SkyColors.Dim, NEXT_STAR, at, style = Outline)
            star.next -> {
                // The same reticle that holds the selected star of the apps sky.
                drawCircle(Color.Black, NEXT_RETICLE + 1.5f, at)
                drawCircle(LauncherColors.Amber, NEXT_RETICLE, at, style = Outline)
                if (star.tomorrow) drawCircle(LauncherColors.Chalk, NEXT_STAR - 0.75f, at, style = Outline) else drawCircle(LauncherColors.Chalk, NEXT_STAR, at)
            }
            star.tomorrow -> drawCircle(FaintStar, OTHER_STAR + 0.5f, at, style = Hairline)
            else -> drawCircle(FaintStar, OTHER_STAR, at)
        }
    }

    // Now. A full sun by day; a hollow one at night, in ambient, or when sunrise and sunset are unknown.
    val now = RoundScreen.polar(CENTER, rim, ring.nowAngle)
    if (ring.sunUp == true && !ambient) {
        drawCircle(AmberHalo, SUN_HALO, now)
        drawCircle(LauncherColors.Amber, SUN, now)
    } else {
        drawCircle(Color.Black, SUN + 0.75f, now)
        drawCircle(if (ambient) AmberDim else LauncherColors.Amber, SUN, now, style = Outline)
    }
}

/** A line from [from] to [to] that starts [startGap] after the first point and ends [endGap] before the second. */
private fun DrawScope.drawLink(from: Offset, to: Offset, startGap: Float, endGap: Float) {
    val length = hypot(to.x - from.x, to.y - from.y)
    if (length <= startGap + endGap) return
    val ux = (to.x - from.x) / length
    val uy = (to.y - from.y) / length
    drawLine(
        EventLine,
        Offset(from.x + ux * startGap, from.y + uy * startGap),
        Offset(to.x - ux * endGap, to.y - uy * endGap),
        strokeWidth = 1f,
    )
}

/**
 * A line of the style: Radio Canada in the cut [face] names, with tabular lining figures so a
 * clock or a figure never shifts when a digit changes.
 */
internal fun faceStyle(face: Face, size: TextUnit, letterSpacingEm: Float = 0f): TextStyle =
    TextStyle(
        fontFamily = LauncherType.sans(face.width),
        fontWeight = FontWeight(face.weight),
        fontSize = size,
        fontFeatureSettings = LauncherType.TABULAR_FIGURES,
        letterSpacing = if (letterSpacingEm == 0f) 0.em else letterSpacingEm.em,
    )

/**
 * Measures a string in a [Face] at a size, in mockup units (density 1). The kicker is measured
 * the way it is drawn: tracked.
 */
internal fun TextMeasurer.widthOf(): TextWidth = { string, face, size ->
    val text = if (face == Face.KICKER) tracked(string, KICKER_TRACKING) else AnnotatedString(string)
    measure(text, faceStyle(face, size.sp), softWrap = false, maxLines = 1, density = UNIT_DENSITY).size.width.toFloat()
}

private val UNIT_DENSITY = Density(1f, 1f)

/** One centred line with its baseline at [baseline]. What the line says was chosen to fit: nothing is shrunk or cut here. */
@Composable
internal fun BoxScope.RowText(text: String, baseline: Float, style: TextStyle, color: Color, m: Metrics, alpha: Float = 1f) {
    if (text.isEmpty()) return
    RowText(remember(text) { AnnotatedString(text) }, baseline, style, color, m, alpha)
}

@Composable
internal fun BoxScope.RowText(text: AnnotatedString, baseline: Float, style: TextStyle, color: Color, m: Metrics, alpha: Float = 1f) {
    if (text.isEmpty()) return
    Text(
        text = text,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .paddingFromBaseline(top = m.dp(baseline))
            .then(if (alpha < 1f) Modifier.alpha(alpha) else Modifier),
        color = color,
        textAlign = TextAlign.Center,
        overflow = TextOverflow.Visible,
        softWrap = false,
        maxLines = 1,
        style = style,
    )
}
