package dev.caio.cartaceleste

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Design palette, shared with the HTML model. */
object Palette {
    val CHALK = Color.parseColor("#F4F1EA")
    val CHALK2 = Color.parseColor("#B9B7C9")
    val AMBER = Color.parseColor("#FFB21E")
    val VERMILION = Color.parseColor("#FF6B3D")
    val TEAL = Color.parseColor("#3FB6A8")
    val INDIGO = Color.parseColor("#33467F")
    val NIGHT_BAND = Color.parseColor("#142050")
    val RING = Color.parseColor("#070D26")
    val INK = Color.parseColor("#071030")
}

/** Point on a circle, 0° at the top, clockwise, in the 360 design space. */
fun polar(deg: Double, r: Double, cx: Double = 180.0, cy: Double = 180.0): Pair<Float, Float> {
    val t = Math.toRadians(deg)
    return (cx + r * sin(t)).toFloat() to (cy - r * cos(t)).toFloat()
}

/**
 * The rotating star chart. Built once per rotation step into a software bitmap,
 * so blur filters work and each frame only blits it.
 */
class Sky(private val fonts: Fonts) {
    private class Lcg(var s: Long) { fun next(): Double { s = (s * 16807) % 2147483647; return s / 2147483647.0 } }

    private data class Star(val x: Float, val y: Float, val r: Float)

    private val field: List<Star>
    private val milkyWay: List<Star>

    init {
        val r = Lcg(7)
        val mags = floatArrayOf(.45f, .5f, .6f, .7f, .8f, 1f, 1.3f, 1.7f)
        field = List(260) {
            val a = r.next() * 6.283; val d = 150 * sqrt(r.next())
            Star((180 + d * cos(a)).toFloat(), (180 + d * sin(a)).toFloat(), mags[(r.next() * 8).toInt()])
        }
        val q = Lcg(21)
        val mw = ArrayList<Star>()
        repeat(520) {
            val u = (q.next() - .5) * 300; val v = (q.next() + q.next() + q.next() - 1.5) * 22
            val x = 180 + u * cos(-.56) - v * sin(-.56); val y = 180 + u * sin(-.56) + v * cos(-.56)
            if (hypot(x - 180, y - 180) < 148) mw.add(Star(x.toFloat(), y.toFloat(), if (q.next() < .9) .45f else .8f))
        }
        milkyWay = mw
    }

    private var cache: Bitmap? = null
    private var cacheKey = Int.MIN_VALUE

    /** Draws the chart for [hours] (local decimal hours) into a canvas already scaled to 360 units. */
    fun draw(canvas: Canvas, sizePx: Int, hours: Double) {
        val rotation = (hours - 14.2) * 15.0
        val key = sizePx * 1000 + (((rotation % 360) + 360) % 360 * 2).toInt() // 0.5° steps
        if (key != cacheKey || cache == null) {
            cache?.recycle()
            cache = render(sizePx, rotation)
            cacheKey = key
        }
        canvas.save()
        canvas.scale(360f / sizePx, 360f / sizePx)
        canvas.drawBitmap(cache!!, 0f, 0f, null)
        canvas.restore()
    }

    private fun render(size: Int, rotation: Double): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(size / 360f, size / 360f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        p.shader = RadialGradient(180f, 162f, 216f, Color.parseColor("#0C1844"), Color.parseColor("#030614"), Shader.TileMode.CLAMP)
        c.drawCircle(180f, 180f, 180f, p)
        p.shader = null

        c.save()
        val clip = Path().apply { addCircle(180f, 180f, 147f, Path.Direction.CW) }
        c.clipPath(clip)
        c.rotate(rotation.toFloat(), 180f, 180f)

        // Milky Way glow + dust
        p.color = Color.argb(26, 143, 163, 255)
        p.maskFilter = BlurMaskFilter(14f, BlurMaskFilter.Blur.NORMAL)
        c.save(); c.rotate(-32f, 180f, 180f); c.drawOval(-20f, 140f, 380f, 200f, p); c.restore()
        p.maskFilter = null
        p.color = Palette.CHALK
        for (s in milkyWay) { p.alpha = 56; c.drawCircle(s.x, s.y, s.r, p) }
        for (s in field) { p.alpha = ((.12f + .18f * s.r) * 255).toInt().coerceAtMost(255); c.drawCircle(s.x, s.y, s.r, p) }

        // planisphere grid
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = .6f; color = Palette.INDIGO; alpha = 140 }
        val dotted = DashPathEffect(floatArrayOf(1.5f, 3f), 0f)
        grid.pathEffect = dotted
        c.drawCircle(180f, 180f, 46f, grid); c.drawCircle(180f, 180f, 92f, grid)
        for (a in 0 until 360 step 30) {
            grid.pathEffect = if (a % 90 == 0) null else dotted
            val (x0, y0) = polar(a.toDouble(), 18.0); val (x1, y1) = polar(a.toDouble(), 147.0)
            c.drawLine(x0, y0, x1, y1, grid)
        }
        grid.pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f); grid.color = Palette.AMBER; grid.alpha = 90
        c.drawPath(Path().apply { moveTo(40f, 214f); cubicTo(110f, 150f, 250f, 150f, 320f, 214f) }, grid)

        // constellations
        constellation(c, 100f, 222f, .62f,
            arrayOf(floatArrayOf(-30f, -38f, 2.6f), floatArrayOf(12f, -34f, 1.8f), floatArrayOf(-10f, -2f, 1.6f), floatArrayOf(-1f, 1f, 1.7f),
                floatArrayOf(8f, 4f, 1.6f), floatArrayOf(18f, 38f, 1.7f), floatArrayOf(-24f, 40f, 2.6f), floatArrayOf(-6f, -58f, 1.2f)),
            arrayOf(0 to 1, 0 to 2, 1 to 4, 2 to 3, 3 to 4, 2 to 6, 4 to 5, 0 to 7, 1 to 7),
            mapOf(0 to Color.parseColor("#FFC9A0"), 6 to Color.parseColor("#CFE0FF")))
        constellation(c, 140f, 92f, 1f,
            arrayOf(floatArrayOf(0f, 0f, 2.4f), floatArrayOf(-8f, -6f, 1f), floatArrayOf(-14f, -2f, 1f), floatArrayOf(-10f, 6f, .9f),
                floatArrayOf(16f, -16f, 1.1f), floatArrayOf(22f, -24f, .9f)),
            arrayOf(0 to 1, 1 to 2, 2 to 3, 0 to 4, 4 to 5),
            mapOf(0 to Color.parseColor("#FFB98A")))

        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.CHALK2; alpha = 180 }
        label.typeface = fonts.mono; label.textSize = 8.5f; label.letterSpacing = .2f; label.textAlign = Paint.Align.CENTER
        c.drawText("ORIÓN", 96f, 270f, label)
        label.typeface = fonts.serifItalic; label.textSize = 11f; label.letterSpacing = 0f; label.textAlign = Paint.Align.LEFT
        c.drawText("Aldebarán", 146f, 108f, label)
        label.color = Palette.AMBER; label.alpha = 140; label.textSize = 11f
        c.drawText("eclíptica", 58f, 196f, label)
        c.restore()

        // vignette
        p.shader = RadialGradient(180f, 180f, 180f, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(230, 4, 8, 23)),
            floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(180f, 180f, 180f, p)
        return bmp
    }

    private fun constellation(c: Canvas, cx: Float, cy: Float, s: Float, stars: Array<FloatArray>, lines: Array<Pair<Int, Int>>, tint: Map<Int, Int>) {
        val pts = stars.map { floatArrayOf(cx + it[0] * s, cy + it[1] * s, it[2]) }
        val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.CHALK; alpha = 77; strokeWidth = .7f }
        for ((a, b) in lines) c.drawLine(pts[a][0], pts[a][1], pts[b][0], pts[b][1], lp)
        val sp = Paint(Paint.ANTI_ALIAS_FLAG)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(3f, BlurMaskFilter.Blur.NORMAL) }
        pts.forEachIndexed { i, (x, y, m) ->
            val col = tint[i] ?: Palette.CHALK
            if (m > 2) { glow.color = col; glow.alpha = 170; c.drawCircle(x, y, m + 2.5f, glow) }
            sp.color = col; c.drawCircle(x, y, m, sp)
        }
    }

    fun release() { cache?.recycle(); cache = null }
}

class Fonts(serif: Typeface, serifItalic: Typeface, mono: Typeface) {
    val serif = serif
    val serifItalic = serifItalic
    val mono = mono
}
