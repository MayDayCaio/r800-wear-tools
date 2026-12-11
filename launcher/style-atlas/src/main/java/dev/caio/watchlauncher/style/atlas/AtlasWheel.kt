package dev.caio.watchlauncher.style.atlas

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.LauncherColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * "Todas las apps", on the whole round screen: every launchable app, then the style switcher.
 * It is a wheel (see [AppWheel]): the selected row rests in the middle at full size, in a pill,
 * with one fainter neighbour above and below. The bezel moves [selected] one row per click, a
 * drag turns the wheel freely, and a tap on any visible row acts on it.
 *
 * Above the first row sits the way back; it is not a stop of the wheel, so it costs no click.
 * [letter], when not null, is shown large over everything: the initial under a fast spin.
 */
@Composable
internal fun AllAppsWheel(
    entries: List<AllEntry>,
    selected: Int,
    letter: String?,
    appsTimedOut: Boolean,
    onSelect: (Int) -> Unit,
    onLaunch: (AppInfo) -> Unit,
    onBack: () -> Unit,
    onSwitcher: () -> Unit,
    onRetry: () -> Unit,
    type: AtlasType,
    m: AtlasMetrics,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val last = (entries.size - 1).coerceAtLeast(0)
    val latestLast by rememberUpdatedState(last)
    val latestSelect by rememberUpdatedState(onSelect)
    // Where the wheel is, in rows: equal to [selected] at rest, anything in between while it turns.
    val position = remember { mutableFloatStateOf(selected.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    val glide = remember { arrayOfNulls<Job>(1) }
    fun glideTo(target: Int) {
        glide[0]?.cancel()
        glide[0] = scope.launch {
            animate(position.floatValue, target.toFloat(), animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) { value, _ ->
                position.floatValue = value
            }
        }
    }
    LaunchedEffect(selected) {
        if (!dragging && position.floatValue != selected.toFloat()) glideTo(selected)
    }
    val middle by remember { derivedStateOf { position.floatValue.roundToInt() } }
    val pitch = with(LocalDensity.current) { m.d(DRAG_PITCH).toPx() }
    val empty = entries.none { it is AllEntry.App }

    Box(
        modifier
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { delta ->
                    glide[0]?.cancel()
                    position.floatValue = (position.floatValue - delta / pitch).coerceIn(-OVERSCROLL, latestLast + OVERSCROLL)
                },
                onDragStarted = { dragging = true },
                onDragStopped = { velocity ->
                    dragging = false
                    // A flick carries the wheel on for a few rows.
                    val target = (position.floatValue - velocity * FLING_SECONDS / pitch).roundToInt().coerceIn(0, latestLast)
                    latestSelect(target)
                    glideTo(target)
                },
            )
            .drawBehind {
                val k = size.minDimension / AtlasGeometry.DESIGN
                // The pill the selected row rests in.
                drawRoundRect(
                    AtlasColors.Selected,
                    topLeft = Offset(center.x - PILL_WIDTH * k / 2f, center.y - PILL_HEIGHT * k / 2f),
                    size = Size(PILL_WIDTH * k, PILL_HEIGHT * k),
                    cornerRadius = CornerRadius(PILL_HEIGHT * k / 2f),
                )
                // Where the wheel is in the whole list: a short arc on the right edge of the glass.
                if (latestLast > 0) {
                    val r = SCROLL_RADIUS * k
                    val box = Offset(center.x - r, center.y - r)
                    val boxSize = Size(r * 2f, r * 2f)
                    val stroke = Stroke(SCROLL_WIDTH * k, cap = StrokeCap.Round)
                    drawArc(AtlasColors.Hair, -SCROLL_SWEEP / 2f, SCROLL_SWEEP, useCenter = false, topLeft = box, size = boxSize, style = stroke)
                    val thumb = (SCROLL_SWEEP / (latestLast + 1)).coerceAtLeast(SCROLL_THUMB_MIN)
                    val at = (position.floatValue / latestLast).coerceIn(0f, 1f)
                    drawArc(LauncherColors.Chalk, -SCROLL_SWEEP / 2f + (SCROLL_SWEEP - thumb) * at, thumb, useCenter = false, topLeft = box, size = boxSize, alpha = 0.8f, style = stroke)
                }
            },
    ) {
        Layout(
            content = {
                for (index in (middle - AppWheel.WINDOW)..(middle + AppWheel.WINDOW)) {
                    // Only the row in the pill and its two neighbours can be seen, so only they can be tapped.
                    val reachable = abs(index - middle) <= 1
                    if (index == -1) {
                        // With no app to list, the note above the wheel says so (see below) and nothing leads back by touch but a swipe.
                        if (!empty) key("atlas:head") { Box(Modifier.layoutId(index)) { WheelBack(reachable, onBack, type, m) } }
                    } else if (index in entries.indices) {
                        val entry = entries[index]
                        key(entry.key) {
                            Box(Modifier.layoutId(index)) {
                                when (entry) {
                                    is AllEntry.App -> WheelRow(entry.app.label, reachable, type, m, onClick = { onLaunch(entry.app) }) { AppIcon(entry.app, m.d(WHEEL_ICON), type) }
                                    AllEntry.Switcher -> WheelRow(stringResource(R.string.style_atlas_apps_switcher), reachable, type, m, onClick = onSwitcher) { SwitcherIcon(m) }
                                }
                            }
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) { measurables, constraints ->
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val k = minOf(width, height) / AtlasGeometry.DESIGN
            val rowHeight = (AppWheel.ROW_HEIGHT * k).roundToInt()
            val row = Constraints.fixed(width, rowHeight)
            val placeables = measurables.map { it.measure(row) }
            layout(width, height) {
                // Read here, so a turning wheel only re-places its rows.
                val at = position.floatValue
                for (i in placeables.indices) {
                    val d = (measurables[i].layoutId as Int) - at
                    placeables[i].placeWithLayer(0, ((height - rowHeight) / 2f + AppWheel.offset(d) * k).roundToInt()) {
                        val s = AppWheel.scale(d)
                        scaleX = s
                        scaleY = s
                        alpha = AppWheel.alpha(d)
                    }
                }
            }
        }

        if (empty) WheelNote(appsTimedOut, onRetry, type, m, Modifier.align(Alignment.TopCenter))

        // The initial of the row under a fast spin: at that speed nobody reads names.
        val shownLetter = remember { arrayOf("") }
        if (letter != null) shownLetter[0] = letter
        val letterAlpha by animateFloatAsState(if (letter != null) 1f else 0f, tween(LETTER_FADE_MILLIS), label = "letter")
        if (letterAlpha > 0f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = letterAlpha }.background(LauncherColors.Black.copy(alpha = 0.78f)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(m.d(LETTER_DISC)).background(AtlasColors.Selected, CircleShape), contentAlignment = Alignment.Center) {
                    Text(shownLetter[0], style = type.letter, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** One row of the wheel: a mark and a name, as wide as the glass is at the pill. */
@Composable
private fun WheelRow(label: String, enabled: Boolean, type: AtlasType, m: AtlasMetrics, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxSize()
            .padding(start = m.d(ROW_START), end = m.d(ROW_END))
            .clip(RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = m.d(12f), end = m.d(8f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Spacer(Modifier.width(m.d(13f)))
        // A long name wraps once before it is cut: two lines still fit the row.
        Text(label, style = type.app, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

/** Above the first row: the way back to the tabs, by touch. (By bezel: one click back from the first row.) */
@Composable
private fun WheelBack(enabled: Boolean, onBack: () -> Unit, type: AtlasType, m: AtlasMetrics) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(
            // It is only ever tapped as the row above the selected one, at 0.85 of its size: the padding keeps it 64 px tall there.
            Modifier.clip(RoundedCornerShape(50)).clickable(enabled = enabled, onClick = onBack).padding(horizontal = m.d(26f), vertical = m.d(26f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(m.s(14f), m.s(22f))) {
                val w = size.width * 0.2f
                drawLine(AtlasColors.Muted, Offset(size.width * 0.8f, size.height * 0.18f), Offset(size.width * 0.2f, size.height * 0.5f), w, StrokeCap.Round)
                drawLine(AtlasColors.Muted, Offset(size.width * 0.2f, size.height * 0.5f), Offset(size.width * 0.8f, size.height * 0.82f), w, StrokeCap.Round)
            }
            Spacer(Modifier.width(m.d(8f)))
            Text(stringResource(R.string.style_atlas_apps_back), style = type.app, color = AtlasColors.Muted, maxLines = 1, softWrap = false)
        }
    }
}

/** Above the style switcher when there is not one app to list: why, and what to do about it. At full size, not a row of the wheel. */
@Composable
private fun WheelNote(timedOut: Boolean, onRetry: () -> Unit, type: AtlasType, m: AtlasMetrics, modifier: Modifier = Modifier) {
    Column(
        modifier
            .padding(top = m.d(NOTE_TOP))
            .clip(RoundedCornerShape(m.d(20f)))
            .then(if (timedOut) Modifier.clickable(onClick = onRetry) else Modifier)
            .padding(horizontal = m.d(18f), vertical = m.d(8f)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(if (timedOut) R.string.style_atlas_apps_none else R.string.style_atlas_apps_loading), style = type.body, color = AtlasColors.Muted, maxLines = 1, textAlign = TextAlign.Center)
        if (timedOut) Text(stringResource(R.string.style_atlas_retry), style = type.body, color = LauncherColors.Amber, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** Half-filled disc: "appearance". */
@Composable
private fun SwitcherIcon(m: AtlasMetrics) {
    Canvas(Modifier.size(m.d(WHEEL_ICON))) {
        val r = size.minDimension / 2f
        val w = size.minDimension * 0.05f
        drawCircle(AtlasColors.Muted, r * 0.66f, style = Stroke(w))
        drawArc(AtlasColors.Muted, 90f, 180f, useCenter = true, topLeft = Offset(r * 0.34f, r * 0.34f), size = Size(r * 1.32f, r * 1.32f))
    }
}

// All in design px unless said otherwise.
private const val WHEEL_ICON = 44f
private const val ROW_START = 24f
private const val ROW_END = 38f
private const val PILL_WIDTH = 316f
private const val PILL_HEIGHT = 80f
/** Finger travel that turns the wheel by one row. */
private const val DRAG_PITCH = 80f
/** How far past either end a drag may pull the wheel, in rows. */
private const val OVERSCROLL = 0.35f
/** How long a flick's speed is taken to last. */
private const val FLING_SECONDS = 0.14f
private const val SCROLL_RADIUS = 172f
private const val SCROLL_WIDTH = 4f
/** Degrees of the scroll arc, centred on 3 o'clock. */
private const val SCROLL_SWEEP = 44f
private const val SCROLL_THUMB_MIN = 9f
private const val LETTER_DISC = 148f
/** Top of the note shown over an empty wheel. */
private const val NOTE_TOP = 52f
private const val LETTER_FADE_MILLIS = 120
