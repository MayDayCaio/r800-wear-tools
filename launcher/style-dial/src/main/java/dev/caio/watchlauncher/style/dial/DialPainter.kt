package dev.caio.watchlauncher.style.dial

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import dev.caio.watchlauncher.core.LauncherColors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Colours the mockup uses beyond the shared tokens: the cool greys of the dial's metal. */
internal object DialColors {
    val Tick = Color(0xFF3A3E52)
    val TickMajor = Color(0xFF8F93A8)
    /** Ring icons while the index rests on "Hoy": drawn at [REST_ALPHA], the day is the subject. */
    val IconRest = Color(0xFF62667C)
    const val REST_ALPHA = 0.3f
    /** Ring icons while browsing apps, and secondary data text. */
    val IconOn = Color(0xFFB9B7C9)
    val TextDim = Color(0xFF8F93A8)
    /** The short rule under the clock and the name, and the empty spots of a short ring. */
    val Rule = Color(0xFF2A2E40)
    val DayTrack = Color(0xFF1C2030)
    val ButtonFill = Color(0xFF0D0F18)
}

/** A parsed [DialIcon]: built once per process, on first use. */
internal class Glyph(data: GlyphData) {
    val stroke: Path = PathParser().parsePathString(data.stroke).toPath()
    val fill: Path? = data.fill.takeIf { it.isNotEmpty() }?.let { PathParser().parsePathString(it).toPath() }
    val teeth: Path? = data.teeth.takeIf { it.isNotEmpty() }?.let { PathParser().parsePathString(it).toPath() }

    companion object {
        // Only ever touched from the main thread (composition and draw).
        private val parsed = arrayOfNulls<Glyph>(DialIcon.entries.size)

        fun of(icon: DialIcon): Glyph = parsed[icon.ordinal] ?: Glyph(icon.data).also { parsed[icon.ordinal] = it }
    }
}

/**
 * Draws everything of the dial that is not text: tick ring, icon ring, gate and index, daylight
 * ring, the rule and the pill. Built once per screen size and app list; every path, stroke and
 * table is allocated here so the draw loop allocates nothing.
 *
 * Coordinates follow the mockup (360 x 360); [u] is the size of one mock unit in px.
 */
internal class DialPainter(
    private val u: Float,
    private val slots: List<DialSlot>,
    private val textMeasurer: TextMeasurer,
    private val letterStyle: TextStyle,
    /** [letterStyle] in the narrowest width of the face, for the capitals in [WIDE_LETTERS]. */
    private val letterStyleNarrow: TextStyle,
    /** Font size of [letterStyle] in px. */
    private val letterPx: Float,
) {
    private val c = DialGeometry.CENTER * u
    private val center = Offset(c, c)

    /** The glyph of each slot; null for an app that shows its monogram. */
    private val glyphs: Array<Glyph?> = slotIcons(slots).map { icon -> icon?.let { Glyph.of(it) } }.toTypedArray()

    private val indexMark: Path = Path().apply {
        moveTo(180f, 20f); lineTo(173.5f, 5f); lineTo(186.5f, 5f); close()
    }
    private val gate: Path =
        PathParser().parsePathString("M142.6 57.6 132.6 25.1M217.4 57.6 227.4 25.1M142.6 57.6A128 128 0 0 1 217.4 57.6").toPath()

    // Glyph strokes are in glyph units: the canvas is scaled when a glyph is drawn.
    private val glyphStroke = Stroke(1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val glyphStrokeSelected = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val teethStroke = Stroke(2.6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.2f, 2.77f)))
    private val gateStroke = Stroke(1.2f, cap = StrokeCap.Round)
    private val letterRing = Stroke(1.5f * u)
    private val letterRingSelected = Stroke(1.8f * u)
    private val dayStroke = Stroke(2f * u)
    private val lightStroke = Stroke(3f * u, cap = StrokeCap.Round)
    private val darkStroke = Stroke(2f * u, cap = StrokeCap.Round)
    private val ambientStroke = Stroke(1.5f * u, cap = StrokeCap.Round)
    private val hairline = Stroke(1f * u)

    // 120 minor ticks (r 170..176) and 12 major ones (r 166..176, half a slot off the icons): x1, y1, x2, y2.
    private val minorTicks = tickTable(120, 3f, 0.21f, 170f, 176f)
    private val majorTicks = tickTable(12, 30f, 15.33f, 166f, 176f)

    // Monograms of the apps without a glyph; measured on first use.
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

    private fun DrawScope.drawTicks(table: FloatArray, color: Color, width: Float) {
        var i = 0
        while (i < table.size) {
            drawLine(color, Offset(table[i], table[i + 1]), Offset(table[i + 2], table[i + 3]), width)
            i += 4
        }
    }

    /**
     * The ring at [position] (fractional while it turns). [wake] is 0 while the index rests on
     * "Hoy", where the icons step back to a whisper so the day is what one reads, and 1 while
     * browsing. Whatever is nearest the index is amber, and nothing else is: no ghosts, no arrow,
     * the motion itself says which way the ring goes.
     */
    fun DrawScope.drawRing(position: Float, wake: Float) {
        val count = slots.size
        // Ticks repeat every slot, so only the fraction of the turn shows.
        val fraction = position - floor(position)
        rotate(-fraction * DialGeometry.SLOT_DEGREES, center) {
            drawTicks(minorTicks, DialColors.Tick, 1.27f * u)
            drawTicks(majorTicks, DialColors.TickMajor, 1.97f * u)
        }
        // A short ring is still a whole dial: its empty spots travel with it.
        if (count < DialGeometry.RING_SLOTS) {
            for (spot in -6..5) {
                val offset = spot - fraction
                val alpha = DialGeometry.emptySpotAlpha(offset, count)
                if (alpha > 0f) drawCircle(DialColors.Rule, 1.6f * u, onRing(offset), alpha)
            }
        }
        val resting = lerp(DialColors.IconRest, DialColors.IconOn, wake)
        val restingAlpha = DialColors.REST_ALPHA + (1f - DialColors.REST_ALPHA) * wake
        for (i in 0 until count) {
            val offset = DialGeometry.slotOffset(i, position, count)
            val alpha = DialGeometry.slotAlpha(offset, count)
            if (alpha <= 0f) continue
            // Amber grows as a slot enters the gate and is gone by the time it is half a slot away.
            val under = (1f - 2f * abs(offset)).coerceIn(0f, 1f)
            val color = if (under > 0f) lerp(resting, LauncherColors.Amber, under) else resting
            val strength = alpha * (restingAlpha + (1f - restingAlpha) * under)
            drawRingItem(i, onRing(offset), color, strength, selected = under > 0.5f)
        }
        scale(u, u, Offset.Zero) {
            drawPath(gate, LauncherColors.Amber, alpha = 0.75f, style = gateStroke)
            drawPath(indexMark, LauncherColors.Amber)
        }
    }

    /** Centre of the ring spot [offset] slots clockwise of the index. */
    private fun onRing(offset: Float): Offset {
        val rad = Math.toRadians((offset * DialGeometry.SLOT_DEGREES).toDouble())
        return Offset(c + DialGeometry.RING_RADIUS * u * sin(rad).toFloat(), c - DialGeometry.RING_RADIUS * u * cos(rad).toFloat())
    }

    private fun DrawScope.drawRingItem(index: Int, at: Offset, color: Color, alpha: Float, selected: Boolean) {
        val glyph = glyphs[index]
        if (glyph != null) {
            drawGlyph(glyph, at, color, alpha, if (selected) glyphStrokeSelected else glyphStroke)
        } else {
            // The monogram: the same line as the glyphs, so the ring stays one engraved instrument.
            drawCircle(color, 10.5f * u, at, alpha, if (selected) letterRingSelected else letterRing)
            val slot = slots[index]
            val layout = letters[index] ?: monogram((slot as? DialSlot.App)?.app?.label.orEmpty()).let { letter ->
                textMeasurer.measure(letter, if (letter in WIDE_LETTERS) letterStyleNarrow else letterStyle).also { letters[index] = it }
            }
            // Centred on the capital itself, not on its line box: ascent and descent differ.
            val capMiddle = layout.firstBaseline - CAP_HEIGHT * letterPx / 2f
            drawText(layout, color, Offset(at.x - layout.size.width / 2f, at.y - capMiddle), alpha)
        }
    }

    private fun DrawScope.drawGlyph(glyph: Glyph, at: Offset, color: Color, alpha: Float, stroke: Stroke) {
        translate(at.x, at.y) {
            scale(u, u, Offset.Zero) {
                drawPath(glyph.stroke, color, alpha, stroke)
                glyph.fill?.let { drawPath(it, color, alpha, Fill) }
                glyph.teeth?.let { drawPath(it, color, alpha, teethStroke) }
            }
        }
    }

    /**
     * Home only: the 12 h track with the "now" mark and what is left of the light (amber) or of
     * the night (grey). With no sun times there is no arc, and then no mark either: a dot alone
     * would read as a stray pixel. In ambient the track is off and the arc is a hairline.
     */
    fun DrawScope.drawDaylight(arc: LightArc?, ambient: Boolean) {
        val r = DialGeometry.DAY_RADIUS * u
        if (!ambient) drawCircle(DialColors.DayTrack, r, center, style = dayStroke)
        arc ?: return
        val rad = Math.toRadians(arc.startDegrees.toDouble())
        val dot = Offset(c + r * sin(rad).toFloat(), c - r * cos(rad).toFloat())
        val color = if (arc.night) DialColors.Tick else LauncherColors.Amber
        val alpha = if (ambient && !arc.night) AMBIENT_ARC_ALPHA else 1f
        drawArc(
            color, arc.startDegrees - 90f, arc.sweepDegrees, false,
            Offset(c - r, c - r), Size(2f * r, 2f * r), alpha = alpha,
            style = if (ambient) ambientStroke else if (arc.night) darkStroke else lightStroke,
        )
        val mark = if (arc.night) DialColors.TextDim else LauncherColors.Amber
        // A black collar lifts the mark off the track it sits on.
        drawCircle(LauncherColors.Black, (if (ambient) 4.5f else 6f) * u, dot)
        drawCircle(mark, (if (ambient) 2.5f else 4f) * u, dot, alpha)
    }

    fun DrawScope.drawRule(y: Float) {
        drawLine(DialColors.Rule, Offset((DialGeometry.CENTER - RULE_WIDTH / 2f) * u, y * u), Offset((DialGeometry.CENTER + RULE_WIDTH / 2f) * u, y * u), 1f * u)
    }

    /** The pill behind "Abrir": the one control of the centre, and it never moves. */
    fun DrawScope.drawButton() {
        val w = DialGeometry.PILL_WIDTH * u
        val h = DialGeometry.PILL_HEIGHT * u
        val topLeft = Offset(c - w / 2f, DialGeometry.PILL_CENTER_Y * u - h / 2f)
        val radius = CornerRadius(h / 2f)
        drawRoundRect(DialColors.ButtonFill, topLeft, Size(w, h), radius)
        drawRoundRect(DialColors.Tick, topLeft, Size(w, h), radius, style = hairline)
    }

    private companion object {
        /** Cap height of the monogram's face (Radio Canada), in em: 690 / 1000. */
        const val CAP_HEIGHT = 0.69f
        const val AMBIENT_ARC_ALPHA = 0.7f
        /** Capitals too wide for the monogram's ring at the regular width. */
        val WIDE_LETTERS = setOf("M", "W")
    }
}
