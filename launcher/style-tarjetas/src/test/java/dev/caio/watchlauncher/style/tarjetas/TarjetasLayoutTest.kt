package dev.caio.watchlauncher.style.tarjetas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TarjetasLayoutTest {

    // --- bezel and swipe navigation -------------------------------------------------------

    @Test fun bezelWalksDownTheStackOneCardPerClickAndStopsAtNow() {
        assertEquals(Nav(card = 1), Nav().rotated(1, entryCount = 6))
        assertEquals(Nav(card = 3), Nav().rotated(3, 6))
        assertEquals(Nav(), Nav(card = 1).rotated(-3, 6))
    }

    @Test fun bezelEntersAppsOnTheFirstAppAndStopsOnTheSwitcher() {
        assertEquals(Nav(APPS_CARD, 0), Nav(card = 3, entry = 4).rotated(1, 6))
        assertEquals(Nav(APPS_CARD, 2), Nav(APPS_CARD, 0).rotated(2, 6))
        assertEquals("the switcher is the last stop", Nav(APPS_CARD, 5), Nav(APPS_CARD, 0).rotated(9, 6))
    }

    @Test fun turningBackOnTheFirstAppReturnsToTheNoticesCard() {
        assertEquals(Nav(card = 3), Nav(APPS_CARD, 0).rotated(-1, 6))
        assertEquals(Nav(APPS_CARD, 0), Nav(APPS_CARD, 1).rotated(-1, 6))
    }

    @Test fun swipeOnTheStackIsOneBezelClick() {
        assertEquals(Nav(card = 1), Nav().swiped(1, 6))
        assertEquals(Nav(), Nav(card = 1).swiped(-1, 6))
        assertEquals(Nav(), Nav().swiped(-1, 6))
    }

    @Test fun swipeInsideAppsTurnsThePageAndEndsOnTheSwitcher() {
        // 30 apps: three pages, the switcher is entry 30.
        assertEquals(Nav(APPS_CARD, 10), Nav(APPS_CARD, 3).swiped(1, entryCount = 31))
        assertEquals(Nav(APPS_CARD, 30), Nav(APPS_CARD, 25).swiped(1, 31))
        assertEquals(Nav(APPS_CARD, 30), Nav(APPS_CARD, 30).swiped(1, 31))
        assertEquals("the switcher belongs to the last page", Nav(APPS_CARD, 10), Nav(APPS_CARD, 30).swiped(-1, 31))
        assertEquals(Nav(card = 3), Nav(APPS_CARD, 4).swiped(-1, 31))
        assertEquals("no apps: the only entry is the switcher", Nav(APPS_CARD, 0), Nav(APPS_CARD, 0).swiped(1, 1))
    }

    @Test fun focusIsClampedWhenAppsDisappear() {
        assertEquals(Nav(APPS_CARD, 2), Nav(APPS_CARD, 7).clamped(3))
        assertEquals(Nav(APPS_CARD, 1), Nav(APPS_CARD, 1).clamped(3))
        assertEquals(Nav(APPS_CARD, 0), Nav(APPS_CARD, 4).clamped(0))
    }

    // --- frames ---------------------------------------------------------------------------

    @Test fun homeShowsNowInFrontWithWeatherAndStepsPeeking() {
        assertEquals(NOW_FOCUS, cardFrame(0, 0f))
        assertEquals(NEAR, cardFrame(1, 0f))
        assertEquals(FAR, cardFrame(2, 0f))
        assertEquals(0f, cardFrame(3, 0f).alpha, 0f)
    }

    @Test fun withACardOpenTheFirstCardIsTheChipAndTheNextPeeks() {
        for (focus in 1..3) {
            assertEquals(GONE, cardFrame(0, focus.toFloat()))
            assertEquals(DETAIL, cardFrame(focus, focus.toFloat()))
            assertEquals(UNDER, cardFrame(focus + 1, focus.toFloat()))
        }
        assertEquals("a folded card hides behind the chip", 0f, cardFrame(1, 2f).alpha, 0f)
    }

    @Test fun openCardLeavesFourteenPixelsOfBlackBeforeTheTrack() {
        val right = DETAIL.left + DETAIL.width
        // Where the track is nearest to the card: its ends, level with the card's corners.
        val trackInner = DESIGN_SIZE / 2f + (TRACK_RADIUS - 1.5f) * Math.sin(Math.toRadians(TRACK_START_DEGREES.toDouble())).toFloat()
        assertTrue("gap ${trackInner - right}", trackInner - right >= 14f)
    }

    @Test fun everyRestingCardCornerIsInsideTheRoundScreen() {
        for (frame in listOf(NOW_FOCUS, NEAR, DETAIL, GONE)) {
            for (x in listOf(frame.left + frame.corner, frame.left + frame.width - frame.corner)) {
                for (y in listOf(frame.top + frame.corner, frame.bottom - frame.corner)) {
                    val reach = Math.hypot((x - 180f).toDouble(), (y - 180f).toDouble()) + frame.corner
                    assertTrue("$frame reaches $reach", reach <= 178.0)
                }
            }
        }
    }

    @Test fun framesMoveContinuously() {
        for (card in 0 until CARD_COUNT) {
            var previous = cardFrame(card, 0f)
            var p = 0.01f
            while (p <= APPS_CARD) {
                val frame = cardFrame(card, p)
                assertTrue("card $card jumps at $p", abs(frame.top - previous.top) < 6f && abs(frame.height - previous.height) < 3f)
                previous = frame
                p += 0.01f
            }
        }
    }

    @Test fun noticesLeaveWholeAndOpaqueWhenAppsOpen() {
        val leaving = cardFrame(NOTICES_CARD, 3.5f)
        assertEquals(1f, leaving.alpha, 0f)
        assertEquals(DETAIL.height, leaving.height, 0f)
        assertTrue(cardFrame(NOTICES_CARD, 4f).bottom < 0f)
        assertEquals(Role.OPEN, settledRole(NOTICES_CARD, APPS_CARD))
    }

    // --- faces ----------------------------------------------------------------------------

    @Test fun rolesAtRest() {
        assertEquals(Role.OPEN, settledRole(0, 0))
        assertEquals(Role.HOME, settledRole(1, 0))
        assertEquals(Role.HOME, settledRole(2, 0))
        assertEquals(Role.HIDDEN, settledRole(3, 0))
        for (focus in 1..3) {
            assertEquals("the time is on every open card", Role.CLOCK, settledRole(0, focus))
            assertEquals(Role.OPEN, settledRole(focus, focus))
            assertEquals(Role.PEEK, settledRole(focus + 1, focus))
        }
        assertEquals(Role.HIDDEN, settledRole(1, 2))
    }

    @Test fun atRestOneFaceShowsWholeAndUnmasked() {
        for (card in 0 until CARD_COUNT) for (focus in 0..APPS_CARD) {
            val faces = facesOf(card, focus.toFloat())
            assertEquals(settledRole(card, focus), faces.first)
            assertEquals(1f, faces.firstAlpha, 0f)
            assertEquals(0f, faces.secondAlpha, 0f)
            assertEquals(cardFrame(card, focus.toFloat()).height, faces.reveal, 0f)
        }
    }

    @Test fun aCardThatOpensOrFoldsIsNeverEmpty() {
        // Every card on screen during every card change keeps at least 60 % of one face.
        for (step in 0 until APPS_CARD) for (card in 1 until CARD_COUNT) {
            val from = settledRole(card, step)
            val to = settledRole(card, step + 1)
            if (from == Role.HIDDEN || to == Role.HIDDEN) continue
            if (from != Role.OPEN && to != Role.OPEN) continue
            var t = 0.02f
            while (t < 1f) {
                val faces = facesOf(card, step + t)
                assertTrue("card $card at ${step + t}: $faces", maxOf(faces.firstAlpha, faces.secondAlpha) >= 0.6f)
                t += 0.02f
            }
        }
    }

    @Test fun outgoingFaceIsWholeUntilFortyPercentOfTheTravel() {
        // Weather opening: the home row leaves, the open face arrives.
        assertEquals(Faces(Role.HOME, 1f, Role.OPEN, arrivingAt(0.3f), 0f).firstAlpha, facesOf(1, 0.3f).firstAlpha, 0f)
        assertEquals(1f, facesOf(1, 0.4f).firstAlpha, 1e-4f)
        assertEquals(0f, facesOf(1, 0.7f).firstAlpha, 1e-4f)
        assertTrue(facesOf(1, 0.1f).secondAlpha > 0f)
        assertEquals(1f, facesOf(1, 0.6f).secondAlpha, 1e-4f)
    }

    private fun arrivingAt(t: Float) = ((t - 0.05f) / 0.5f).coerceIn(0f, 1f)

    @Test fun openFaceStaysClearOfTheCompactFaceWhileThatOneCanBeRead() {
        // Weather opening at 30 %: the home row (62 px) is whole, so the open face ends above it.
        val p = 0.3f
        val faces = facesOf(1, p)
        assertEquals(cardFrame(1, p).height - NEAR.height, faces.reveal, 1e-3f)
        // Body folding into nothing never has a compact face: only the card edge masks it.
        assertEquals(cardFrame(2, 2.5f).height, facesOf(2, 2.5f).reveal, 0f)
    }

    @Test fun stepsLineAndBodySummarySwapQuicklyAndNeverOnTopOfEachOther() {
        val mid = facesOf(2, 0.5f)
        assertEquals(Role.HOME, mid.first)
        assertEquals(Role.PEEK, mid.second)
        var t = 0f
        while (t <= 1f) {
            val faces = facesOf(2, t)
            assertTrue("both lines at $t", faces.firstAlpha == 0f || faces.secondAlpha == 0f)
            t += 0.01f
        }
        assertEquals(1f, facesOf(2, 0.3f).firstAlpha, 0f)
        assertEquals(1f, facesOf(2, 0.7f).secondAlpha, 1e-4f)
    }

    @Test fun chipLeavesWithTheNoticesCardWhenAppsOpen() {
        val gap = cardFrame(NOTICES_CARD, 3f).top - cardFrame(0, 3f).bottom
        assertEquals(gap, cardFrame(NOTICES_CARD, 3.6f).top - cardFrame(0, 3.6f).bottom, 1e-3f)
        assertTrue(cardFrame(0, 4f).bottom < 0f)
    }

    @Test fun clockTravelsOnceTheTitleIsOutOfItsWay() {
        assertEquals(0f, clockTravel(0f), 0f)
        assertEquals(0f, clockTravel(0.25f), 0f)
        assertTrue(clockTravel(0.6f) in 0.3f..0.7f)
        assertEquals(1f, clockTravel(1f), 0f)
        assertEquals("it stays on the chip under every open card", 1f, clockTravel(2.5f), 0f)
    }

    @Test fun textIsGoneBeforeTheRoundEdgeCouldCutIt() {
        assertEquals(1f, edgeAlpha(100f, 120f), 0f)
        assertEquals("the steps line of the home", 1f, edgeAlpha(FAR.top + 9f, FAR.top + 28f), 0f)
        assertEquals(0f, edgeAlpha(320f, EDGE_BOTTOM), 0f)
        assertEquals(0f, edgeAlpha(EDGE_TOP, 60f), 0f)
        assertTrue(edgeAlpha(325f, 330f) in 0.01f..0.99f)
        assertEquals(1f, edgeAlpha(20f, 60f, EDGE_TOP_CLOCK), 0f)
    }

    @Test fun appsComeInFromNinetyTwoPercentAfterTheCardStartsToLeave() {
        assertEquals(0f, appsAlpha(3.2f), 0f)
        assertEquals(1f, appsAlpha(4f), 0f)
        assertEquals(0.92f, appsScale(3f), 1e-4f)
        assertEquals(1f, appsScale(4f), 1e-4f)
    }

    // --- touch ----------------------------------------------------------------------------

    @Test fun theBandsToldToAScreenReaderAreTheBandsOfTheTaps() {
        assertEquals(listOf(0, 1, 2), tapBands(0).map { it.card })
        assertEquals(listOf(1, 2, 3), tapBands(2).map { it.card })
        assertEquals(listOf(2, 3, APPS_CARD), tapBands(3).map { it.card })
        for (focus in 0 until APPS_CARD) {
            val bands = tapBands(focus)
            assertEquals(0f, bands.first().top, 0f)
            assertEquals(DESIGN_SIZE, bands.last().bottom, 0f)
            bands.zipWithNext { a, b -> assertEquals(a.bottom, b.top, 0f) }
            bands.forEach { band ->
                assertTrue(band.bottom - band.top >= 64f)
                assertEquals(band.card, tapTarget(focus, band.top))
                assertEquals(band.card, tapTarget(focus, band.bottom - 0.5f))
            }
        }
    }

    @Test fun tapsAreResolvedInBandsAtLeast64PixelsTall() {
        assertEquals(0, tapTarget(0, 100f))
        assertEquals(1, tapTarget(0, 250f))
        assertEquals(2, tapTarget(0, 320f))
        assertEquals(1, tapTarget(2, 40f))
        assertEquals(2, tapTarget(2, 180f))
        assertEquals(3, tapTarget(2, 300f))
        assertEquals(APPS_CARD, tapTarget(3, 300f))
        assertTrue(HOME_BODY_Y - HOME_WEATHER_Y >= 64f)
        assertTrue(DESIGN_SIZE - HOME_BODY_Y >= 64f)
        assertTrue(OPEN_PREVIOUS_Y >= 64f)
        assertTrue(DESIGN_SIZE - OPEN_NEXT_Y >= 64f)
        assertTrue(DESIGN_SIZE - SWITCHER_BAND_TOP >= 64f)
    }

    // --- track ----------------------------------------------------------------------------

    @Test fun trackIsFiveSegmentsWithGapsInsideItsSweep() {
        val sweep = segmentSweep(CARD_COUNT)
        assertEquals(TRACK_START_DEGREES, segmentStart(0f, CARD_COUNT), 0f)
        assertEquals(TRACK_START_DEGREES + TRACK_SWEEP_DEGREES, segmentStart(4f, CARD_COUNT) + sweep, 1e-3f)
        assertEquals(TRACK_GAP_DEGREES, segmentStart(1f, CARD_COUNT) - (segmentStart(0f, CARD_COUNT) + sweep), 1e-3f)
        assertEquals("one page is one whole arc", TRACK_SWEEP_DEGREES, segmentSweep(1), 0f)
        assertEquals(segmentStart(2f, 3), segmentStart(7f, 3), 0f)
    }

    @Test fun noticeSegmentIsTintedUntilTheThumbGetsThere() {
        assertTrue(showsNoticeMark(1, 0f))
        assertFalse(showsNoticeMark(0, 0f))
        assertFalse(showsNoticeMark(2, 3f))
    }

    @Test fun tickRingShowsOnlyWhileMoving() {
        assertEquals(0f, transitionAmount(2f), 0f)
        assertEquals(1f, transitionAmount(2.5f), 0f)
    }

    // --- apps grid ------------------------------------------------------------------------

    @Test fun pagesCountAppsOnlyAndTheSwitcherStaysOnTheLastPage() {
        assertEquals(1, pageCount(0))
        assertEquals(1, pageCount(10))
        assertEquals(2, pageCount(11))
        assertEquals(3, pageCount(30))
        assertEquals(2, pageOf(30, appCount = 30))
        assertEquals(1, pageOf(10, 30))
        assertEquals(0, pageOf(0, 0))
        assertEquals(20..29, pageApps(2, 30))
        assertTrue(pageApps(0, 0).isEmpty())
    }

    @Test fun fullPageIsTheHoneycombAndFewAppsAreBalanced() {
        assertEquals(listOf(3, 4, 3), gridRows(10, 30))
        assertEquals(listOf(3, 4), gridRows(7, 7))
        assertEquals(listOf(2), gridRows(2, 22))
        assertEquals(listOf(2, 2), gridRows(4, 4))
        assertEquals(listOf(3, 2), gridRows(5, 5))
        assertEquals(listOf(3, 3), gridRows(6, 6))
        assertEquals(TILE_SIZE_BIG, tileSize(6))
        assertEquals(TILE_SIZE, tileSize(7))
    }

    @Test fun clusterIsCentredOnTheScreenWhateverItsSize() {
        for ((onPage, total) in listOf(1 to 1, 3 to 3, 5 to 5, 6 to 6, 7 to 7, 10 to 30, 2 to 22)) {
            val size = tileSize(total)
            val spots = (0 until onPage).map { tileSpot(it, onPage, total) }
            val top = spots.minOf { it.top }
            val bottom = spots.maxOf { it.top } + size
            assertEquals("$onPage of $total", GRID_CENTRE_Y.toFloat(), (top + bottom) / 2f, 0.5f)
            for (row in spots.groupBy { it.top }.values) {
                assertEquals(DESIGN_SIZE / 2f, (row.minOf { it.left } + row.maxOf { it.left } + size) / 2f, 0.5f)
            }
        }
    }

    @Test fun gridKeepsClearOfTheHeaderTheSwitcherAndTheRoundEdge() {
        val spots = (0 until 10).map { tileSpot(it, 10, 30) }
        assertTrue(spots.minOf { it.top } >= 92)
        assertTrue(spots.maxOf { it.top } + TILE_SIZE <= SWITCHER_CENTRE_Y - SWITCHER_SIZE / 2 - 6)
        for (spot in spots) for (dx in listOf(0, TILE_SIZE)) for (dy in listOf(0, TILE_SIZE)) {
            // Corners of the tile's box; the tile is a disc, so its own reach is shorter still.
            assertTrue(Math.hypot(spot.left + dx - 180.0, spot.top + dy - 180.0) < 180.0)
        }
        assertEquals(10, spots.toSet().size)
    }

    // --- always-on ------------------------------------------------------------------------

    @Test fun alwaysOnBlockMovesEveryMinuteWithinFourPixels() {
        val seen = HashSet<Pair<Int, Int>>()
        for (minute in 0 until 24 * 60) {
            val shift = ambientShift(minute)
            assertTrue(abs(shift.first) <= AMBIENT_SHIFT && abs(shift.second) <= AMBIENT_SHIFT)
            assertNotEquals("minute $minute", shift, ambientShift(minute + 1))
            seen += shift
        }
        assertTrue("wear is spread over many spots: ${seen.size}", seen.size >= 40)
    }

    @Test fun wakingLaterThanFifteenSecondsStartsFromNow() {
        assertFalse(wakesOnNow(3_000))
        assertFalse(wakesOnNow(15_000))
        assertTrue(wakesOnNow(15_001))
    }

    // --- type -----------------------------------------------------------------------------

    @Test fun fontScaleIsHonouredBetweenNinetyAndOneHundredFifteenPercent() {
        assertEquals(0.9f, cappedFontScale(0.85f), 0f)
        assertEquals(1f, cappedFontScale(1f), 0f)
        assertEquals(1.1f, cappedFontScale(1.1f), 0f)
        assertEquals(1.15f, cappedFontScale(1.3f), 0f)
    }
}
