package dev.caio.watchlauncher

import dev.caio.watchlauncher.core.MascotChoice
import dev.caio.watchlauncher.core.MascotPackStore
import dev.caio.watchlauncher.core.MascotPose
import dev.caio.watchlauncher.core.mascotPackFileBase
import dev.caio.watchlauncher.core.resolveMascotPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import org.robolectric.RobolectricTestRunner

/** What the host gives the styles for the "mascot" preference. */
@RunWith(RobolectricTestRunner::class)
class MascotChoiceTest {
    private val store = MascotPackStore(null, log = {})
    private val packs = listOf(resolveMascotPack("bloque", MascotPose.entries.map { "${mascotPackFileBase(it)}.png" }, null))

    @Test fun neverChosenOrTicIsTicAtOnceEvenBeforeTheFirstScan() {
        assertEquals(MascotChoice.Tic, mascotChoice(null, null, null))
        assertEquals(MascotChoice.Tic, mascotChoice(null, null, "tic"))
    }

    @Test fun aSavedPackDrawsNothingUntilTheFirstScanSoTicDoesNotFlash() {
        assertEquals(MascotChoice.Pending, mascotChoice(null, null, "bloque"))
        assertEquals(MascotChoice.Pending, mascotChoice(store, null, "bloque"))
    }

    @Test fun aSavedPackFoundIsDrawnAndOneRemovedOrUnknownIsTic() {
        val chosen = mascotChoice(store, packs, "bloque")
        assertTrue(chosen is MascotChoice.Pack && chosen.source.info.id == "bloque")
        assertEquals(MascotChoice.Tic, mascotChoice(store, packs, "borrado"))
        assertEquals(MascotChoice.Tic, mascotChoice(store, emptyList(), "bloque"))
    }

    @Test fun aPackDeletedWhileShownIsTicEverywhereAfterTheNextScan() {
        // The host scans again on every resume and when the switcher opens.
        val root = Files.createTempDirectory("mascots").toFile()
        try {
            val dir = File(root, "bloque").apply { mkdirs() }
            MascotPose.entries.forEach { File(dir, "${mascotPackFileBase(it)}.png").writeText("") }
            val real = MascotPackStore(root, log = {})
            assertTrue(mascotChoice(real, real.scan(), "bloque") is MascotChoice.Pack)
            dir.deleteRecursively()
            assertEquals(MascotChoice.Tic, mascotChoice(real, real.scan(), "bloque"))
        } finally {
            root.deleteRecursively()
        }
    }
}
