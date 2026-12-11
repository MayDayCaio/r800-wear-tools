package dev.caio.watchlauncher.style.atlas

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text as WearText
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherType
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
    /** A drawn mark that says something (the other page's dot, the ruler's scale): 3.5:1 on the leaf, where a hairline is 1.8:1. */
    val Mark = Color(0x66F4F1EA)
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
 * design unit is exactly one physical pixel. Text that carries data is never under 22.5 of them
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

/** The smallest size, in design px, of any text that carries data: 12 sp on the watch. */
internal const val TEXT_FLOOR = 22.5f
/** Width-axis cuts of the styles whose lines are fitted to their room: a fitted line may go narrower than these. */
internal const val TITLE_AXIS = 84f
internal const val BODY_AXIS = 84f
internal const val TECH_AXIS = 90f

/**
 * Every text style of the leaves, built once per screen size and font scale.
 *
 * One family, Radio Canada from `:core` ([LauncherType.sans]): roles differ by weight and by the
 * width axis, which is what fits Spanish words on a 223 px leaf. Sizes are design px (px on the
 * watch; sp = px / 1.875).
 *
 * Every style states its line box, [style]'s `line`, and the leaves' own [Text] holds a line to
 * exactly that box whatever the face's metrics. The boxes are the ones the leaves were laid out
 * with (1.172 of the size each role had then), so a larger letter moves nothing under it.
 */
@Immutable
internal class AtlasType(private val m: AtlasMetrics) {
    private val chalk = LauncherColors.Chalk
    private val muted = AtlasColors.Muted

    /** [size] design px on a line box of [line] design px; figures always tabular and lining. */
    private fun style(width: Float, weight: FontWeight, size: Float, line: Float, color: Color, tracking: Float = 0f) = TextStyle(
        fontFamily = LauncherType.sans(width), fontWeight = weight, fontSize = m.t(size), lineHeight = (line / size).em,
        letterSpacing = tracking.em, fontFeatureSettings = LauncherType.TABULAR_FIGURES, color = color,
    )

    /** The date: the atlas's accent voice, in amber. Narrow, so "Viernes 11 de diciembre" stays whole. */
    val heading = style(75f, FontWeight.SemiBold, 24f, 30.3f, LauncherColors.Amber)
    /** Laid out by [FigureLine], which ignores the line box, so no line height is set. It shrinks as the font scale grows. */
    val time = TextStyle(
        fontFamily = LauncherType.sans(88f), fontWeight = FontWeight.SemiBold, fontSize = m.fixed(clockSize(m.fontScale)),
        letterSpacing = (-0.01).em, fontFeatureSettings = LauncherType.TABULAR_FIGURES, color = chalk,
    )
    /** The next event's title on "Hoy". */
    val title = style(TITLE_AXIS, FontWeight.SemiBold, 28f, 30.5f, chalk)
    /** Running text: countdowns, notes, calls to action. */
    val body = style(BODY_AXIS, FontWeight.Medium, 24f, 25.8f, chalk)
    val stat = style(86f, FontWeight.SemiBold, 24f, 25.8f, chalk)
    /** Agenda rows: the time, then the title. */
    val rowTime = style(84f, FontWeight.SemiBold, 26f, 28.1f, chalk)
    val rowTitle = style(86f, FontWeight.Medium, 26f, 28f, chalk)
    /** Units, places and other second-rank words. */
    val small = style(82f, FontWeight.Medium, 23f, 23.5f, muted)
    /** What stands on a row's right, after its figure: "en 1 h 50 min". The narrowest cut, so the two never meet. */
    val aside = style(76f, FontWeight.Medium, 23f, 23.5f, muted)
    /** Names of measures, in upper case. */
    val key = style(92f, FontWeight.SemiBold, 22.5f, 21.1f, muted, tracking = 0.04f)
    val value = style(95f, FontWeight.SemiBold, 34f, 39.85f, chalk, tracking = -0.01f)
    val hero = style(95f, FontWeight.SemiBold, 48f, 56.25f, chalk, tracking = -0.01f)
    /** An app's name in the 2 x 2 block, and in the full list. */
    val cell = style(75f, FontWeight.SemiBold, 22.5f, 23.45f, chalk)
    val app = style(84f, FontWeight.SemiBold, 26f, 27.5f, chalk)
    /** Addresses and states of the developer rows. */
    val tech = style(TECH_AXIS, FontWeight.SemiBold, 24f, 25.8f, chalk)
    /** The capital shown while the bezel spins through the app list. */
    val letter = TextStyle(fontFamily = LauncherType.Sans, fontWeight = FontWeight.SemiBold, fontSize = m.fixed(76f), color = chalk)
}

/**
 * The text of the leaves: Wear's [WearText] held to the line box its style declares.
 *
 * A face's own ascent and descent decide how tall a line of text is laid out (Radio Canada's are
 * 1.23 of the size), and a line height cannot take the first line's top or the last line's bottom
 * under them. Here the box is cut to the declared line height instead, with the baseline
 * [BASELINE_SHARE] of the way down it: the first baseline and the space under the last one are
 * where the leaves were designed, whatever the face and however large its letters. Lines in
 * between follow the line height as usual. A style without a line height (the clock, which
 * [FigureLine] places itself) is left alone.
 */
@Composable
internal fun Text(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
) {
    val size = if (fontSize.isSpecified) fontSize else style.fontSize
    val line = if (lineHeight.isSpecified) lineHeight else style.lineHeight
    val boxed = if (line.isUnspecified) modifier else modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val first = placeable[FirstBaseline]
        val last = placeable[LastBaseline]
        if (first == AlignmentLine.Unspecified || last == AlignmentLine.Unspecified) {
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        } else {
            val box = if (line.isEm) line.value * size.toPx() else line.toPx()
            // Each rounded on its own, as the platform rounds a face's ascent and descent.
            val ascent = (box * BASELINE_SHARE).roundToInt()
            val descent = (box * (1f - BASELINE_SHARE)).roundToInt()
            val top = ascent - first
            val height = (top + last + descent).coerceAtLeast(0)
            layout(placeable.width, height, mapOf(FirstBaseline to ascent, LastBaseline to top + last)) { placeable.place(0, top) }
        }
    }
    WearText(
        text, boxed, color = color, fontSize = fontSize, fontWeight = fontWeight, lineHeight = lineHeight,
        textAlign = textAlign, overflow = overflow, softWrap = softWrap, maxLines = maxLines, style = style,
    )
}

@Composable
internal fun Text(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
) = Text(AnnotatedString(text), style, modifier, color, fontSize, fontWeight, lineHeight, textAlign, overflow, softWrap, maxLines)

/** Where the baseline sits in a line box, from its top: the share the leaves were designed with (0.928 of 1.172). */
private const val BASELINE_SHARE = 0.792f
/** A line box over the size of the text it was designed for. */
internal const val LINE_BOX = 1.172f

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

/** Height of Radio Canada's figures over its font size, measured on the rendered clock (the same as the face before it). */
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
