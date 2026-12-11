package dev.caio.rootctl

import org.junit.Assert.assertEquals
import org.junit.Test

class LockTileTest {
    @Test
    fun tapLocksWhenOpenOpensWhenLockedAndDoesNothingWithoutShell() {
        assertEquals(true, tileTapLocks(TileState.OPEN))
        assertEquals(false, tileTapLocks(TileState.LOCKED))
        assertEquals(null, tileTapLocks(TileState.NO_SHELL))
    }

    // The button carries the intent the user saw, so a stale tile cannot flip the wrong way.
    @Test
    fun buttonIdCarriesTheIntentShownOnTheTile() {
        assertEquals("lock", tileButtonId(TileState.OPEN))
        assertEquals("unlock", tileButtonId(TileState.LOCKED))
        assertEquals("refresh", tileButtonId(TileState.NO_SHELL))
    }

    // Only the two explicit ids act; "refresh", no tap and the id of older tiles change nothing.
    @Test
    fun onlyTheExplicitIdsLockOrUnlock() {
        assertEquals(true, tileClickLocks("lock"))
        assertEquals(false, tileClickLocks("unlock"))
        for (id in listOf("refresh", "toggle", "", null)) assertEquals(null, tileClickLocks(id))
    }
}
