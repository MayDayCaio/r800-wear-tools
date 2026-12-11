package dev.caio.watchlauncher.style.dial

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.caio.watchlauncher.core.LauncherColors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/** Colours the mockup uses beyond the shared tokens: the cool greys of the dial's metal. */
internal object DialColors {
    val Tick = Color(0xFF3A3E52)
    val TickMajor = Color(0xFF8F93A8)
    /** Ring icons while the index rests on "Hoy". */
    val IconRest = Color(0xFF62667C)
    /** Ring icons while browsing apps, and regular data text. */
    val IconOn = Color(0xFFB9B7C9)
    val TextDim = Color(0xFF8F93A8)
    val Rule = Color(0xFF2A2E40)
    val DayTrack = Color(0xFF1C2030)
    val ButtonFill = Color(0xFF0D0F18)
}

/**
 * Draws everything of the dial that is not text: tick ring, icon ring, gate and index, daylight
 * ring, pips, the "Abrir" pill and the motion cues. Built once per screen size; every path,
 * stroke and table is allocated here so the draw loop allocates nothing.
 *
 * Coordinates follow the mockup (360 x 360); [u] is the size of one mock unit in px.
 */
internal class DialPainter(
    private val u: Float,
    private val slots: List<DialSlot>,
    private val textMeasurer: TextMeasurer,
    private val letterStyle: TextStyle,
) {
    private val c = DialGeometry.CENTER * u
    private val center = Offset(c, c)

    // Glyphs, in mock units around their own centre (path data from the mockup's <defs>).
    private val todayGlyph: Path =
        PathParser().parsePathString("M-9 4H9M-5 4a5 5 0 0 1 10 0M0-8v3M-8.5-3.5l2.2 2.2M8.5-3.5 6.3-1.3M-4 8H4").toPath()
    // A knob with its mark: the style switcher.
    private val stylesGlyph: Path = Path().apply {
        addOval(Rect(center = Offset.Zero, radius = 7.6f))
        moveTo(0f, -7.6f)
        lineTo(0f, -2.6f)
    }
    private val stylesDot: Path = Path().apply { addOval(Rect(center = Offset.Zero, radius = 1.4f)) }
    private val indexMark: Path = Path().apply {
        moveTo(180f, 20f); lineTo(173.5f, 5f); lineTo(186.5f, 5f); close()
    }
    private val gate: Path =
        PathParser().parsePathString("M142.6 57.6 132.6 25.1M217.4 57.6 227.4 25.1M142.6 57.6A128 128 0 0 1 217.4 57.6").toPath()
    private val turnArrow: Path =
        PathParser().parsePathString("M248.4 86A116 116 0 0 1 280.5 122M280.5 122l-9.5-3.5M280.5 122l1-10").toPath()

    private val glyphStroke = Stroke(1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val glyphStrokeSelected = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val glyphStrokeBig = Stroke(0.75f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val gateStroke = Stroke(1.2f, cap = StrokeCap.Round)
    private val turnStroke = Stroke(1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val letterRing = Stroke(1.2f * u)
    private val dayStroke = Stroke(2f * u)
    private val lightStroke = Stroke(2.5f * u, cap = StrokeCap.Round)
    private val hairline = Stroke(1f * u)
    private val grey = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

    // 120 minor ticks (r 170..176) and 12 major ones (r 166..176, half a slot off the icons): x1, y1, x2, y2.
    private val minorTicks = tickTable(120, 3f, 0.21f, 170f, 176f)
    private val majorTicks = tickTable(12, 30f, 15.33f, 166f, 176f)

    // First letters for apps whose icon is missing or still loading; measured on first use.
    private val letters = arrayOfNulls<TextLayoutResult>(slots.size)

    private fun tickTable(count: Int, stepDegrees: Float, firstDegrees: Float, r1: Float, r2: Float): FloatArray {
        val table = FloatArray(count * 4)
        for (i in 0 until count) {
            val rad = Math.toRadians((firstDegrees + i * stepDegrees).toDouble())
            val sx = sin(rad).toFloat()
            val cy = -cos(rad).toFloat()
            table[i * 4] = c + r1 * u * sx
            table[i * 4 + 1] = c + r1 * u * cy
            table[i * 4 + 2] = c + r2 * u * sx
            table[i * 4 + 3] = c + r2 * u * cy
        }
        return table
    }

    private fun DrawScope.drawTicks(table: FloatArray, color: Color, width: Float, alpha: Float) {
        var i = 0
        while (i < table.size) {
            drawLine(color, Offset(table[i], table[i + 1]), Offset(table[i + 2], table[i + 3]), width, alpha = alpha)
            i += 4
        }
    }

    /**
     * The ring at [position] (fractional while it turns) heading for [target].
     * [icons] is parallel to the slots; a null entry draws the app's initial instead.
     */
    fun DrawScope.drawRing(position: Float, target: Int, icons: List<ImageBitmap?>, browsing: Boolean, ambient: Boolean) {
        val count = slots.size
        val remaining = target - position
        // Ticks repeat every slot, so only the fraction of the turn shows.
        rotate(-(position % 1f) * DialGeometry.SLOT_DEGREES, center) {
            drawTicks(minorTicks, DialColors.Tick, 1.27f * u, if (ambient) 0.6f else 1f)
            drawTicks(majorTicks, DialColors.TickMajor, 1.97f * u, if (ambient) 0.6f else 1f)
        }
        val selected = DialGeometry.wrapIndex(target, count)
        val rest = if (browsing) DialColors.IconOn else DialColors.IconRest
        // The trail lags behind the turn and closes up as the ring settles.
        val trail = sign(remaining) * min(1f, abs(remaining) * DialGeometry.SLOT_DEGREES / 8f) * 6f
        for (i in 0 until count) {
            val offset = DialGeometry.slotOffset(i, position, count)
            val alpha = DialGeometry.slotAlpha(offset, count)
            if (alpha <= 0f) continue
            val degrees = offset * DialGeometry.SLOT_DEGREES
            val icon = icons.getOrNull(i)
            if (abs(trail) > 0.5f) {
                drawRingItem(i, icon, degrees + trail, alpha * 0.28f, false, rest, ambient)
                drawRingItem(i, icon, degrees + 2f * trail, alpha * 0.12f, false, rest, ambient)
            }
            drawRingItem(i, icon, degrees, alpha, i == selected, rest, ambient)
        }
        scale(u, u, Offset.Zero) {
            drawPath(gate, LauncherColors.Amber, alpha = 0.75f, style = gateStroke)
            drawPath(indexMark, LauncherColors.Amber, style = if (ambient) gateStroke else Fill)
        }
        // The arrow of the mockup's third screen: which way the bezel is going, gone once it lands.
        val arrowAlpha = min(1f, abs(remaining) * 2f)
        if (arrowAlpha > 0.05f) {
            // Mirrored for a counter-clockwise turn.
            scale(if (remaining >= 0f) 1f else -1f, 1f, center) {
                scale(u, u, Offset.Zero) {
                    drawPath(turnArrow, LauncherColors.Amber, alpha = arrowAlpha, style = turnStroke)
                }
            }
        }
    }

    private fun DrawScope.drawRingItem(
        index: Int, icon: ImageBitmap?, clockDegrees: Float, alpha: Float, selected: Boolean, rest: Color, ambient: Boolean,
    ) {
        val rad = Math.toRadians(clockDegrees.toDouble())
        val x = c + DialGeometry.RING_RADIUS * u * sin(rad).toFloat()
        val y = c - DialGeometry.RING_RADIUS * u * cos(rad).toFloat()
        val color = if (selected) LauncherColors.Amber else rest
        when (val slot = slots[index]) {
            DialSlot.Today -> drawGlyph(todayGlyph, null, x, y, 1f, color, alpha, if (selected) glyphStrokeSelected else glyphStroke)
            DialSlot.Styles -> drawGlyph(stylesGlyph, stylesDot, x, y, 1f, color, alpha, if (selected) glyphStrokeSelected else glyphStroke)
            is DialSlot.App -> if (icon != null) {
                val full = selected && !ambient
                drawIcon(icon, x, y, (if (selected) 30f else 26f) * u, if (full) alpha else alpha * 0.72f, !full)
            } else {
                drawLetter(index, slot.app.label, x, y, color, alpha)
            }
        }
    }

    private fun DrawScope.drawGlyph(path: Path, dots: Path?, x: Float, y: Float, zoom: Float, color: Color, alpha: Float, stroke: Stroke) {
        translate(x, y) {
            scale(u * zoom, u * zoom, Offset.Zero) {
                drawPath(path, color, alpha, stroke)
                if (dots != null) drawPath(dots, color, alpha, Fill)
            }
        }
    }

    private fun DrawScope.drawIcon(icon: ImageBitmap, x: Float, y: Float, side: Float, alpha: Float, desaturated: Boolean) {
        val s = side.roundToInt()
        drawImage(
            image = icon,
            dstOffset = IntOffset((x - side / 2f).roundToInt(), (y - side / 2f).roundToInt()),
            dstSize = IntSize(s, s),
            alpha = alpha,
            colorFilter = if (desaturated) grey else null,
            filterQuality = FilterQuality.Medium,
        )
    }

    private fun DrawScope.drawLetter(index: Int, label: String, x: Float, y: Float, color: Color, alpha: Float) {
        drawCircle(color, 11f * u, Offset(x, y), alpha * 0.7f, letterRing)
        val layout = letters[index]
            ?: textMeasurer.measure(label.take(1).uppercase(), letterStyle).also { letters[index] = it }
        drawText(layout, color, Offset(x - layout.size.width / 2f, y - layout.size.height / 2f), alpha)
    }

    /** Home only: the 12 h track, the light left until sunset and the "now" mark. */
    fun DrawScope.drawDaylight(arc: LightArc?, nowDegrees: Float?) {
        val r = DialGeometry.DAY_RADIUS * u
        drawCircle(DialColors.DayTrack, r, center, style = dayStroke)
        if (nowDegrees == null) return
        val rad = Math.toRadians(nowDegrees.toDouble())
        val dot = Offset(c + r * sin(rad).toFloat(), c - r * cos(rad).toFloat())
        if (arc != null) {
            drawArc(
                LauncherColors.Amber, arc.startDegrees - 90f, arc.sweepDegrees, false,
                Offset(c - r, c - r), Size(2f * r, 2f * r), style = lightStroke,
            )
            drawCircle(LauncherColors.Amber, 4f * u, dot)
        } else {
            // Night: the mark stays, hollow, with no light to trail it.
            drawCircle(LauncherColors.Black, 4f * u, dot)
            drawCircle(DialColors.TextDim, 3.4f * u, dot, style = letterRing)
        }
    }

    fun DrawScope.drawRule(y: Float) {
        drawLine(DialColors.Rule, Offset(140f * u, y * u), Offset(220f * u, y * u), 1f * u)
    }

    /** The pill behind "Abrir": 88 x 48 mock units. */
    fun DrawScope.drawButton(ambient: Boolean) {
        val topLeft = Offset(136f * u, 254f * u)
        val size = Size(88f * u, 48f * u)
        val radius = CornerRadius(24f * u)
        if (!ambient) drawRoundRect(DialColors.ButtonFill, topLeft, size, radius)
        drawRoundRect(DialColors.Tick, topLeft, size, radius, style = hairline)
    }

    /** Where the index is on the whole ring: one pip per slot, a sliding window of them on long rings. */
    fun DrawScope.drawPips(selected: Int) {
        val count = slots.size
        val shown = min(count, DialGeometry.MAX_PIPS)
        val first = DialGeometry.pipWindowStart(selected, count)
        val x0 = (DialGeometry.CENTER - (shown - 1) * 5f) * u
        for (j in 0 until shown) {
            val on = first + j == selected
            drawCircle(
                if (on) LauncherColors.Amber else DialColors.Tick,
                (if (on) 3.5f else 2f) * u,
                Offset(x0 + j * 10f * u, 270f * u),
            )
        }
    }

    /**
     * The icon that just left the index slides out of the centre, to the side the ring carries it.
     * [progress] runs 0..1 over one click; [direction] is +1 for a clockwise click.
     */
    fun DrawScope.drawOutgoing(slot: DialSlot, icon: ImageBitmap?, progress: Float, direction: Int) {
        val alpha = min(1f, (1f - progress) * 1.6f)
        if (alpha <= 0.02f) return
        val x = (DialGeometry.CENTER - direction * 62f * progress) * u
        val y = (112f + 10f * progress) * u
        val zoom = 2.3f - 0.7f * progress
        when (slot) {
            DialSlot.Today -> drawGlyph(todayGlyph, null, x, y, zoom, DialColors.IconRest, alpha, glyphStrokeBig)
            DialSlot.Styles -> drawGlyph(stylesGlyph, stylesDot, x, y, zoom, DialColors.IconRest, alpha, glyphStrokeBig)
            is DialSlot.App -> if (icon != null) drawIcon(icon, x, y, 20f * zoom * u, alpha * 0.8f, true)
        }
    }

    /** The big glyph over the name for the slots that have no app icon. */
    fun DrawScope.drawCenterGlyph(slot: DialSlot) {
        val x = DialGeometry.CENTER * u
        val y = 112f * u
        when (slot) {
            DialSlot.Today -> drawGlyph(todayGlyph, null, x, y, 2.3f, LauncherColors.Chalk, 1f, glyphStrokeBig)
            DialSlot.Styles -> drawGlyph(stylesGlyph, stylesDot, x, y, 2.3f, LauncherColors.Chalk, 1f, glyphStrokeBig)
            is DialSlot.App -> Unit
        }
    }
}
