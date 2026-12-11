package dev.caio.claudewatch

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigStoreTest {

    private val dir: File = Files.createTempDirectory("claudewatch-config").toFile()
    private val cache = File(dir, "bridge.json")
    private var rootReads = 0
    private var root: RootRead = RootRead.Missing
    private var clock = 0L

    private fun json(token: String) = """{"hosts":["10.0.0.2"],"port":47800,"token":"$token"}"""
    private fun config(token: String) = BridgeConfig(listOf("10.0.0.2"), 47800, token)
    private fun store() = ConfigStore(cache, readRoot = { rootReads++; root }, clockMs = { clock })

    @After
    fun clean() {
        dir.deleteRecursively()
    }

    @Test
    fun `first use reads through root and caches it`() {
        root = RootRead.Content(json("one"))
        val store = store()
        assertEquals(config("one"), store.current())
        assertEquals(config("one"), store.current())
        assertEquals(1, rootReads)
        assertEquals(config("one"), parseConfig(cache.readText()))
    }

    @Test
    fun `a cached copy is used without asking root`() {
        cache.writeText(json("cached"))
        assertEquals(config("cached"), store().current())
        assertEquals(0, rootReads)
    }

    @Test
    fun `reload picks up a new token and says it changed`() {
        cache.writeText(json("old"))
        val store = store()
        store.current()
        root = RootRead.Content(json("new"))
        assertTrue(store.reload())
        assertEquals(config("new"), store.current())
        assertEquals(config("new"), parseConfig(cache.readText()))
    }

    @Test
    fun `reload with the same content is not a change`() {
        cache.writeText(json("same"))
        val store = store()
        store.current()
        root = RootRead.Content(json("same"))
        assertFalse(store.reload())
    }

    @Test
    fun `reloads are spaced so a failing bridge does not hammer the shell`() {
        cache.writeText(json("old"))
        val store = store()
        store.current()
        root = RootRead.Content(json("old"))
        store.reload()
        root = RootRead.Content(json("new"))
        clock += 9_999
        assertFalse(store.reload())
        assertEquals(1, rootReads)
        clock += 1
        assertTrue(store.reload())
        assertEquals(2, rootReads)
    }

    @Test
    fun `not provisioned is no config, and is asked again later`() {
        val store = store()
        assertNull(store.current())
        clock += 60_000
        root = RootRead.Content(json("late"))
        assertEquals(config("late"), store.current())
    }

    @Test
    fun `a file removed on the watch drops the cached copy`() {
        cache.writeText(json("old"))
        val store = store()
        store.current()
        root = RootRead.Missing
        assertTrue(store.reload())
        assertFalse(cache.exists())
        clock += 60_000
        assertNull(store.current())
    }

    @Test
    fun `an unreachable shell or an unusable file keeps what works`() {
        cache.writeText(json("old"))
        val store = store()
        store.current()
        root = RootRead.Unavailable
        assertFalse(store.reload())
        assertEquals(config("old"), store.current())
        clock += 60_000
        root = RootRead.Content("garbage")
        assertFalse(store.reload())
        assertEquals(config("old"), store.current())
        assertEquals(config("old"), parseConfig(cache.readText()))
    }

    @Test
    fun `a corrupt cache falls back to root`() {
        cache.writeText("{{{")
        root = RootRead.Content(json("fresh"))
        assertEquals(config("fresh"), store().current())
    }
}
