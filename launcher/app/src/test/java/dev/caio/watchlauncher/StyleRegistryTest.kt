package dev.caio.watchlauncher

import org.junit.Assert.assertEquals
import org.junit.Test

class StyleRegistryTest {
    @Test fun offersTheSixChosenStylesInOrder() {
        assertEquals(listOf("tarjetas", "constelacion", "dial", "terminal", "atlas", "companero"), StyleRegistry.styles.map { it.key })
    }

    @Test fun keysAreUniqueSoThePersistedChoiceIsUnambiguous() {
        assertEquals(StyleRegistry.styles.size, StyleRegistry.styles.map { it.key }.toSet().size)
    }

    @Test fun resolvesTheSavedStyle() {
        assertEquals("dial", StyleRegistry.resolve("dial").key)
    }

    @Test fun fallsBackToTheFirstStyleWhenNothingWasChosenOrTheKeyIsGone() {
        assertEquals("tarjetas", StyleRegistry.resolve(null).key)
        assertEquals("tarjetas", StyleRegistry.resolve("arco").key)
    }
}
