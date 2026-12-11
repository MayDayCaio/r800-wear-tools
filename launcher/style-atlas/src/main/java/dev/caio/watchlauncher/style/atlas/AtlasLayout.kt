package dev.caio.watchlauncher.style.atlas

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.R as CoreR
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** Colours the style adds to the shared palette. */
internal object AtlasColors {
    /** The Claude tab. */
    val Lavender = Color(0xFF9D8CFF)
    /** The Apps tab. Not the shared vermilion: that one is kept for warnings alone. */
    val Rose = Color(0xFFF78FB3)
    /** The "Hoy" tab at rest: its cream at a third of the light, so the time leads, not the tab. */
    val HoyRest = Color(0xFF5A5850)
    /** Ink on a tab drawn in its full colour. */
    val TabInk = Color(0xFF0B0F1C)
    /**
     * The leaf: almost black, so its 50 000 px cost next to nothing on the AMOLED; the blue edge
     * and the stars around it are what set it off from the ground.
     */
    val Leaf = Color(0xFF0E1326)
    val LeafEdge = Color(0xFF3B4F8F)
    val Hair = Color(0x33F4F1EA)
    /** Secondary text on the leaf (a cool grey; the shared warm grey turns muddy on blue). */
    val Muted = Color(0xFFC9C6D6)
    /** The pill behind the selected row of the full app list. */
    val Selected = Color(0xFF1B2240)
    // Always-on screen: greys only.
    val AmbientTime = Color(0xFFFFFFFF)
    val AmbientDate = Color(0xFF9A9A9A)
    val AmbientText = Color(0xFFC8C8C8)
}

/**
 * Converts the 360-unit design space to this screen. On the watch (192 dp wide at 300 dpi) one
 * design unit is exactly one physical pixel. Text that carries data is never under 22 of them
 * (12 sp there): the mock-up's 13 px was half the size a wrist needs.
 *
 * [fontScale] is the system font scale the leaves honour (already capped).
 */
@Immutable
internal class AtlasMetrics(val unit: Dp, val fontScale: Float) {
    fun d(designPx: Float): Dp = unit * designPx
    fun d(designPx: Float, floor: Dp): Dp = max(unit.value * designPx, floor.value).dp
    /** Type that follows the system font scale. */
    fun t(designPx: Float): TextUnit = (designPx * unit.value).sp
    /** Type of a fixed physical size, whatever the font scale: floors, and the clock. */
    fun fixed(designPx: Float): TextUnit = (designPx * unit.value / fontScale).sp

    /** A measure that goes with scaled text (an icon beside a figure, the gap under a line). */
    fun s(designPx: Float): Dp = unit * (designPx * fontScale)

    /** Height of anything tappable: 64 physical px on the watch, a third of its screen. */
    val touch: Dp = d(64f, 32.dp)

    override fun equals(other: Any?): Boolean = other is AtlasMetrics && other.unit == unit && other.fontScale == fontScale
    override fun hashCode(): Int = unit.hashCode() * 31 + fontScale.hashCode()
}

/** The smallest size, in design px, of any text that carries data. */
internal const val TEXT_FLOOR = 22f

/** Every text style of the leaves, built once per screen size and font scale. */
@Immutable
internal class AtlasType(m: AtlasMetrics) {
    private val sans = FontFamily.Default
    private val chalk = LauncherColors.Chalk
    private val muted = AtlasColors.Muted

    /** The date. Cormorant with lining figures: its old-style "11" reads as "II" at this size. */
    val heading = TextStyle(fontFamily = AtlasFonts.Serif, fontStyle = FontStyle.Italic, fontWeight = FontWeight.SemiBold, fontSize = m.t(25f), lineHeight = 1.05.em, fontFeatureSettings = "lnum", color = LauncherColors.Amber)
    /** Laid out by [FigureLine], which ignores the line box, so no line height is set. It shrinks as the font scale grows. */
    val time = TextStyle(fontFamily = AtlasFonts.Clock, fontWeight = FontWeight.Light, fontSize = m.fixed(clockSize(m.fontScale)), letterSpacing = (-0.03).em, color = chalk)
    /** The next event's title on "Hoy". */
    val title = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = m.t(26f), lineHeight = 1.15.em, color = chalk)
    /** Running text: countdowns, notes, calls to action. */
    val body = TextStyle(fontFamily = sans, fontSize = m.t(22f), lineHeight = 1.18.em, fontFeatureSettings = "tnum", color = chalk)
    val stat = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = m.t(22f), lineHeight = 1.18.em, fontFeatureSettings = "tnum", color = chalk)
    /** Agenda rows: the time, then the title. */
    val rowTime = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = m.t(24f), lineHeight = 1.15.em, fontFeatureSettings = "tnum", color = chalk)
    val rowTitle = TextStyle(fontFamily = sans, fontSize = m.t(24f), lineHeight = 1.15.em, color = chalk)
    /** Units, places and other second-rank words. */
    val small = TextStyle(fontFamily = sans, fontSize = m.t(20f), lineHeight = 1.2.em, fontFeatureSettings = "tnum", color = muted)
    /** Names of measures, in upper case. */
    val key = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = m.t(18f), lineHeight = 1.2.em, letterSpacing = 0.08.em, color = muted)
    val value = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = m.t(34f), lineHeight = 1.12.em, letterSpacing = (-0.01).em, fontFeatureSettings = "tnum", color = chalk)
    val hero = value.copy(fontSize = m.t(48f), lineHeight = 1.08.em)
    /** An app's name in the 2 x 2 block, and in the full list. */
    val cell = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = m.t(20f), lineHeight = 1.15.em, color = chalk)
    val app = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = m.t(24f), lineHeight = 1.12.em, color = chalk)
    /** Addresses and states of the developer rows. */
    val tech = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = m.t(22f), lineHeight = 1.18.em, fontFeatureSettings = "tnum", color = chalk)
    /** The capital shown while the bezel spins through the app list. */
    val letter = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = m.fixed(76f), color = chalk)
}

/**
 * The clock's own digits, 2 kB per file: only `0-9`, `:` and space.
 *
 * The mock-up sets the time in Roboto Flex 300 at its display optical size, whose stems are about
 * 3.4 px at this size: between Roboto Thin and Light. The watch's system sans has neither (the
 * first build came out regular), so the style brings its own: [Clock] is Roboto Light with the
 * stems taken down to 3.4 px, and the ambient cut is Roboto Thin brought up to 2.3 px so it stays
 * visible when dimmed. Made with `style-atlas/tools/reweight_clock_font.py`.
 */
internal object AtlasFonts {
    val Clock = FontFamily(
        Font(R.font.style_atlas_clock, FontWeight.Light),
        Font(R.font.style_atlas_clock_ambient, FontWeight.Thin),
    )

    /**
     * The shared Cormorant italic at sturdier weights. It is a variable font whose default is its
     * lightest (300): fine for a 56 px clock, too frail for 20 px amber on blue. The mock-up's
     * serif (Roboto Serif) is much darker; these cuts bring the atlas's headings back to that colour.
     */
    @OptIn(ExperimentalTextApi::class)
    val Serif = FontFamily(
        Font(CoreR.font.cormorant_italic, FontWeight.Medium, FontStyle.Italic, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(CoreR.font.cormorant_italic, FontWeight.SemiBold, FontStyle.Italic, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    )
}

/**
 * Lays its single child out at its natural width and scales it down, as a picture, when that is
 * wider than the room there is. For one-line figures that must never wrap or clip (the clock).
 */
@Composable
internal fun FitWidth(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val placeable = measurables.first().measure(Constraints(maxHeight = constraints.maxHeight))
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
 * One line of lining figures whose box is exactly the figures: as tall as their capital height
 * (a font's line box adds a third of that again above and below, which made the date and the next
 * event float away from the clock). Scales down, as a picture, when wider than the room there is.
 * [capRatio] is the figures' height over the font size.
 */
@Composable
internal fun FigureLine(fontSize: TextUnit, capRatio: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val placeable = measurables.first().measure(Constraints())
        val room = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
        val scale = if (placeable.width > room && placeable.width > 0) room.toFloat() / placeable.width else 1f
        val cap = fontSize.toPx() * capRatio
        val baseline = placeable[FirstBaseline].let { if (it == AlignmentLine.Unspecified) placeable.height else it }
        val width = (placeable.width * scale).roundToInt().coerceIn(constraints.minWidth, max(constraints.minWidth, room))
        layout(width, ceil(cap * scale).toInt()) {
            placeable.placeWithLayer(0, 0) {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                translationY = -(baseline - cap) * scale
            }
        }
    }
}

/** Height of Roboto's figures over its font size (1456 / 2048). */
internal const val CLOCK_CAP_RATIO = 0.711f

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

/**
 * A centred row of items [spacing] apart. When they do not fit it is squeezed, as a picture, down
 * to [minScale]; past that the trailing items are left out, so what remains stays readable.
 * Put the items in order of importance.
 */
@Composable
internal fun DropToFitRow(spacing: Dp, minScale: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val placeables = measurables.map { it.measure(Constraints()) }
        val gap = spacing.roundToPx()
        val natural = { count: Int -> placeables.take(count).sumOf { it.width } + gap * (count - 1).coerceAtLeast(0) }
        val room = if (constraints.hasBoundedWidth) constraints.maxWidth else natural(placeables.size)
        val count = fitCount(placeables.map { it.width.toFloat() }, gap.toFloat(), room.toFloat(), minScale)
        val width = natural(count)
        val scale = if (width > room && width > 0) room.toFloat() / width else 1f
        val height = placeables.take(count).maxOfOrNull { it.height } ?: 0
        layout(room, ceil(height * scale).toInt()) {
            var x = (room - width * scale) / 2f
            for (i in 0 until count) {
                val p = placeables[i]
                p.placeWithLayer(x.roundToInt(), ((height - p.height) / 2f * scale).roundToInt()) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                }
                x += (p.width + gap) * scale
            }
        }
    }
}
