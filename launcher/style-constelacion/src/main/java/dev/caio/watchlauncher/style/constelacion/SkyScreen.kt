package dev.caio.watchlauncher.style.constelacion

import android.app.AlarmManager
import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.RoundScreen
import java.time.Instant
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

// Everything below is in mockup units (the 360 x 360 drawing) unless it says dp or px.

private val SCREEN_CENTER = Offset(SkyGeometry.CENTER, SkyGeometry.CENTER)
private val POLE = Offset(SkyGeometry.POLE_X, SkyGeometry.POLE_Y)
private const val MERIDIAN_TOP = 14f

private val Hairline = Stroke(width = 1f)
private val ReticleStroke = Stroke(width = 2f)
private val MeridianDash = PathEffect.dashPathEffect(floatArrayOf(2f, 5f))

private val Tick = SkyColors.Dim.copy(alpha = 0.5f)
private val BackStar = SkyColors.Soft.copy(alpha = 0.4f)
/** The constellations that are not the selected one: there, but out of the way. */
private val LineOff = SkyColors.Soft.copy(alpha = 0.2f)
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
private val MERIDIAN_MARK_CENTER = Offset(180f, 10f)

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

// The three trails a turning sky leaves: degrees behind and opacity.
private const val TRAIL_STEP = 6f
private val TRAIL_ALPHA = floatArrayOf(0.34f, 0.2f, 0.12f)

private const val TURN_MILLIS = 260
/** After the star is seated: its names fade in and it grows to fill the reticle. */
private const val SEAT_MILLIS = 150
private const val GROW_MILLIS = 120
/** Horizontal drag that counts as one bezel click. */
private const val DRAG_PER_STEP = 34f
/** Downward drag that goes home. */
private const val DRAG_HOME = 56f

/** How far from a star a tap still means that star, in units (pixels on the watch). */
private const val STAR_REACH = 45f

// The readout under the horizon: baselines and base sizes.
private const val KICKER_Y = 260f
private const val NAME_Y = 287f
private const val DATUM_Y = 310f
/** 11 sp: as large as the capitals and the accent of "DÍA" can be and still clear the horizon line. */
private const val KICKER_SIZE = 21f
/** Capitals this small need a little air between them. */
private const val SKY_KICKER_TRACKING = 0.04f
/** The datum has the room the name's descenders leave it: 11 sp, set semibold. */
private const val DATUM_SIZE = 21f
/** How far the name follows the font scale: its ascenders stop short of the kicker. */
private const val NAME_SCALE_MAX = 1.05f
/**
 * The name beside a star, and the box it is given in the sky.
 *
 * Which stars are named depends on the room each name takes, to the pixel. So that changing the
 * face never changes which stars are named, the box is the one the name always had: its measure in
 * the system face at [LABEL_BOX_SIZE]. The name is then set in the style's own face inside that box.
 */
private class StarLabel(val text: TextLayoutResult, val boxWidth: Float, val boxHeight: Float)

/** As large as a name can be set in the box its star leaves it: 8.5 sp, semibold. */
private const val LABEL_SIZE = 16f
/** A name wider than its box is set smaller to fit it, down to this size. */
private const val LABEL_MIN_SIZE = 15f
/** The size of the system face in which a name's box is measured (see [StarLabel]). */
private const val LABEL_BOX_SIZE = 15f
/** How far a name may be wider than its box: the measures are whole pixels. */
private const val LABEL_BOX_SLACK = 1f
/** The readout circle is 234 wide where the name's descenders end. */
private const val NAME_WIDTH = 232f
/** The radius text keeps to under the horizon: 6 px inside the notches of the bezel ring. */
private const val READOUT_RADIUS = 164f
/** While the sky turns, the name is the one the turn is heading for: said, but not yet confirmed. */
private const val TRAVEL_ALPHA = 0.6f

/** Between the cross of the pole and the first ring of the grid. */
private const val EMPTY_SKY_Y = 174f
private const val EMPTY_SKY_SIZE = 22.5f

/** What the draw phase remembers between frames of a turn. Plain fields: nothing here is observed. */
private class TurnMemory {
    var sky: Sky? = null
    var selected = -1
    /** Where the reticle was, and how far the sky had to turn, when the selection last changed. */
    var fromRadius = Float.NaN
    var total = 0f
    /** Where the reticle was last drawn. */
    var shownRadius = Float.NaN
}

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
    val context = LocalContext.current
    // The alarm is the one datum the launcher state does not carry; it is only read for the star that tells it.
    val isAlarm = remember(star) { star.app?.let { roleOf(it) == AppRole.ALARM } == true }
    val nextAlarm = remember(isAlarm, state.now) { if (isAlarm) nextAlarmClock(context, state) else null }
    val info = remember(star, state, words, nextAlarm) { starInfo(star, state, words, nextAlarm) }
    val f = m.type

    val measurer = rememberTextMeasurer(cacheSize = 0)
    val unit = remember { Density(1f, 1f) }
    val width = remember(measurer) { measurer.widthOf() }
    // A name too long for the row takes the narrow cut before it is set smaller or cut.
    val nameFace = remember(info.name, f) {
        if (width(info.name.trim(), Face.TITLE, NAME_SIZE * min(f, NAME_SCALE_MAX)) <= NAME_WIDTH) Face.TITLE else Face.TITLE_NARROW
    }
    val name = remember(info.name, f) {
        fitName(info.name, NAME_WIDTH, base = NAME_SIZE * min(f, NAME_SCALE_MAX)) { string, size -> width(string, nameFace, size) }
    }

    // Labels are laid out once per app list, directly in mockup units (density 1), and drawn inside
    // the scaled canvas, so a frame of the turn allocates nothing.
    val labels: List<StarLabel> = remember(sky) {
        val box = TextStyle(fontFamily = FontFamily.Default, fontSize = LABEL_BOX_SIZE.sp)
        sky.stars.map { star ->
            val label = skyLabel(star.label)
            fun measure(style: TextStyle) = measurer.measure(label, style, softWrap = false, maxLines = 1, density = unit)
            val room = measure(box).size
            var text = measure(faceStyle(Face.STAR_NAME, LABEL_SIZE.sp))
            if (text.size.width > room.width + LABEL_BOX_SLACK) {
                val size = max(LABEL_MIN_SIZE, LABEL_SIZE * (room.width + LABEL_BOX_SLACK) / text.size.width)
                text = measure(faceStyle(Face.STAR_NAME, size.sp))
            }
            StarLabel(text, room.width.toFloat(), room.height.toFloat())
        }
    }
    val plan = remember(sky, selected, labels) {
        placeLabels(
            sky = sky,
            selected = selected,
            widths = FloatArray(labels.size) { labels[it].boxWidth },
            height = labels.firstOrNull()?.boxHeight ?: 0f,
        )
    }

    // The turn. It only animates after a step and stops on the star: nothing moves while idle.
    val rotation = remember { Animatable(sky.rotationFor(selected)) }
    val seat = remember { Animatable(1f) }
    val memory = remember { TurnMemory() }
    if (memory.sky !== sky || memory.selected != selected) {
        // The selection changed in this very composition: note where the turn starts from, so the
        // first frame drawn already knows it is travelling.
        val sameSky = memory.sky === sky
        memory.fromRadius = if (sameSky && !memory.shownRadius.isNaN()) memory.shownRadius else star.radius
        memory.total = if (sameSky) abs(shortestTurn(Snapshot.withoutReadObservation { rotation.value }, sky.rotationFor(selected))) else 0f
        memory.sky = sky
        memory.selected = selected
    }
    LaunchedEffect(sky, selected) {
        val target = sky.rotationFor(selected)
        val delta = shortestTurn(rotation.value, target)
        if (memory.total == 0f || abs(delta) < 0.01f) {
            // A new app list, or nothing to turn: no travel to show.
            rotation.snapTo(target)
            seat.snapTo(1f)
        } else {
            seat.snapTo(0f)
            rotation.animateTo(rotation.value + delta, tween(TURN_MILLIS, easing = FastOutSlowInEasing))
            rotation.snapTo(target)   // same direction, back inside 0..360
            seat.animateTo(1f, tween(SEAT_MILLIS, easing = LinearEasing))
        }
    }
    // True from the composition that changes the selection until the star is on the meridian.
    val travelling by remember(sky, selected) {
        derivedStateOf { memory.total != 0f && abs(shortestTurn(rotation.value, sky.rotationFor(selected))) > 0.01f }
    }

    // Scratch for the star positions of the frame being drawn.
    val xs = remember(sky) { FloatArray(sky.stars.size) }
    val ys = remember(sky) { FloatArray(sky.stars.size) }

    val view = LocalView.current
    val current by rememberUpdatedState(selected)
    val currentSky by rememberUpdatedState(sky)
    val turn by rememberUpdatedState(onTurn)
    val select by rememberUpdatedState(onSelect)
    val activate by rememberUpdatedState(onActivate)
    val home by rememberUpdatedState(onHome)
    val openLabel = stringResource(R.string.style_constelacion_a11y_open)
    val nextLabel = stringResource(R.string.style_constelacion_a11y_next)
    val previousLabel = stringResource(R.string.style_constelacion_a11y_previous)

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(m, sky) {
                // A star is a 90 px target (the floor on this screen is 64): 45 px of reach around its centre.
                val reach = STAR_REACH
                detectTapGestures { at ->
                    val x = at.x / m.px
                    val y = at.y / m.px
                    val s = currentSky
                    val hit = if (y >= SkyGeometry.horizonY(x)) {
                        current
                    } else {
                        // Where the stars are right now, mid-turn included; not left to whatever was drawn last.
                        val turned = rotation.value
                        val n = s.stars.size
                        val tx = FloatArray(n) { SkyGeometry.starX(s.stars[it].radius, s.stars[it].angle + turned) }
                        val ty = FloatArray(n) { SkyGeometry.starY(s.stars[it].radius, s.stars[it].angle + turned) }
                        nearestStar(tx, ty, n, x, y, reach)
                    }
                    if (hit == current) {
                        s.stars.getOrNull(hit)?.let {
                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            activate(it)
                        }
                    } else if (hit >= 0) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        select(hit)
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
                // What the bezel and the drag do, for whoever uses neither.
                customActions = listOf(
                    CustomAccessibilityAction(nextLabel) {
                        turn(1)
                        true
                    },
                    CustomAccessibilityAction(previousLabel) {
                        turn(-1)
                        true
                    },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // With a new app list there is no turn to show: the sky is drawn where it will be.
            val turning = rotation.value
            val turned = if (memory.total == 0f) sky.rotationFor(selected) else turning
            val seated = seat.value
            scale(m.px, m.px, pivot = Offset.Zero) {
                drawSky(sky, selected, plan, labels, xs, ys, memory, turned, seated)
            }
        }

        // A sky with no apps says so instead of looking broken; its one star is the style switcher.
        if (sky.stars.size == 1) {
            RowText(words.emptySky, EMPTY_SKY_Y, faceStyle(Face.QUIET, m.sp(EMPTY_SKY_SIZE)), SkyColors.Dim, m)
        }

        // Under the horizon: which constellation and what time it is, the star's name, its live datum.
        // The three rows fill the room between the horizon and the edge at their base sizes, which
        // are already larger than the ones the font scale used to reach: only the name follows it.
        RowText(
            remember(info.group, info.clock) { kickerString(info.group, info.clock) }, KICKER_Y,
            faceStyle(Face.KICKER_BOLD, m.sp(KICKER_SIZE)), SkyColors.Dim, m,
        )
        RowText(
            name.text, NAME_Y,
            faceStyle(nameFace, m.sp(name.size)),
            LauncherColors.Chalk, m, alpha = if (travelling) TRAVEL_ALPHA else 1f,
        )
        // The datum belongs to the star in the reticle: while the sky travels there is none to tell.
        if (!travelling) {
            val datum = info.datum.text
            val datumRoom = HomeLayout.chord(DATUM_Y, READOUT_RADIUS)
            val datumFace = remember(datum) { if (width(datum, Face.DATA, DATUM_SIZE) <= datumRoom) Face.DATA else Face.DATA_NARROW }
            RowText(datum, DATUM_Y, faceStyle(datumFace, m.sp(DATUM_SIZE)), info.datum.tone.color(), m)
        }
    }
}

/** The next alarm any app has set on the watch, or null when there is none. */
private fun nextAlarmClock(context: Context, state: LauncherState): ZonedDateTime? {
    val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return null
    val trigger = manager.nextAlarmClock?.triggerTime ?: return null
    return Instant.ofEpochMilli(trigger).atZone(state.now.zone)
}

/**
 * "DÍA · 16:40": the constellation is a label, lightly tracked and dim; the time is a figure, set tight
 * and a step brighter.
 */
private fun kickerString(group: String, clock: String): AnnotatedString = buildAnnotatedString {
    append(tracked(group, SKY_KICKER_TRACKING, SkyColors.Dim))
    withStyle(SpanStyle(color = SkyColors.Dim)) { append(" · ") }
    withStyle(SpanStyle(color = SkyColors.Soft)) { append(clock) }
}

/**
 * One frame of the sky, turned [turned] degrees. [seated] goes from 0 to 1 once the selected star is
 * on the meridian. Writes the star positions into [xs]/[ys]. Allocation-free.
 */
private fun DrawScope.drawSky(
    sky: Sky,
    selected: Int,
    plan: LabelPlan,
    labels: List<StarLabel>,
    xs: FloatArray,
    ys: FloatArray,
    memory: TurnMemory,
    turned: Float,
    seated: Float,
) {
    val stars = sky.stars
    val n = min(stars.size, xs.size)
    // Measured against the selection itself, not the animation's target: right from the first frame.
    val left = if (memory.total == 0f) 0f else shortestTurn(turned, sky.rotationFor(selected))
    val moving = min(1f, abs(left) / sky.step)
    val direction = sign(left)
    val travelling = abs(left) > 0.01f
    val group = stars[selected].constellation

    // The bezel: 24 notches that turn with the sky.
    val shift = turned % 15f
    for (k in 0 until 24) {
        val a = k * 15f + shift
        drawLine(Tick, RoundScreen.polar(SCREEN_CENTER, 170.5f, a), RoundScreen.polar(SCREEN_CENTER, 177.5f, a), strokeWidth = 1.5f)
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

        // Trails of the turn: the stars say which way the sky goes, nothing else has to.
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
                strokeWidth = 1f,
            )
        }

        // Meridian and pole.
        drawLine(Meridian, POLE, Offset(SkyGeometry.POLE_X, MERIDIAN_TOP), strokeWidth = 1f, pathEffect = MeridianDash)
        drawLine(SkyColors.Dim, Offset(176f, SkyGeometry.POLE_Y), Offset(184f, SkyGeometry.POLE_Y), strokeWidth = 1f)
        drawLine(SkyColors.Dim, Offset(SkyGeometry.POLE_X, 136f), Offset(SkyGeometry.POLE_X, 144f), strokeWidth = 1f)

        // Once seated, the star in the reticle grows to fill it: being selected must not depend on
        // how much its app is used.
        val grown = if (travelling) 0f else min(1f, seated * SEAT_MILLIS / GROW_MILLIS)
        for (i in 0 until n) {
            val at = Offset(xs[i], ys[i])
            val size = stars[i].size
            if (i == selected) {
                val full = max(size, Sky.SELECTED_SIZE)
                val halo = size * 2.4f
                drawCircle(Halo, halo + (Sky.SELECTED_HALO - halo) * grown, at)
                drawCircle(LauncherColors.Chalk, size + (full - size) * grown, at)
            } else {
                // Only the selected constellation glows.
                if (stars[i].constellation == group && stars[i].brightness > 0.3f) drawCircle(Halo, size * 2.4f, at)
                drawCircle(LauncherColors.Chalk, size, at)
            }
        }

        // The reticle waits on the meridian and slides to the depth of the star that is coming.
        val target = stars[selected].radius
        val from = if (memory.fromRadius.isNaN()) target else memory.fromRadius
        val progress = if (memory.total <= 0.01f) 1f else (1f - abs(left) / memory.total).coerceIn(0f, 1f)
        val reticle = from + (target - from) * progress
        memory.shownRadius = reticle
        drawCircle(LauncherColors.Amber, Sky.RETICLE_RADIUS, Offset(SkyGeometry.POLE_X, SkyGeometry.POLE_Y - reticle), style = ReticleStroke)

        // Names are hidden the instant the sky moves and come back once the star is seated.
        if (!travelling && seated > 0f) {
            for (i in 0 until min(n, labels.size)) {
                val dx = plan.dx[i]
                if (dx.isNaN()) continue
                val label = labels[i]
                // In its box: against the side its star is on, and centred on the box's height.
                val inset = if (dx < 0f) label.boxWidth - label.text.size.width else 0f
                drawText(
                    textLayoutResult = label.text,
                    color = if (stars[i].constellation == group) LauncherColors.Chalk else SkyColors.Dim,
                    topLeft = Offset(xs[i] + dx + inset, ys[i] + plan.dy[i] - (label.text.size.height - label.boxHeight) / 2f),
                    alpha = seated,
                )
            }
        }
    }

    drawPath(HorizonLine, SkyColors.Rim, style = Hairline)
    // The mark the sky turns under lights up while it does.
    if (moving > 0.05f) drawCircle(LauncherColors.Amber.copy(alpha = 0.22f * moving), 11f, MERIDIAN_MARK_CENTER)
    drawPath(MeridianMark, LauncherColors.Amber.copy(alpha = 0.8f + 0.2f * moving))
}
