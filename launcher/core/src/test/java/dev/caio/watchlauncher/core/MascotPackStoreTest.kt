package dev.caio.watchlauncher.core

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.IntSize
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

/**
 * Finding and decoding packs from real files on the watch's API level (30), with Robolectric's
 * native graphics. The packs are written by the test itself ([TestPack]) into a temporary folder.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30])
class MascotPackStoreTest {
    private lateinit var root: File
    private val logs = ArrayList<String>()
    private lateinit var store: MascotPackStore
    private val box = IntSize(88, 88)

    @Before fun setUp() {
        root = Files.createTempDirectory("mascots").toFile()
        store = MascotPackStore(root, log = { logs += it })
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    private fun pack(id: String) = store.scan().first { it.id == id }

    private fun Bitmap.argb(x: Int, y: Int) = getPixel(x, y)

    @Test fun scanListsPackFoldersSortedWithTheirConfig() {
        TestPack.write(File(root, "bloque"), name = "Bloque", fps = 8)
        TestPack.write(File(root, "Alpha"))
        File(root, "vacio").mkdirs()
        File(root, "tic").mkdirs()
        File(root, ".oculto").mkdirs()
        File(root, "suelto.png").writeText("not a folder")
        val packs = store.scan()
        assertEquals(listOf("Alpha", "bloque", "vacio"), packs.map { it.id })
        val bloque = packs[1]
        assertEquals("Bloque", bloque.name)
        assertEquals(8, bloque.fps)
        assertTrue(bloque.complete)
        assertEquals(MascotFileKind.GIF, bloque.files[MascotPose.WAVING]?.kind)
        // An empty folder is listed, as incomplete, and logged once.
        assertFalse(packs[2].complete)
        store.scan()
        assertEquals(1, logs.count { "vacio" in it })
    }

    @Test fun withoutStorageOrFolderThereAreNoPacks() {
        assertTrue(MascotPackStore(null, log = { logs += it }).scan().isEmpty())
        assertTrue(MascotPackStore(File(root, "missing"), log = { logs += it }).scan().isEmpty())
    }

    @Test fun aPngStripGivesOneFramePerSquareAtThePackFps() {
        TestPack.write(File(root, "bloque"), fps = 8)
        val strip = assertNotNull(store.load(pack("bloque"), MascotPose.IDLE, box))
        assertEquals(4, strip.frames.size)
        assertEquals(IntSize(16, 16), IntSize(strip.frames[0].width, strip.frames[0].height))
        assertArrayEquals(IntArray(4) { 125 }, strip.delaysMillis)
        assertEquals(8, strip.tickFps)
        val first = strip.frames[0].asAndroidBitmap()
        assertEquals(0xFF000000.toInt() or TestPack.colour(MascotPose.IDLE), first.argb(8, 10))
        assertEquals(0, first.argb(0, 0))
        // The second frame bobs one pixel down.
        assertEquals(0, first.argb(8, 15))
        assertEquals(0xFF000000.toInt() or TestPack.colour(MascotPose.IDLE), strip.frames[1].asAndroidBitmap().argb(8, 15))
    }

    @Test fun aGifGivesItsFramesAndDelaysAndItsFirstFrameMatchesAndroidsDecoder() {
        TestPack.write(File(root, "bloque"))
        val strip = assertNotNull(store.load(pack("bloque"), MascotPose.WAVING, box))
        assertEquals(4, strip.frames.size)
        assertArrayEquals(IntArray(4) { 100 }, strip.delaysMillis)
        assertEquals(10, strip.tickFps)
        // Cross-check with the platform: ImageDecoder decodes (only) the first frame of a GIF.
        val platform = ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(root, "bloque/waving.gif"))) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }.copy(Bitmap.Config.ARGB_8888, false)
        val ours = strip.frames[0].asAndroidBitmap()
        assertEquals(platform.width, ours.width)
        for (y in 0 until ours.height) for (x in 0 until ours.width) {
            assertEquals("pixel $x,$y", platform.getPixel(x, y), ours.getPixel(x, y))
        }
    }

    @Test fun framesLargerThanTheBoxAreShrunkToFitIt() {
        val dir = File(root, "grande").apply { mkdirs() }
        val big = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFF0000.toInt()) }
        TestPack.writePng(File(dir, "idle.png"), big)
        val strip = assertNotNull(store.load(pack("grande"), MascotPose.IDLE, box))
        assertEquals(2, strip.frames.size)
        strip.frames.forEach { assertTrue(it.width <= 88 && it.height <= 88) }
        assertEquals(88, strip.frames[0].width)
    }

    @Test fun aMissingMoodUsesIdleAndWithoutIdleItIsTic() {
        TestPack.write(File(root, "solo"), poses = listOf(MascotPose.IDLE))
        TestPack.write(File(root, "sinidle"), poses = listOf(MascotPose.TYPING))
        val solo = pack("solo")
        val typing = assertNotNull(store.load(solo, MascotPose.TYPING, box))
        assertSame(typing, store.load(solo, MascotPose.IDLE, box))   // the same file, decoded once
        val noIdle = pack("sinidle")
        assertNull(store.load(noIdle, MascotPose.IDLE, box))
        assertNotNull(store.load(noIdle, MascotPose.TYPING, box))
    }

    @Test fun decodedFramesAreCachedAndAFileChangedByAdbIsDecodedAgain() {
        TestPack.write(File(root, "bloque"))
        val info = pack("bloque")
        assertNull(store.cached(info, MascotPose.IDLE, box))
        val strip = store.load(info, MascotPose.IDLE, box)
        assertSame(strip, store.cached(info, MascotPose.IDLE, box))
        assertSame(strip, store.load(info, MascotPose.IDLE, box))
        val file = File(root, "bloque/idle.png")
        TestPack.writePng(file, TestPack.strip(MascotPose.IDLE, 2))
        file.setLastModified(file.lastModified() + 5_000)
        val changed = pack("bloque")
        assertEquals(2, store.load(changed, MascotPose.IDLE, box)?.frames?.size)
    }

    @Test fun badFilesAreRefusedWithAClearLineLoggedOnce() {
        val dir = File(root, "malo").apply { mkdirs() }
        File(dir, "idle.png").writeBytes(ByteArray((MASCOT_PACK_MAX_BYTES + 1).toInt()))
        TestPack.writePng(File(dir, "typing.png"), Bitmap.createBitmap(4 * 65, 4, Bitmap.Config.ARGB_8888))
        TestPack.writePng(File(dir, "waving.png"), Bitmap.createBitmap(30, 16, Bitmap.Config.ARGB_8888))
        File(dir, "asking.png").writeText("this is not a picture")
        File(dir, "celebrating.gif").writeBytes(TestPack.gif(MascotPose.CELEBRATING, 65))
        File(dir, "sleeping.gif").writeBytes(TestPack.gif(MascotPose.SLEEPING, 2).copyOf(40))
        val info = pack("malo")
        val expected = mapOf(
            MascotPose.IDLE to "over the 2 MB limit",
            MascotPose.TYPING to "65 frames, over the limit of 64",
            MascotPose.WAVING to "30 x 16 px is not a strip of square frames",
            MascotPose.ASKING to "not a readable PNG",
            MascotPose.CELEBRATING to "more than 64 frames",
            MascotPose.SLEEPING to "truncated GIF",
        )
        for ((pose, message) in expected) {
            assertNull(pose.name, store.load(info, pose, box))
            assertNull(pose.name, store.load(info, pose, box))
            val lines = logs.filter { message in it }
            assertEquals("$pose: $logs", 1, lines.size)
            assertTrue(lines.single().contains("showing Tic"))
        }
    }

    @Test fun aPackDeletedWhileShownKeepsWhatIsDecodedAndFallsBackForTheRest() {
        TestPack.write(File(root, "bloque"))
        val info = pack("bloque")
        val idle = store.load(info, MascotPose.IDLE, box)
        File(root, "bloque").deleteRecursively()
        assertSame(idle, store.cached(info, MascotPose.IDLE, box))
        assertNull(store.load(info, MascotPose.TYPING, box))
        assertNull(store.load(info, MascotPose.TYPING, box))
        assertEquals(1, logs.count { "bloque/typing.png is gone" in it })
        assertTrue(store.scan().isEmpty())
    }

    @Test fun anUnreadablePackFolderIsSkipped() {
        TestPack.write(File(root, "bloque"))
        val locked = File(root, "cerrado").apply { mkdirs() }
        locked.setReadable(false, false)
        locked.setExecutable(false, false)
        try {
            val packs = store.scan()
            assertTrue(packs.any { it.id == "bloque" })
        } finally {
            locked.setReadable(true, false)
            locked.setExecutable(true, false)
        }
    }

    @Test fun aGifFrameLargerThanItsCanvasIsRefusedAndLoggedOnce() {
        val dir = File(root, "trampa").apply { mkdirs() }
        val gif = TestPack.gif(MascotPose.IDLE, 1)
        // The frame claims 16000 x 4000 px on a 16 x 16 canvas.
        val at = (13 until gif.size - 1).first { gif[it] == 0x21.toByte() && gif[it + 1] == 0xF9.toByte() } + 8
        gif[at + 5] = (16000 and 0xFF).toByte(); gif[at + 6] = (16000 shr 8).toByte()
        gif[at + 7] = (4000 and 0xFF).toByte(); gif[at + 8] = (4000 shr 8).toByte()
        File(dir, "idle.gif").writeBytes(gif)
        val info = pack("trampa")
        assertNull(store.load(info, MascotPose.IDLE, box))
        assertNull(store.load(info, MascotPose.IDLE, box))
        val lines = logs.filter { "outside the 16 x 16 canvas" in it }
        assertEquals(logs.toString(), 1, lines.size)
        assertTrue(lines.single().contains("showing Tic"))
    }

    @Test fun aPoseLargerThanHalfTheCacheIsShrunkSoItStaysCached() {
        // 64 KB of cache: one pose may take 32 KB. 64 frames of 16 px are 64 KB, so they are shrunk.
        val small = MascotPackStore(root, log = { logs += it }, cacheBytes = 64 * 1024)
        val dir = File(root, "largo").apply { mkdirs() }
        TestPack.writePng(File(dir, "idle.png"), TestPack.strip(MascotPose.IDLE, 64))
        File(dir, "typing.gif").writeBytes(TestPack.gif(MascotPose.TYPING, 64))
        val info = small.scan().first { it.id == "largo" }
        for (pose in listOf(MascotPose.IDLE, MascotPose.TYPING)) {
            val strip = assertNotNull(small.load(info, pose, box))
            assertEquals(pose.name, 64, strip.frames.size)
            assertTrue("${pose.name}: ${strip.byteCount} bytes", strip.byteCount <= 32 * 1024)
            assertTrue(pose.name, strip.frames.all { it.width in 1 until 16 && it.width == it.height })
            assertSame(pose.name, strip, small.cached(info, pose, box))
        }
        assertEquals(2, logs.count { "shrunk" in it })
    }

    @Test fun subsampledStripFramesDoNotBleedIntoTheirNeighbours() {
        // 8 frames of 101 px, each a flat colour, for a 10 px box: decoded at 1/8, so a frame is
        // 12.625 px of the sampled strip. Every pixel of every frame must still be its own colour.
        val colours = IntArray(8) { 0xFF000000.toInt() or (0x1C0000 * (it + 1)) or (0x10 * it) }
        val side = 101
        val strip = Bitmap.createBitmap(side * 8, side, Bitmap.Config.ARGB_8888)
        for (i in 0 until 8) strip.setPixels(IntArray(side * side) { colours[i] }, 0, side, i * side, 0, side, side)
        val dir = File(root, "fino").apply { mkdirs() }
        TestPack.writePng(File(dir, "idle.png"), strip)
        val decoded = assertNotNull(store.load(pack("fino"), MascotPose.IDLE, IntSize(10, 10)))
        assertEquals(8, decoded.frames.size)
        decoded.frames.forEachIndexed { i, frame ->
            val bitmap = frame.asAndroidBitmap()
            assertTrue("frame $i is ${bitmap.width} px", bitmap.width in 1..10 && bitmap.width == bitmap.height)
            for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                assertEquals("frame $i pixel $x,$y", colours[i], bitmap.getPixel(x, y))
            }
        }
    }

    private fun <T> assertNotNull(value: T?): T {
        assertNotNull(null as String?, value)
        return value!!
    }
}
