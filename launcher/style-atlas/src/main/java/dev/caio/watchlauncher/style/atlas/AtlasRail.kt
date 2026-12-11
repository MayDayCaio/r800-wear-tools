package dev.caio.watchlauncher.style.atlas

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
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
import androidx.compose.ui.platform.LocalContext
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.R as CoreR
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
    val resources = LocalContext.current.resources
    val paint = remember(resources) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            // Radio Canada at its heaviest: the labels are small capitals on a narrow band.
            typeface = runCatching {
                val bold = Font.Builder(resources, CoreR.font.radio_canada_vf).setFontVariationSettings("'wght' 700, 'wdth' 100").build()
                Typeface.CustomFallbackBuilder(FontFamily.Builder(bold).build()).build()
            }.getOrNull() ?: Typeface.DEFAULT_BOLD
            letterSpacing = LABEL_TRACKING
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
                    // At night the bands lose more light than their labels, which must still be read:
                    // an idle band goes down to [dim] under a label that keeps nearly all its colour,
                    // and the active band, which carries dark ink, only half as far.
                    val soft = (1f + dim) / 2f
                    val bandDim = dim + (soft - dim) * w
                    val labelDim = 1f - (1f - dim) * (IDLE_LABEL_DIM + (0.5f - IDLE_LABEL_DIM) * w)
                    drawArc(
                        // Dimmed towards black, not made translucent: the band stays a solid shape.
                        color = lerp(LauncherColors.Black, lerp(tab.idleFill, activeFill, w), bandDim),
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
                    paint.color = lerp(LauncherColors.Black, lerp(tab.color, activeInk, w), labelDim).copy(alpha = shown).toArgb()
                    // The label sits in the middle of the band. A clockwise path grows letters
                    // outwards, a counter-clockwise one inwards: hence the half capital either way.
                    val half = textSize * CAP_HEIGHT / 2f
                    // An idle label that reads clockwise sits a pixel nearer the centre, so an accent
                    // ("DÍA") stays inside its narrow band.
                    val r = if (tab.flipped) radius + half else radius - half - IDLE_INSET * k * (1f - w)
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

/** Height of a Radio Canada capital relative to the text size. */
private const val CAP_HEIGHT = 0.69f
/**
 * Label sizes in design px, as large as the bands allow: capitals 16 px tall on the 30 px active
 * band (the 12 sp floor of running text, with the accent of "DÍA" still inside) and 11 px on the
 * 16 px idle one, which cannot take more: hence the heaviest weight.
 */
private const val ACTIVE_TEXT = 23f
private const val IDLE_TEXT = 16f
/** Design px an idle clockwise label is moved towards the centre of the watch. */
private const val IDLE_INSET = 1f
/** In em. Less than a small capital usually gets: the size was worth more than the air. */
private const val LABEL_TRACKING = 0.05f
/** Degrees of an arc kept free at the ends of its label. */
private const val LABEL_MARGIN = 6f
/** Share of the night dimming an idle label takes (an active one takes half): its 16 px letters need 4.5:1 on the dimmed band. */
private const val IDLE_LABEL_DIM = 0.25f
/** How much of its colour an idle band keeps. */
private const val IDLE_FILL = 0.24f
