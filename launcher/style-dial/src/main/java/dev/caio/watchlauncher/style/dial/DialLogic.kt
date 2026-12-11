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

/**
 * Where a tap that activates the selection landed: the centre disc (the name, its data and the
 * pill, one big target), or the icon under the index.
 */
enum class DialZone { CENTRE, INDEX }

/**
 * What a tap on [zone] does. The centre does what its pill says: "Abrir", or "Permitir" while the
 * slot's datum is missing only for lack of a permission ([needsPermission]). The icon under the
 * index always opens its app, so an app can still be opened without granting anything.
 * "Hoy" asks for the calendar permission while it is missing and otherwise re-reads the sources.
 */
fun activation(slot: DialSlot, state: LauncherState, zone: DialZone = DialZone.CENTRE): DialActivation = when (slot) {
    is DialSlot.App ->
        if (zone == DialZone.CENTRE && needsPermission(slot.app, state)) DialActivation.RequestPermissions
        else DialActivation.Launch(slot.app)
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
    /** Side of the mockup canvas: one unit is one physical pixel of the watch. */
    const val MOCK = 360f
    const val CENTER = 180f
    /** Angle between two neighbouring ring slots: twelve slots make the full turn. */
    const val SLOT_DEGREES = 30f
    const val RING_SLOTS = 12
    /** Radius of the ring of icons. */
    const val RING_RADIUS = 144f
    /** Radius of the daylight ring of the home screen. */
    const val DAY_RADIUS = 128f
    /** What a row of text keeps clear of the daylight ring, both sides together. */
    const val DAY_CLEARANCE = 28f
    /**
     * Inside this radius a tap acts on the selected slot; outside it picks a ring slot. The band
     * left for the ring is 64 units deep: the smallest target a finger hits reliably on this watch.
     */
    const val CENTER_TAP_RADIUS = 116f
    /** The pill ("Abrir"): 124 x 56, the biggest single control of the screen. */
    const val PILL_CENTER_Y = 264f
    const val PILL_WIDTH = 124f
    const val PILL_HEIGHT = 56f
    /** Its corners leave the centre disc by a few units: a finger gets this much around it. */
    const val PILL_TAP_SLOP = 4f
    /** Finger travel, in mock units, that equals one bezel click when swiping sideways. */
    const val DRAG_PER_STEP = 44f
    /** A ring longer than twelve shows this many slots on each side of the index. */
    const val LONG_RING_REACH = 5

    /** [position] (any integer, the ring never stops) as an index into [count] slots. */
    fun wrapIndex(position: Int, count: Int): Int = if (count <= 0) 0 else Math.floorMod(position, count)

    /**
     * Signed distance in slots from the index to slot [index] when the ring is at [position],
     * the short way round: in [-count/2, count/2). Positive = clockwise of the index.
     *
     * A short ring with an even number of slots rests with one more slot on the right than on the
     * left (apps are clockwise of "Hoy"), so its seam sits half a slot further right:
     * [-count/2 + 0.5, count/2 + 0.5). With no apps at all, the style switcher is at 1 o'clock.
     */
    fun slotOffset(index: Int, position: Float, count: Int): Float {
        if (count <= 0) return 0f
        val raw = index - position
        var d = raw - count * floor(raw / count)
        if (d >= count / 2f + arcCentre(count)) d -= count
        return d
    }

    /** Middle of the arc a short ring occupies at rest, in slots from the index: 0 or 0.5. */
    private fun arcCentre(count: Int): Float = if (count < RING_SLOTS && count % 2 == 0) 0.5f else 0f

    /**
     * Opacity of a slot at [offset] slots from the index.
     * - Twelve slots fill the ring: always visible.
     * - Fewer leave empty spots (see [emptySpotAlpha]): a slot fades out over the half slot past
     *   either end of its arc, so the one that crosses the seam disappears on one side before it
     *   shows on the other.
     * - More than twelve: the nearest eleven, all of them at full strength; the spot at 6 o'clock
     *   belongs to the counter that says how many more there are, so a slot is gone before it
     *   comes within half a spot of it.
     */
    fun slotAlpha(offset: Float, count: Int): Float = when {
        count == RING_SLOTS -> 1f
        count < RING_SLOTS -> (count - 2f * abs(offset - arcCentre(count))).coerceIn(0f, 1f)
        else -> ((LONG_RING_REACH + 0.5f - abs(offset)) * 4f).coerceIn(0f, 1f)
    }

    /**
     * A short ring is still a complete dial: the spots no slot occupies are marked with a dot.
     * Opacity of the dot at [offset] slots from the index; it gives way to a slot that fades in.
     */
    fun emptySpotAlpha(offset: Float, count: Int): Float =
        if (count >= RING_SLOTS) 0f else 1f - slotAlpha(offset, count)

    /** How many slots a long ring cannot show at once; 0 while everything fits. */
    fun hiddenSlots(count: Int): Int = if (count > RING_SLOTS) count - (2 * LONG_RING_REACH + 1) else 0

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
        // -6..6: the spot on the ring, in slots from the index.
        val drawn = (clockDegrees / SLOT_DEGREES).roundToInt()
        if (count == RING_SLOTS) return if (drawn == 6) -6 else drawn
        // The counter at 6 o'clock of a long ring: half a turn further on.
        if (count > RING_SLOTS && abs(drawn) == 6) return 6
        // A slot rests on that spot only if the ring, at rest, draws one there.
        val steps = slotOffset(Math.floorMod(drawn, count), 0f, count).roundToInt()
        return if (steps == drawn && slotAlpha(steps.toFloat(), count) >= 0.5f) steps else null
    }

    /**
     * What a tap at ([x], [y]) means on a screen of side [size] px. [pill] says that the centre shows
     * its pill ("Abrir"): its corners reach a little into the ring's band, and there the pill wins.
     */
    fun tapAt(x: Float, y: Float, size: Float, count: Int, pill: Boolean = false): DialTap {
        if (size <= 0f) return DialTap.None
        if (inCentre(x, y, size, pill)) return DialTap.Activate
        val steps = ringStepsAt(x, y, size, count) ?: return DialTap.None
        return if (steps == 0) DialTap.Activate else DialTap.Turn(steps)
    }

    /** Which part of the selected slot an activating tap at ([x], [y]) is meant for. */
    fun zoneAt(x: Float, y: Float, size: Float, pill: Boolean = false): DialZone =
        if (inCentre(x, y, size, pill)) DialZone.CENTRE else DialZone.INDEX

    private fun inCentre(x: Float, y: Float, size: Float, pill: Boolean): Boolean {
        val unit = size / MOCK
        if (hypot(x - size / 2f, y - size / 2f) < CENTER_TAP_RADIUS * unit) return true
        return pill &&
            abs(x - size / 2f) <= (PILL_WIDTH / 2f + PILL_TAP_SLOP) * unit &&
            abs(y - PILL_CENTER_Y * unit) <= (PILL_HEIGHT / 2f + PILL_TAP_SLOP) * unit
    }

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

/**
 * The arc of the home screen, in clock degrees on a 12 h dial. By day it is the light left, from
 * now to sunset; at [night] it is the darkness left, from now to sunrise.
 */
data class LightArc(val startDegrees: Float, val sweepDegrees: Float, val night: Boolean = false)

/** Null when the sun times are unknown: then there is nothing to draw, not even the "now" mark. */
fun lightArc(now: LocalTime, daylight: Daylight?): LightArc? {
    daylight ?: return null
    val start = RoundScreen.angleOf12h(now.hour, now.minute)
    val nowMinutes = now.hour * 60 + now.minute
    val left = daylight.remaining(now)?.toMinutes()
    if (left != null && left > 0) return LightArc(start, sweep(left))
    val sunrise = daylight.sunrise.hour * 60 + daylight.sunrise.minute
    // Before sunrise it comes today; after sunset, tomorrow (the same wall-clock time, near enough).
    val dark = Math.floorMod(sunrise - nowMinutes, 24 * 60).toLong()
    return LightArc(start, sweep(if (dark == 0L) 24 * 60 else dark), night = true)
}

/** 12 h make the full turn, so a minute is half a degree; a longer wait cannot draw more than one turn. */
private fun sweep(minutes: Long): Float = min(minutes / 2f, 359.9f)

/**
 * Ambient: how far, in mock units, the texts are moved at [minute] so that no pixel stays lit for
 * hours. A slow walk over a 5 x 5 grid of 2-unit steps, at most 4 units from the resting place.
 */
fun burnInShift(minute: Int): androidx.compose.ui.unit.IntOffset {
    val m = Math.floorMod(minute, 60)
    return androidx.compose.ui.unit.IntOffset((m % 5 - 2) * 2, (m / 5 % 5 - 2) * 2)
}

object DialType {
    /**
     * The system font scale makes text larger, up to what its row can hold ([cap]). It never makes
     * it smaller: the sizes at scale 1 are already the floor that reads at a glance on this watch.
     */
    fun fontMultiplier(fontScale: Float, cap: Float): Float =
        if (fontScale.isNaN()) 1f else fontScale.coerceIn(1f, maxOf(1f, cap))

    /**
     * The font size, between [smallest] and [largest], at which a line that measures [naturalWidth]
     * at [largest] fits in [room]. A line that needs less than [smallest] keeps it and is clipped.
     */
    fun fittingSize(largest: Float, smallest: Float, naturalWidth: Float, room: Float): Float {
        if (naturalWidth <= room || naturalWidth <= 0f) return largest
        // A little slack: glyph advances are rounded to whole pixels.
        return (largest * room * 0.98f / naturalWidth).coerceIn(min(smallest, largest), largest)
    }

    /** Sizes of the selected app's name on one line, in mock units (px on the watch): 21, 18 and 16 sp. */
    val NAME_SIZES = floatArrayOf(40f, 34f, 30f)
    /** A name too long for one line at the smallest step is set on two lines of this size... */
    const val NAME_TWO_LINES = 28f
    const val NAME_LINE_HEIGHT = 31f
    /** ...and only a name too long even for that shrinks to this, and is cut at the end of its second line. */
    const val NAME_TWO_LINES_MIN = 24f
    /** Widest a name may be: it never reaches the icons at 9 and 3 o'clock. */
    const val NAME_WIDTH = 204f

    /**
     * The step of [NAME_SIZES] at which a name that measures [naturalWidth] at the first one fits
     * on one line of [room]; null when it needs two lines.
     */
    fun nameSize(naturalWidth: Float, room: Float): Float? {
        val first = NAME_SIZES[0]
        return NAME_SIZES.firstOrNull { naturalWidth * it / first <= room }
    }

    /**
     * The first letters of a word say little ("del r…"): up to three of them are given up to end
     * on a whole word. A longer piece is kept: dropping it would throw away room the line has.
     */
    private const val MAX_FRAGMENT = 3

    /**
     * Where to cut [text] when only its first [fits] characters fit: at the last word boundary when
     * the cut would otherwise leave a stub of a word, so the ellipsis follows something readable;
     * and never leaving a separator or a punctuation mark dangling before it. Returns the number
     * of characters to keep.
     */
    fun clipEnd(text: String, fits: Int): Int {
        if (fits >= text.length) return text.length
        var end = fits.coerceAtLeast(0)
        if (end > 0 && !text[end].isWhitespace()) {
            val space = text.lastIndexOf(' ', end - 1)
            if (space > 0 && end - space - 1 <= MAX_FRAGMENT) end = space
        }
        while (end > 0 && (text[end - 1].isWhitespace() || text[end - 1] in DANGLING)) end--
        return end
    }

    private const val DANGLING = "·,;:-–—("
}
