package dev.caio.watchlauncher.style.constelacion

import org.junit.Assert.assertEquals
import org.junit.Test

class ConstelacionStyleTest {
    @Test fun keyIsStableBecauseTheChoiceIsPersistedByKey() {
        assertEquals("constelacion", ConstelacionStyle.key)
    }
}
