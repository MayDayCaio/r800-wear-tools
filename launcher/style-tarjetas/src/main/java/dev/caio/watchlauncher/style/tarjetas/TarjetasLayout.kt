package dev.caio.watchlauncher.style.tarjetas

import kotlin.math.abs
import kotlin.math.floor

// Pure layout and navigation maths of the card stack. Every length is in design pixels of the
// 360 x 360 mock-up; the composables map one design pixel to one dp through a scaled Density.

/** The stack, top to bottom: now, weather, body, notices, apps. */
const val CARD_COUNT = 5

/** The last card: the apps view. The bezel moves the app focus while it is open. */
const val APPS_CARD = CARD_COUNT - 1

/** Diameter of the mock-up. */
const val DESIGN_SIZE = 360f

/**
 * Where the user is: the focused [card] and, inside the apps view, the focused [entry]
 * (apps first, the style switcher as the last entry).
 */
data class Nav(val card: Int = 0, val entry: Int = 0)

/**
 * The bezel: each click moves one card down the stack (clockwise) or up; inside the apps view it
 * moves the app focus instead, and turning back on the first app returns to the previous card.
 * [entryCount] is the number of apps plus one for the style switcher entry.
 */
fun Nav.rotated(steps: Int, entryCount: Int): Nav {
    var card = card
    var entry = entry
    val direction = if (steps > 0) 1 else -1
    repeat(abs(steps)) {
        if (card == APPS_CARD) {
            val next = entry + direction
            when {
                next < 0 -> { card = APPS_CARD - 1; entry = 0 }
                next < entryCount -> entry = next
            }
        } else {
            card = (card + direction).coerceAtLeast(0)
            entry = 0
        }
    }
    return Nav(card, entry)
}

/**
 * A vertical swipe: [direction] +1 is a swipe up (next), -1 a swipe down (previous). On the stack
 * it is one bezel click; inside the apps view it turns the page, and swiping down on the first
 * page goes back to the stack.
 */
fun Nav.swiped(direction: Int, entryCount: Int): Nav {
    if (card != APPS_CARD) return rotated(direction, entryCount)
    val page = pageOf(entry) + direction
    return when {
        page < 0 -> Nav(APPS_CARD - 1, 0)
        page >= pageCount(entryCount) -> this
        else -> Nav(APPS_CARD, page * PAGE_SIZE)
    }
}

/** Keeps the focus valid when the list of apps shrinks under it. */
fun Nav.clamped(entryCount: Int): Nav =
    if (entry < entryCount) this else copy(entry = (entryCount - 1).coerceAtLeast(0))

// --- card frames ----------------------------------------------------------------------------

/**
 * Geometry of one card: the box, its [alpha], its [corner] radius and how focused it is
 * ([focus] 1 = the amber-bordered card in front, 0 = a peeking card).
 */
data class Frame(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val alpha: Float,
    val corner: Float,
    val focus: Float,
)

// The boxes of the mock-up.
private val NOW_FOCUS = Frame(44f, 60f, 272f, 156f, 1f, 28f, 1f)
private val NEAR = Frame(52f, 224f, 256f, 62f, 0.85f, 26f, 0f)
private val FAR = Frame(84f, 294f, 192f, 64f, 0.5f, 24f, 0f)
private val GONE = Frame(86f, 28f, 188f, 54f, 0.45f, 24f, 0f)
private val DETAIL = Frame(34f, 90f, 292f, 184f, 1f, 28f, 1f)
private val UNDER = Frame(74f, 284f, 212f, 70f, 0.5f, 24f, 0f)
// Off-screen rest positions, so cards slide in and out instead of popping.
private val ABOVE = Frame(96f, -64f, 168f, 54f, 0f, 24f, 0f)
private val BELOW = Frame(96f, 366f, 168f, 64f, 0f, 24f, 0f)
// The apps card dissolves into the whole screen when it takes the focus.
private val FULL = Frame(0f, 0f, DESIGN_SIZE, DESIGN_SIZE, 0f, DESIGN_SIZE / 2f, 0f)

/** The frame of [card] when the stack rests on [focus]. */
private fun settledFrame(card: Int, focus: Int): Frame {
    val offset = card - focus
    return when {
        focus == APPS_CARD -> if (offset == 0) FULL else ABOVE
        focus == 0 -> when (offset) {
            0 -> NOW_FOCUS
            1 -> NEAR
            2 -> FAR
            else -> BELOW
        }
        offset < -1 -> ABOVE
        offset == -1 -> GONE
        offset == 0 -> DETAIL
        offset == 1 -> UNDER
        else -> BELOW
    }
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * The frame of [card] while the stack is at [position]: a whole number when it rests on that
 * card, in between while it animates from one card to the next.
 */
fun cardFrame(card: Int, position: Float): Frame {
    val p = position.coerceIn(0f, APPS_CARD.toFloat())
    val lower = floor(p).toInt().coerceAtMost(APPS_CARD)
    val from = settledFrame(card, lower)
    val t = p - lower
    if (t == 0f) return from
    val to = settledFrame(card, lower + 1)
    return Frame(
        left = lerp(from.left, to.left, t),
        top = lerp(from.top, to.top, t),
        width = lerp(from.width, to.width, t),
        height = lerp(from.height, to.height, t),
        alpha = lerp(from.alpha, to.alpha, t),
        corner = lerp(from.corner, to.corner, t),
        focus = lerp(from.focus, to.focus, t),
    )
}

/** What a card shows, which depends on where it sits in the stack. */
enum class Role {
    /** Folded away above the focus: one italic line. */
    GONE,
    /** In front, fully open. */
    FOCUS,
    /** The weather row right under "now" on the home: icon, temperature and sunset. */
    RICH,
    /** Peeking below the focus: one mono line. */
    UNDER,
}

fun roleOf(card: Int, position: Float): Role {
    val offset = card - position
    return when {
        offset <= -0.5f -> Role.GONE
        offset < 0.5f -> Role.FOCUS
        card == 1 && position < 0.5f -> Role.RICH
        else -> Role.UNDER
    }
}

// --- scroll indicator (clock degrees: 0 = 12 o'clock, clockwise) ----------------------------

const val TRACK_START_DEGREES = 62f
const val TRACK_SWEEP_DEGREES = 56f
const val THUMB_SWEEP_DEGREES = 12f

/** Where the amber thumb starts on the right-hand track for a stack at [position]. */
fun thumbStartDegrees(position: Float): Float {
    val fraction = (position / (CARD_COUNT - 1)).coerceIn(0f, 1f)
    return TRACK_START_DEGREES + (TRACK_SWEEP_DEGREES - THUMB_SWEEP_DEGREES) * fraction
}

/** 0 while the stack rests on a card, 1 halfway between two: drives the bezel tick ring. */
fun transitionAmount(position: Float): Float {
    val fraction = position - floor(position)
    return 1f - abs(2f * fraction - 1f)
}

// --- apps grid --------------------------------------------------------------------------------

/** Tiles per page: rows of 3, 4 and 3, the honeycomb of the mock-up. */
const val PAGE_SIZE = 10
const val TILE_SIZE = 60
/** Distance between tile columns and rows; also the touch cell of one tile. */
const val TILE_PITCH_X = 72
const val TILE_PITCH_Y = 68

/** Left edge of the tile in [slot] (0..9) of a page. */
fun tileLeft(slot: Int): Int = when {
    slot < 3 -> 78 + TILE_PITCH_X * slot
    slot < 7 -> 42 + TILE_PITCH_X * (slot - 3)
    else -> 78 + TILE_PITCH_X * (slot - 7)
}

/** Top edge of the tile in [slot] (0..9) of a page. */
fun tileTop(slot: Int): Int = when {
    slot < 3 -> 98
    slot < 7 -> 98 + TILE_PITCH_Y
    else -> 98 + 2 * TILE_PITCH_Y
}

fun pageOf(entry: Int): Int = entry / PAGE_SIZE

/** Never 0: an empty grid is still one page. */
fun pageCount(entryCount: Int): Int = ((entryCount + PAGE_SIZE - 1) / PAGE_SIZE).coerceAtLeast(1)

/** The entries shown on [page]. */
fun pageEntries(page: Int, entryCount: Int): IntRange {
    val first = page * PAGE_SIZE
    return first..minOf(first + PAGE_SIZE - 1, entryCount - 1)
}

// --- type -------------------------------------------------------------------------------------

const val MIN_FONT_SCALE = 0.9f
/** Beyond this the fixed card boxes of the round screen would clip their own text. */
const val MAX_FONT_SCALE = 1.15f

/** The system font scale, respected as far as the cards can hold it. */
fun cappedFontScale(system: Float): Float = system.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
