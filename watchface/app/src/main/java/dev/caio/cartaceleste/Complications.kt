package dev.caio.cartaceleste

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.wear.watchface.CanvasComplication
import androidx.wear.watchface.DrawMode
import androidx.wear.watchface.RenderParameters
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import java.time.Instant
import java.time.ZonedDateTime
import java.util.Locale

/** Plain text of whatever the data source sent, or null when it sent nothing usable. */
fun ComplicationData.textAt(res: Resources, now: Instant): String? = when (this) {
    is ShortTextComplicationData -> text.getTextAt(res, now).toString()
    is LongTextComplicationData -> {
        val title = title?.getTextAt(res, now)?.toString()
        val body = text.getTextAt(res, now).toString()
        if (title.isNullOrBlank()) body else "$title $body"
    }
    is RangedValueComplicationData -> text?.getTextAt(res, now)?.toString() ?: Math.round(value).toString()
    is NoDataComplicationData -> null
    else -> null
}?.trim()?.takeIf { it.isNotEmpty() }

/** Steps as "6,2k" so the number fits in the small dial. */
fun compactCount(raw: String?): String? {
    val n = raw?.filter { it.isDigit() }?.toIntOrNull() ?: return raw
    return if (n >= 1000) String.format(Locale("es", "ES"), "%.1fk", n / 1000.0) else n.toString()
}

private abstract class BaseComplication(protected val res: Resources) : CanvasComplication {
    private var data: ComplicationData = NoDataComplicationData()
    override fun getData() = data
    override fun loadData(complicationData: ComplicationData, loadDrawablesAsynchronous: Boolean) { data = complicationData }
    override fun drawHighlight(canvas: Canvas, bounds: Rect, boundsType: Int, zonedDateTime: ZonedDateTime, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; this.color = color }
        canvas.drawRoundRect(RectF(bounds), bounds.height() / 2f, bounds.height() / 2f, p)
    }
}

/** Engraved dial: arc of progress, value in the middle, label underneath. */
enum class GaugeKind(val label: String, val color: Int) { BATTERY("BAT", Palette.CHALK), STEPS("PASOS", Palette.TEAL), HEART("PPM", Palette.VERMILION) }

private class GaugeComplication(res: Resources, private val fonts: Fonts, private val kind: GaugeKind) : BaseComplication(res) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val s = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    override fun render(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime, renderParameters: RenderParameters, slotId: Int) {
        if (renderParameters.drawMode == DrawMode.AMBIENT) return
        val u = bounds.width() / 56f // design units: the slot is 56 wide, dial radius 26
        val cx = bounds.exactCenterX(); val cy = bounds.exactCenterY()
        val d = getData()
        val now = zonedDateTime.toInstant()
        val raw = d.textAt(res, now)
        val fraction = when {
            d is RangedValueComplicationData && d.max > d.min -> ((d.value - d.min) / (d.max - d.min)).coerceIn(0f, 1f)
            kind == GaugeKind.STEPS -> (raw?.filter { it.isDigit() }?.toIntOrNull() ?: 0) / 8000f
            kind == GaugeKind.HEART -> (raw?.filter { it.isDigit() }?.toIntOrNull() ?: 0) / 200f
            else -> 0f
        }.coerceIn(0f, 1f)
        val value = when (kind) { GaugeKind.STEPS -> compactCount(raw); else -> raw?.replace("%", "")?.trim() } ?: "—"

        p.color = Color.parseColor("#071029"); canvas.drawCircle(cx, cy, 26f * u, p)
        s.strokeWidth = .8f * u; s.color = Color.argb(64, 244, 241, 234); canvas.drawCircle(cx, cy, 26f * u, s)
        val oval = RectF(cx - 22f * u, cy - 22f * u, cx + 22f * u, cy + 22f * u)
        s.strokeWidth = 3.2f * u; s.color = Color.argb(38, 244, 241, 234); canvas.drawArc(oval, 135f, 270f, false, s)
        if (fraction > 0f) { s.color = kind.color; canvas.drawArc(oval, 135f, 270f * fraction, false, s) }

        t.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        t.textSize = 15f * u; t.color = if (raw == null) Palette.CHALK2 else Palette.CHALK
        canvas.drawText(value, cx, cy + 3f * u, t)
        t.typeface = fonts.mono; t.textSize = 6.5f * u; t.letterSpacing = .12f; t.color = Palette.CHALK2
        canvas.drawText(kind.label, cx, cy + 14f * u, t)
        t.letterSpacing = 0f
    }
}

/** Double-ruled cartouche with the next calendar event. */
private class NextEventComplication(res: Resources, private val fonts: Fonts) : BaseComplication(res) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val s = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    override fun render(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime, renderParameters: RenderParameters, slotId: Int) {
        val amb = renderParameters.drawMode == DrawMode.AMBIENT
        val u = bounds.width() / 192f
        val r = RectF(bounds)
        if (!amb) {
            p.color = Color.argb(204, 8, 16, 48); canvas.drawRoundRect(r, 3f * u, 3f * u, p)
            s.color = Palette.AMBER; s.alpha = 140; s.strokeWidth = .7f * u; canvas.drawRoundRect(r, 3f * u, 3f * u, s)
            val inner = RectF(r.left + 3f * u, r.top + 3f * u, r.right - 3f * u, r.bottom - 3f * u)
            s.alpha = 77; s.strokeWidth = .5f * u; canvas.drawRoundRect(inner, 2f * u, 2f * u, s)
        }
        val txt = getData().textAt(res, zonedDateTime.toInstant())
        val baseline = r.top + 21.5f * u
        if (txt == null) {
            t.typeface = fonts.serifItalic; t.textSize = 17f * u; t.color = Palette.CHALK2; t.alpha = if (amb) 150 else 255
            canvas.drawText("Nada más hoy", r.centerX(), baseline, t)
            return
        }
        t.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        t.textSize = 14.5f * u; t.color = if (amb) Color.parseColor("#9A978F") else Palette.CHALK; t.alpha = 255
        // Highlight a leading time ("16:30") in vermilion, like the model.
        val m = Regex("^(\\d{1,2}:\\d{2})\\s*(.*)$").find(txt)
        val maxW = r.width() - 14f * u
        if (m != null) {
            val time = m.groupValues[1] + " "
            val rest = ellipsize(m.groupValues[2], t, maxW - t.measureText(time))
            val total = t.measureText(time) + t.measureText(rest)
            val x0 = r.centerX() - total / 2
            t.textAlign = Paint.Align.LEFT
            t.isFakeBoldText = true; t.color = if (amb) Color.parseColor("#A05A40") else Palette.VERMILION
            canvas.drawText(time, x0, baseline, t)
            t.isFakeBoldText = false; t.color = if (amb) Color.parseColor("#9A978F") else Palette.CHALK
            canvas.drawText(rest, x0 + t.measureText(time), baseline, t)
            t.textAlign = Paint.Align.CENTER
        } else {
            canvas.drawText(ellipsize(txt, t, maxW), r.centerX(), baseline, t)
        }
    }

    private fun ellipsize(s: String, paint: Paint, max: Float): String {
        if (paint.measureText(s) <= max) return s
        var end = s.length
        while (end > 0 && paint.measureText(s.substring(0, end) + "…") > max) end--
        return s.substring(0, end).trimEnd() + "…"
    }
}

fun gaugeFactory(res: Resources, fonts: Fonts, kind: GaugeKind) =
    androidx.wear.watchface.CanvasComplicationFactory { _, _ -> GaugeComplication(res, fonts, kind) }

fun nextEventFactory(res: Resources, fonts: Fonts) =
    androidx.wear.watchface.CanvasComplicationFactory { _, _ -> NextEventComplication(res, fonts) }
