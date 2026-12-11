package dev.caio.watchlauncher.style.companero

import org.junit.Assert.assertEquals
import org.junit.Test

class CompaneroStyleTest {
    @Test fun keyIsStableBecauseTheChoiceIsPersistedByKey() {
        assertEquals("companero", CompaneroStyle.key)
    }
}
