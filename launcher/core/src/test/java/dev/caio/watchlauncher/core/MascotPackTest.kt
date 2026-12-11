package dev.caio.watchlauncher.core

import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure rules of a custom mascot pack: files, pack.json, fallbacks, frames, scale and the saved choice. */
class MascotPackTest {
    private val everyPose = MascotPose.entries.map { "${it.name.lowercase()}.png" }

    @Test fun everyPoseHasTheFileNameOfItsPose() {
        assertEquals(
            listOf("sleeping", "idle", "typing", "waving", "asking", "celebrating", "unplugged"),
            MascotPose.entries.map(::mascotPackFileBase),
        )
    }

    @Test fun moodsMapToFilesExactlyLikeTheBuiltInPoses() {
        val pack = resolveMascotPack("mine", everyPose, null)
        for (night in listOf(false, true)) for (mood in MascotMood.entries) {
            val pose = mascotPose(mood, night)
            assertEquals("$mood night=$night", "${pose.name.lowercase()}.png", pack.fileFor(mood, night)?.name)
        }
        assertEquals("sleeping.png", pack.fileFor(MascotMood.IDLE, night = true)?.name)
        assertEquals("waving.png", pack.fileFor(MascotMood.WAITING, night = false)?.name)
    }

    @Test fun aCompletePackUsesItsOwnFilePerPose() {
        val pack = resolveMascotPack("mine", everyPose + "pack.json", null)
        assertTrue(pack.complete)
        assertTrue(pack.missing.isEmpty())
        MascotPose.entries.forEach { assertEquals("${it.name.lowercase()}.png", pack.files[it]?.name) }
    }

    @Test fun gifAndPngAreBothAcceptedAndAGifWinsOverAPngOfTheSamePose() {
        val pack = resolveMascotPack("mine", listOf("idle.png", "waving.gif", "typing.png", "typing.gif"), null)
        assertEquals(MascotFileKind.PNG, pack.files[MascotPose.IDLE]?.kind)
        assertEquals(MascotFileKind.GIF, pack.files[MascotPose.WAVING]?.kind)
        assertEquals("typing.gif", pack.files[MascotPose.TYPING]?.name)
    }

    @Test fun fileNamesAreMatchedWithoutCaseAndOtherFilesAreIgnored() {
        val pack = resolveMascotPack("mine", listOf("Idle.PNG", "notes.txt", "idle.jpg", ".waving.png", "waving.webp"), null)
        assertEquals("Idle.PNG", pack.files[MascotPose.IDLE]?.name)
        assertEquals(setOf(MascotPose.IDLE), pack.own)
    }

    @Test fun aMissingMoodUsesTheIdleFile() {
        val pack = resolveMascotPack("mine", listOf("idle.png", "waving.gif"), null)
        assertEquals("waving.gif", pack.files[MascotPose.WAVING]?.name)
        assertEquals("idle.png", pack.files[MascotPose.TYPING]?.name)
        assertEquals("idle.png", pack.files[MascotPose.SLEEPING]?.name)
        assertEquals(MascotPose.entries.toSet() - MascotPose.IDLE - MascotPose.WAVING, pack.missing)
        // Only a missing idle makes a pack incomplete: the other moods have a designed fallback.
        assertTrue(pack.complete)
    }

    @Test fun withoutAnIdleFileTheMissingMoodsAreTicAndThePackIsIncomplete() {
        val pack = resolveMascotPack("mine", listOf("waving.png"), null)
        assertFalse(pack.complete)
        assertEquals("waving.png", pack.files[MascotPose.WAVING]?.name)
        assertNull(pack.files[MascotPose.IDLE])
        assertNull(pack.files[MascotPose.TYPING])
        assertNull(pack.fileFor(MascotMood.NONE, night = false))
    }

    @Test fun anEmptyFolderIsAnIncompletePackWithNoFiles() {
        val pack = resolveMascotPack("empty", emptyList(), null)
        assertFalse(pack.complete)
        assertTrue(pack.files.isEmpty())
        assertEquals("empty", pack.name)
    }

    @Test fun packJsonGivesNameFpsAndScale() {
        val pack = resolveMascotPack("mine", everyPose, """{"name": "Mi robot", "fps": 10, "scale": "fit"}""")
        assertEquals("Mi robot", pack.name)
        assertEquals(10, pack.fps)
        assertEquals(MascotPackScale.FIT, pack.scale)
    }

    @Test fun withoutPackJsonTheNameIsTheFolderAtSixFpsAndIntegerScale() {
        val pack = resolveMascotPack("mine", everyPose, null)
        assertEquals("mine", pack.name)
        assertEquals(MASCOT_FPS, pack.fps)
        assertEquals(MascotPackScale.INTEGER, pack.scale)
    }

    @Test fun aBrokenOrOddPackJsonFallsBackFieldByField() {
        assertEquals(MascotPackConfig(null, MASCOT_FPS, MascotPackScale.INTEGER), parseMascotPackConfig("{not json"))
        assertEquals(MascotPackConfig(null, MASCOT_FPS, MascotPackScale.INTEGER), parseMascotPackConfig("[1, 2]"))
        assertEquals(MascotPackConfig("A", MASCOT_FPS, MascotPackScale.INTEGER), parseMascotPackConfig("""{"name": "  A  ", "fps": "fast", "scale": "huge"}"""))
        assertEquals(MascotPackConfig(null, MASCOT_FPS, MascotPackScale.INTEGER), parseMascotPackConfig("""{"name": "   "}"""))
        // fps is kept within what the watch can draw: 1..12.
        assertEquals(12, parseMascotPackConfig("""{"fps": 60}""").fps)
        assertEquals(1, parseMascotPackConfig("""{"fps": 0}""").fps)
        assertEquals(MascotPackScale.INTEGER, parseMascotPackConfig("""{"scale": "integer"}""").scale)
        assertEquals(MascotPackScale.FIT, parseMascotPackConfig("""{"scale": "FIT"}""").scale)
        // A name longer than a line is cut.
        assertEquals(MASCOT_PACK_NAME_MAX, parseMascotPackConfig("""{"name": "${"x".repeat(200)}"}""").name?.length)
    }

    @Test fun aStripHasOneSquareFramePerHeightOfWidth() {
        assertEquals(1, stripFrameCount(32, 32))
        assertEquals(4, stripFrameCount(128, 32))
        assertEquals(64, stripFrameCount(64 * 16, 16))
        assertNull(stripFrameCount(100, 32))   // not a whole number of squares
        assertNull(stripFrameCount(16, 32))    // taller than wide
        assertNull(stripFrameCount(0, 0))
        assertNull(stripFrameCount(32, -1))
    }

    @Test fun integerScaleIsTheLargestWholeFactorThatFitsTheBox() {
        assertEquals(IntSize(88, 88), mascotPackDrawSize(22, 22, 88, 88, MascotPackScale.INTEGER))
        assertEquals(IntSize(64, 64), mascotPackDrawSize(32, 32, 88, 88, MascotPackScale.INTEGER))
        assertEquals(IntSize(80, 40), mascotPackDrawSize(40, 20, 88, 88, MascotPackScale.INTEGER))
        // Never upscaled past the box; a frame larger than the box is shrunk to fit it.
        assertEquals(IntSize(88, 88), mascotPackDrawSize(176, 176, 88, 88, MascotPackScale.INTEGER))
        assertEquals(IntSize(88, 44), mascotPackDrawSize(200, 100, 88, 88, MascotPackScale.INTEGER))
    }

    @Test fun fitScaleFillsTheBoxKeepingTheAspect() {
        assertEquals(IntSize(88, 88), mascotPackDrawSize(32, 32, 88, 88, MascotPackScale.FIT))
        assertEquals(IntSize(88, 44), mascotPackDrawSize(40, 20, 88, 88, MascotPackScale.FIT))
        assertEquals(IntSize(30, 60), mascotPackDrawSize(10, 20, 88, 60, MascotPackScale.FIT))
        assertEquals(IntSize(0, 0), mascotPackDrawSize(0, 20, 88, 60, MascotPackScale.FIT))
    }

    @Test fun framesFollowTheirDelaysAndLoop() {
        val delays = intArrayOf(100, 300, 100)
        assertEquals(0, mascotPackFrameAt(0, delays))
        assertEquals(0, mascotPackFrameAt(99, delays))
        assertEquals(1, mascotPackFrameAt(100, delays))
        assertEquals(1, mascotPackFrameAt(399, delays))
        assertEquals(2, mascotPackFrameAt(400, delays))
        assertEquals(0, mascotPackFrameAt(500, delays))
        assertEquals(0, mascotPackFrameAt(10, IntArray(0)))
        assertEquals(0, mascotPackFrameAt(-5, delays))
    }

    @Test fun gifDelaysTooShortToMeanAnythingAreReadAsATenthOfASecond() {
        assertEquals(100, gifDelayMillis(0))
        assertEquals(100, gifDelayMillis(1))
        assertEquals(20, gifDelayMillis(2))
        assertEquals(500, gifDelayMillis(50))
    }

    @Test fun theTickRateFollowsTheShortestDelayWithinWhatTheWatchDraws() {
        assertEquals(10, mascotPackTickFps(intArrayOf(100, 300)))
        assertEquals(12, mascotPackTickFps(intArrayOf(20, 100)))
        assertEquals(1, mascotPackTickFps(intArrayOf(5000)))
        assertEquals(MASCOT_FPS, mascotPackTickFps(IntArray(0)))
    }

    @Test fun theSavedChoiceIsTicUnlessItNamesAPackStillThere() {
        val packs = listOf(resolveMascotPack("a", everyPose, null), resolveMascotPack("b", everyPose, null))
        assertNull(resolveMascotChoice(null, packs))
        assertNull(resolveMascotChoice(MASCOT_TIC, packs))
        assertNull(resolveMascotChoice("gone", packs))
        assertEquals("b", resolveMascotChoice("b", packs)?.id)
        assertNull(resolveMascotChoice("b", emptyList()))
    }

    @Test fun theChoicesAreTicFirstThenThePacksAndCyclingWraps() {
        val packs = listOf(resolveMascotPack("a", everyPose, null), resolveMascotPack("b", everyPose, null))
        assertEquals(listOf(MASCOT_TIC, "a", "b"), mascotChoices(packs))
        assertEquals("a", nextMascotChoice(MASCOT_TIC, packs))
        assertEquals("b", nextMascotChoice("a", packs))
        assertEquals(MASCOT_TIC, nextMascotChoice("b", packs))
        assertEquals("a", nextMascotChoice("gone", packs))   // a removed pack counts as Tic
        assertEquals(MASCOT_TIC, nextMascotChoice(MASCOT_TIC, emptyList()))
    }

    @Test fun packFoldersAreSortedHiddenOnesAndTicAreSkipped() {
        assertEquals(listOf("alpha", "beta", "Zeta"), mascotPackFolders(listOf("beta", ".hidden", "alpha", "tic", "TIC", "Zeta", "")))
    }
}
