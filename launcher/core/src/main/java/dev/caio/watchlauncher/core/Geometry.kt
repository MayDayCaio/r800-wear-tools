package dev.caio.watchlauncher.core

import androidx.compose.ui.geometry.Offset
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Geometry for a round screen. Angles are clock angles in degrees: 0 at 12 o'clock, growing
 * clockwise (90 = 3 o'clock). Lengths are in whatever unit the caller uses (px or dp).
 */
object RoundScreen {

    /** The point at [radius] from [center] in the direction [clockDegrees]. */
    fun polar(center: Offset, radius: Float, clockDegrees: Float): Offset {
        val rad = Math.toRadians(clockDegrees.toDouble())
        return Offset(center.x + radius * sin(rad).toFloat(), center.y - radius * cos(rad).toFloat())
    }

    /** Clock angle of an hour hand on a 24 h dial with midnight at the top: 6:00 = 90, 12:00 = 180. */
    fun angleOf24h(hour: Int, minute: Int = 0): Float = (hour * 60 + minute) / 1440f * 360f

    /** Clock angle of a position on a 12 h dial: 3:00 = 90, 6:00 = 180. */
    fun angleOf12h(hour: Int, minute: Int = 0): Float = ((hour % 12) * 60 + minute) / 720f * 360f

    /**
     * Width of the screen at the row [yFromTop] below the top edge, for a screen of [diameter].
     * 0 outside the circle. Use it to size a line of text that sits high or low on the screen.
     */
    fun chordWidth(diameter: Float, yFromTop: Float): Float {
        val r = diameter / 2f
        val dy = yFromTop - r
        return if (dy <= -r || dy >= r) 0f else 2f * sqrt(r * r - dy * dy)
    }

    /**
     * How far a row at [yFromTop] must stay from the left and right edges of the bounding square
     * to remain inside the circle, plus [margin].
     */
    fun safeInset(diameter: Float, yFromTop: Float, margin: Float = 0f): Float =
        (diameter - chordWidth(diameter, yFromTop)) / 2f + margin

    /**
     * Padding on all four sides that leaves the largest square inside the circle: about 14.6 % of
     * the diameter (53 px on the 360 px screen). A block of text padded by this never clips.
     */
    fun inscribedSquareInset(diameter: Float): Float = diameter * (1f - 1f / sqrt(2f)) / 2f
}
