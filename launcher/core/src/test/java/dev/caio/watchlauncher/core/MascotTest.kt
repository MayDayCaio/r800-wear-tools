package dev.caio.watchlauncher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The mascot as data: every pose and frame is a well-formed grid, and the poses tell apart. */
class MascotTest {
    private val cells = setOf(
        MascotCell.EMPTY, MascotCell.BODY, MascotCell.SHADE, MascotCell.ACCENT, MascotCell.EYE, MascotCell.INK, MascotCell.LIGHT,
    )

    private fun everyFrame(block: (MascotPose, Int, MascotFrame) -> Unit) =
        MascotPose.entries.forEach { pose -> repeat(mascotPeriod(pose)) { block(pose, it, mascotFrame(pose, it)) } }

    @Test fun everyMoodHasAPose() {
        assertEquals(MascotPose.SLEEPING, mascotPose(MascotMood.NONE))
        assertEquals(MascotPose.IDLE, mascotPose(MascotMood.IDLE))
        assertEquals(MascotPose.TYPING, mascotPose(MascotMood.WORKING))
        assertEquals(MascotPose.WAVING, mascotPose(MascotMood.WAITING))
        assertEquals(MascotPose.ASKING, mascotPose(MascotMood.ASKING))
        assertEquals(MascotPose.CELEBRATING, mascotPose(MascotMood.DONE))
        assertEquals(MascotPose.UNPLUGGED, mascotPose(MascotMood.UNREACHABLE))
    }

    @Test fun atNightItSleepsUnlessSomeoneWorksOrNeedsTheUser() {
        assertEquals(MascotPose.SLEEPING, mascotPose(MascotMood.NONE, night = true))
        assertEquals(MascotPose.SLEEPING, mascotPose(MascotMood.IDLE, night = true))
        assertEquals(MascotPose.SLEEPING, mascotPose(MascotMood.DONE, night = true))
        assertEquals(MascotPose.TYPING, mascotPose(MascotMood.WORKING, night = true))
        assertEquals(MascotPose.WAVING, mascotPose(MascotMood.WAITING, night = true))
        assertEquals(MascotPose.ASKING, mascotPose(MascotMood.ASKING, night = true))
        assertEquals(MascotPose.UNPLUGGED, mascotPose(MascotMood.UNREACHABLE, night = true))
    }

    @Test fun everyFrameIsAFullGridOfKnownCells() = everyFrame { pose, f, frame ->
        assertEquals("$pose $f rows", MASCOT_GRID, frame.rows.size)
        frame.rows.forEach { row ->
            assertEquals("$pose $f width", MASCOT_GRID, row.length)
            assertTrue("$pose $f has ${row.toSet() - cells}", cells.containsAll(row.toSet()))
        }
    }

    @Test fun theCharacterIsAlwaysThere() = everyFrame { pose, f, frame ->
        // A head with a visor and two eyes, whatever it does.
        assertTrue("$pose $f body", frame.rows.sumOf { r -> r.count { it == MascotCell.BODY } } >= 40)
        assertTrue("$pose $f visor", frame.rows.sumOf { r -> r.count { it == MascotCell.INK } } >= 20)
        assertTrue("$pose $f eyes", frame.rows.sumOf { r -> r.count { it == MascotCell.EYE } } >= 4)
    }

    @Test fun nothingIsCutByTheGrid() = everyFrame { pose, f, frame ->
        // The antenna tip (lamp or stem) is inside the grid even at the top of a jump.
        val top = frame.rows.indexOfFirst { row -> row.any { it != MascotCell.EMPTY } }
        assertTrue("$pose $f starts at row $top", top >= 0)
        val lampOrStem = frame.rows.take(8).sumOf { r -> r.count { it == MascotCell.SHADE || it == MascotCell.ACCENT || it == MascotCell.LIGHT } }
        assertTrue("$pose $f antenna", lampOrStem >= 3)
    }

    @Test fun framesWrapAtThePeriod() = MascotPose.entries.forEach { pose ->
        val period = mascotPeriod(pose)
        assertEquals(mascotFrame(pose, 0), mascotFrame(pose, period))
        assertEquals(mascotFrame(pose, 5), mascotFrame(pose, 5 + 3 * period))
        assertEquals(mascotFrame(pose, period - 1), mascotFrame(pose, -1))
    }

    @Test fun everyPoseMoves() = MascotPose.entries.forEach { pose ->
        val distinct = (0 until mascotPeriod(pose)).map { mascotFrame(pose, it) }.toSet().size
        assertTrue("$pose has $distinct drawings", distinct >= 4)
    }

    @Test fun atRestItIsAlwaysDoingSomething() {
        // No stretch of the idle loop stays still for more than a second and a half.
        val period = mascotPeriod(MascotPose.IDLE)
        var still = 0
        var longest = 0
        for (f in 1..period * 2) {
            still = if (mascotFrame(MascotPose.IDLE, f) == mascotFrame(MascotPose.IDLE, f - 1)) still + 1 else 0
            longest = maxOf(longest, still)
        }
        assertTrue("idle stands still for ${longest + 1} frames", longest + 1 <= MASCOT_FPS * 3 / 2)
        assertTrue("the idle loop lasts ${period / MASCOT_FPS} s", period / MASCOT_FPS >= 12)
    }

    @Test fun posesDoNotLookAlike() {
        // Any two poses differ in a good number of cells at every moment, also as bare silhouettes.
        val poses = MascotPose.entries
        for (a in poses) for (b in poses) if (a.ordinal < b.ordinal) {
            for (f in 0 until 96) {
                val fa = mascotFrame(a, f)
                val fb = mascotFrame(b, f)
                var cells = 0
                var shape = 0
                for (y in 0 until MASCOT_GRID) for (x in 0 until MASCOT_GRID) {
                    if (fa[x, y] != fb[x, y]) cells++
                    if ((fa[x, y] == MascotCell.EMPTY) != (fb[x, y] == MascotCell.EMPTY)) shape++
                }
                assertTrue("$a and $b differ in $cells cells at frame $f", cells >= 12)
                assertTrue("$a and $b differ in $shape silhouette cells at frame $f", shape >= 6)
            }
        }
    }

    @Test fun askingIsMoreInsistentThanWaving() {
        fun changes(pose: MascotPose) = (1..24).count { mascotFrame(pose, it) != mascotFrame(pose, it - 1) }
        assertTrue(changes(MascotPose.ASKING) > 2 * changes(MascotPose.WAVING))
    }

    @Test fun ambientIsOneStillContour() = MascotPose.entries.forEach { pose ->
        val still = mascotAmbient(pose)
        assertEquals(still, mascotAmbient(pose))
        val allowed = setOf(MascotCell.EMPTY, MascotCell.OUTLINE, MascotCell.EYE)
        still.rows.forEach { row -> assertTrue("$pose ambient has ${row.toSet() - allowed}", allowed.containsAll(row.toSet())) }
        assertTrue("$pose ambient eyes", still.rows.sumOf { r -> r.count { it == MascotCell.EYE } } >= 2)
        // Far fewer lit cells than any filled frame: a contour, not a fill.
        val filled = (0 until mascotPeriod(pose)).minOf { mascotFrame(pose, it).lit }
        assertTrue("$pose ambient lights ${still.lit} of $filled", still.lit * 2 < filled + 40)
    }

    @Test fun ambientContoursTellThePosesApart() {
        val stills = MascotPose.entries.map { mascotAmbient(it) }
        assertEquals(stills.size, stills.toSet().size)
        assertNotEquals(mascotAmbient(MascotPose.WAVING), mascotAmbient(MascotPose.ASKING))
    }

    @Test fun theTickerCountsFramesFromElapsedTime() {
        assertEquals(0, mascotFrameAt(0))
        assertEquals(0, mascotFrameAt(166))
        assertEquals(1, mascotFrameAt(167))
        assertEquals(6, mascotFrameAt(1_000))
        assertEquals(4, mascotFrameAt(1_000, fps = 4))
        assertEquals(0, mascotFrameAt(-50))
    }
}
