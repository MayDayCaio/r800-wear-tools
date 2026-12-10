package dev.caio.cartaceleste

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.SurfaceHolder
import androidx.wear.watchface.CanvasType
import androidx.wear.watchface.ComplicationSlotsManager
import androidx.wear.watchface.DrawMode
import androidx.wear.watchface.Renderer
import androidx.wear.watchface.WatchState
import androidx.wear.watchface.style.CurrentUserStyleRepository
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/** Default location for sun times until the face learns the real one. */
private const val LAT = 40.4168
private const val LON = -3.7038

class CartaRenderer(
    private val fonts: Fonts,
    surfaceHolder: SurfaceHolder,
    watchState: WatchState,
    private val complicationSlotsManager: ComplicationSlotsManager,
    currentUserStyleRepository: CurrentUserStyleRepository,
) : Renderer.CanvasRenderer2<CartaRenderer.Assets>(
    surfaceHolder,
    currentUserStyleRepository,
    watchState,
    CanvasType.HARDWARE,
    1000L,
    clearWithBackgroundTintBeforeRenderingHighlightLayer = false,
) {
    class Assets : SharedAssets { override fun onDestroy() {} }

    override suspend fun createSharedAssets() = Assets()

    private val sky = Sky(fonts)
    private val es = Locale("es", "ES")
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; style = Paint.Style.STROKE; strokeWidth = 3f
        strokeJoin = Paint.Join.ROUND; color = Palette.INK
    }
    private val ringOval = RectF(17f, 17f, 343f, 343f)

    private fun hoursToAngle(h: Double) = (h - 12) / 24 * 360
    /** Android arcs start at 3 o'clock; ours at 12. */
    private fun arc(c: Canvas, fromH: Double, toH: Double, paint: Paint) {
        val a0 = hoursToAngle(fromH); var sweep = hoursToAngle(toH) - a0
        if (sweep < 0) sweep += 360
        c.drawArc(ringOval, (a0 - 90).toFloat(), sweep.toFloat(), false, paint)
    }

    override fun render(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime, sharedAssets: Assets) {
        val amb = renderParameters.drawMode == DrawMode.AMBIENT
        val hours = zonedDateTime.hour + zonedDateTime.minute / 60.0 + zonedDateTime.second / 3600.0
        val (rise, set) = Astro.sunTimes(zonedDateTime.toLocalDate(), LAT, LON, zonedDateTime.zone) ?: (8.0 to 18.0)
        val moon = Astro.moon(zonedDateTime.toInstant().toEpochMilli())

        canvas.drawColor(Color.BLACK)
        canvas.save()
        canvas.scale(bounds.width() / 360f, bounds.height() / 360f)

        if (!amb) sky.draw(canvas, bounds.width(), hours)

        drawMoon(canvas, 216f, 92f, 10f, moon, amb)
        text.typeface = fonts.mono; text.textSize = 7.5f; text.letterSpacing = .1f
        text.color = Palette.CHALK2; text.alpha = if (amb) 128 else 204
        canvas.drawText("${Astro.moonName(moon)} ${Math.round(moon.illum * 100)}%", 216f, 116f, text)

        drawRing(canvas, hours, rise, set, amb)
        drawCentre(canvas, zonedDateTime, amb)

        canvas.restore()

        for ((_, slot) in complicationSlotsManager.complicationSlots) {
            if (slot.enabled) slot.render(canvas, zonedDateTime, renderParameters)
        }
    }

    private fun drawRing(c: Canvas, hours: Double, rise: Double, set: Double, amb: Boolean) {
        if (amb) {
            stroke.strokeWidth = 1f; stroke.color = Color.parseColor("#222222"); c.drawCircle(180f, 180f, 163f, stroke)
            stroke.strokeWidth = 2f; stroke.color = Color.parseColor("#7A5A1C"); arc(c, rise, set, stroke)
        } else {
            stroke.strokeWidth = 30f; stroke.color = Palette.RING; c.drawCircle(180f, 180f, 163f, stroke)
            stroke.strokeWidth = 16f; stroke.color = Palette.NIGHT_BAND; arc(c, set, rise, stroke)
            stroke.color = Palette.AMBER; arc(c, rise, set, stroke)
            if (hours > rise) { stroke.color = Color.argb(77, 0, 0, 0); arc(c, rise, minOf(hours, set), stroke) }
        }
        // quarter-hour ticks
        p.color = Palette.CHALK
        for (m in 0 until 96) {
            val a = hoursToAngle(m / 4.0); val big = m % 4 == 0
            val (x0, y0) = polar(a, 176.0); val (x1, y1) = polar(a, if (big) 170.0 else 173.0)
            p.strokeWidth = if (big) 1.1f else .6f
            p.alpha = ((if (big) .7f else .3f) * (if (amb) .5f else 1f) * 255).toInt()
            c.drawLine(x0, y0, x1, y1, p)
        }
        text.typeface = fonts.mono; text.textSize = 10f; text.letterSpacing = 0f
        for (h in 0 until 24 step 3) {
            val (x, y) = polar(hoursToAngle(h.toDouble()), 163.0)
            val onDay = !amb && h >= rise && h <= set
            text.color = if (onDay) Color.parseColor("#2A1600") else Palette.CHALK
            text.alpha = if (amb) 115 else 217
            c.drawText("%02d".format(h), x, y + 3.5f, text)
        }
        // sun by day, moon marker by night
        val (sx, sy) = polar(hoursToAngle(hours), 163.0)
        if (hours in rise..set) {
            if (!amb) {
                p.color = Color.parseColor("#FFF1C9"); p.strokeWidth = 1.2f; p.strokeCap = Paint.Cap.ROUND; p.alpha = 255
                for (i in 0 until 12) {
                    val (x0, y0) = polar(i * 30.0, 9.5, sx.toDouble(), sy.toDouble())
                    val (x1, y1) = polar(i * 30.0, 13.0, sx.toDouble(), sy.toDouble())
                    c.drawLine(x0, y0, x1, y1, p)
                }
                p.color = Color.parseColor("#FFF4D6"); p.setShadowLayer(5f, 0f, 0f, Palette.AMBER); c.drawCircle(sx, sy, 7.5f, p); p.clearShadowLayer()
                stroke.strokeWidth = 1f; stroke.color = Color.parseColor("#2A1600"); c.drawCircle(sx, sy, 7.5f, stroke)
            } else {
                stroke.strokeWidth = 1.4f; stroke.color = Color.parseColor("#B08A3A"); c.drawCircle(sx, sy, 5f, stroke)
            }
        } else {
            p.color = Palette.INK; p.alpha = 255; c.drawCircle(sx, sy, 6f, p)
            stroke.strokeWidth = 1.2f; stroke.color = Palette.CHALK; c.drawCircle(sx, sy, 6f, stroke)
            p.color = Palette.CHALK; c.drawCircle(sx, sy, 2f, p)
        }
    }

    private fun drawCentre(c: Canvas, t: ZonedDateTime, amb: Boolean) {
        val day = t.dayOfWeek.getDisplayName(TextStyle.FULL, es).uppercase(es)
        val month = t.month.getDisplayName(TextStyle.SHORT, es).trimEnd('.').uppercase(es)
        text.typeface = fonts.mono; text.textSize = 11f; text.letterSpacing = .18f
        text.color = Palette.CHALK2; text.alpha = if (amb) 153 else 255
        val date = "$day · ${t.dayOfMonth} $month"
        if (!amb) { halo.typeface = text.typeface; halo.textSize = text.textSize; halo.letterSpacing = text.letterSpacing; c.drawText(date, 180f, 150f, halo) }
        c.drawText(date, 180f, 150f, text)

        val time = "%02d:%02d".format(t.hour, t.minute)
        text.typeface = fonts.serif; text.textSize = 80f; text.letterSpacing = -.01f
        text.color = if (amb) Color.parseColor("#CFCBC2") else Palette.CHALK
        if (!amb) { halo.typeface = text.typeface; halo.textSize = 80f; halo.letterSpacing = text.letterSpacing; c.drawText(time, 180f, 214f, halo) }
        c.drawText(time, 180f, 214f, text)
    }

    private fun drawMoon(c: Canvas, x: Float, y: Float, r: Float, m: Astro.Moon, amb: Boolean) {
        p.color = Color.parseColor("#0A1230"); p.alpha = 255; c.drawCircle(x, y, r, p)
        stroke.strokeWidth = .7f; stroke.color = Color.argb(89, 244, 241, 234); c.drawCircle(x, y, r, stroke)
        val k = 1 - 2 * m.illum
        val rx = max(abs(k).toFloat() * r, .01f)
        val outer = if (m.waning) -180f else 180f
        val term = if (k > 0) -outer else outer
        val path = Path().apply {
            moveTo(x, y - r)
            arcTo(RectF(x - r, y - r, x + r, y + r), -90f, outer)
            arcTo(RectF(x - rx, y - r, x + rx, y + r), 90f, term)
            close()
        }
        p.color = if (amb) Color.parseColor("#8D8A80") else Color.parseColor("#ECE6D2")
        c.drawPath(path, p)
    }

    override fun renderHighlightLayer(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime, sharedAssets: Assets) {
        canvas.drawColor(renderParameters.highlightLayer!!.backgroundTint)
        for ((_, slot) in complicationSlotsManager.complicationSlots) {
            if (slot.enabled) slot.renderHighlightLayer(canvas, zonedDateTime, renderParameters)
        }
    }

    override fun onDestroy() { sky.release(); super.onDestroy() }
}
