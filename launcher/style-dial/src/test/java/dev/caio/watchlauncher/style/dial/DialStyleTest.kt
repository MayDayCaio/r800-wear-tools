package dev.caio.watchlauncher.style.dial

import org.junit.Assert.assertEquals
import org.junit.Test

class DialStyleTest {
    @Test fun keyIsStableBecauseTheChoiceIsPersistedByKey() {
        assertEquals("dial", DialStyle.key)
    }
}
