package dev.caio.watchlauncher.style.atlas

import org.junit.Assert.assertEquals
import org.junit.Test

class AtlasStyleTest {
    @Test fun keyIsStableBecauseTheChoiceIsPersistedByKey() {
        assertEquals("atlas", AtlasStyle.key)
    }
}
