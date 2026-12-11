package dev.caio.watchlauncher.style.dial

import android.content.res.Resources
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.caio.watchlauncher.core.DetentAccumulator
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.rotaryDetents
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * "Dial" home style: a combination dial. The bezel turns the ring of apps click by click under a
 * fixed index at 12 o'clock, and the centre shows the chosen slot. At rest the index sits on "Hoy",
 * the day at a glance. The app registry refers to this object by name: keep name, package and [key].
 *
 * Every bezel action has a touch twin: a sideways swipe turns the ring click by click, a tap on a
 * ring icon brings it under the index, and a tap on the centre does what its pill says (the icon
 * under the index always opens its app). Home, and the screen going ambient, return the index to "Hoy".
 */
object DialStyle : HomeStyle {
    override val key: String = "dial"
    override val nameRes: Int = R.string.style_dial_name

    @Composable
    override fun Content(state: LauncherState, actions: LauncherActions, modifier: Modifier) {
        DialScreen(state, actions, modifier)
    }
}

/** How long the ring stays lit after the last click once the index is back on "Hoy". */
private const val AWAKE_MILLIS = 1200L

/** One click of the ring: 30 degrees in this long, decelerating into the detent. */
private const val CLICK_MILLIS = 140
/** A tap on the ring turns several clicks at once: each further one adds this much, up to [SPIN_MILLIS]. */
private const val EXTRA_CLICK_MILLIS = 40
private const val SPIN_MILLIS = 320

/** The ring's icons come up in this long on the first click, and step back more slowly. */
private const val WAKE_MILLIS = 150
private const val SLEEP_MILLIS = 450

/** The ring's position across recompositions; plain fields, read only from composition and effects. */
private class RingMemory(var slots: List<DialSlot>) {
    /** The app list changed under the index: jump to the kept selection instead of spinning to it. */
    var snap = false
}

@Composable
private fun DialScreen(state: LauncherState, actions: LauncherActions, modifier: Modifier) {
    val slots = remember(state.apps) { buildSlots(state.apps) }
    val count = slots.size
    val view = LocalView.current

    // The ring never stops: target is any integer and wraps onto the slots.
    var target by rememberSaveable { mutableIntStateOf(0) }
    var turns by remember { mutableIntStateOf(0) }
    var turning by remember { mutableStateOf(false) }
    val ring = remember { Animatable(target.toFloat()) }
    val wake = remember { Animatable(if (DialGeometry.wrapIndex(target, count) == 0) 0f else 1f) }

    // Launch counts reorder the apps: keep the same slot under the index when the list changes.
    val memory = remember { RingMemory(slots) }
    if (memory.slots !== slots) {
        val kept = memory.slots[DialGeometry.wrapIndex(target, memory.slots.size)].key
        target = slots.indexOfFirst { it.key == kept }.coerceAtLeast(0)
        memory.slots = slots
        memory.snap = true
    }
    LaunchedEffect(target, slots) {
        if (memory.snap) {
            memory.snap = false
            ring.snapTo(target.toFloat())
        } else {
            val clicks = abs(target - ring.value)
            val millis = (CLICK_MILLIS + EXTRA_CLICK_MILLIS * (clicks - 1f).coerceAtLeast(0f)).roundToInt().coerceAtMost(SPIN_MILLIS)
            ring.animateTo(target.toFloat(), tween(millis, easing = LinearOutSlowInEasing))
        }
    }
    LaunchedEffect(turns) {
        if (turns > 0) {
            turning = true
            delay(AWAKE_MILLIS)
            turning = false
        }
    }
    // Home returns to "Hoy", and so does the screen going ambient: nobody browses apps on a dimmed watch.
    LaunchedEffect(state.homePresses, state.ambient) {
        val home = DialGeometry.targetFor(target, 0, count)
        if (home != target) target = home
        turning = false
    }

    // At rest the index sits on "Hoy": whenever the launcher leaves the screen (an app opened, the
    // watch went to sleep), it comes back there, without spinning in front of nobody.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val home = DialGeometry.targetFor(target, 0, memory.slots.size)
                if (home != target) {
                    memory.snap = true
                    target = home
                }
                turning = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val selected = DialGeometry.wrapIndex(target, count)
    val slot = slots[selected]

    // The icons whisper while the day is the subject and come up with the first click.
    val awake = slot != DialSlot.Today || turning
    LaunchedEffect(awake) {
        wake.animateTo(if (awake) 1f else 0f, tween(if (awake) WAKE_MILLIS else SLEEP_MILLIS))
    }

    val turn: (Int) -> Unit = { steps ->
        if (steps != 0) {
            target += steps
            turns++
        }
    }
    val activate: (DialZone) -> Unit = { zone ->
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        when (val what = activation(slot, state, zone)) {
            is DialActivation.Launch -> actions.launch(what.app)
            DialActivation.OpenStyleSwitcher -> actions.openStyleSwitcher()
            DialActivation.RequestPermissions -> actions.requestPermissions()
            DialActivation.Refresh -> actions.refresh()
        }
    }
    // The pill is on screen for every slot but "Hoy", and it never moves.
    val currentPill by rememberUpdatedState(slot != DialSlot.Today && !state.ambient)
    val currentTurn by rememberUpdatedState(turn)
    val currentActivate by rememberUpdatedState(activate)
    val description = stringResource(R.string.style_dial_a11y_ring)
    // What a screen reader is told beyond the fixed description: the slot under the index and its
    // place on the ring ("Agenda, 3 de 6"), and what a tap on the centre does (the pill's own word).
    val resources = LocalContext.current.resources
    val slotModel = remember(slot, state) { slotModel(slot, state) }
    val slotName = slotModel?.title?.string(resources) ?: stringResource(R.string.style_dial_today)
    val selection = stringResource(R.string.style_dial_a11y_position, slotName, selected + 1, count)
    val tapLabel = slotModel?.action?.string(resources) ?: stringResource(
        if (state.permissions.calendar) R.string.style_dial_a11y_refresh else R.string.style_dial_a11y_allow_calendar,
    )

    DialFace(
        state = state, slots = slots, target = target,
        position = { ring.value }, wake = { wake.value },
        modifier = modifier
            .fillMaxSize()
            .background(LauncherColors.Black)
            .rotaryDetents { step -> turn(step) }
            .pointerInput(count) {
                detectTapGestures { point ->
                    val side = min(size.width, size.height).toFloat()
                    val x = point.x - (size.width - side) / 2f
                    val y = point.y - (size.height - side) / 2f
                    when (val tap = DialGeometry.tapAt(x, y, side, count, pill = currentPill)) {
                        is DialTap.Turn -> {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            currentTurn(tap.steps)
                        }
                        DialTap.Activate -> currentActivate(DialGeometry.zoneAt(x, y, side, pill = currentPill))
                        DialTap.None -> Unit
                    }
                }
            }
            .pointerInput(Unit) {
                // A sideways swipe is the bezel for the finger: leftwards is clockwise.
                val unit = min(size.width, size.height) / DialGeometry.MOCK
                val detents = DetentAccumulator(DialGeometry.DRAG_PER_STEP * unit.coerceAtLeast(0.1f))
                detectHorizontalDragGestures(onDragStart = { detents.reset() }) { change, dx ->
                    val steps = detents.add(-dx, change.uptimeMillis)
                    if (steps != 0) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        currentTurn(steps)
                    }
                }
            }
            .semantics {
                contentDescription = description
                stateDescription = selection
                role = Role.Button
                // A turn of the bezel changes the selection: it is announced without moving the focus.
                liveRegion = LiveRegionMode.Polite
                onClick(label = tapLabel) { currentActivate(DialZone.CENTRE); true }
            },
    )
}

/**
 * The dial as a pure picture of its inputs: no state, no gestures. [position] (where the ring is,
 * fractional mid-turn) and [wake] (0 = the ring's icons whisper, 1 = lit) are read in the draw
 * phase only, so a turning ring redraws without recomposing. The screenshot tests render this.
 *
 * In ambient mode the face always shows "Hoy", whatever is under the index, and no ring at all.
 */
@Composable
internal fun DialFace(
    state: LauncherState,
    slots: List<DialSlot>,
    target: Int,
    position: () -> Float,
    wake: () -> Float,
    modifier: Modifier = Modifier,
) {
    val count = slots.size
    val selected = DialGeometry.wrapIndex(target, count)
    val slot = slots[selected]
    val ambient = state.ambient
    val today = ambient || slot == DialSlot.Today
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val side = min(constraints.maxWidth, constraints.maxHeight).toFloat()
        val u = side / DialGeometry.MOCK
        val sideDp = with(density) { side.toDp() }

        val measurer = rememberTextMeasurer(cacheSize = 16)
        val painter = remember(u, slots, density) {
            val letterPx = MONOGRAM_SIZE * u
            val letterSize = with(density) { letterPx.toSp() }
            DialPainter(u, slots, measurer, Monogram.copy(fontSize = letterSize), MonogramNarrow.copy(fontSize = letterSize), letterPx)
        }
        val light = remember(state.now, state.daylight) { lightArc(state.now.toLocalTime(), state.daylight) }
        val model = remember(slot, state) { slotModel(slot, state) }

        // Always-on pixels wear: in ambient, what stays lit moves a few pixels every minute.
        val shift = if (ambient) burnInShift(state.now.minute) else IntOffset.Zero
        Box(Modifier.requiredSize(sideDp).offset { IntOffset((shift.x * u).roundToInt(), (shift.y * u).roundToInt()) }) {
            Canvas(Modifier.fillMaxSize()) {
                with(painter) {
                    if (today) drawDaylight(light, ambient)
                    if (ambient) return@Canvas
                    // Reading the animation here keeps a turn in the draw phase: no recomposition per frame.
                    drawRing(position(), wake())
                    if (today) {
                        drawRule(HomeLayout.RULE)
                    } else {
                        drawButton()
                    }
                }
            }
            if (today) {
                TodayTexts(remember(state) { todayModel(state) }, u, ambient, measurer)
            } else if (model != null) {
                SlotTexts(model, u, measurer)
            }
            // A ring longer than twelve cannot show every slot: 6 o'clock says where the index is,
            // or, at rest, how many more there are. Always in the same place, never in the way.
            val hidden = DialGeometry.hiddenSlots(count)
            if (hidden > 0 && !ambient) {
                val text = if (today) stringResource(R.string.style_dial_more, hidden) else stringResource(R.string.style_dial_position, selected + 1, count)
                // It whispers with the icons around it while the day is the subject.
                // The row is drawn below its own layout box (see baselineAt): the alpha must not go through an
                // offscreen layer, which is clipped to that box and would leave nothing of the counter at rest.
                val whisper = Modifier.graphicsLayer {
                    alpha = COUNTER_REST_ALPHA + (1f - COUNTER_REST_ALPHA) * wake()
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                TextRow(AnnotatedString(text), COUNTER_BASELINE, 64f, COUNTER_SIZE, u, Sans, DialColors.TextDim, measurer, cap = 1.1f, minSize = COUNTER_MIN_SIZE, modifier = whisper)
            }
        }
    }
}

/*
 * Type of the dial: the launcher's two faces from :core. Radio Canada for everything, narrowed on
 * its width axis where the circle is tight; Atkinson Hyperlegible Mono for addresses only.
 * Sizes below are in mock units, which are px on the watch (360 px wide): 22.5 is 12 sp.
 * Everything under 14 sp (26 px) is set in weight 600 or more.
 */

/** Rows of data and short labels: figures and words together, so the weight of the figures. */
private val Sans = TextStyle(
    fontFamily = LauncherType.sans(ROW_WIDTH), fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = LauncherType.TABULAR_FIGURES,
)
/** The date: capitals, so a little air between them, at the narrowest width to pay for it. */
private val SansSpaced = Sans.copy(fontFamily = LauncherType.SansCondensed, letterSpacing = 0.03.em)
/** The initial of an app without a glyph: small inside its circle, so the heaviest cut. */
private val Monogram = Sans.copy(fontFamily = LauncherType.sans(88f), fontWeight = FontWeight.Bold)
/** The widest capitals (M, W) are narrowed to stay clear of their ring. */
private val MonogramNarrow = Monogram.copy(fontFamily = LauncherType.SansCondensed)
/** Addresses only: digits and dots line up. Bold and set tight, so it weighs what the sans rows around it weigh. */
private val Mono = TextStyle(
    fontFamily = LauncherType.Mono, fontWeight = FontWeight.Bold,
    fontFeatureSettings = LauncherType.TABULAR_FIGURES, letterSpacing = (-0.05).em,
)
private val Clock = LauncherType.Time.copy(fontFamily = LauncherType.sans(CLOCK_WIDTH))
private val ClockAmbient = LauncherType.TimeAmbient.copy(fontFamily = LauncherType.sans(CLOCK_WIDTH))
/** "queda 1 h 08 de luz": the signature line. It was an italic; it keeps its voice through weight and its amber. */
private val LightLine = Sans.copy(fontFamily = LauncherType.sans(LIGHT_WIDTH_AXIS))
/** The name of the selected app: the one title of the screen. Its width axis is chosen per name. */
private val Name = LauncherType.Title.copy(fontFeatureSettings = LauncherType.TABULAR_FIGURES)

/** Width axis of Radio Canada (75..100) for each kind of line. */
private const val ROW_WIDTH = 80f
private const val CLOCK_WIDTH = 88f
private const val LIGHT_WIDTH_AXIS = 80f
/** A name is set at the first of these widths at which it fits, before it steps down a size. */
private val NAME_WIDTHS = floatArrayOf(84f, LauncherType.WIDTH_CONDENSED)

/** The short rule under the clock and under a name, in mock units. */
internal const val RULE_WIDTH = 80f

/** Size of the initial of an app without a glyph, on the ring. */
private const val MONOGRAM_SIZE = 17f

/**
 * How far the data rows follow the system font scale, as long as the circle has room for them (a
 * row that does not fit comes back down towards its floor). The rows are already at reading size
 * at scale 1, so the scale adds less than it would to small type.
 */
private const val ROWS_CAP = 1.15f
/** The clock and the names are display type already: they give the room to the rows. */
private const val CLOCK_CAP = 1.1f

/** 0 at the default font scale, 1 at [ROWS_CAP]: larger rows sit a little further apart. */
private fun rowGrowth(fontScale: Float): Float =
    ((DialType.fontMultiplier(fontScale, ROWS_CAP) - 1f) / (ROWS_CAP - 1f)).coerceIn(0f, 1f)

/** Cap height of Radio Canada, in em: text is centred on a line by half of it. */
private const val CAP_HEIGHT = 0.69f
/** The counter at 6 o'clock of a long ring: its figures are centred on the ring. */
private const val COUNTER_SIZE = 22.5f
private const val COUNTER_MIN_SIZE = 20f
private const val COUNTER_BASELINE = DialGeometry.CENTER + DialGeometry.RING_RADIUS + COUNTER_SIZE * CAP_HEIGHT / 2f
/** At rest the counter whispers, but it is still text: [DialColors.TextDim] at this alpha keeps 4.5:1 on black. */
private const val COUNTER_REST_ALPHA = 0.8f

/** The home screen, top to bottom, in mock units (baselines unless said otherwise). */
private object HomeLayout {
    const val DATE = 100f
    const val DATE_SIZE = 19f
    /** Without the battery beside it (ambient, level unknown) the date has the row to itself: 12 sp. */
    const val DATE_SIZE_ALONE = 22.5f
    const val DATE_MIN_SIZE = 16f
    const val CLOCK = 178f
    const val CLOCK_SIZE = 96f
    const val LIGHT = 208f
    const val LIGHT_SIZE = 24f
    const val LIGHT_MIN_SIZE = 20f
    const val LIGHT_WIDTH = 190f
    const val RULE = 224f
    const val ROW_1 = 249f
    const val ROW_1_SIZE = 23f
    const val ROW_2 = 272f
    const val ROW_2_SIZE = 22.5f
    /** A row that is too long for its chord comes down to these before it is cut. */
    const val ROW_1_MIN_SIZE = 22f
    const val ROW_2_MIN_SIZE = 20f
    /** Ambient keeps one line under the clock. */
    const val AMBIENT_LINE = 212f
}

/** The centre of an app, top to bottom, in mock units. The pill is [DialGeometry.PILL_CENTER_Y]. */
private object SlotLayout {
    const val NAME = 142f
    /** A name with nothing under it sits lower, between the gate and the pill. */
    const val NAME_ALONE = 158f
    /** First baseline of a name on two lines. */
    const val NAME_TWO = 124f
    const val NAME_TWO_ALONE = 140f
    const val RULE = 166f
    /** Under a two-line name there is room for one row only. */
    const val RULE_TWO = 176f
    const val ROW_1 = 192f
    const val ROW_1_TWO = 203f
    const val ROW_1_SIZE = 24f
    const val ROW_2 = 216f
    const val ROW_2_SIZE = 22.5f
    /** A long row is narrowed and then cut at a size that still reads, rather than shrunk further. */
    const val ROW_1_MIN_SIZE = 22f
    const val ROW_2_MIN_SIZE = 21f
    /** The second row is the longest line of a slot: it may run a little past the tap circle, still clear of the ring's icons. */
    const val ROW_2_RADIUS = 126f
    const val ACTION_SIZE = 24f
    const val ACTION_MIN_SIZE = 18f
}

@Composable
private fun BoxScope.TodayTexts(model: TodayModel, u: Float, ambient: Boolean, measurer: TextMeasurer) {
    val density = LocalDensity.current
    val rows = ROWS_CAP
    val grow = rowGrowth(density.fontScale)
    // Text keeps clear of the daylight ring by half the clearance on each side.
    fun room(baseline: Float, size: Float) =
        DialGeometry.centerWidth(baseline, DialGeometry.DAY_RADIUS, size * 1.15f) - DialGeometry.DAY_CLEARANCE
    // The date and the two rows sit where the circle is narrowest: measured on the letters
    // themselves and a little closer to the ring, they can be set a size larger.
    fun tightRoom(baseline: Float, size: Float) =
        DialGeometry.centerWidth(baseline, DialGeometry.DAY_RADIUS, size) - TIGHT_CLEARANCE

    DateRow(model, u, ambient, measurer) { size -> tightRoom(HomeLayout.DATE, size) }

    // One size for every minute of the day: the clock is fitted to the widest time there is.
    val widest = remember(u, density) { widestTime(measurer, density) }
    TextRow(
        AnnotatedString(model.time), HomeLayout.CLOCK, room(HomeLayout.CLOCK, HomeLayout.CLOCK_SIZE * 0.7f), HomeLayout.CLOCK_SIZE, u,
        if (ambient) ClockAmbient else Clock, if (ambient) DialColors.IconOn else LauncherColors.Chalk, measurer,
        cap = CLOCK_CAP, minSize = HomeLayout.CLOCK_SIZE * 0.6f, fitTo = widest,
    )

    val lightColor = if (model.night) DialColors.IconOn else LauncherColors.Amber
    if (ambient) {
        // The one line that is worth lit pixels: an event that is near, else the light.
        val line = model.ambientLine ?: return
        if (model.ambientIsLight) {
            TextRow(line.text(), HomeLayout.AMBIENT_LINE, HomeLayout.LIGHT_WIDTH, HomeLayout.LIGHT_SIZE, u, LightLine, lightColor.copy(alpha = AMBIENT_ALPHA), measurer, cap = 1f, minSize = HomeLayout.LIGHT_MIN_SIZE)
        } else {
            TextRow(line.text(AMBIENT_ALPHA), HomeLayout.AMBIENT_LINE, HomeLayout.LIGHT_WIDTH, HomeLayout.ROW_1_SIZE, u, Sans, DialColors.IconOn, measurer, minSize = HomeLayout.ROW_1_MIN_SIZE)
        }
        return
    }

    model.light?.let {
        TextRow(it.text(), HomeLayout.LIGHT, HomeLayout.LIGHT_WIDTH, HomeLayout.LIGHT_SIZE, u, LightLine, lightColor, measurer, cap = 1f, minSize = HomeLayout.LIGHT_MIN_SIZE)
    }
    model.rows.getOrNull(0)?.let {
        val at = HomeLayout.ROW_1 + 2f * grow
        TextRow(it.text(), at, tightRoom(at, HomeLayout.ROW_1_SIZE), HomeLayout.ROW_1_SIZE, u, it.style(), it.color(LauncherColors.Chalk), measurer, cap = rows, minSize = HomeLayout.ROW_1_MIN_SIZE)
    }
    model.rows.getOrNull(1)?.let {
        val at = HomeLayout.ROW_2 + 4f * grow
        TextRow(it.text(), at, tightRoom(at, HomeLayout.ROW_2_SIZE), HomeLayout.ROW_2_SIZE, u, it.style(), it.color(DialColors.IconOn), measurer, cap = rows, minSize = HomeLayout.ROW_2_MIN_SIZE)
    }
}

/** Clearance of the date and of the last row of the home screen to the daylight ring (both sides together), in mock units. */
private const val TIGHT_CLEARANCE = 18f

/** Ambient dims what stays on. */
private const val AMBIENT_ALPHA = 0.75f

/**
 * "VIE 11 DIC", and beside it the battery: a glyph and the bare figure, coral when low.
 * [room] is the width the circle leaves at the date's baseline for a line of the given size.
 */
@Composable
private fun BoxScope.DateRow(model: TodayModel, u: Float, ambient: Boolean, measurer: TextMeasurer, room: (Float) -> Float) {
    val density = LocalDensity.current
    val color = if (ambient) DialColors.TextDim else DialColors.IconOn
    // Ambient keeps the date and drops the battery: one thing fewer lit.
    val battery = model.battery.takeUnless { ambient }
    if (battery == null) {
        // Alone on its row the date is set at reading size; a longer one comes back down to the size it has beside the battery.
        val size = HomeLayout.DATE_SIZE_ALONE
        val date = remember(model.date) { AnnotatedString(model.date) }
        TextRow(date, HomeLayout.DATE, room(size), size, u, SansSpaced, color, measurer, cap = 1f, minSize = HomeLayout.DATE_SIZE, fitTo = date)
        return
    }
    val batteryColor = if (battery.low) LauncherColors.Vermilion else color
    val width = room(HomeLayout.DATE_SIZE)
    // A row that does not fit at its size gives up air before it gives up size: first the tracking
    // and the double space, then the figure of a full battery on the charger (the bolt says it).
    val fit = remember(model.date, battery, batteryColor, width, u, density) {
        val settings = buildList {
            add(DateSetting(spaced = true, figure = true))
            add(DateSetting(spaced = false, figure = true))
            if (battery.charging && battery.level >= 100) add(DateSetting(spaced = false, figure = false))
        }
        val nominal = with(density) { (HomeLayout.DATE_SIZE * u).toSp() }
        settings.map { dateRow(model.date, battery, batteryColor, it) }.let { rows ->
            rows.firstOrNull {
                measurer.measure(it.standIn, it.style.copy(fontSize = nominal), softWrap = false, maxLines = 1).size.width <= width * u
            } ?: rows.last()
        }
    }
    val inline = remember(battery, batteryColor) {
        mapOf(
            BATTERY_ID to InlineTextContent(Placeholder(1.25.em, 0.72.em, PlaceholderVerticalAlign.TextCenter)) {
                Canvas(Modifier.fillMaxSize()) { drawBattery(battery, batteryColor) }
            },
        )
    }
    TextRow(
        fit.text, HomeLayout.DATE, width, HomeLayout.DATE_SIZE, u, fit.style, color, measurer,
        cap = ROWS_CAP, minSize = HomeLayout.DATE_MIN_SIZE, fitTo = fit.standIn, inline = inline,
    )
}

/** One way of setting the date beside the battery: [spaced] with its tracking and a double space, [figure] with the level in digits. */
private data class DateSetting(val spaced: Boolean, val figure: Boolean)

/** The date row in one [DateSetting]: what is shown, what is measured in its place, and its style. */
private class DateFit(val text: AnnotatedString, val standIn: AnnotatedString, val style: TextStyle)

private fun dateRow(date: String, battery: BatteryBadge, batteryColor: Color, setting: DateSetting): DateFit {
    val gap = if (setting.spaced) "  " else " "
    val figure = if (setting.figure) " ${battery.level}" else ""
    val text = buildAnnotatedString {
        append(date)
        append(gap)
        appendInlineContent(BATTERY_ID, "[batería]")
        val tracking = if (setting.spaced) 0.02.em else TextUnit.Unspecified
        withStyle(SpanStyle(color = batteryColor, letterSpacing = tracking)) { append(figure) }
    }
    // The measurer cannot see the drawn battery: two letters as wide stand in for it.
    val standIn = AnnotatedString("$date${gap}M0$figure")
    return DateFit(text, standIn, if (setting.spaced) SansSpaced else SansSpaced.copy(letterSpacing = TextUnit.Unspecified))
}

private const val BATTERY_ID = "battery"

/** A battery in the dial's line: the body, its cap, and the charge as a bar, or a bolt while charging. */
private fun DrawScope.drawBattery(battery: BatteryBadge, color: Color) {
    val line = size.height * 0.11f
    val cap = size.width * 0.09f
    val body = Size(size.width - cap - line, size.height - line)
    val origin = Offset(line / 2f, line / 2f)
    drawRoundRect(color, origin, body, CornerRadius(size.height * 0.2f), style = Stroke(line))
    drawRoundRect(
        color, Offset(origin.x + body.width + line * 0.4f, size.height * 0.3f),
        Size(cap, size.height * 0.4f), CornerRadius(cap / 2f),
    )
    val inset = line * 1.6f
    val inner = Size(body.width - 2f * inset, body.height - 2f * inset)
    if (battery.charging) {
        val cx = origin.x + body.width / 2f
        val cy = size.height / 2f
        val w = inner.height * 0.62f
        val h = inner.height * 0.62f
        drawPath(
            Path().apply {
                moveTo(cx + w * 0.25f, cy - h); lineTo(cx - w, cy + h * 0.15f); lineTo(cx - w * 0.05f, cy + h * 0.15f)
                lineTo(cx - w * 0.25f, cy + h); lineTo(cx + w, cy - h * 0.15f); lineTo(cx + w * 0.05f, cy - h * 0.15f); close()
            },
            color,
        )
    } else {
        val level = battery.level.coerceIn(0, 100) / 100f
        // Never an empty shell: the last bit of charge is still a sliver.
        val bar = (inner.width * level).coerceAtLeast(line)
        drawRect(color, Offset(origin.x + inset, origin.y + inset), Size(bar, inner.height))
    }
}

/** The widest "00:00" the clock's face can make: its widest digit, four times, around the colon. */
private fun widestTime(measurer: TextMeasurer, density: Density): AnnotatedString {
    val probe = Clock.copy(fontSize = with(density) { 100f.toSp() })
    val digit = ('0'..'9').maxBy { measurer.measure(it.toString(), probe).size.width }
    return AnnotatedString("$digit$digit:$digit$digit")
}

@Composable
private fun BoxScope.SlotTexts(model: SlotModel, u: Float, measurer: TextMeasurer) {
    val density = LocalDensity.current
    val resources = LocalContext.current.resources
    val r = DialGeometry.CENTER_TAP_RADIUS
    val name = model.title.string(resources)
    val alone = model.rows.isEmpty()

    // One line, narrowed and then stepped down in size; else two lines. Never an ellipsis in display type if it can be helped.
    val fit = remember(name, u, density) { fitName(name, u, measurer, density) }
    val baseline = when {
        fit.lines == 1 -> if (alone) SlotLayout.NAME_ALONE else SlotLayout.NAME
        else -> if (alone) SlotLayout.NAME_TWO_ALONE else SlotLayout.NAME_TWO
    }
    val y = (baseline * u).roundToInt()
    BasicText(
        text = name,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .width(with(density) { (fit.width * u).toDp() })
            .baselineAt(y),
        style = Name.copy(
            fontFamily = LauncherType.sans(fit.axis),
            color = LauncherColors.Chalk, textAlign = TextAlign.Center,
            fontSize = with(density) { (fit.size * u).toSp() },
            lineHeight = with(density) { (fit.lineHeight * u).toSp() },
            // Two lines of a name break where they come out most alike: "Recordatorios / y notas".
            lineBreak = LineBreak.Heading,
        ),
        overflow = TextOverflow.Ellipsis,
        softWrap = fit.lines > 1,
        maxLines = fit.lines,
    )

    val twoLines = fit.lines > 1
    val grow = rowGrowth(density.fontScale)
    // The rule belongs to the data: a name alone needs nothing ruled off, and it follows a second line down.
    if (!alone) {
        val ruleY = if (twoLines) SlotLayout.RULE_TWO else SlotLayout.RULE
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .offset { IntOffset(0, (ruleY * u).roundToInt()) }
                .requiredSize(with(density) { (RULE_WIDTH * u).toDp() }, with(density) { (1f * u).toDp() })
                .background(DialColors.Rule),
        )
    }
    model.rows.getOrNull(0)?.let {
        val at = (if (twoLines) SlotLayout.ROW_1_TWO else SlotLayout.ROW_1) + 3f * grow
        TextRow(it.text(), at, DialGeometry.centerWidth(at, r, SlotLayout.ROW_1_SIZE), SlotLayout.ROW_1_SIZE, u, it.style(), it.color(LauncherColors.Chalk), measurer, minSize = SlotLayout.ROW_1_MIN_SIZE)
    }
    // Under a two-line name the second row gives way: the pill does not move.
    model.rows.getOrNull(1)?.takeUnless { twoLines }?.let {
        val at = SlotLayout.ROW_2 + 7f * grow
        TextRow(it.text(), at, DialGeometry.centerWidth(at, SlotLayout.ROW_2_RADIUS, SlotLayout.ROW_2_SIZE), SlotLayout.ROW_2_SIZE, u, it.style(), it.color(DialColors.TextDim), measurer, minSize = SlotLayout.ROW_2_MIN_SIZE)
    }
    // The label sits on the pill's middle line, centred on its capital.
    TextRow(
        AnnotatedString(model.action.string(resources)), DialGeometry.PILL_CENTER_Y + SlotLayout.ACTION_SIZE * CAP_HEIGHT / 2f,
        DialGeometry.PILL_WIDTH - 24f, SlotLayout.ACTION_SIZE, u, Sans, LauncherColors.Amber, measurer,
        cap = 1.1f, minSize = SlotLayout.ACTION_MIN_SIZE,
    )
}

/** How the name of the selected slot is set: [size] and [lineHeight] in mock units, [axis] the width axis of the face. */
private data class NameFit(val size: Float, val lines: Int, val lineHeight: Float, val width: Float, val axis: Float)

private fun fitName(name: String, u: Float, measurer: TextMeasurer, density: Density): NameFit {
    fun style(size: Float, axis: Float, lineHeight: Float = size * 1.1f) = Name.copy(
        fontFamily = LauncherType.sans(axis),
        fontSize = with(density) { (size * u).toSp() }, lineHeight = with(density) { (lineHeight * u).toSp() },
        lineBreak = LineBreak.Heading,
    )
    val first = DialType.NAME_SIZES[0]
    // Narrow the face before taking a smaller size: a wide name at the first width that holds it.
    for (axis in NAME_WIDTHS) {
        val natural = measurer.measure(name, style(first, axis), softWrap = false, maxLines = 1).size.width.toFloat()
        val oneLine = DialType.nameSize(natural, DialType.NAME_WIDTH * u)
        if (oneLine != null && (oneLine == first || axis == NAME_WIDTHS.last())) {
            return NameFit(oneLine, 1, oneLine * 1.1f, DialType.NAME_WIDTH + 16f, axis)
        }
    }
    val axis = NAME_WIDTHS.last()
    val width = DialType.NAME_WIDTH + 8f
    val twoLines = measurer.measure(
        name, style(DialType.NAME_TWO_LINES, axis, DialType.NAME_LINE_HEIGHT), maxLines = 2,
        constraints = Constraints(maxWidth = (width * u).roundToInt()),
    )
    return if (twoLines.hasVisualOverflow) {
        NameFit(DialType.NAME_TWO_LINES_MIN, 2, DialType.NAME_TWO_LINES_MIN + 2f, width, axis)
    } else {
        NameFit(DialType.NAME_TWO_LINES, 2, DialType.NAME_LINE_HEIGHT, width, axis)
    }
}

/** Places a text so that its first baseline is [y] px from the top of the dial. */
private fun Modifier.baselineAt(y: Int): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val first = placeable[FirstBaseline]
    val ascent = if (first == AlignmentLine.Unspecified) placeable.height else first
    layout(placeable.width, placeable.height) { placeable.place(0, y - ascent) }
}

/** A row's text, the font size it ended up with, in px, and the style it is set in. */
private data class FittedRow(val text: AnnotatedString, val fontPx: Float, val style: TextStyle)

/**
 * One centred line of text with its baseline at [baseline] and at most [width] wide, both in mock
 * units. [size] follows the system font scale up to [cap]; a line that does not fit comes down to
 * [minSize] (by default its own size at scale 1: the floor that reads at a glance), and only then
 * is cut, at a word boundary, with an ellipsis. It never wraps. A line of the sans that does not
 * fit at its full size is first tried in the condensed width of the face: narrower letters read
 * better than smaller ones, and better than a cut.
 *
 * [fitTo] sizes the row for another text than the one shown and then never cuts it: the clock is
 * sized for its widest time, and a row with drawn [inline] content (the battery) for a stand-in.
 */
@Composable
private fun BoxScope.TextRow(
    text: AnnotatedString, baseline: Float, width: Float, size: Float, u: Float,
    style: TextStyle, color: Color, measurer: TextMeasurer,
    cap: Float = ROWS_CAP, minSize: Float = size, fitTo: AnnotatedString? = null,
    inline: Map<String, InlineTextContent> = emptyMap(), modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val largest = size * u * DialType.fontMultiplier(density.fontScale, cap)
    val smallest = min(minSize * u, largest)
    val room = width * u
    val fitted = remember(text, fitTo, style, largest, smallest, room, density) {
        val wide = fitRow(text, fitTo, style, largest, smallest, room, measurer, density)
        val narrow = style.condensed()
        if (wide.fontPx >= largest && wide.text == text || narrow == null) {
            wide
        } else {
            fitRow(text, fitTo, narrow, largest, smallest, room, measurer, density)
        }
    }
    BasicText(
        text = fitted.text,
        modifier = modifier
            .align(Alignment.TopCenter)
            .width(with(density) { room.toDp() })
            .baselineAt((baseline * u).roundToInt()),
        style = fitted.style.copy(color = color, textAlign = TextAlign.Center, fontSize = with(density) { fitted.fontPx.toSp() }),
        overflow = TextOverflow.Clip,
        softWrap = false,
        maxLines = 1,
        inlineContent = inline,
    )
}

private fun fitRow(
    text: AnnotatedString, fitTo: AnnotatedString?, style: TextStyle,
    largest: Float, smallest: Float, room: Float, measurer: TextMeasurer, density: Density,
): FittedRow {
    fun at(px: Float) = style.copy(fontSize = with(density) { px.toSp() })
    fun widthOf(what: AnnotatedString, px: Float) = measurer.measure(what, at(px), softWrap = false, maxLines = 1).size.width.toFloat()
    val sized = fitTo ?: text
    var fontPx = largest
    // Glyph advances are rounded to whole pixels, so width is not quite proportional to size:
    // check the answer and step down again if it is still a hair too wide.
    for (attempt in 0 until 4) {
        val width = widthOf(sized, fontPx)
        if (width <= room || fontPx <= smallest) break
        fontPx = DialType.fittingSize(fontPx, smallest, width, room)
    }
    if (fitTo != null || widthOf(text, fontPx) <= room) return FittedRow(text, fontPx, style)
    // Still too long at its floor: cut it where a word ends.
    val layout = measurer.measure(text, at(fontPx), softWrap = false, maxLines = 1)
    val ellipsis = AnnotatedString("…")
    var fits = layout.getOffsetForPosition(Offset(room - widthOf(ellipsis, fontPx), layout.size.height / 2f))
    while (true) {
        val end = DialType.clipEnd(text.text, fits)
        val clipped = text.subSequence(0, end) + ellipsis
        if (end <= 1 || widthOf(clipped, fontPx) <= room) return FittedRow(clipped, fontPx, style)
        fits = min(fits, end) - 1
    }
}

private fun DialLine.style(): TextStyle = if (mono) Mono else Sans

/** A row of the sans in the narrowest width of the face; null for the clock, the date (already there) and the monospace. */
private fun TextStyle.condensed(): TextStyle? =
    if (fontFamily == LauncherType.sans(ROW_WIDTH)) copy(fontFamily = LauncherType.SansCondensed) else null

private fun DialLine.color(resting: Color): Color = when (tone) {
    DialTone.NORMAL -> resting
    DialTone.SOFT -> DialColors.IconOn
    DialTone.DIM -> DialColors.TextDim
    DialTone.WARN -> LauncherColors.Vermilion
    DialTone.OK -> LauncherColors.Teal
}

private fun DialText.string(resources: Resources): String = when (this) {
    is DialText.Plain -> value
    is DialText.Res -> if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args.toTypedArray())
}

/** The amber lead, then the parts joined with " · ". [leadAlpha] dims the lead with its row (ambient). */
@Composable
private fun DialLine.text(leadAlpha: Float = 1f): AnnotatedString {
    LocalConfiguration.current // re-resolve the strings when the configuration changes
    val resources = LocalContext.current.resources
    return remember(this, resources, leadAlpha) {
        buildAnnotatedString {
            lead?.let {
                withStyle(SpanStyle(color = LauncherColors.Amber.copy(alpha = leadAlpha))) { append(it.string(resources)) }
                append(leadJoin)
            }
            parts.forEachIndexed { i, part ->
                if (i > 0) append(DialLine.SEPARATOR)
                append(part.string(resources))
            }
        }
    }
}
