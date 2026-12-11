package dev.caio.watchlauncher.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The GIF reader on plain JVM, fed by GIFs written in the test itself ([TestGif]). */
class GifDecoderTest {
    private val red = 0xFF0000
    private val green = 0x00FF00
    private val blue = 0x0000FF
    private val palette = intArrayOf(0x000000, red, green, blue)

    private fun decode(bytes: ByteArray, maxFrames: Int = MASCOT_PACK_MAX_FRAMES, maxPixels: Int = 1 shl 20): Pair<GifInfo, List<IntArray>> {
        val frames = ArrayList<IntArray>()
        val info = GifDecoder.decode(bytes, maxFrames, maxPixels) { pixels -> frames += pixels.copyOf() }
        return info to frames
    }

    private fun argb(rgb: Int) = 0xFF000000.toInt() or rgb

    @Test fun readsSizeFramesColoursAndDelays() {
        val gif = TestGif.encode(4, 4, palette, listOf(TestGif.square(4, 1, delay = 10), TestGif.square(4, 2, delay = 30), TestGif.square(4, 3, delay = 0)))
        val (info, frames) = decode(gif)
        assertEquals(4, info.width)
        assertEquals(4, info.height)
        assertEquals(3, info.frames)
        assertArrayEquals(intArrayOf(100, 300, 100), info.delaysMillis)
        assertTrue(frames[0].all { it == argb(red) })
        assertTrue(frames[1].all { it == argb(green) })
        assertTrue(frames[2].all { it == argb(blue) })
    }

    @Test fun aSmallerFrameIsDrawnOverThePreviousOneAndTransparentPixelsLetItShow() {
        val patch = TestGif.Frame(intArrayOf(2, 0, 0, 2), left = 1, top = 1, width = 2, height = 2, transparentIndex = 0)
        val (_, frames) = decode(TestGif.encode(4, 4, palette, listOf(TestGif.square(4, 1), patch)))
        val f = frames[1]
        assertEquals(argb(red), f[0])
        assertEquals(argb(green), f[1 * 4 + 1])
        assertEquals(argb(red), f[1 * 4 + 2])       // transparent: the red below shows
        assertEquals(argb(green), f[2 * 4 + 2])
    }

    @Test fun disposalToBackgroundClearsTheFrameAndToPreviousRestoresIt() {
        val base = TestGif.square(4, 1)
        val cleared = TestGif.Frame(IntArray(4) { 2 }, left = 0, top = 0, width = 2, height = 2, disposal = 2)
        val restored = TestGif.Frame(IntArray(4) { 3 }, left = 2, top = 2, width = 2, height = 2, disposal = 3)
        val last = TestGif.Frame(intArrayOf(0), left = 3, top = 0, width = 1, height = 1, transparentIndex = 0)
        val (_, frames) = decode(TestGif.encode(4, 4, palette, listOf(base, cleared, restored, last)))
        assertEquals(argb(green), frames[1][0])
        // After "background" the rectangle is transparent, after "previous" the blue is gone again.
        assertEquals(0, frames[2][0])
        assertEquals(argb(blue), frames[2][3 * 4 + 3])
        assertEquals(0, frames[3][0])
        assertEquals(argb(red), frames[3][3 * 4 + 3])
    }

    @Test fun interlacedRowsComeOutInPictureOrder() {
        val rows = IntArray(8 * 2) { i -> if ((i / 2) % 2 == 0) 1 else 2 }   // stripes, one row each
        val (_, frames) = decode(TestGif.encode(2, 8, palette, listOf(TestGif.Frame(rows, width = 2, height = 8, interlaced = true))))
        for (y in 0 until 8) assertEquals("row $y", argb(if (y % 2 == 0) red else green), frames[0][y * 2])
    }

    @Test fun aLargePaletteAndLongDataDecode() {
        val big = IntArray(256) { it * 0x010101 }
        val side = 40
        val frame = TestGif.Frame(IntArray(side * side) { it % 256 }, width = side, height = side)
        val (_, frames) = decode(TestGif.encode(side, side, big, listOf(frame)))
        assertEquals(argb(0x7F7F7F), frames[0][127])
        assertEquals(argb(0x030303), frames[0][256 + 3])
    }

    @Test fun aMissingTrailerIsFine() {
        val (info, _) = decode(TestGif.encode(4, 4, palette, listOf(TestGif.square(4, 1)), trailer = false))
        assertEquals(1, info.frames)
    }

    @Test fun tooManyFramesAreRefused() {
        val gif = TestGif.encode(2, 2, palette, List(5) { TestGif.square(2, 1 + it % 3) })
        expectFailure("more than 4 frames") { decode(gif, maxFrames = 4) }
    }

    @Test fun aCanvasTooLargeIsRefusedBeforeAnyPixelIsDecoded() {
        val gif = TestGif.encode(64, 64, palette, listOf(TestGif.square(64, 1)))
        expectFailure("64 x 64") { decode(gif, maxPixels = 1000) }
    }

    @Test fun aFrameOutsideTheCanvasIsRefusedBeforeItsPixelsAreRead() {
        val spill = TestGif.Frame(IntArray(16) { 1 }, left = 2, top = 0, width = 4, height = 4)
        expectFailure("outside the 4 x 4 canvas") { decode(TestGif.encode(4, 4, palette, listOf(spill))) }
        val low = TestGif.Frame(IntArray(4) { 1 }, left = 0, top = 3, width = 2, height = 2)
        expectFailure("outside the 4 x 4 canvas") { decode(TestGif.encode(4, 4, palette, listOf(low))) }
    }

    @Test fun aHugeFrameInATinyFileIsRefusedWithoutAllocatingIt() {
        // A valid 4 x 4 GIF whose frame then claims 16000 x 4000 px (64 M pixels) or 65535 x 65535
        // (more than Int.MAX_VALUE): only the header says so, the data stays a few bytes.
        for ((w, h) in listOf(16000 to 4000, 65535 to 65535)) {
            val gif = TestGif.encode(4, 4, palette, listOf(TestGif.square(4, 1)))
            val at = frameDescriptor(gif)
            gif[at + 5] = (w and 0xFF).toByte(); gif[at + 6] = (w shr 8).toByte()
            gif[at + 7] = (h and 0xFF).toByte(); gif[at + 8] = (h shr 8).toByte()
            expectFailure("$w x $h") { decode(gif) }
        }
    }

    @Test fun aFrameWithoutAreaIsRefused() {
        val gif = TestGif.encode(4, 4, palette, listOf(TestGif.square(4, 1)))
        val at = frameDescriptor(gif)
        gif[at + 5] = 0; gif[at + 6] = 0
        expectFailure("empty GIF frame") { decode(gif) }
    }

    @Test fun framesAreCountedWithoutDecodingThem() {
        val gif = TestGif.encode(4, 4, palette, List(5) { TestGif.square(4, 1 + it % 3) })
        assertEquals(5, GifDecoder.countFrames(gif, maxFrames = 64))
        expectFailure("more than 4 frames") { GifDecoder.countFrames(gif, maxFrames = 4) }
        expectFailure("") { GifDecoder.countFrames(gif.copyOf(gif.size / 2), maxFrames = 64) }
        expectFailure("not a GIF") { GifDecoder.countFrames("PNG...".toByteArray(), maxFrames = 64) }
    }

    /** Where the first image descriptor (0x2C) of a [TestGif] starts: after its graphic control block. */
    private fun frameDescriptor(gif: ByteArray): Int {
        for (i in 13 until gif.size - 1) {
            if (gif[i] == 0x21.toByte() && gif[i + 1] == 0xF9.toByte()) return i + 8
        }
        error("no frame")
    }

    @Test fun notAGifTruncatedOrEmptyIsAFormatError() {
        val gif = TestGif.encode(4, 4, palette, listOf(TestGif.square(4, 1)))
        expectFailure("not a GIF") { decode("PNG...".toByteArray()) }
        expectFailure("") { decode(gif.copyOf(gif.size / 2)) }
        expectFailure("") { decode(ByteArray(0)) }
        expectFailure("no frame") { decode(TestGif.encode(4, 4, palette, emptyList())) }
    }

    private fun expectFailure(fragment: String, block: () -> Unit) {
        try {
            block()
            fail("expected a GifFormatException")
        } catch (e: GifFormatException) {
            assertTrue("'${e.message}' should say '$fragment'", e.message.orEmpty().contains(fragment))
        }
    }
}
