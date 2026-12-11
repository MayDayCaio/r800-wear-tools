package dev.caio.watchlauncher.style.tarjetas

import org.junit.Assert.assertEquals
import org.junit.Test

class TarjetasStyleTest {
    @Test fun keyIsStableBecauseTheChoiceIsPersistedByKey() {
        assertEquals("tarjetas", TarjetasStyle.key)
    }
}
