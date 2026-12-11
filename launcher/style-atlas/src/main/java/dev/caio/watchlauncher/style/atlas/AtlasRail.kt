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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import dev.caio.watchlauncher.core.LauncherColors
import kotlin.math.min

internal fun AtlasTab.color(): Color = when (this) {
    AtlasTab.HOY -> LauncherColors.Chalk
    AtlasTab.AGENDA -> LauncherColors.Amber
    AtlasTab.SALUD -> LauncherColors.Teal
    AtlasTab.APPS -> LauncherColors.Vermilion
    AtlasTab.CLAUDE -> AtlasColors.Lavender
}

/** Everything the rail needs per tab, computed once per screen size so drawing allocates nothing. */
private class RailTab(
    val startAngle: Float,
    val sweep: Float,
    val color: Color,
    val idleColor: Color,
    val label: String,
    val activePath: android.graphics.Path,
    val idlePath: android.graphics.Path,
    val activeTextSize: Float,
    val idleTextSize: Float,
    val activeInk: Int,
    val idleInk: Int,
    val ambientIdleInk: Int,
    val ambientActiveColor: Color,
    val ambientIdleColor: Color,
)

/**
 * The backdrop: the atlas's star field and the tab rail on the right edge, as in the mock-up's two
 * SVG layers. [active] is read while drawing, so a tab change repaints without recomposing.
 * [labels] are the tab names in [AtlasTab] order, already in upper case.
 */
@Composable
internal fun AtlasBackdrop(active: () -> AtlasTab, ambient: Boolean, labels: List<String>, modifier: Modifier = Modifier) {
    val stars = remember { AtlasGeometry.starField() }
    val density = LocalDensity.current
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
    }
    Spacer(
        modifier.drawWithCache {
            val side = min(size.width, size.height)
            val k = side / AtlasGeometry.DESIGN
            val origin = Offset((size.width - side) / 2f, (size.height - side) / 2f)
            val centre = Offset(size.width / 2f, size.height / 2f)

            // Label sizes follow the mock-up but never drop under a readable floor on the watch.
            val fontScale = density.fontScale.coerceIn(1f, 1.15f)
            val activeText = maxOf(12.5f * k, 8.5f * density.density * fontScale)
            val idleText = maxOf(10.5f * k, 7f * density.density * fontScale)

            val tabs = AtlasTab.entries.map { tab ->
                val arc = AtlasGeometry.arcOf(tab)
                val label = labels.getOrElse(tab.ordinal) { tab.name }
                val activeSize = labelSize(paint, label, activeText, AtlasGeometry.ACTIVE_RADIUS * k, arc.sweep - 5f)
                val idleSize = labelSize(paint, label, idleText, AtlasGeometry.IDLE_RADIUS * k, arc.sweep - 5f)
                val color = tab.color()
                RailTab(
                    startAngle = arc.start - 90f,
                    sweep = arc.sweep,
                    color = color,
                    idleColor = color.copy(alpha = 0.42f),
                    label = label,
                    activePath = labelPath(centre, AtlasGeometry.ACTIVE_RADIUS * k, activeSize, arc),
                    idlePath = labelPath(centre, AtlasGeometry.IDLE_RADIUS * k, idleSize, arc),
                    activeTextSize = activeSize,
                    idleTextSize = idleSize,
                    activeInk = LauncherColors.Black.toArgb(),
                    idleInk = color.copy(alpha = 0.85f).toArgb(),
                    ambientIdleInk = color.copy(alpha = 0.6f).toArgb(),
                    ambientActiveColor = color.copy(alpha = 0.8f),
                    ambientIdleColor = color.copy(alpha = 0.35f),
                )
            }

            val starXs = FloatArray(stars.size) { origin.x + stars[it].x * k }
            val starYs = FloatArray(stars.size) { origin.y + stars[it].y * k }
            val starRs = FloatArray(stars.size) { stars[it].radius * k }
            val starColors = Array(stars.size) { LauncherColors.Chalk.copy(alpha = stars[it].alpha) }

            val activeStroke = Stroke(AtlasGeometry.ACTIVE_WIDTH * k)
            val idleStroke = Stroke(AtlasGeometry.IDLE_WIDTH * k)
            val ambientActiveStroke = Stroke(2f * k)
            val ambientIdleStroke = Stroke(1.2f * k)
            val activeBox = arcBox(centre, AtlasGeometry.ACTIVE_RADIUS * k)
            val idleBox = arcBox(centre, AtlasGeometry.IDLE_RADIUS * k)
            val activeBoxSize = Size(AtlasGeometry.ACTIVE_RADIUS * k * 2f, AtlasGeometry.ACTIVE_RADIUS * k * 2f)
            val idleBoxSize = Size(AtlasGeometry.IDLE_RADIUS * k * 2f, AtlasGeometry.IDLE_RADIUS * k * 2f)

            onDrawBehind {
                if (!ambient) {
                    for (i in starXs.indices) {
                        drawCircle(starColors[i], starRs[i], Offset(starXs[i], starYs[i]))
                    }
                }
                val current = active()
                for (i in tabs.indices) {
                    val tab = tabs[i]
                    val isActive = i == current.ordinal
                    drawArc(
                        color = when {
                            ambient -> if (isActive) tab.ambientActiveColor else tab.ambientIdleColor
                            isActive -> tab.color
                            else -> tab.idleColor
                        },
                        startAngle = tab.startAngle,
                        sweepAngle = tab.sweep,
                        useCenter = false,
                        topLeft = if (isActive) activeBox else idleBox,
                        size = if (isActive) activeBoxSize else idleBoxSize,
                        style = when {
                            ambient -> if (isActive) ambientActiveStroke else ambientIdleStroke
                            isActive -> activeStroke
                            else -> idleStroke
                        },
                    )
                    paint.textSize = if (isActive) tab.activeTextSize else tab.idleTextSize
                    paint.color = when {
                        ambient -> if (isActive) tab.idleInk else tab.ambientIdleInk
                        isActive -> tab.activeInk
                        else -> tab.idleInk
                    }
                    drawIntoCanvas {
                        it.nativeCanvas.drawTextOnPath(tab.label, if (isActive) tab.activePath else tab.idlePath, 0f, 0f, paint)
                    }
                }
            }
        },
    )
}

private fun arcBox(centre: Offset, radius: Float) = Offset(centre.x - radius, centre.y - radius)

/** The largest size up to [desired] at which [label] fits an arc of [sweepDegrees] at [radius]. */
private fun labelSize(paint: Paint, label: String, desired: Float, radius: Float, sweepDegrees: Float): Float {
    paint.textSize = desired
    val available = Math.toRadians(sweepDegrees.toDouble()).toFloat() * radius
    return fitTextSize(desired, paint.measureText(label), available)
}

/**
 * The baseline a label runs along: clockwise, 3 degrees into the tab, and sunk by half a capital
 * so the letters sit in the middle of the band (they grow outwards from a clockwise path).
 */
private fun labelPath(centre: Offset, bandRadius: Float, textSize: Float, arc: TabArc): android.graphics.Path {
    val r = bandRadius - textSize * CAP_HEIGHT / 2f
    return android.graphics.Path().apply {
        addArc(RectF(centre.x - r, centre.y - r, centre.x + r, centre.y + r), arc.start + 3f - 90f, arc.sweep - 3f)
    }
}

/** Height of a Roboto capital relative to the text size. */
private const val CAP_HEIGHT = 0.71f
