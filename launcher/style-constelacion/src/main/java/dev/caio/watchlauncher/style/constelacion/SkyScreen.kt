package dev.caio.watchlauncher.style.constelacion

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.RoundScreen
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sign

// Everything below is in mockup units (the 360 x 360 drawing) unless it says dp or px.

private val SCREEN_CENTER = Offset(SkyGeometry.CENTER, SkyGeometry.CENTER)
private val POLE = Offset(SkyGeometry.POLE_X, SkyGeometry.POLE_Y)
private const val MERIDIAN_TOP = 14f

private val Hairline = Stroke(width = 1f)
private val ReticleStroke = Stroke(width = 1.5f)
private val TurnStroke = Stroke(width = 2.5f, cap = StrokeCap.Round)
private val MeridianDash = PathEffect.dashPathEffect(floatArrayOf(2f, 5f))

private val Tick = SkyColors.Dim.copy(alpha = 0.5f)
private val BackStar = SkyColors.Soft.copy(alpha = 0.4f)
private val LineOff = SkyColors.Soft.copy(alpha = 0.38f)
private val LineOn = LauncherColors.Amber.copy(alpha = 0.75f)
private val Meridian = LauncherColors.Amber.copy(alpha = 0.55f)
private val Halo = LauncherColors.Chalk.copy(alpha = 0.13f)

/** The sky above the horizon: `M0 0 H360 V246 Q180 232 0 246 Z`. */
private val SkyClip = Path().apply {
    moveTo(0f, 0f)
    lineTo(360f, 0f)
    lineTo(360f, SkyGeometry.HORIZON_EDGE)
    quadraticTo(180f, SkyGeometry.HORIZON_EDGE - 2f * SkyGeometry.HORIZON_RISE, 0f, SkyGeometry.HORIZON_EDGE)
    close()
}
private val HorizonLine = Path().apply {
    moveTo(0f, SkyGeometry.HORIZON_EDGE)
    quadraticTo(180f, SkyGeometry.HORIZON_EDGE - 2f * SkyGeometry.HORIZON_RISE, 360f, SkyGeometry.HORIZON_EDGE)
}
/** The fixed amber mark the bezel turns the sky under. */
private val MeridianMark = Path().apply {
    moveTo(174f, 6f)
    lineTo(186f, 6f)
    lineTo(180f, 16f)
    close()
}

// Background stars of the mockup (x, y, radius), kept as polar coordinates so they turn with the sky.
private val BACK_STARS_XY = floatArrayOf(
    60f, 120f, 1f, 150f, 118f, 0.9f, 210f, 160f, 1f,
    300f, 140f, 1f, 170f, 220f, 0.9f, 212f, 52f, 0.9f,
    44f, 180f, 0.8f, 318f, 210f, 0.8f, 276f, 118f, 0.8f,
)
private val BACK_STAR_COUNT = BACK_STARS_XY.size / 3
private val BACK_STAR_RADIUS = FloatArray(BACK_STAR_COUNT) {
    hypot(BACK_STARS_XY[it * 3] - SkyGeometry.POLE_X, BACK_STARS_XY[it * 3 + 1] - SkyGeometry.POLE_Y)
}
private val BACK_STAR_ANGLE = FloatArray(BACK_STAR_COUNT) {
    Math.toDegrees(
        atan2(
            (BACK_STARS_XY[it * 3] - SkyGeometry.POLE_X).toDouble(),
            (SkyGeometry.POLE_Y - BACK_STARS_XY[it * 3 + 1]).toDouble(),
        ),
    ).toFloat()
}

// The three trails a turning sky leaves, as in the mockup: degrees behind and opacity.
private const val TRAIL_STEP = 6f
private val TRAIL_ALPHA = floatArrayOf(0.34f, 0.2f, 0.12f)

private const val TURN_MILLIS = 260
/** Horizontal drag that counts as one bezel click. */
private const val DRAG_PER_STEP = 34f
/** Downward drag that goes home. */
private const val DRAG_HOME = 56f

private const val KICKER_Y = 264f
private const val NAME_Y = 291f
private const val DATUM_Y = 312f

/**
 * The apps sky. Star [selected] sits on the meridian inside the reticle and is named under the
 * horizon; turning moves the whole sky one star per step.
 */
@Composable
internal fun SkyScreen(
    sky: Sky,
    selected: Int,
    state: LauncherState,
    words: Words,
    m: Metrics,
    onTurn: (Int) -> Unit,
    onSelect: (Int) -> Unit,
    onActivate: (Star) -> Unit,
    onHome: () -> Unit,
) {
    val star = sky.stars[selected]
    val info = remember(star, state, words) { starInfo(star, state, words) }

    // Labels are laid out once per app list, directly in mockup units (density 1), and drawn inside
    // the scaled canvas, so a frame of the turn allocates nothing.
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val labelSize = 13f * m.type
    val labels: List<TextLayoutResult> = remember(sky, labelSize) {
        val style = TextStyle(fontFamily = FontFamily.Default, fontSize = labelSize.sp)
        val unit = Density(1f, 1f)
        sky.stars.map { measurer.measure(skyLabel(it.label), style, softWrap = false, maxLines = 1, density = unit) }
    }
    val plan = remember(sky, selected, labels) {
        placeLabels(
            sky = sky,
            selected = selected,
            widths = FloatArray(labels.size) { labels[it].size.width.toFloat() },
            height = labels.firstOrNull()?.size?.height?.toFloat() ?: 0f,
        )
    }

    // The turn. It only animates after a step and stops on the star: nothing moves while idle.
    val rotation = remember { Animatable(sky.rotationFor(selected)) }
    val shown = remember { arrayOf(sky) }
    LaunchedEffect(sky, selected) {
        val target = sky.rotationFor(selected)
        if (shown[0] !== sky) {
            // The app list changed under us: no turn to show.
            shown[0] = sky
            rotation.snapTo(target)
        } else {
            rotation.animateTo(
                rotation.value + shortestTurn(rotation.value, target),
                tween(TURN_MILLIS, easing = FastOutSlowInEasing),
            )
            rotation.snapTo(target)   // same direction, back inside 0..360
        }
    }

    // Star positions of the last frame, reused by the hit test.
    val xs = remember(sky) { FloatArray(sky.stars.size) }
    val ys = remember(sky) { FloatArray(sky.stars.size) }
    val arrow = remember { Path() }

    val view = LocalView.current
    val current by rememberUpdatedState(selected)
    val currentSky by rememberUpdatedState(sky)
    val turn by rememberUpdatedState(onTurn)
    val select by rememberUpdatedState(onSelect)
    val activate by rememberUpdatedState(onActivate)
    val home by rememberUpdatedState(onHome)
    val openLabel = stringResource(R.string.style_constelacion_a11y_open)

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(m, sky) {
                // A star needs a 48 dp target: 24 dp of reach around its centre.
                val reach = 24f * density / m.px
                detectTapGestures { at ->
                    val x = at.x / m.px
                    val y = at.y / m.px
                    val s = currentSky
                    if (y >= SkyGeometry.horizonY(x)) {
                        s.stars.getOrNull(current)?.let { activate(it) }
                    } else {
                        val hit = nearestStar(xs, ys, s.stars.size, x, y, reach)
                        if (hit == current) s.stars.getOrNull(hit)?.let { activate(it) } else if (hit >= 0) select(hit)
                    }
                }
            }
            .pointerInput(m) {
                val perStep = DRAG_PER_STEP * m.px
                val toHome = DRAG_HOME * m.px
                var horizontal = true
                var decided = false
                var travelled = 0f
                detectDragGestures(
                    onDragStart = {
                        decided = false
                        travelled = 0f
                    },
                ) { change, drag ->
                    change.consume()
                    if (!decided) {
                        decided = true
                        horizontal = abs(drag.x) >= abs(drag.y)
                    }
                    if (horizontal) {
                        // Dragging right pushes the stars above the pole to the right: clockwise.
                        travelled += drag.x
                        while (abs(travelled) >= perStep) {
                            val step = sign(travelled).toInt()
                            travelled -= step * perStep
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            turn(step)
                        }
                    } else {
                        travelled += drag.y
                        if (travelled > toHome) {
                            travelled = Float.NEGATIVE_INFINITY   // once per gesture
                            home()
                        }
                    }
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = "${info.name}. ${info.datum.text}"
                onClick(label = openLabel) {
                    currentSky.stars.getOrNull(current)?.let { activate(it) }
                    true
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val turned = rotation.value
            val left = rotation.targetValue - turned
            scale(m.px, m.px, pivot = Offset.Zero) {
                drawSky(sky, selected, plan, labels, xs, ys, arrow, turned, left)
            }
        }

        val f = m.type
        MonoRow(info.kicker, KICKER_Y, 236f, 13f * f, SkyColors.Dim, m, letterSpacingEm = 0.14f)
        SerifRow(info.name, NAME_Y, 252f, 30f * f, LauncherColors.Chalk, m)
        MonoRow(info.datum.text, DATUM_Y, 222f, 13f * f, info.datum.tone.color(), m)
    }
}

/**
 * One frame of the sky, turned [turned] degrees with [left] degrees still to go (0 when at rest).
 * Writes the star positions into [xs]/[ys]. Allocation-free.
 */
private fun DrawScope.drawSky(
    sky: Sky,
    selected: Int,
    plan: LabelPlan,
    labels: List<TextLayoutResult>,
    xs: FloatArray,
    ys: FloatArray,
    arrow: Path,
    turned: Float,
    left: Float,
) {
    val stars = sky.stars
    val n = min(stars.size, xs.size)
    val moving = min(1f, abs(left) / sky.step)
    val direction = sign(left)
    val group = stars[selected].constellation

    // The bezel: 24 notches that turn with the sky.
    val shift = turned % 15f
    for (k in 0 until 24) {
        val a = k * 15f + shift
        drawLine(Tick, RoundScreen.polar(SCREEN_CENTER, 170.5f, a), RoundScreen.polar(SCREEN_CENTER, 177.5f, a), strokeWidth = 1.5f)
    }

    // While it turns: which way.
    if (moving > 0.05f) {
        val amber = LauncherColors.Amber.copy(alpha = moving)
        val from = if (direction > 0f) 20f else -55f
        drawArc(amber, from - 90f, 35f, false, Offset(8f, 8f), Size(344f, 344f), style = TurnStroke)
        val tip = RoundScreen.polar(SCREEN_CENTER, 172f, 59.5f * direction)
        val inner = RoundScreen.polar(SCREEN_CENTER, 166.5f, 55.5f * direction)
        val outer = RoundScreen.polar(SCREEN_CENTER, 177.5f, 55.5f * direction)
        arrow.rewind()
        arrow.moveTo(tip.x, tip.y)
        arrow.lineTo(inner.x, inner.y)
        arrow.lineTo(outer.x, outer.y)
        arrow.close()
        drawPath(arrow, amber)
    }

    clipPath(SkyClip) {
        drawCircle(SkyColors.Grid, 50f, POLE, style = Hairline)
        drawCircle(SkyColors.Grid, 92f, POLE, style = Hairline)
        drawCircle(SkyColors.Grid, 130f, POLE, style = Hairline)
        for (b in 0 until BACK_STAR_COUNT) {
            drawCircle(BackStar, BACK_STARS_XY[b * 3 + 2], RoundScreen.polar(POLE, BACK_STAR_RADIUS[b], BACK_STAR_ANGLE[b] + turned))
        }

        for (i in 0 until n) {
            xs[i] = SkyGeometry.starX(stars[i].radius, stars[i].angle + turned)
            ys[i] = SkyGeometry.starY(stars[i].radius, stars[i].angle + turned)
        }

        // Trails of the turn.
        if (moving > 0.05f) {
            for (t in TRAIL_ALPHA.indices) {
                val behind = turned - direction * (t + 1) * TRAIL_STEP * moving
                val chalk = LauncherColors.Chalk.copy(alpha = TRAIL_ALPHA[t] * moving)
                for (i in 0 until n) {
                    drawCircle(chalk, stars[i].size, RoundScreen.polar(POLE, stars[i].radius, stars[i].angle + behind))
                }
            }
        }

        // Constellations: neighbours of one group joined by a line, amber for the selected one.
        for (i in 1 until n) {
            if (stars[i].constellation != stars[i - 1].constellation) continue
            val on = stars[i].constellation == group
            drawLine(
                if (on) LineOn else LineOff,
                Offset(xs[i - 1], ys[i - 1]),
                Offset(xs[i], ys[i]),
                strokeWidth = if (on) 1f else 0.8f,
            )
        }

        // Meridian and pole.
        drawLine(Meridian, POLE, Offset(SkyGeometry.POLE_X, MERIDIAN_TOP), strokeWidth = 1f, pathEffect = MeridianDash)
        drawLine(SkyColors.Dim, Offset(176f, SkyGeometry.POLE_Y), Offset(184f, SkyGeometry.POLE_Y), strokeWidth = 1f)
        drawLine(SkyColors.Dim, Offset(SkyGeometry.POLE_X, 136f), Offset(SkyGeometry.POLE_X, 144f), strokeWidth = 1f)

        for (i in 0 until n) {
            val at = Offset(xs[i], ys[i])
            if (stars[i].brightness > 0.3f || i == selected) drawCircle(Halo, stars[i].size * 2.4f, at)
            drawCircle(LauncherColors.Chalk, stars[i].size, at)
        }
        // The reticle waits on the meridian, where the selected star comes to rest.
        drawCircle(
            LauncherColors.Amber,
            Sky.RETICLE_RADIUS,
            Offset(SkyGeometry.POLE_X, SkyGeometry.POLE_Y - stars[selected].radius),
            style = ReticleStroke,
        )

        // Names follow their stars and settle with them.
        val settle = 1f - 0.85f * moving
        for (i in 0 until min(n, labels.size)) {
            val dx = plan.dx[i]
            if (dx.isNaN()) continue
            drawText(
                textLayoutResult = labels[i],
                color = if (stars[i].constellation == group) LauncherColors.Chalk else SkyColors.Dim,
                topLeft = Offset(xs[i] + dx, ys[i] + plan.dy[i]),
                alpha = settle,
            )
        }
    }

    drawPath(HorizonLine, SkyColors.Rim, style = Hairline)
    drawPath(MeridianMark, LauncherColors.Amber)
}
