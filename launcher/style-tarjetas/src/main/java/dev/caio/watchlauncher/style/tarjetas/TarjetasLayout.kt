package dev.caio.watchlauncher.style.tarjetas

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// Pure layout and navigation maths of the card stack. Every length is in design pixels of the
// 360 x 360 mock-up, which are the physical pixels of the watch; the composables map one design
// pixel to one dp through a scaled Density.

/** The stack, top to bottom: now, weather, body, notices, apps. */
const val CARD_COUNT = 5

/** The last card: the apps view. The bezel moves the app focus while it is open. */
const val APPS_CARD = CARD_COUNT - 1

/** The notices card in the stack. */
const val NOTICES_CARD = 3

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
 * [entryCount] is the number of apps plus one for the style switcher, the last stop.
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
 * it is one bezel click. Inside the apps view it turns the page: swiping up on the last page lands
 * on the style switcher, and swiping down on the first page goes back to the stack.
 */
fun Nav.swiped(direction: Int, entryCount: Int): Nav {
    if (card != APPS_CARD) return rotated(direction, entryCount)
    val appCount = entryCount - 1
    val page = pageOf(entry, appCount) + direction
    return when {
        page < 0 -> Nav(APPS_CARD - 1, 0)
        page >= pageCount(appCount) -> Nav(APPS_CARD, appCount.coerceAtLeast(0))
        else -> Nav(APPS_CARD, page * PAGE_SIZE)
    }
}

/** Keeps the focus valid when the list of apps shrinks under it. */
fun Nav.clamped(entryCount: Int): Nav =
    if (entry < entryCount) this else copy(entry = (entryCount - 1).coerceAtLeast(0))

// --- card frames ----------------------------------------------------------------------------

/**
 * Geometry of one card: the box, the opacity of its ground ([alpha]; never applied to its text),
 * its [corner] radius and how focused it is ([focus] 1 = the amber-bordered card in front).
 */
data class Frame(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val alpha: Float,
    val corner: Float,
    val focus: Float,
) {
    val bottom: Float get() = top + height
}

// The home: "now" in front, the weather row and the steps line peeking under it.
internal val NOW_FOCUS = Frame(44f, 54f, 272f, 162f, 1f, 28f, 1f)
internal val NEAR = Frame(52f, 224f, 256f, 62f, 0.85f, 26f, 0f)
internal val FAR = Frame(84f, 294f, 192f, 64f, 0.5f, 24f, 0f)
// With a card open: the clock chip on top, the open card (narrow enough to leave 14 px of black
// before the track on the right), the next card peeking below.
internal val GONE = Frame(86f, 28f, 188f, 54f, 0.6f, 24f, 0f)
internal val DETAIL = Frame(38f, 90f, 276f, 184f, 1f, 28f, 1f)
internal val UNDER = Frame(74f, 284f, 212f, 70f, 0.5f, 24f, 0f)
// Rest positions nobody sees, so cards slide in and out instead of popping.
// Leaves with the open card under it, at the same pace, so the two go as one block.
private val ABOVE = Frame(86f, -262f, 188f, 54f, 0.6f, 24f, 0f)
private val BELOW = Frame(96f, 366f, 168f, 64f, 0f, 24f, 0f)
/** A card folded away: it slips behind the clock chip and is gone. */
private val TUCKED = GONE.copy(alpha = 0f)
/** The open notices card when the apps take the screen: it slides up and out, whole and opaque. */
private val EXIT_UP = Frame(38f, -200f, 276f, 184f, 1f, 28f, 1f)

/** The frame of [card] when the stack rests on [focus]. */
private fun settledFrame(card: Int, focus: Int): Frame {
    val offset = card - focus
    return when {
        card == 0 -> if (focus == 0) NOW_FOCUS else if (focus == APPS_CARD) ABOVE else GONE
        focus == APPS_CARD -> when (card) {
            // The apps line drops out of sight before the grid shows.
            APPS_CARD -> BELOW
            NOTICES_CARD -> EXIT_UP
            else -> TUCKED
        }
        focus == 0 -> when (offset) {
            1 -> NEAR
            2 -> FAR
            else -> BELOW
        }
        offset < 0 -> TUCKED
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

// --- faces ------------------------------------------------------------------------------------

/** What a card shows, which depends on where it sits in the stack. */
enum class Role {
    /** Nothing: the card is out of sight. */
    HIDDEN,
    /** The first card folded above an open one: the current time, on every screen. */
    CLOCK,
    /** In front, fully open. */
    OPEN,
    /** Peeking under "now" on the home: the weather row, the steps line. */
    HOME,
    /** Peeking under an open card: one line. */
    PEEK,
}

/** The face [card] shows while the stack rests on [focus]. */
fun settledRole(card: Int, focus: Int): Role {
    val offset = card - focus
    return when {
        card == 0 -> if (focus == 0) Role.OPEN else Role.CLOCK
        // The notices leave whole, still open, when the apps take the screen.
        focus == APPS_CARD -> if (card == NOTICES_CARD) Role.OPEN else Role.HIDDEN
        offset == 0 -> Role.OPEN
        focus == 0 && offset in 1..2 -> Role.HOME
        offset == 1 -> Role.PEEK
        else -> Role.HIDDEN
    }
}

/** Height of a compact face: it is laid out this tall against the bottom edge of its card. */
fun bandOf(card: Int, role: Role): Float = when (role) {
    Role.CLOCK -> GONE.height
    Role.HOME -> if (card == 1) NEAR.height else FAR.height
    Role.PEEK -> UNDER.height
    else -> 0f
}

/** Width a face is laid out at; it never changes, so no text is laid out again while cards move. */
fun faceWidth(card: Int, role: Role): Float = when (role) {
    Role.OPEN -> if (card == 0) NOW_FOCUS.width else DETAIL.width
    Role.CLOCK -> GONE.width
    Role.HOME -> if (card == 1) NEAR.width else FAR.width
    Role.PEEK -> UNDER.width
    Role.HIDDEN -> 0f
}

/** Height of the open face of [card]. */
fun openHeight(card: Int): Float = if (card == 0) NOW_FOCUS.height else DETAIL.height

/**
 * The faces of a card at one instant: at rest only [first] shows; during a card change [first]
 * leaves and [second] arrives. [reveal] is how much of the open face shows, from its top, in
 * card pixels: the rest dissolves, so a line is never sliced by the moving card edge and never
 * runs into the compact face under it.
 */
data class Faces(
    val first: Role,
    val firstAlpha: Float,
    val second: Role,
    val secondAlpha: Float,
    val reveal: Float,
)

private fun ramp(t: Float, from: Float, to: Float): Float = ((t - from) / (to - from)).coerceIn(0f, 1f)

/** A leaving face keeps full strength until 40 % of the travel and is gone by 70 %. */
private fun leaving(t: Float): Float = 1f - ramp(t, 0.4f, 0.7f)

/** An arriving face is on its way from the first frames: there by 55 % of the travel. */
private fun arriving(t: Float): Float = ramp(t, 0.05f, 0.55f)

/**
 * What [card] shows at [position]. A card that opens or folds has both faces on screen, apart from
 * each other: the compact face rides the bottom edge of the card and the open face is revealed
 * above it, so the two never overlap and the card is never empty. Two compact faces (the steps
 * line turning into the body summary) swap in place, one out and then the other in, at the middle of the move.
 *
 * The first card is the exception: its clock is one piece of type that travels from the open card
 * to the chip ([clockTravel]), so nothing is cross-faded there; the rest of the open face leaves.
 */
fun facesOf(card: Int, position: Float): Faces {
    val p = position.coerceIn(0f, APPS_CARD.toFloat())
    val lower = floor(p).toInt().coerceAtMost(APPS_CARD)
    val t = p - lower
    val from = settledRole(card, lower)
    val frame = cardFrame(card, p)
    if (t == 0f) return Faces(from, 1f, Role.HIDDEN, 0f, frame.height)
    val to = settledRole(card, lower + 1)
    return when {
        from == to -> Faces(from, 1f, Role.HIDDEN, 0f, frame.height)
        card == 0 -> Faces(from, if (from == Role.OPEN) leaving(t) else 1f, to, if (to == Role.OPEN) arriving(t) else 1f, frame.height)
        // Into and out of sight the content goes with its card, a little ahead of the ground.
        from == Role.HIDDEN -> Faces(to, ramp(t, 0.05f, 0.55f), Role.HIDDEN, 0f, frame.height)
        to == Role.HIDDEN -> Faces(from, 1f - ramp(t, 0.45f, 0.95f), Role.HIDDEN, 0f, frame.height)
        from == Role.OPEN -> {
            val compact = arriving(t)
            Faces(from, leaving(t), to, compact, revealOf(frame.height, bandOf(card, to), compact))
        }
        to == Role.OPEN -> {
            val compact = leaving(t)
            Faces(from, compact, to, arriving(t), revealOf(frame.height, bandOf(card, from), compact))
        }
        else -> Faces(from, 1f - ramp(t, 0.3f, 0.5f), to, ramp(t, 0.5f, 0.7f), frame.height)
    }
}

/**
 * The open face stays clear of the compact [band] at the bottom of the card for as long as that
 * face can be read at all; only when it is nearly gone does the rest of the open face show.
 */
private fun revealOf(height: Float, band: Float, compactAlpha: Float): Float =
    (height - band * (compactAlpha * 4f).coerceAtMost(1f)).coerceAtLeast(0f)

/**
 * How far the clock of the first card has travelled from its place in the open card (0) to the
 * centre of the chip (1). It is the same piece of type all the way, only smaller. It stays put
 * for the first quarter of the card change, while the title under it is still there to collide with.
 */
fun clockTravel(position: Float): Float {
    val e = ramp(position, 0.25f, 1f)
    return e * e * (3f - 2f * e)
}

/** Lines dissolve over this many pixels at the reveal edge instead of being cut. */
const val REVEAL_FADE = 30f

/** No glyph may be drawn above [EDGE_TOP] or below [EDGE_BOTTOM]: the round edge would cut it. */
const val EDGE_TOP = 24f
const val EDGE_BOTTOM = 336f

/**
 * Opacity of a line of text that spans [top]..[bottom] on screen: it is gone before it reaches the
 * rim of the round screen, so cards sliding in and out never show half a glyph.
 */
fun edgeAlpha(top: Float, bottom: Float, edgeTop: Float = EDGE_TOP): Float =
    min(ramp(top, edgeTop, edgeTop + 12f), ramp(EDGE_BOTTOM - bottom, 0f, 12f))

/** The clock on the chip is narrow and centred: the rim only reaches it this close to the top. */
const val EDGE_TOP_CLOCK = 6f

/** Opacity of the apps view: it comes in, growing from 92 %, as the notices card leaves. */
fun appsAlpha(position: Float): Float = ramp(position - (APPS_CARD - 1), 0.3f, 0.9f)

/** Scale of the apps view while it comes in. */
fun appsScale(position: Float): Float = 0.92f + 0.08f * ramp(position - (APPS_CARD - 1), 0.3f, 1f)

// --- touch ------------------------------------------------------------------------------------

/** Below this y a tap on the home lands on the weather row, and below [HOME_BODY_Y] on the body. */
const val HOME_WEATHER_Y = 220f
const val HOME_BODY_Y = 290f
/** With a card open, taps above this y go to the previous card and below [OPEN_NEXT_Y] to the next. */
const val OPEN_PREVIOUS_Y = 86f
const val OPEN_NEXT_Y = 279f

/**
 * The card a tap at design [y] is meant for while the stack rests on [focus]. The screen is cut
 * in horizontal bands around the cards, so every target is at least 64 px tall and as wide as the
 * screen however small the peeking card looks. Not used inside the apps view.
 */
fun tapTarget(focus: Int, y: Float): Int = when {
    focus == 0 -> if (y < HOME_WEATHER_Y) 0 else if (y < HOME_BODY_Y) 1 else 2
    y < OPEN_PREVIOUS_Y -> focus - 1
    y < OPEN_NEXT_Y -> focus
    else -> (focus + 1).coerceAtMost(APPS_CARD)
}

/** One of the horizontal bands of [tapTarget]: taps from [top] down to [bottom] are meant for [card]. */
data class TapBand(val card: Int, val top: Float, val bottom: Float)

/** The bands of [tapTarget] while the stack rests on [focus], top to bottom: what a screen reader is told is there. */
fun tapBands(focus: Int): List<TapBand> {
    val cuts = if (focus == 0) listOf(0f, HOME_WEATHER_Y, HOME_BODY_Y, DESIGN_SIZE) else listOf(0f, OPEN_PREVIOUS_Y, OPEN_NEXT_Y, DESIGN_SIZE)
    return cuts.zipWithNext { top, bottom -> TapBand(tapTarget(focus, (top + bottom) / 2f), top, bottom) }
}

// --- position track (clock degrees: 0 = 12 o'clock, clockwise) ------------------------------

const val TRACK_START_DEGREES = 62f
const val TRACK_SWEEP_DEGREES = 56f
/** The black between two segments of the track. */
const val TRACK_GAP_DEGREES = 3f
/** The track is drawn on this radius, 3 px wide: 14 px of black from the open card. */
const val TRACK_RADIUS = 172f

/** Sweep of one of [count] segments. */
fun segmentSweep(count: Int): Float =
    (TRACK_SWEEP_DEGREES - TRACK_GAP_DEGREES * (count - 1)) / count.coerceAtLeast(1)

/**
 * Where a segment starts. [index] may be fractional: the amber thumb is the segment of the
 * animated stack position, and slides from one segment to the next.
 */
fun segmentStart(index: Float, count: Int): Float =
    TRACK_START_DEGREES + index.coerceIn(0f, (count - 1).toFloat().coerceAtLeast(0f)) * (segmentSweep(count) + TRACK_GAP_DEGREES)

/**
 * Whether the notices segment of the track is tinted: a warning is then seen from any card
 * without opening anything. The thumb covers it once the stack gets there.
 */
fun showsNoticeMark(warnings: Int, position: Float): Boolean = warnings > 0 && position < NOTICES_CARD - 0.5f

/** 0 while the stack rests on a card, 1 halfway between two: drives the bezel tick ring. */
fun transitionAmount(position: Float): Float {
    val fraction = position - floor(position)
    return 1f - abs(2f * fraction - 1f)
}

// --- apps grid --------------------------------------------------------------------------------

/** Tiles per page: rows of 3, 4 and 3, the honeycomb of the mock-up. */
const val PAGE_SIZE = 10
/** With this many apps or fewer the tiles grow: there is room, and bigger is easier to hit. */
const val FEW_APPS = 6
const val TILE_SIZE = 60
const val TILE_SIZE_BIG = 68
/** Black between two tiles of a row, and between two rows. */
const val TILE_GAP_X = 12
const val TILE_GAP_Y = 8
/** The grid is centred on this line, between the header and the style button. */
const val GRID_CENTRE_Y = 192
/** The style switcher button, bottom centre: a 36 px ring with a 64 px tall touch band. */
const val SWITCHER_CENTRE_Y = 315
const val SWITCHER_SIZE = 36
const val SWITCHER_BAND_TOP = 292

fun tileSize(appCount: Int): Int = if (appCount <= FEW_APPS) TILE_SIZE_BIG else TILE_SIZE

/**
 * How [onPage] tiles are split in rows. A full page is the 3 + 4 + 3 honeycomb; with few apps the
 * rows are balanced (2 + 2, 3 + 2, 3 + 3) so the cluster looks composed, not left over.
 */
fun gridRows(onPage: Int, appCount: Int): List<Int> = when {
    onPage <= 0 -> emptyList()
    onPage <= 3 -> listOf(onPage)
    appCount <= FEW_APPS -> listOf((onPage + 1) / 2, onPage / 2)
    onPage <= 7 -> listOf(3, onPage - 3)
    else -> listOf(3, 4, onPage - 7)
}

/** Top-left corner of a tile. */
data class Spot(val left: Int, val top: Int)

/**
 * Where the tile in [slot] of a page with [onPage] tiles sits. Every row is centred and the
 * whole cluster is centred on [GRID_CENTRE_Y], so one row or two do not hang from the top.
 */
fun tileSpot(slot: Int, onPage: Int, appCount: Int): Spot {
    val rows = gridRows(onPage, appCount)
    val size = tileSize(appCount)
    var row = 0
    var first = 0
    while (row < rows.size - 1 && slot >= first + rows[row]) {
        first += rows[row]
        row++
    }
    val pitchX = size + TILE_GAP_X
    val pitchY = size + TILE_GAP_Y
    val rowWidth = rows[row] * pitchX - TILE_GAP_X
    val height = rows.size * pitchY - TILE_GAP_Y
    return Spot(
        left = (DESIGN_SIZE.toInt() - rowWidth) / 2 + pitchX * (slot - first),
        top = GRID_CENTRE_Y - height / 2 + pitchY * row,
    )
}

/** Never 0: an empty grid is still one page. */
fun pageCount(appCount: Int): Int = max(1, (appCount + PAGE_SIZE - 1) / PAGE_SIZE)

/** The page of [entry]; the style switcher (the entry after the last app) stays on the last page. */
fun pageOf(entry: Int, appCount: Int): Int = min(entry, max(appCount - 1, 0)).coerceAtLeast(0) / PAGE_SIZE

/** The apps shown on [page]; empty when there are none. */
fun pageApps(page: Int, appCount: Int): IntRange {
    val first = page * PAGE_SIZE
    return first..min(first + PAGE_SIZE - 1, appCount - 1)
}

// --- always-on --------------------------------------------------------------------------------

/** How far the always-on block wanders, in pixels each way. */
const val AMBIENT_SHIFT = 4

/**
 * Burn-in protection: the always-on block moves to another spot within +-[AMBIENT_SHIFT] px every
 * minute. Returns (dx, dy) for a minute of the day; consecutive minutes never share a spot.
 */
fun ambientShift(minuteOfDay: Int): Pair<Int, Int> {
    val span = 2 * AMBIENT_SHIFT + 1
    val m = Math.floorMod(minuteOfDay, span * span)
    return (m * 2 % span - AMBIENT_SHIFT) to (m * 5 % span + m / span) % span - AMBIENT_SHIFT
}

/** Waking up this long after the last touch or bezel click shows "now", not the card left open. */
const val RESUME_MILLIS = 15_000L

/** Whether waking from always-on goes back to the first card. */
fun wakesOnNow(idleMillis: Long): Boolean = idleMillis > RESUME_MILLIS

// --- type -------------------------------------------------------------------------------------

/**
 * The system font scale is applied to every text of the style, but only within this range: under
 * 0.9 the small lines drop below what reads on a 300 dpi wrist, and over 1.15 the cards, which
 * cannot grow on a 360 px round screen, would clip their own text.
 */
const val MIN_FONT_SCALE = 0.9f
const val MAX_FONT_SCALE = 1.15f

fun cappedFontScale(system: Float): Float = system.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)

/** From this scale on the tight rows drop their least important item (the fourth forecast hour). */
const val LARGE_FONT_SCALE = 1.08f
