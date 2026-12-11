package dev.caio.watchlauncher.core

/**
 * Tic, the launcher's desk companion: a small round-headed robot with a lamp on its antenna,
 * drawn as a [MASCOT_GRID] x [MASCOT_GRID] pixel grid. An original character of this project.
 *
 * This file is the pure half: (pose, frame) -> grid of cells. `MascotView.kt` paints it.
 */

/** Side of the pixel grid. At 4 px a cell the mascot is 88 px, at 3 px it is 66 px. */
const val MASCOT_GRID = 22

/** Frames per second the poses are drawn for. */
const val MASCOT_FPS = 6

/** What a cell of the grid is painted with. */
object MascotCell {
    const val EMPTY = '.'
    /** The shell: head and body. */
    const val BODY = 'B'
    /** Arms, ears, feet, antenna stem, desk things. */
    const val SHADE = 'S'
    /** The lamp, the chest light and whatever it holds or says. */
    const val ACCENT = 'A'
    /** The eyes. */
    const val EYE = 'E'
    /** Small bright things: the lamp when it flashes, a pressed key, the prongs of the plug. */
    const val LIGHT = 'L'
    /** The visor behind the eyes. */
    const val INK = 'K'
    /** Ambient only: the contour of the silhouette. */
    const val OUTLINE = 'O'
}

/** What the mascot is doing. */
enum class MascotPose {
    /** Curled up with the lamp off, breathing. */
    SLEEPING,
    /** Standing around: blinks, looks about, reads a little, stretches. */
    IDLE,
    /** At a keyboard, stopping now and then to think. */
    TYPING,
    /** One arm up, waving calmly. */
    WAVING,
    /** Waving fast, hopping, lamp flashing, an exclamation mark beside it. */
    ASKING,
    /** Jumping with both arms up among confetti. */
    CELEBRATING,
    /** Lamp out, a loose plug in its hand, a question mark above. */
    UNPLUGGED,
}

/**
 * The pose for a mood. At [night] it sleeps unless a session is working or needs the user;
 * with no session at all it sleeps at any hour.
 */
fun mascotPose(mood: MascotMood, night: Boolean = false): MascotPose = when (mood) {
    MascotMood.NONE -> MascotPose.SLEEPING
    MascotMood.IDLE -> if (night) MascotPose.SLEEPING else MascotPose.IDLE
    MascotMood.DONE -> if (night) MascotPose.SLEEPING else MascotPose.CELEBRATING
    MascotMood.WORKING -> MascotPose.TYPING
    MascotMood.WAITING -> MascotPose.WAVING
    MascotMood.ASKING -> MascotPose.ASKING
    MascotMood.UNREACHABLE -> MascotPose.UNPLUGGED
}

/** One drawing: [MASCOT_GRID] rows of [MASCOT_GRID] [MascotCell] characters, top row first. */
data class MascotFrame(val rows: List<String>) {
    operator fun get(x: Int, y: Int): Char = rows[y][x]

    /** Cells that are not empty. */
    val lit: Int get() = rows.sumOf { row -> row.count { it != MascotCell.EMPTY } }

    override fun toString(): String = rows.joinToString("\n")
}

/** Frames after which a pose repeats. */
fun mascotPeriod(pose: MascotPose): Int = when (pose) {
    MascotPose.SLEEPING -> 32
    MascotPose.IDLE -> 96
    MascotPose.TYPING -> 48
    MascotPose.WAVING -> 24
    MascotPose.ASKING -> 12
    MascotPose.CELEBRATING -> 12
    MascotPose.UNPLUGGED -> 36
}

/** The drawing of [pose] at [frame] (any integer; it wraps at [mascotPeriod]). Pure and cached. */
fun mascotFrame(pose: MascotPose, frame: Int): MascotFrame {
    val f = Math.floorMod(frame, mascotPeriod(pose))
    return FRAMES.getValue(pose)[f]
}

/**
 * The one still drawing of [pose] for ambient mode: the contour of its most telling frame and
 * the eyes, nothing filled.
 */
fun mascotAmbient(pose: MascotPose): MascotFrame = AMBIENT.getValue(pose)

/** The frame number [elapsedMillis] after a start, at [fps]. */
fun mascotFrameAt(elapsedMillis: Long, fps: Int = MASCOT_FPS): Int =
    (elapsedMillis.coerceAtLeast(0) * fps.coerceAtLeast(1) / 1000L).toInt()

// ---------------------------------------------------------------------------------------------
// Drawing
// ---------------------------------------------------------------------------------------------

private val FRAMES: Map<MascotPose, List<MascotFrame>> by lazy {
    MascotPose.entries.associateWith { pose -> List(mascotPeriod(pose)) { draw(pose, it) } }
}

private val AMBIENT: Map<MascotPose, MascotFrame> by lazy {
    MascotPose.entries.associateWith { pose -> contour(mascotFrame(pose, ambientFrameOf(pose))) }
}

/** The frame that says most about each pose when nothing moves. */
private fun ambientFrameOf(pose: MascotPose): Int = when (pose) {
    MascotPose.SLEEPING -> 12
    MascotPose.IDLE -> 0
    MascotPose.TYPING -> 0
    MascotPose.WAVING -> 0
    MascotPose.ASKING -> 2
    MascotPose.CELEBRATING -> 2
    MascotPose.UNPLUGGED -> 0
}

private fun contour(frame: MascotFrame): MascotFrame {
    fun filled(x: Int, y: Int) = x in 0 until MASCOT_GRID && y in 0 until MASCOT_GRID && frame[x, y] != MascotCell.EMPTY
    return MascotFrame(
        List(MASCOT_GRID) { y ->
            String(
                CharArray(MASCOT_GRID) { x ->
                    val cell = frame[x, y]
                    val edge = filled(x, y) && !(filled(x - 1, y) && filled(x + 1, y) && filled(x, y - 1) && filled(x, y + 1))
                    when {
                        cell == MascotCell.EYE && !edge -> MascotCell.EYE
                        edge -> MascotCell.OUTLINE
                        else -> MascotCell.EMPTY
                    }
                },
            )
        },
    )
}

private const val B = MascotCell.BODY
private const val S = MascotCell.SHADE
private const val A = MascotCell.ACCENT
private const val E = MascotCell.EYE
private const val K = MascotCell.INK
private const val L = MascotCell.LIGHT

/** Left edge of the 20-wide character box inside the grid, and the row its antenna tip rests on. */
private const val OX = 1
private const val TOP = 3

private enum class Eyes { OPEN, CLOSED, HAPPY, DOWN, UP, WIDE, PUZZLED }
private enum class Arm { DOWN, TAP_UP, TAP_DOWN, UP, WAVE_IN, WAVE_OUT, HOLD, NONE }
private enum class Lamp { ON, BRIGHT, OFF, DROOP }
private enum class Legs { STAND, SIT, HIDDEN }

private data class Rig(
    /** The whole character, in cells; negative is up. */
    val dy: Int = 0,
    /** The head against the body: 1 sinks it a cell (breathing out, dozing). */
    val headDy: Int = 0,
    val headDx: Int = 0,
    val eyes: Eyes = Eyes.OPEN,
    /** -1 looks left, 1 right. */
    val gaze: Int = 0,
    val left: Arm = Arm.DOWN,
    val right: Arm = Arm.DOWN,
    val lamp: Lamp = Lamp.ON,
    val legs: Legs = Legs.STAND,
    val chest: Boolean = true,
)

private class Sheet {
    private val cells = CharArray(MASCOT_GRID * MASCOT_GRID) { MascotCell.EMPTY }

    /** Coordinates are those of the 20-wide character box; rows are grid rows. */
    fun px(x: Int, y: Int, cell: Char) {
        val gx = x + OX
        if (gx in 0 until MASCOT_GRID && y in 0 until MASCOT_GRID) cells[y * MASCOT_GRID + gx] = cell
    }

    fun rect(x: Int, y: Int, w: Int, h: Int, cell: Char) {
        for (j in 0 until h) for (i in 0 until w) px(x + i, y + j, cell)
    }

    /** [rows] drawn with its top-left corner at ([x], [y]); '.' leaves what is there. */
    fun stamp(x: Int, y: Int, cell: Char, vararg rows: String) {
        rows.forEachIndexed { j, row -> row.forEachIndexed { i, c -> if (c != '.') px(x + i, y + j, cell) } }
    }

    fun frame() = MascotFrame(List(MASCOT_GRID) { y -> String(cells, y * MASCOT_GRID, MASCOT_GRID) })

    fun character(r: Rig) {
        val by = TOP + r.dy
        val hy = by + r.headDy
        val hx = r.headDx

        when (r.legs) {
            Legs.STAND -> {
                rect(7, by + 17, 2, 1, B); rect(11, by + 17, 2, 1, B)
                rect(6, by + 18, 3, 1, S); rect(11, by + 18, 3, 1, S)
            }
            Legs.SIT -> { rect(4, by + 16, 3, 1, S); rect(13, by + 16, 3, 1, S) }
            Legs.HIDDEN -> Unit
        }
        rect(6, by + 11, 8, 5, B)
        rect(7, by + 16, 6, 1, B)
        if (r.chest) rect(9, by + 13, 2, 2, A)

        arm(r.left, by, mirrored = false, behind = true)
        arm(r.right, by, mirrored = true, behind = true)

        when (r.lamp) {
            Lamp.ON, Lamp.BRIGHT, Lamp.OFF -> {
                rect(9 + hx, hy + 2, 2, 1, S)
                rect(9 + hx, hy, 2, 2, when (r.lamp) { Lamp.ON -> A; Lamp.BRIGHT -> L; else -> S })
            }
            Lamp.DROOP -> {
                rect(9 + hx, hy + 2, 2, 1, S)
                px(11 + hx, hy + 1, S)
                rect(12 + hx, hy + 1, 2, 2, S)
            }
        }

        rect(6 + hx, hy + 3, 8, 1, B)
        rect(5 + hx, hy + 4, 10, 1, B)
        rect(4 + hx, hy + 5, 12, 5, B)
        rect(5 + hx, hy + 10, 10, 1, B)
        rect(3 + hx, hy + 6, 1, 2, S); rect(16 + hx, hy + 6, 1, 2, S)
        rect(6 + hx, hy + 5, 8, 4, K)

        val lx = 7 + hx + r.gaze
        val rx = 11 + hx + r.gaze
        when (r.eyes) {
            Eyes.OPEN -> { rect(lx, hy + 6, 2, 2, E); rect(rx, hy + 6, 2, 2, E) }
            Eyes.UP -> { rect(lx, hy + 5, 2, 2, E); rect(rx, hy + 5, 2, 2, E) }
            Eyes.DOWN -> { rect(lx, hy + 7, 2, 2, E); rect(rx, hy + 7, 2, 2, E) }
            Eyes.CLOSED -> { rect(lx, hy + 7, 2, 1, E); rect(rx, hy + 7, 2, 1, E) }
            Eyes.WIDE -> { rect(lx, hy + 5, 2, 3, E); rect(rx, hy + 5, 2, 3, E) }
            // Two arches: eyes squeezed shut in a smile.
            Eyes.HAPPY -> {
                stamp(6 + hx, hy + 6, E, "EEE", "E.E")
                stamp(11 + hx, hy + 6, E, "EEE", "E.E")
            }
            Eyes.PUZZLED -> { rect(lx, hy + 5, 2, 3, E); rect(rx, hy + 7, 2, 1, E) }
        }

        arm(r.left, by, mirrored = false, behind = false)
        arm(r.right, by, mirrored = true, behind = false)
    }

    /** Arms hanging are drawn before the head (a sunk head covers the shoulders), raised ones after it. */
    private fun arm(arm: Arm, by: Int, mirrored: Boolean, behind: Boolean) {
        fun part(x: Int, y: Int, w: Int, h: Int, cell: Char) = rect(if (mirrored) 20 - x - w else x, by + y, w, h, cell)
        val raised = arm == Arm.UP || arm == Arm.WAVE_IN || arm == Arm.WAVE_OUT
        if (raised == behind) return
        when (arm) {
            Arm.DOWN -> { part(4, 11, 2, 3, S); part(4, 14, 2, 1, B) }
            // Typing: held a little away from the body so each hand is seen going down on the keys.
            Arm.TAP_UP -> { part(3, 12, 2, 1, S); part(2, 11, 2, 2, B) }
            Arm.TAP_DOWN -> { part(3, 12, 2, 2, S); part(3, 14, 2, 2, B) }
            Arm.HOLD -> part(4, 11, 2, 2, S)
            // A mitten at the end of a thin arm; the wave swings it from beside the head to above it.
            Arm.UP -> { part(3, 10, 2, 2, S); part(2, 8, 2, 2, S); part(1, 6, 2, 2, S); part(0, 3, 3, 3, B) }
            Arm.WAVE_IN -> { part(3, 10, 2, 2, S); part(2, 8, 2, 2, S); part(2, 5, 2, 3, S); part(1, 2, 3, 3, B) }
            Arm.WAVE_OUT -> { part(3, 10, 2, 2, S); part(1, 9, 2, 2, S); part(0, 7, 2, 2, S); part(-1, 4, 3, 3, B) }
            Arm.NONE -> Unit
        }
    }
}

private fun sheet(rig: Rig, extras: Sheet.() -> Unit = {}): MascotFrame = Sheet().apply { character(rig); extras() }.frame()

private fun draw(pose: MascotPose, f: Int): MascotFrame = when (pose) {
    MascotPose.SLEEPING -> sleeping(f)
    MascotPose.IDLE -> idle(f)
    MascotPose.TYPING -> typing(f)
    MascotPose.WAVING -> waving(f)
    MascotPose.ASKING -> asking(f)
    MascotPose.CELEBRATING -> celebrating(f)
    MascotPose.UNPLUGGED -> unplugged(f)
}

private val Z = arrayOf("AAAA", "..A.", ".A..", "AAAA")

/** Sitting with its head sunk; a breath every 16 frames and z's drifting up. */
private fun sleeping(f: Int): MascotFrame {
    val breathIn = f % 16 < 8
    return sheet(Rig(dy = 2, headDy = if (breathIn) 1 else 2, eyes = Eyes.CLOSED, lamp = Lamp.DROOP, legs = Legs.SIT, chest = false)) {
        when (f / 8) {
            1 -> stamp(15, 6, A, *Z)
            2 -> stamp(16, 4, A, *Z)
            3 -> { stamp(17, 1, A, *Z); stamp(15, 6, A, *Z) }
        }
    }
}

private fun idle(f: Int): MascotFrame {
    val breath = if (f / 6 % 2 == 1) 1 else 0
    return when {
        // Standing: breathing, a blink.
        f < 36 -> sheet(
            Rig(
                headDy = breath, eyes = if (f == 14 || f == 30) Eyes.CLOSED else Eyes.OPEN,
                lamp = if (f == 22 || f == 23) Lamp.BRIGHT else Lamp.ON, // a thought crosses its lamp
            ),
        )
        // A look to each side.
        f < 42 -> sheet(Rig(headDy = breath, gaze = -1))
        f < 46 -> sheet(Rig(headDy = breath))
        f < 52 -> sheet(Rig(headDy = breath, gaze = 1))
        f < 56 -> sheet(Rig(headDy = breath, eyes = if (f == 53) Eyes.CLOSED else Eyes.OPEN))
        // Reads a little book, turning a page halfway.
        f < 82 -> sheet(
            Rig(
                eyes = if (f == 70) Eyes.CLOSED else Eyes.DOWN, left = Arm.HOLD, right = Arm.HOLD, chest = false,
                gaze = (f - 56) / 3 % 3 - 1, // the eyes run along the lines
            ),
        ) {
            // An open book held up, seen from behind: two covers and the spine.
            val by = TOP
            rect(5, by + 12, 10, 3, A)
            rect(9, by + 12, 2, 3, K)
            rect(6, by + 11, 3, 1, L); rect(11, by + 11, 3, 1, L)
            if (f == 68 || f == 69) rect(9, by + 10, 3, 1, L) // a page going over
            rect(4, by + 13, 1, 2, S); rect(15, by + 13, 1, 2, S)
        }
        // A stretch on tiptoe.
        f < 84 -> sheet(Rig(eyes = Eyes.CLOSED, left = Arm.UP, right = Arm.UP))
        f < 92 -> sheet(Rig(dy = -1, eyes = Eyes.HAPPY, left = Arm.UP, right = Arm.UP)) {
            // Tiptoe: the feet stay on the floor.
            rect(7, TOP + 17, 2, 1, B); rect(11, TOP + 17, 2, 1, B)
            rect(6, TOP + 18, 3, 1, S); rect(11, TOP + 18, 3, 1, S)
        }
        else -> sheet(Rig(eyes = if (f == 93) Eyes.CLOSED else Eyes.OPEN))
    }
}

/**
 * A keyboard lying towards the viewer on a dark bed: a row of keys, a row with the space bar,
 * and its front edge. It covers the feet. [pressed] is the key that is down, 0..5.
 */
private fun Sheet.keyboard(pressed: Int?) {
    rect(4, TOP + 16, 12, 1, K)
    rect(3, TOP + 17, 14, 1, K)
    for (key in 0 until 6) px(4 + key * 2, TOP + 16, if (key == pressed) L else A)
    px(4, TOP + 17, A); rect(7, TOP + 17, 6, 1, A); px(15, TOP + 17, A)
    rect(2, TOP + 18, 16, 1, S)
}

/** What it has typed so far: two short lines above its shoulder, a cursor at the end. */
private val TYPED = arrayOf("AA.AAA.A", "AAA.AA..")

private fun Sheet.typed(cells: Int, cursor: Boolean) {
    var left = cells
    TYPED.forEachIndexed { line, text ->
        val y = 1 + line * 2
        for (i in 0 until left.coerceIn(0, text.length)) if (text[i] != '.') px(13 + i, y, A)
        if (cursor && left in text.indices) px(13 + left, y, L)
        left -= text.length
    }
}

private fun typing(f: Int): MascotFrame {
    if (f in 36..43) {
        // Hands off the keys, eyes up at what it wrote, the cursor blinking: thinking.
        return sheet(Rig(eyes = Eyes.UP, gaze = 1, legs = Legs.HIDDEN, left = Arm.TAP_UP, right = Arm.TAP_UP, chest = false)) {
            keyboard(null)
            typed(TYPED.sumOf { it.length }, cursor = false)
            if (f % 2 == 0) px(20, 3, L)
        }
    }
    val start = if (f >= 44) 44 else 0
    val leftDown = f % 2 == 0
    val keys = intArrayOf(1, 5, 2, 4, 0, 5, 2, 4, 1, 3)
    return sheet(
        Rig(
            headDy = 1, eyes = if (f == 20) Eyes.CLOSED else Eyes.DOWN, legs = Legs.HIDDEN, chest = false,
            left = if (leftDown) Arm.TAP_DOWN else Arm.TAP_UP, right = if (leftDown) Arm.TAP_UP else Arm.TAP_DOWN,
            lamp = if (f / 3 % 2 == 0) Lamp.ON else Lamp.BRIGHT,
        ),
    ) {
        keyboard(keys[f % keys.size])
        typed((f - start) / 2, cursor = true)
    }
}

private fun waving(f: Int): MascotFrame {
    val out = f / 3 % 2 == 0
    return sheet(
        Rig(
            headDy = if (f / 6 % 2 == 1) 1 else 0, eyes = if (f == 10) Eyes.CLOSED else Eyes.OPEN,
            right = if (out) Arm.WAVE_OUT else Arm.WAVE_IN,
        ),
    ) {
        // Two ticks where the mitten has just been: the wave reads as a wave in a still too.
        if (out) { px(16, TOP + 2, L); px(18, TOP + 1, L) } else { px(20, TOP + 3, L); px(20, TOP + 6, L) }
    }
}

private fun asking(f: Int): MascotFrame {
    val hop = when (f % 4) { 0 -> -2; 1 -> -1; else -> 0 }
    return sheet(
        Rig(
            dy = hop, eyes = Eyes.WIDE, right = if (f % 2 == 0) Arm.WAVE_OUT else Arm.WAVE_IN,
            lamp = if (f % 2 == 0) Lamp.BRIGHT else Lamp.ON,
        ),
    ) {
        if (f % 6 < 4) { rect(0, 2, 2, 6, A); rect(0, 9, 2, 2, A) }
    }
}

private val CONFETTI = arrayOf(
    intArrayOf(0, 2), intArrayOf(18, 1), intArrayOf(3, 7), intArrayOf(19, 9), intArrayOf(1, 13),
    intArrayOf(17, 14), intArrayOf(6, 0), intArrayOf(14, 4),
)

private fun celebrating(f: Int): MascotFrame {
    val jump = intArrayOf(0, -1, -3, -3, -1, 0)[f % 6]
    val up = f % 6 != 0
    return sheet(
        Rig(dy = jump, eyes = Eyes.HAPPY, left = if (up) Arm.UP else Arm.DOWN, right = if (up) Arm.UP else Arm.DOWN, lamp = if (f % 2 == 0) Lamp.BRIGHT else Lamp.ON),
    ) {
        CONFETTI.forEachIndexed { i, (x, y) ->
            val yy = (y + f * (1 + i % 2)) % 20
            px(x + if (f % 2 == 0) 0 else (i % 3 - 1), yy, if (i % 2 == 0) A else L)
        }
    }
}

private val QUESTION = arrayOf(".AA.", "A..A", "...A", "..A.", ".A..", "....", ".A..")

private fun unplugged(f: Int): MascotFrame {
    val lookAtPlug = f in 18..29
    val tilt = if (f / 9 % 2 == 0) 0 else 1
    return sheet(
        Rig(
            headDy = tilt, eyes = if (f == 8 || f == 32) Eyes.CLOSED else if (lookAtPlug) Eyes.DOWN else Eyes.PUZZLED,
            gaze = if (lookAtPlug) 1 else 0, lamp = Lamp.DROOP, chest = false, right = Arm.NONE,
        ),
    ) {
        val by = TOP
        // The arm holding its own loose plug at waist height: two prongs, a body that narrows
        // into the lead, and the lead hanging from the fist to the floor.
        rect(14, by + 11, 1, 2, S); rect(15, by + 12, 1, 3, S); px(16, by + 14, S)
        rect(17, by + 9, 1, 2, L); rect(19, by + 9, 1, 2, L)
        rect(16, by + 11, 5, 2, A)
        rect(17, by + 13, 3, 1, A)
        rect(17, by + 14, 3, 2, B)
        rect(18, by + 16, 1, 2, S); rect(19, by + 18, 2, 1, S)
        if (f % 12 < 9) stamp(-1, 1 + tilt, A, *QUESTION)
    }
}
