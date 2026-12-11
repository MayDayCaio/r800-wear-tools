package dev.caio.watchlauncher.style.tarjetas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class TarjetasLayoutTest {

    // --- bezel and swipe navigation -------------------------------------------------------

    @Test fun bezelWalksDownTheStackOneCardPerClick() {
        var nav = Nav()
        nav = nav.rotated(1, entryCount = 6)
        assertEquals(Nav(card = 1), nav)
        nav = nav.rotated(1, 6).rotated(1, 6)
        assertEquals(Nav(card = 3), nav)
    }

    @Test fun bezelStopsAtTheNowCard() {
        assertEquals(Nav(), Nav().rotated(-1, 6))
        assertEquals(Nav(), Nav(card = 1).rotated(-3, 6))
    }

    @Test fun bezelEntersAppsOnTheFirstEntry() {
        assertEquals(Nav(card = APPS_CARD, entry = 0), Nav(card = 3, entry = 4).rotated(1, 6))
    }

    @Test fun insideAppsTheBezelMovesTheFocusAndStopsOnTheSwitcherEntry() {
        val apps = Nav(card = APPS_CARD, entry = 0)
        assertEquals(Nav(APPS_CARD, 2), apps.rotated(2, 6))
        assertEquals(Nav(APPS_CARD, 5), apps.rotated(9, 6))
    }

    @Test fun turningBackOnTheFirstAppReturnsToTheNoticesCard() {
        assertEquals(Nav(card = 3, entry = 0), Nav(APPS_CARD, 0).rotated(-1, 6))
        assertEquals(Nav(APPS_CARD, 0), Nav(APPS_CARD, 1).rotated(-1, 6))
    }

    @Test fun swipeMovesOneCardLikeOneBezelClick() {
        assertEquals(Nav(card = 1), Nav().swiped(1, 6))
        assertEquals(Nav(card = 0), Nav(card = 1).swiped(-1, 6))
        assertEquals(Nav(), Nav().swiped(-1, 6))
    }

    @Test fun swipeInsideAppsTurnsThePage() {
        val apps = Nav(APPS_CARD, 3)
        assertEquals(Nav(APPS_CARD, 10), apps.swiped(1, entryCount = 31))
        assertEquals(Nav(APPS_CARD, 30), Nav(APPS_CARD, 25).swiped(1, 31))
        assertEquals("no page after the last one", Nav(APPS_CARD, 30), Nav(APPS_CARD, 30).swiped(1, 31))
        assertEquals(Nav(APPS_CARD, 10), Nav(APPS_CARD, 25).swiped(-1, 31))
        assertEquals("first page swipes back to the stack", Nav(card = 3, entry = 0), apps.swiped(-1, 31))
    }

    @Test fun focusIsClampedWhenAppsDisappear() {
        assertEquals(Nav(APPS_CARD, 2), Nav(APPS_CARD, 9).clamped(entryCount = 3))
        assertEquals(Nav(card = 2, entry = 0), Nav(card = 2, entry = 0).clamped(1))
    }

    // --- card frames ----------------------------------------------------------------------

    @Test fun homeShowsNowWithWeatherAndBodyPeekingBelow() {
        assertEquals(Frame(44f, 60f, 272f, 156f, 1f, 28f, 1f), cardFrame(0, 0f))
        assertEquals(Frame(52f, 224f, 256f, 62f, 0.85f, 26f, 0f), cardFrame(1, 0f))
        assertEquals(Frame(84f, 294f, 192f, 64f, 0.5f, 24f, 0f), cardFrame(2, 0f))
        assertEquals(0f, cardFrame(3, 0f).alpha, 0f)
    }

    @Test fun oneClickFoldsNowAwayAndOpensWeather() {
        assertEquals(Frame(86f, 28f, 188f, 54f, 0.45f, 24f, 0f), cardFrame(0, 1f))
        assertEquals(Frame(34f, 90f, 292f, 184f, 1f, 28f, 1f), cardFrame(1, 1f))
        assertEquals(Frame(74f, 284f, 212f, 70f, 0.5f, 24f, 0f), cardFrame(2, 1f))
    }

    @Test fun framesMoveLinearlyBetweenTwoCards() {
        val half = cardFrame(1, 0.5f)
        assertEquals((52f + 34f) / 2, half.left, 0.001f)
        assertEquals((224f + 90f) / 2, half.top, 0.001f)
        assertEquals((62f + 184f) / 2, half.height, 0.001f)
        assertEquals(0.5f, half.focus, 0.001f)
    }

    @Test fun everyCardIsHiddenWhileTheAppsViewIsOpen() {
        for (card in 0 until CARD_COUNT) assertEquals(0f, cardFrame(card, APPS_CARD.toFloat()).alpha, 0f)
    }

    @Test fun positionOutsideTheStackIsClamped() {
        assertEquals(cardFrame(0, 0f), cardFrame(0, -0.3f))
        assertEquals(cardFrame(4, 4f), cardFrame(4, 4.2f))
    }

    @Test fun rolesFollowThePosition() {
        assertEquals(Role.FOCUS, roleOf(0, 0f))
        assertEquals(Role.RICH, roleOf(1, 0f))
        assertEquals(Role.UNDER, roleOf(2, 0f))
        assertEquals(Role.GONE, roleOf(0, 1f))
        assertEquals(Role.FOCUS, roleOf(1, 1f))
        assertEquals(Role.UNDER, roleOf(2, 1f))
        assertEquals("the weather peek is only rich on the home", Role.UNDER, roleOf(2, 0.9f))
        assertEquals(Role.FOCUS, roleOf(1, 0.6f))
        assertEquals(Role.RICH, roleOf(1, 0.4f))
    }

    // --- scroll indicator -----------------------------------------------------------------

    @Test fun thumbTravelsTheTrackFromFirstToLastCard() {
        assertEquals(62f, thumbStartDegrees(0f), 0.001f)
        assertEquals(73f, thumbStartDegrees(1f), 0.001f)
        assertEquals(TRACK_START_DEGREES + TRACK_SWEEP_DEGREES - THUMB_SWEEP_DEGREES, thumbStartDegrees(4f), 0.001f)
        assertEquals(thumbStartDegrees(4f), thumbStartDegrees(7f), 0.001f)
    }

    @Test fun bezelRingOnlyShowsMidTransition() {
        assertEquals(0f, transitionAmount(0f), 0f)
        assertEquals(0f, transitionAmount(3f), 0f)
        assertEquals(1f, transitionAmount(1.5f), 0.001f)
        assertEquals(0.5f, transitionAmount(2.25f), 0.001f)
    }

    // --- apps grid ------------------------------------------------------------------------

    @Test fun gridIsThreeFourThreeAsInTheMockup() {
        assertEquals(listOf(78, 150, 222), (0..2).map { tileLeft(it) })
        assertEquals(listOf(42, 114, 186, 258), (3..6).map { tileLeft(it) })
        assertEquals(listOf(78, 150, 222), (7..9).map { tileLeft(it) })
        assertEquals(listOf(98, 98, 98, 166, 166, 166, 166, 234, 234, 234), (0..9).map { tileTop(it) })
    }

    @Test fun tilesStayInsideTheRoundScreenAndDoNotOverlap() {
        val centres = (0 until PAGE_SIZE).map { tileLeft(it) + TILE_SIZE / 2f to tileTop(it) + TILE_SIZE / 2f }
        for ((x, y) in centres) assertTrue(hypot(x - 180f, y - 180f) + TILE_SIZE / 2f <= 170f)
        for (i in centres.indices) for (j in i + 1 until centres.size) {
            assertTrue(hypot(centres[i].first - centres[j].first, centres[i].second - centres[j].second) >= TILE_SIZE)
        }
    }

    @Test fun thirtyAppsPlusTheSwitcherTakeFourPages() {
        assertEquals(4, pageCount(31))
        assertEquals(1, pageCount(1))
        assertEquals(1, pageCount(10))
        assertEquals(2, pageCount(11))
        assertEquals(0, pageOf(9))
        assertEquals(1, pageOf(10))
        assertEquals(10..19, pageEntries(1, 31))
        assertEquals(30..30, pageEntries(3, 31))
        assertEquals(0..0, pageEntries(0, 1))
    }

    @Test fun fontScaleIsRespectedButBoundedSoCardsNeverOverflow() {
        assertEquals(1f, cappedFontScale(1f), 0f)
        assertEquals(1.1f, cappedFontScale(1.1f), 0f)
        assertEquals(MAX_FONT_SCALE, cappedFontScale(2f), 0f)
        assertFalse(cappedFontScale(0.5f) < 0.9f)
    }
}
