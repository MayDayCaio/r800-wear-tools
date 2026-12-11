package dev.caio.watchlauncher.style.atlas

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherType
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** Colours the mock-up adds to the shared palette. */
internal object AtlasColors {
    /** The Claude tab. */
    val Lavender = Color(0xFF9D8CFF)
    /** The acetate leaf over the sky: chalk at 8.5 %. */
    val Leaf = Color(0x16F4F1EA)
    val LeafEdge = Color(0x3DF4F1EA)
    val Hair = Color(0x2EF4F1EA)
    val Selected = Color(0x24F4F1EA)
    // Ambient tones of the mock-up: dimmed so the always-on screen stays calm.
    val AmbientTime = Color(0xFFD8D5CE)
    val AmbientDate = Color(0xFF9C8A5E)
    val AmbientAccent = Color(0xFFA3604A)
}

/**
 * Converts the mock-up's 360-unit design space to this screen. Geometry scales with the screen;
 * type scales too but never below a floor in sp, because 14 design px is under 2 mm on the watch.
 */
@Immutable
internal class AtlasMetrics(val unit: Dp) {
    fun d(designPx: Float): Dp = unit * designPx
    fun d(designPx: Float, floor: Dp): Dp = max(unit.value * designPx, floor.value).dp
    fun t(designPx: Float, floorSp: Float): TextUnit = max(designPx * unit.value, floorSp).sp

    val touch: Dp = 48.dp
}

/** Every text style of the leaves, built once per screen size. */
@Immutable
internal class AtlasType(m: AtlasMetrics) {
    private val sans = FontFamily.Default
    private val chalk = LauncherColors.Chalk
    private val dim = LauncherColors.ChalkDim

    val heading = TextStyle(fontFamily = LauncherType.Serif, fontStyle = FontStyle.Italic, fontSize = m.t(17f, 13f), lineHeight = 1.2.em, color = LauncherColors.Amber)
    val time = TextStyle(fontFamily = sans, fontWeight = FontWeight.Light, fontSize = m.t(74f, 30f), lineHeight = 0.95.em, letterSpacing = (-0.03).em, fontFeatureSettings = "tnum", color = chalk)
    val next = TextStyle(fontFamily = sans, fontSize = m.t(14.5f, 11.5f), lineHeight = 1.3.em, color = chalk)
    val stat = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = m.t(13.5f, 11f), lineHeight = 1.2.em, fontFeatureSettings = "tnum", color = chalk)
    val row = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = m.t(14f, 12.5f), lineHeight = 1.2.em, color = chalk)
    val rowLight = row.copy(fontWeight = FontWeight.Normal)
    val sub = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = m.t(11.5f, 10f), lineHeight = 1.25.em, color = dim)
    val key = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = m.t(11.5f, 9.5f), lineHeight = 1.2.em, letterSpacing = 0.06.em, color = dim)
    val value = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = m.t(24f, 17f), lineHeight = 1.15.em, letterSpacing = (-0.01).em, fontFeatureSettings = "tnum", color = chalk)
    val empty = TextStyle(fontFamily = LauncherType.Serif, fontStyle = FontStyle.Italic, fontSize = m.t(15f, 13f), lineHeight = 1.2.em, color = dim)
    val state = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = m.t(17f, 14f), lineHeight = 1.25.em, color = chalk)
    val mono = TextStyle(fontFamily = LauncherType.Mono, fontSize = m.t(12.5f, 9.5f), lineHeight = 1.3.em, color = chalk)
}

/**
 * Lays its single child out at its natural width and scales it down, as a picture, when that is
 * wider than the room there is. For one-line figures that must never wrap or clip (the clock).
 */
@Composable
internal fun FitWidth(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val placeable = measurables.first().measure(Constraints())
        val room = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
        val scale = if (placeable.width > room && placeable.width > 0) room.toFloat() / placeable.width else 1f
        val width = (placeable.width * scale).roundToInt().coerceIn(constraints.minWidth, max(constraints.minWidth, room))
        val height = ceil(placeable.height * scale).toInt()
        layout(width, height) {
            // The layer scales around its centre, so centring the unscaled child centres the scaled one.
            placeable.placeWithLayer((width - placeable.width) / 2, (height - placeable.height) / 2) {
                scaleX = scale
                scaleY = scale
            }
        }
    }
}

/**
 * Fills the room it is given and scales its single child down when the child is taller than that
 * (a large system font). [verticalBias] places it: -1 top, 0 centre, 1 bottom.
 */
@Composable
internal fun FitHeight(modifier: Modifier = Modifier, verticalBias: Float = 0f, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val measurable = measurables.first()
        val roomW = constraints.maxWidth
        val roomH = constraints.maxHeight
        val natural = measurable.minIntrinsicHeight(roomW)
        val scale = if (natural > roomH && natural > 0) max(roomH.toFloat() / natural, MIN_FIT_SCALE) else 1f
        // A scaled-down child is laid out on a wider canvas so it still spans the room after scaling.
        val childW = (roomW / scale).roundToInt()
        val placeable = measurable.measure(Constraints(minWidth = childW, maxWidth = childW))
        layout(roomW, roomH) {
            val scaledH = placeable.height * scale
            val top = (roomH - scaledH) * (1f + verticalBias) / 2f
            placeable.placeWithLayer((roomW - placeable.width) / 2, (top + scaledH / 2f - placeable.height / 2f).roundToInt()) {
                scaleX = scale
                scaleY = scale
            }
        }
    }
}

private const val MIN_FIT_SCALE = 0.5f
