package dev.caio.watchlauncher.style.dial

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.RoundScreen
import dev.caio.watchlauncher.core.mostUsed
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * Pure logic of the Dial style: what sits on the ring, where, and what a touch means.
 * Lengths are in "mock units": the mockup is drawn on a 360 x 360 canvas, and the screen scales it.
 */

/** One position of the combination dial. */
sealed interface DialSlot {
    /** Stable identity, so the selection survives a reordered app list. */
    val key: String

    /** The resting position: the day at a glance. */
    data object Today : DialSlot {
        override val key: String = "dial:today"
    }

    data class App(val app: AppInfo) : DialSlot {
        override val key: String get() = app.key
    }

    /** The entry that opens the style switcher. */
    data object Styles : DialSlot {
        override val key: String = "dial:styles"
    }
}

/**
 * The ring, clockwise from the index: "Hoy", every app (most used first, so the usual ones are
 * a click or two away), and the style switcher last, one click counter-clockwise from "Hoy".
 */
fun buildSlots(apps: List<AppInfo>): List<DialSlot> = buildList(apps.size + 2) {
    add(DialSlot.Today)
    apps.mostUsed().forEach { add(DialSlot.App(it)) }
    add(DialSlot.Styles)
}

/** What activating the slot under the index does. */
sealed interface DialActivation {
    data class Launch(val app: AppInfo) : DialActivation
    data object OpenStyleSwitcher : DialActivation
    data object RequestPermissions : DialActivation
    data object Refresh : DialActivation
}

/** "Hoy" asks for the calendar permission while it is missing and otherwise re-reads the sources. */
fun activation(slot: DialSlot, state: LauncherState): DialActivation = when (slot) {
    is DialSlot.App -> DialActivation.Launch(slot.app)
    DialSlot.Styles -> DialActivation.OpenStyleSwitcher
    DialSlot.Today -> if (state.permissions.calendar) DialActivation.Refresh else DialActivation.RequestPermissions
}

/** What a tap at a point of the screen means. */
sealed interface DialTap {
    /** Rotate the ring by this many clicks (positive = clockwise, like the bezel). */
    data class Turn(val steps: Int) : DialTap
    data object Activate : DialTap
    data object None : DialTap
}

object DialGeometry {
    /** Side of the mockup canvas. */
    const val MOCK = 360f
    const val CENTER = 180f
    /** Angle between two neighbouring ring slots: twelve slots make the full turn. */
    const val SLOT_DEGREES = 30f
    const val RING_SLOTS = 12
    /** Radius of the ring of icons. */
    const val RING_RADIUS = 144f
    /** Radius of the daylight ring of the home screen. */
    const val DAY_RADIUS = 124f
    /** Inside this radius a tap acts on the selected slot; outside it picks a ring slot. */
    const val CENTER_TAP_RADIUS = 122f
    /** Finger travel, in mock units, that equals one bezel click when swiping sideways. */
    const val DRAG_PER_STEP = 44f
    /** At most this many pips under the name; longer rings show a sliding window. */
    const val MAX_PIPS = 12

    /** [position] (any integer, the ring never stops) as an index into [count] slots. */
    fun wrapIndex(position: Int, count: Int): Int = if (count <= 0) 0 else Math.floorMod(position, count)

    /**
     * Signed distance in slots from the index to slot [index] when the ring is at [position],
     * the short way round: in [-count/2, count/2). Positive = clockwise of the index.
     */
    fun slotOffset(index: Int, position: Float, count: Int): Float {
        if (count <= 0) return 0f
        val raw = index - position
        var d = raw - count * floor(raw / count)
        if (d >= count / 2f) d -= count
        return d
    }

    /**
     * Opacity of a slot at [offset] slots from the index. A ring of up to twelve slots shows them
     * all; a longer one only has room for the nearest eleven and fades the rest out towards 6 o'clock.
     */
    fun slotAlpha(offset: Float, count: Int): Float {
        if (count <= RING_SLOTS) return 1f
        val distance = abs(offset)
        return when {
            distance <= 4.5f -> 1f
            distance >= 5.5f -> 0f
            else -> 5.5f - distance
        }
    }

    /** The position that brings [slotIndex] under the index from [current], turning the short way. */
    fun targetFor(current: Int, slotIndex: Int, count: Int): Int {
        if (count <= 0) return current
        var delta = Math.floorMod(slotIndex - current, count)
        if (delta > count / 2) delta -= count
        return current + delta
    }

    /**
     * How many clicks away the ring slot drawn at the point ([x], [y]) is, on a screen of side
     * [size] px; null when the point is not on a visible slot of the ring.
     */
    fun ringStepsAt(x: Float, y: Float, size: Float, count: Int): Int? {
        if (size <= 0f || count <= 0) return null
        val unit = size / MOCK
        val dx = x - size / 2f
        val dy = y - size / 2f
        if (hypot(dx, dy) < CENTER_TAP_RADIUS * unit) return null
        val clockDegrees = Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble())).toFloat()
        val drawn = (clockDegrees / SLOT_DEGREES).roundToInt()
        // The slot that many clicks away is drawn there only if the short way round lands on the same spot.
        val steps = slotOffset(drawn, 0f, count).roundToInt()
        val sameSpot = Math.floorMod(drawn - steps, RING_SLOTS) == 0
        return if (sameSpot && slotAlpha(steps.toFloat(), count) >= 0.5f) steps else null
    }

    fun tapAt(x: Float, y: Float, size: Float, count: Int): DialTap {
        if (size <= 0f) return DialTap.None
        if (hypot(x - size / 2f, y - size / 2f) < CENTER_TAP_RADIUS * size / MOCK) return DialTap.Activate
        val steps = ringStepsAt(x, y, size, count) ?: return DialTap.None
        return if (steps == 0) DialTap.Activate else DialTap.Turn(steps)
    }

    /** First slot shown as a pip so that [index] stays in view; 0 while everything fits. */
    fun pipWindowStart(index: Int, count: Int, max: Int = MAX_PIPS): Int =
        if (count <= max) 0 else (index - max / 2).coerceIn(0, count - max)

    /**
     * Width, in mock units, available to a line of text whose baseline is at [baselineY] without
     * leaving the circle of [radius] around the centre. [textSize] accounts for the line's own height.
     */
    fun centerWidth(baselineY: Float, radius: Float, textSize: Float = 13f): Float {
        val top = baselineY - textSize * 0.8f
        val bottom = baselineY + textSize * 0.25f
        val dy = maxOf(abs(top - CENTER), abs(bottom - CENTER))
        return if (dy >= radius) 0f else 2f * sqrt(radius * radius - dy * dy)
    }
}

/** The amber arc of the home screen, in clock degrees on a 12 h dial: light left from now to sunset. */
data class LightArc(val startDegrees: Float, val sweepDegrees: Float)

/** Null at night or when the sun times are unknown: then there is no light to draw. */
fun lightArc(now: LocalTime, daylight: Daylight?): LightArc? {
    val left = daylight?.remaining(now) ?: return null
    val minutes = left.toMinutes()
    if (minutes <= 0) return null
    // 12 h make the full turn, so a minute is half a degree; a longer day cannot draw more than one turn.
    return LightArc(RoundScreen.angleOf12h(now.hour, now.minute), min(minutes / 2f, 359.9f))
}

object DialType {
    /** The system font scale applies to every text, but never beyond what its row can hold. */
    fun fontMultiplier(fontScale: Float, cap: Float): Float =
        if (fontScale.isNaN()) 1f else fontScale.coerceIn(0.85f, cap)

    /** Size, in mock units, of the selected app's name: long names step down before they ellipsize. */
    fun nameSize(label: String): Float = when {
        label.length <= 9 -> 52f
        label.length <= 13 -> 42f
        else -> 34f
    }
}
