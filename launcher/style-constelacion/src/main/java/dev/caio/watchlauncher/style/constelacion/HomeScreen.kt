package dev.caio.watchlauncher.style.constelacion

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.wear.compose.material3.Text
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.RoundScreen
import kotlin.math.max

// Everything below is in mockup units (the 360 x 360 drawing) unless it says dp or px.

private const val RING_RADIUS = 170f
private const val EVENT_RADIUS = 150f
private val CENTER = Offset(180f, 180f)
private val RING_TOP_LEFT = Offset(180f - RING_RADIUS, 180f - RING_RADIUS)
private val RING_SIZE = Size(RING_RADIUS * 2f, RING_RADIUS * 2f)

private val Hairline = Stroke(width = 1f)
private val DayStroke = Stroke(width = 3f, cap = StrokeCap.Round)
private val SunOutline = Stroke(width = 1.5f)

private val AmberHalo = LauncherColors.Amber.copy(alpha = 0.18f)
private val AmberGlow = LauncherColors.Amber.copy(alpha = 0.2f)
private val BackStar = SkyColors.Soft.copy(alpha = 0.4f)
private val EventLine = SkyColors.Soft.copy(alpha = 0.38f)
private val FaintStar = LauncherColors.Chalk.copy(alpha = 0.45f)

// The nine background stars of the mockup: x, y, radius.
private val BACK_STARS = floatArrayOf(
    62f, 128f, 1f, 84f, 236f, 1.2f, 296f, 92f, 1f,
    282f, 214f, 1f, 140f, 300f, 0.9f, 236f, 312f, 1.1f,
    50f, 190f, 0.9f, 150f, 44f, 0.9f, 306f, 198f, 0.8f,
)

// Baselines of the text rows, as in the mockup.
private const val KICKER_Y = 80f
private const val TIME_Y = 154f
private const val LIGHT_Y = 184f
private const val RULE_Y = 203f
private const val EVENT_Y = 232f
private const val DETAIL_Y = 253f
private const val STATS_Y = 292f
private const val NOON_Y = 34f
private const val MIDNIGHT_Y = 338f

/** Letter spacing of the kicker (.14em) on top of the mono advance. */
internal const val KICKER_ADVANCE = MONO_ADVANCE + 0.14f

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
    val ambient = state.ambient
    val openSky by rememberUpdatedState(onOpenSky)
    val openSkyLabel = stringResource(R.string.style_constelacion_a11y_open_sky)

    Box(
        Modifier
            .fillMaxSize()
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
            scale(m.px, m.px, pivot = Offset.Zero) { drawRing(ring, ambient) }
        }

        val f = m.type
        if (ring.showNoonLabel) {
            MonoRow(stringResource(R.string.style_constelacion_noon), NOON_Y, 40f, 13f, SkyColors.Dim, m)
        }
        if (ring.showMidnightLabel) {
            MonoRow(stringResource(R.string.style_constelacion_midnight), MIDNIGHT_Y, 40f, 13f, SkyColors.Dim, m)
        }

        MonoRow(text.kicker, KICKER_Y, rowWidth(KICKER_Y - 5f), 13f * f, SkyColors.Soft, m, letterSpacingEm = 0.14f)
        SerifRow(text.time, TIME_Y, rowWidth(TIME_Y - 40f), 86f * f, LauncherColors.Chalk, m, italic = false, letterSpacingEm = -0.012f)
        SerifRow(text.light.text, LIGHT_Y, rowWidth(LIGHT_Y - 6f), 21f * f, text.light.tone.color(), m)
        SerifRow(text.eventTitle.text, EVENT_Y, rowWidth(EVENT_Y - 7f), 24f * f, text.eventTitle.tone.color(), m)
        MonoRow(text.eventDetail.text, DETAIL_Y, rowWidth(DETAIL_Y - 4f), 13f * f, text.eventDetail.tone.color(), m)
        MonoRow(text.stats.text, STATS_Y, STATS_WIDTH, 13f * f, text.stats.tone.color(), m)

        if (text.asksPermission && !ambient) {
            // One target over the agenda and the day figures; never smaller than 48 dp.
            val height = maxDp(m.dp(STATS_Y + 8f - RULE_Y), 48.dp)
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = m.dp(RULE_Y))
                    .size(width = maxDp(m.dp(220f), 48.dp), height = height)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = stringResource(R.string.style_constelacion_a11y_allow),
                        role = Role.Button,
                        onClick = onAskPermission,
                    ),
            )
        }
    }
}

/** The stats row sits low, where the text disc is narrow; it may reach a little further out. */
private const val STATS_WIDTH = 204f

private fun maxDp(a: Dp, b: Dp): Dp = if (a > b) a else b

private fun DrawScope.drawRing(ring: DayRing, ambient: Boolean) {
    if (!ambient) {
        var i = 0
        while (i < BACK_STARS.size) {
            drawCircle(BackStar, BACK_STARS[i + 2], Offset(BACK_STARS[i], BACK_STARS[i + 1]))
            i += 3
        }
    }
    drawCircle(SkyColors.Rim, RING_RADIUS, CENTER, style = Hairline)

    // The light of the day. Compose arcs start at 3 o'clock, clock angles at 12.
    val sunrise = ring.sunriseAngle
    val sweep = ring.daySweep
    if (sunrise != null && sweep != null) {
        drawArc(
            color = LauncherColors.Amber,
            startAngle = sunrise - 90f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = RING_TOP_LEFT,
            size = RING_SIZE,
            style = if (ambient) Hairline else DayStroke,
        )
    }

    // Today's events, joined like a constellation.
    val events = ring.events
    for (e in 1 until events.size) {
        drawLine(
            EventLine,
            RoundScreen.polar(CENTER, EVENT_RADIUS, events[e - 1].angle),
            RoundScreen.polar(CENTER, EVENT_RADIUS, events[e].angle),
            strokeWidth = 0.8f,
        )
    }
    for (e in events.indices) {
        val at = RoundScreen.polar(CENTER, EVENT_RADIUS, events[e].angle)
        when (events[e].kind) {
            EventKind.NEXT -> {
                if (!ambient) drawCircle(AmberGlow, 9f, at)
                drawCircle(LauncherColors.Amber, 4f, at)
            }
            EventKind.TODAY -> drawCircle(LauncherColors.Chalk, 2.6f, at)
            EventKind.TOMORROW -> drawCircle(FaintStar, 2f, at)
        }
    }

    // Now. A full sun by day; a hollow one at night or when sunrise and sunset are unknown.
    val now = RoundScreen.polar(CENTER, RING_RADIUS, ring.nowAngle)
    if (ring.sunUp == true && !ambient) {
        drawCircle(AmberHalo, 11f, now)
        drawCircle(LauncherColors.Amber, 5.5f, now)
    } else {
        drawCircle(Color.Black, 5.5f, now)
        drawCircle(LauncherColors.Amber, 5.5f, now, style = SunOutline)
    }

    drawLine(SkyColors.Rim, Offset(160f, RULE_Y), Offset(200f, RULE_Y), strokeWidth = 1f)
}

/**
 * One centred line of monospaced text with its baseline at [baseline]. The size shrinks to fit
 * [width] (see [fitMonoSize]); below the minimum the line ends in an ellipsis.
 */
@Composable
internal fun BoxScope.MonoRow(
    text: String,
    baseline: Float,
    width: Float,
    size: Float,
    color: Color,
    m: Metrics,
    letterSpacingEm: Float = 0f,
) {
    val fitted = fitMonoSize(text.length, size, width, MONO_ADVANCE + letterSpacingEm)
    val style = remember(fitted, letterSpacingEm, m) {
        TextStyle(
            fontFamily = LauncherType.Mono,
            fontSize = m.sp(fitted),
            letterSpacing = if (letterSpacingEm == 0f) 0.em else letterSpacingEm.em,
        )
    }
    RowText(text, baseline, width, style, color, m)
}

/** One centred line of Cormorant with its baseline at [baseline]; too long a text ends in an ellipsis. */
@Composable
internal fun BoxScope.SerifRow(
    text: String,
    baseline: Float,
    width: Float,
    size: Float,
    color: Color,
    m: Metrics,
    italic: Boolean = true,
    letterSpacingEm: Float = 0f,
) {
    val style = remember(size, italic, letterSpacingEm, m) {
        TextStyle(
            fontFamily = LauncherType.Serif,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
            fontSize = m.sp(size),
            letterSpacing = if (letterSpacingEm == 0f) 0.em else letterSpacingEm.em,
        )
    }
    RowText(text, baseline, width, style, color, m)
}

@Composable
private fun BoxScope.RowText(text: String, baseline: Float, width: Float, style: TextStyle, color: Color, m: Metrics) {
    Text(
        text = text,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .paddingFromBaseline(top = m.dp(baseline))
            .widthIn(max = m.dp(max(width, 1f))),
        color = color,
        textAlign = TextAlign.Center,
        overflow = TextOverflow.Ellipsis,
        softWrap = false,
        maxLines = 1,
        style = style,
    )
}
