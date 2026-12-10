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
}
