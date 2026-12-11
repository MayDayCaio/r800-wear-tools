package dev.caio.watchlauncher

import dev.caio.watchlauncher.core.MASCOT_TIC
import dev.caio.watchlauncher.core.MascotPose
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.mascotPackFileBase
import dev.caio.watchlauncher.core.resolveMascotPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SwitcherModelTest {
    private val styles = StyleRegistry.styles
    private val granted = Permissions(calendar = true, activity = true)

    @Test fun listsEveryStyleAndMarksTheOneInUse() {
        val entries = switcherEntries(styles, "dial", granted)
        assertEquals(styles.map { it.key }, entries.map { (it as SwitcherEntry.Style).style.key })
        assertEquals(listOf("dial"), entries.filterIsInstance<SwitcherEntry.Style>().filter { it.current }.map { it.style.key })
    }

    @Test fun endsWithThePermissionsPageOnlyWhileAPermissionIsMissing() {
        assertEquals(SwitcherEntry.Permissions, switcherEntries(styles, "dial", Permissions(calendar = true, activity = false)).last())
        assertEquals(SwitcherEntry.Permissions, switcherEntries(styles, "dial", Permissions()).last())
        assertTrue(switcherEntries(styles, "dial", granted).none { it is SwitcherEntry.Permissions })
    }

    @Test fun opensOnTheStyleInUse() {
        assertEquals(2, initialSwitcherIndex(switcherEntries(styles, "dial", granted)))
        assertEquals(0, initialSwitcherIndex(switcherEntries(styles, "gone", granted)))
    }

    @Test fun theBezelMovesOnePageAndStopsAtBothEnds() {
        assertEquals(1, switcherMoved(0, +1, 5))
        assertEquals(0, switcherMoved(1, -1, 5))
        assertEquals(0, switcherMoved(0, -1, 5))
        assertEquals(4, switcherMoved(4, +1, 5))
        assertEquals(4, switcherMoved(2, +7, 5))
        assertEquals(0, switcherMoved(3, +1, 0))
    }

    @Test fun tapsAreSplitInThreeBandsAndTheOuterOnesMeetTheTouchFloor() {
        assertEquals(SwitcherZone.PREVIOUS, SwitcherLayout.zoneAt(0f))
        assertEquals(SwitcherZone.PREVIOUS, SwitcherLayout.zoneAt(63.9f))
        assertEquals(SwitcherZone.PICK, SwitcherLayout.zoneAt(64f))
        assertEquals(SwitcherZone.PICK, SwitcherLayout.zoneAt(295.9f))
        assertEquals(SwitcherZone.NEXT, SwitcherLayout.zoneAt(296f))
        assertEquals(SwitcherZone.NEXT, SwitcherLayout.zoneAt(360f))
        assertTrue(SwitcherLayout.PEEK_BAND >= 64f)
    }

    @Test fun draggingUpGoesToTheNextPageOneStepPerStretch() {
        assertEquals(0, SwitcherLayout.dragSteps(-55f))
        assertEquals(1, SwitcherLayout.dragSteps(-56f))
        assertEquals(2, SwitcherLayout.dragSteps(-120f))
        assertEquals(-1, SwitcherLayout.dragSteps(60f))
        assertEquals(0, SwitcherLayout.dragSteps(0f))
    }

    @Test fun textNeverShrinksAndGrowsAtMostFifteenPercent() {
        assertEquals(1f, SwitcherLayout.textScale(0.85f), 0f)
        assertEquals(1.1f, SwitcherLayout.textScale(1.1f), 0f)
        assertEquals(1.15f, SwitcherLayout.textScale(1.3f), 0f)
        assertEquals(1f, SwitcherLayout.textScale(Float.NaN), 0f)
    }

    @Test fun everyRegisteredStyleHasItsOwnLineAndEmblem() {
        val cards = styles.map { styleCard(it.key) }
        cards.forEach { assertNotEquals(0, it.descriptionRes) }
        assertEquals(cards.size, cards.map { it.descriptionRes }.toSet().size)
        assertEquals(cards.size, cards.map { it.emblem }.toSet().size)
        assertTrue(cards.none { it.emblem == StyleEmblem.PLAIN || it.emblem == StyleEmblem.LOCK })
    }

    @Test fun anUnknownStyleStillGetsAPlainCard() {
        assertEquals(StyleCard(0, StyleEmblem.PLAIN), styleCard("arco"))
    }

    private val packs = listOf(
        resolveMascotPack("bloque", MascotPose.entries.map { "${mascotPackFileBase(it)}.png" }, """{"name": "Bloque"}"""),
        resolveMascotPack("medio", listOf("waving.gif"), null),
    )

    @Test fun theMascotPageComesAfterTheStylesAndBeforeThePermissions() {
        val mascot = mascotEntry(MASCOT_TIC, packs)
        val entries = switcherEntries(styles, "dial", Permissions(), mascot)
        assertEquals(styles.size + 2, entries.size)
        assertEquals(mascot, entries[styles.size])
        assertEquals(SwitcherEntry.Permissions, entries.last())
        // Without a mascot page the switcher is what it was.
        assertEquals(switcherEntries(styles, "dial", granted), switcherEntries(styles, "dial", granted, null))
        assertEquals(styles.size + 1, switcherEntries(styles, "dial", granted, mascot).size)
    }

    @Test fun theMascotPageShowsTheSavedPackOrTicAndCanChangeOnlyWithPacks() {
        assertEquals(SwitcherEntry.Mascot(null, canChange = true), mascotEntry(null, packs))
        assertEquals(SwitcherEntry.Mascot(null, canChange = true), mascotEntry("tic", packs))
        assertEquals(SwitcherEntry.Mascot(null, canChange = true), mascotEntry("borrado", packs))
        assertEquals("Bloque", mascotEntry("bloque", packs).pack?.name)
        assertEquals(false, mascotEntry("medio", packs).pack?.complete)
        assertEquals(SwitcherEntry.Mascot(null, canChange = false), mascotEntry("bloque", emptyList()))
    }
}
