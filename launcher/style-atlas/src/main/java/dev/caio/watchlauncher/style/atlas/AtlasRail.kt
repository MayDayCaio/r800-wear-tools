package dev.caio.watchlauncher.style.atlas

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import dev.caio.watchlauncher.core.LauncherColors
import kotlin.math.min

internal fun AtlasTab.color(): Color = when (this) {
    AtlasTab.HOY -> LauncherColors.Chalk
    AtlasTab.AGENDA -> LauncherColors.Amber
    AtlasTab.DIA -> LauncherColors.Teal
    AtlasTab.APPS -> AtlasColors.Rose
    AtlasTab.CLAUDE -> AtlasColors.Lavender
}

/** Everything the rail needs per tab, computed once per screen size so drawing allocates nothing. */
private class RailTab(
    val arc: TabArc,
    val flipped: Boolean,
    val label: String,
    /** The tab's own colour: the fill when active, the label when idle. */
    val color: Color,
    /** The idle band: the same hue, dark, so the full-colour label on it reads in sunlight. */
    val idleFill: Color,
    /** Where an active tab's fill and label settle a moment after it was chosen. */
    val restFill: Color,
    val restInk: Color,
    val activeTextSize: Float,
    val idleTextSize: Float,
    val path: android.graphics.Path = android.graphics.Path(),
    val box: RectF = RectF(),
)

/**
 * The backdrop: the atlas's star field and the tab rail on the right edge. Everything that moves
 * is read while drawing, so a turn of the bezel repaints without recomposing:
 * [weight] is how active a tab is (0 idle, 1 active, between the two during a turn),
 * [settle] goes from 0 (just chosen, full colour) to 1 (at rest), [visibility] fades the whole
 * backdrop out for the full-screen app list, and [dim] takes the rail down at night.
 * [labels] are the tab names in [AtlasTab] order, already in upper case.
 */
@Composable
internal fun AtlasBackdrop(
    weight: (AtlasTab) -> Float,
    settle: () -> Float,
    visibility: () -> Float,
    dim: Float,
    labels: List<String>,
    modifier: Modifier = Modifier,
) {
    val stars = remember { AtlasGeometry.starField() }
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
            textAlign = Paint.Align.CENTER
        }
    }
    Spacer(
        modifier.drawWithCache {
            val side = min(size.width, size.height)
            val k = side / AtlasGeometry.DESIGN
            val origin = Offset((size.width - side) / 2f, (size.height - side) / 2f)
            val centre = Offset(size.width / 2f, size.height / 2f)
            val outer = AtlasGeometry.RAIL_OUTER_RADIUS * k
            val activeWidth = AtlasGeometry.ACTIVE_WIDTH * k
            val idleWidth = AtlasGeometry.IDLE_WIDTH * k

            val tabs = AtlasTab.entries.map { tab ->
                val arc = AtlasGeometry.arcOf(tab)
                val label = labels.getOrElse(tab.ordinal) { tab.name }
                val color = tab.color()
                val hoy = tab == AtlasTab.HOY
                RailTab(
                    arc = arc,
                    flipped = AtlasGeometry.labelFlipped(tab),
                    label = label,
                    color = color,
                    idleFill = color.copy(alpha = IDLE_FILL).compositeOver(LauncherColors.Black),
                    restFill = if (hoy) AtlasColors.HoyRest else color,
                    restInk = if (hoy) color else AtlasColors.TabInk,
                    activeTextSize = labelSize(paint, label, ACTIVE_TEXT * k, outer - activeWidth / 2f, arc.sweep - LABEL_MARGIN),
                    idleTextSize = labelSize(paint, label, IDLE_TEXT * k, outer - idleWidth / 2f, arc.sweep - LABEL_MARGIN),
                )
            }

            val order = AtlasTab.entries
            val starXs = FloatArray(stars.size) { origin.x + stars[it].x * k }
            val starYs = FloatArray(stars.size) { origin.y + stars[it].y * k }
            val starRs = FloatArray(stars.size) { stars[it].radius * k }

            onDrawBehind {
                val shown = visibility().coerceIn(0f, 1f)
                if (shown <= 0f) return@onDrawBehind
                for (i in starXs.indices) {
                    drawCircle(LauncherColors.Chalk, starRs[i], Offset(starXs[i], starYs[i]), alpha = stars[i].alpha * shown)
                }
                val settled = settle().coerceIn(0f, 1f)
                for (i in tabs.indices) {
                    val tab = tabs[i]
                    val w = weight(order[i]).coerceIn(0f, 1f)
                    val width = idleWidth + (activeWidth - idleWidth) * w
                    val radius = outer - width / 2f
                    val activeFill = lerp(tab.color, tab.restFill, settled)
                    val activeInk = lerp(AtlasColors.TabInk, tab.restInk, settled)
                    drawArc(
                        // Dimmed towards black, not made translucent: the band stays a solid shape.
                        color = lerp(LauncherColors.Black, lerp(tab.idleFill, activeFill, w), dim),
                        startAngle = tab.arc.start - 90f,
                        sweepAngle = tab.arc.sweep,
                        useCenter = false,
                        topLeft = Offset(centre.x - radius, centre.y - radius),
                        size = Size(radius * 2f, radius * 2f),
                        alpha = shown,
                        style = Stroke(width),
                    )
                    val textSize = tab.idleTextSize + (tab.activeTextSize - tab.idleTextSize) * w
                    paint.textSize = textSize
                    // At night the bands lose more light than their labels, which must still be read.
                    paint.color = lerp(LauncherColors.Black, lerp(tab.color, activeInk, w), (1f + dim) / 2f).copy(alpha = shown).toArgb()
                    // The label sits in the middle of the band. A clockwise path grows letters
                    // outwards, a counter-clockwise one inwards: hence the half capital either way.
                    val half = textSize * CAP_HEIGHT / 2f
                    val r = if (tab.flipped) radius + half else radius - half
                    tab.box.set(centre.x - r, centre.y - r, centre.x + r, centre.y + r)
                    tab.path.rewind()
                    if (tab.flipped) tab.path.addArc(tab.box, tab.arc.end - 90f, -tab.arc.sweep)
                    else tab.path.addArc(tab.box, tab.arc.start - 90f, tab.arc.sweep)
                    drawIntoCanvas { it.nativeCanvas.drawTextOnPath(tab.label, tab.path, 0f, 0f, paint) }
                }
            }
        },
    )
}

/** The largest size up to [desired] at which [label] fits an arc of [sweepDegrees] at [radius]. */
private fun labelSize(paint: Paint, label: String, desired: Float, radius: Float, sweepDegrees: Float): Float {
    paint.textSize = desired
    val available = Math.toRadians(sweepDegrees.toDouble()).toFloat() * radius
    return fitTextSize(desired, paint.measureText(label), available)
}

/** Height of a Roboto capital relative to the text size. */
private const val CAP_HEIGHT = 0.71f
/** Label sizes in design px: 13 px is the smallest capital that survives sunlight on this screen. */
private const val ACTIVE_TEXT = 15f
private const val IDLE_TEXT = 13f
/** Degrees of an arc kept free at the ends of its label. */
private const val LABEL_MARGIN = 6f
/** How much of its colour an idle band keeps. */
private const val IDLE_FILL = 0.24f
