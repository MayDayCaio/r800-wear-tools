package dev.caio.watchlauncher.style.dial

import android.content.res.Resources
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.em
import androidx.wear.compose.material3.Text
import dev.caio.watchlauncher.core.DetentAccumulator
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.RoundScreen
import dev.caio.watchlauncher.core.rememberAppIcon
import dev.caio.watchlauncher.core.rotaryDetents
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * "Dial" home style: a combination dial. The bezel turns the ring of apps click by click under a
 * fixed index at 12 o'clock, and the centre shows the chosen slot. At rest the index sits on "Hoy",
 * the day at a glance. The app registry refers to this object by name: keep name, package and [key].
 */
object DialStyle : HomeStyle {
    override val key: String = "dial"
    override val nameRes: Int = R.string.style_dial_name

    @Composable
    override fun Content(state: LauncherState, actions: LauncherActions, modifier: Modifier) {
        DialScreen(state, actions, modifier)
    }
}

/** How long the pips and the "3/12" counter stay after the last click before "Abrir" returns. */
private const val TURNING_MILLIS = 1200L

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
    var previous by remember { mutableIntStateOf(0) }
    var turns by remember { mutableIntStateOf(0) }
    var turning by remember { mutableStateOf(false) }
    val ring = remember { Animatable(target.toFloat()) }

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
            ring.animateTo(target.toFloat(), spring(dampingRatio = 0.72f, stiffness = 520f))
        }
    }
    LaunchedEffect(turns) {
        if (turns > 0) {
            turning = true
            delay(TURNING_MILLIS)
            turning = false
        }
    }
    LaunchedEffect(state.homePresses) {
        val home = DialGeometry.targetFor(target, 0, count)
        if (home != target) {
            previous = DialGeometry.wrapIndex(target, count)
            target = home
        }
        turning = false
    }

    val selected = DialGeometry.wrapIndex(target, count)
    val slot = slots[selected]
    val today = slot == DialSlot.Today

    val turn: (Int) -> Unit = { steps ->
        if (steps != 0) {
            previous = selected
            target += steps
            turns++
        }
    }
    val activate: () -> Unit = {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        when (val what = activation(slot, state)) {
            is DialActivation.Launch -> actions.launch(what.app)
            DialActivation.OpenStyleSwitcher -> actions.openStyleSwitcher()
            DialActivation.RequestPermissions -> actions.requestPermissions()
            DialActivation.Refresh -> actions.refresh()
        }
    }
    val currentTurn by rememberUpdatedState(turn)
    val currentActivate by rememberUpdatedState(activate)
    val description = stringResource(R.string.style_dial_a11y_ring)

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(LauncherColors.Black)
            .rotaryDetents { step -> turn(step) }
            .pointerInput(count) {
                detectTapGestures { point ->
                    val side = min(size.width, size.height).toFloat()
                    val x = point.x - (size.width - side) / 2f
                    val y = point.y - (size.height - side) / 2f
                    when (val tap = DialGeometry.tapAt(x, y, side, count)) {
                        is DialTap.Turn -> {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            currentTurn(tap.steps)
                        }
                        DialTap.Activate -> currentActivate()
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
                onClick { currentActivate(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val side = min(constraints.maxWidth, constraints.maxHeight).toFloat()
        val u = side / DialGeometry.MOCK
        val sideDp = with(density) { side.toDp() }
        val iconDp = with(density) { (CENTER_ICON * u).toDp() }

        // One bitmap per app serves both the ring and the centre.
        val icons: List<ImageBitmap?> = slots.map { s ->
            if (s is DialSlot.App) key(s.key) { rememberAppIcon(s.app, iconDp) } else null
        }
        val textMeasurer = rememberTextMeasurer(cacheSize = 0)
        val painter = remember(u, slots, density) {
            val letter = TextStyle(fontFamily = LauncherType.Mono, fontSize = with(density) { (12f * u).toSp() })
            DialPainter(u, slots, textMeasurer, letter)
        }
        val light = remember(state.now, state.daylight) { lightArc(state.now.toLocalTime(), state.daylight) }
        val nowDegrees = if (state.daylight == null) null else RoundScreen.angleOf12h(state.now.hour, state.now.minute)
        val ambient = state.ambient

        Box(Modifier.requiredSize(sideDp)) {
            Canvas(Modifier.fillMaxSize()) {
                // Reading the animation here keeps a turn in the draw phase: no recomposition per frame.
                val position = ring.value
                with(painter) {
                    if (today) drawDaylight(light, nowDegrees)
                    drawRing(position, target, icons, browsing = !today, ambient = ambient)
                    drawRule(if (today) 222f else 198f)
                    if (!today) {
                        if (turning) drawPips(selected) else drawButton(ambient)
                        drawCenterGlyph(slot)
                        val remaining = target - position
                        if (previous != selected && abs(remaining) in 0.01f..1f) {
                            slots.getOrNull(previous)?.let {
                                drawOutgoing(it, icons.getOrNull(previous), 1f - abs(remaining), if (remaining >= 0f) 1 else -1)
                            }
                        }
                    }
                }
            }
            if (today) {
                TodayTexts(remember(state) { todayModel(state) }, u)
            } else {
                val model = remember(slot, state) { slotModel(slot, state) }
                if (model != null) {
                    SlotTexts(
                        slot = slot,
                        model = model,
                        icon = icons[selected],
                        position = if (turning) stringResource(R.string.style_dial_position, selected + 1, count) else null,
                        u = u,
                    )
                }
            }
        }
    }
}

/** Side of the selected app's icon, in mock units (the mockup's glyph at scale 2.3). */
private const val CENTER_ICON = 46f

private val Mono = TextStyle(fontFamily = LauncherType.Mono)
private val MonoSpaced = TextStyle(fontFamily = LauncherType.Mono, letterSpacing = 0.12.em)
private val Serif = TextStyle(fontFamily = LauncherType.Serif)
private val SerifItalic = TextStyle(fontFamily = LauncherType.Serif, fontStyle = FontStyle.Italic)

@Composable
private fun BoxScope.TodayTexts(model: TodayModel, u: Float) {
    val r = DialGeometry.DAY_RADIUS - 6f
    TextRow(AnnotatedString(model.date), 108f, DialGeometry.centerWidth(108f, r), 13f, u, MonoSpaced, DialColors.TextDim)
    TextRow(AnnotatedString(model.time), 178f, DialGeometry.centerWidth(178f, r, 80f), 80f, u, Serif, LauncherColors.Chalk, cap = 1.1f)
    TextRow(model.light.text(), 206f, DialGeometry.centerWidth(206f, r, 20f), 20f, u, SerifItalic, model.light.color(LauncherColors.Amber), cap = 1.2f)
    TextRow(model.agenda.text(), 245f, DialGeometry.centerWidth(245f, DialGeometry.DAY_RADIUS), 13f, u, Mono, model.agenda.color(DialColors.IconOn))
    TextRow(model.weather.text(), 265f, DialGeometry.centerWidth(265f, DialGeometry.DAY_RADIUS), 13f, u, Mono, model.weather.color(DialColors.IconOn))
    // The lowest row: as wide as the gap between the two ring icons below it.
    TextRow(model.battery.text(), 288f, 120f, 13f, u, MonoSpaced, model.battery.color(DialColors.TextDim), cap = 1.15f)
}

@Composable
private fun BoxScope.SlotTexts(slot: DialSlot, model: SlotModel, icon: ImageBitmap?, position: String?, u: Float) {
    val density = LocalDensity.current
    val r = 120f
    val title = model.title.string(LocalContext.current.resources)
    if (slot is DialSlot.App) {
        if (icon != null) {
            Image(
                bitmap = icon,
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset { IntOffset(0, ((112f - CENTER_ICON / 2f) * u).roundToInt()) }
                    .size(with(density) { (CENTER_ICON * u).toDp() }),
            )
        } else {
            // No icon (yet): the initial stands in for it.
            TextRow(AnnotatedString(title.take(1).uppercase()), 126f, 60f, 44f, u, SerifItalic, DialColors.IconOn, cap = 1f)
        }
    }
    val nameSize = DialType.nameSize(title)
    TextRow(AnnotatedString(title), 184f, DialGeometry.centerWidth(184f, r, nameSize), nameSize, u, SerifItalic, LauncherColors.Chalk, cap = 1.1f)
    TextRow(model.primary.text(), 220f, DialGeometry.centerWidth(220f, r, 14f), 14f, u, Mono, model.primary.color(LauncherColors.Chalk))
    model.secondary?.let {
        TextRow(it.text(), 240f, DialGeometry.centerWidth(240f, r), 13f, u, MonoSpaced, it.color(DialColors.TextDim))
    }
    if (position != null) {
        TextRow(AnnotatedString(position), 296f, 80f, 13f, u, MonoSpaced, DialColors.TextDim, cap = 1.15f)
    } else {
        TextRow(AnnotatedString(model.action.string(LocalContext.current.resources)), 283f, 76f, 14f, u, Mono, LauncherColors.Amber, cap = 1.2f)
    }
}

/**
 * One centred line of text with its baseline at [baseline] and at most [width] wide, both in mock
 * units; it ellipsizes instead of wrapping. [size] follows the system font scale up to [cap].
 */
@Composable
private fun BoxScope.TextRow(
    text: AnnotatedString, baseline: Float, width: Float, size: Float, u: Float,
    style: TextStyle, color: Color, cap: Float = 1.25f,
) {
    val density = LocalDensity.current
    val fontSize = with(density) { (size * u * DialType.fontMultiplier(fontScale, cap)).toSp() }
    val y = (baseline * u).roundToInt()
    Text(
        text = text,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .width(with(density) { (width * u).toDp() })
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val first = placeable[FirstBaseline]
                val ascent = if (first == AlignmentLine.Unspecified) placeable.height else first
                layout(placeable.width, placeable.height) { placeable.place(0, y - ascent) }
            },
        color = color,
        textAlign = TextAlign.Center,
        overflow = TextOverflow.Ellipsis,
        softWrap = false,
        maxLines = 1,
        style = style.copy(fontSize = fontSize),
    )
}

private fun DialLine.color(resting: Color): Color = when (tone) {
    DialTone.NORMAL -> resting
    DialTone.DIM -> DialColors.TextDim
    DialTone.WARN -> LauncherColors.Vermilion
    DialTone.OK -> LauncherColors.Teal
}

private fun DialText.string(resources: Resources): String = when (this) {
    is DialText.Plain -> value
    is DialText.Res -> if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args.toTypedArray())
}

/** The amber lead, then the parts joined with " · ". */
@Composable
private fun DialLine.text(): AnnotatedString {
    LocalConfiguration.current // re-resolve the strings when the configuration changes
    val resources = LocalContext.current.resources
    return remember(this, resources) {
        buildAnnotatedString {
            lead?.let {
                withStyle(SpanStyle(color = LauncherColors.Amber)) { append(it.string(resources)) }
                append(" · ")
            }
            parts.forEachIndexed { i, part ->
                if (i > 0) append(" · ")
                append(part.string(resources))
            }
        }
    }
}
