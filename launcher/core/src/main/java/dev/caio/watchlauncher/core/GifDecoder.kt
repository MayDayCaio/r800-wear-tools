package dev.caio.watchlauncher.core

import java.io.IOException

/** A file that is not a GIF this reader accepts. The message says why, for the log. */
class GifFormatException(message: String) : IOException(message)

/** What [GifDecoder.decode] read: the canvas size, the frame count and how long each frame stays. */
class GifInfo(val width: Int, val height: Int, val frames: Int, val delaysMillis: IntArray)

/**
 * A small GIF reader for mascot packs. Android's decoders cannot be used here: `ImageDecoder`
 * gives only the first frame of a GIF, `AnimatedImageDrawable` plays frames on its own clock with
 * no way to pick one, and `Movie` (deprecated) has no frame boundaries and is not implemented by
 * Robolectric, so it could not be tested. This one gives every frame, composited with its
 * disposal, and its delay; it refuses a canvas over a pixel budget, and any frame that does not lie
 * on the canvas, before allocating its pixels, and stops at the frame cap, so a hostile file cannot
 * fill the watch's memory.
 */
object GifDecoder {
    private const val MAX_CODES = 4096

    /**
     * Decodes [bytes]. [onFrame] gets the whole canvas (ARGB, row by row) after each frame; the
     * array is reused, copy what you keep. Throws [GifFormatException] for anything it cannot read.
     */
    fun decode(bytes: ByteArray, maxFrames: Int, maxPixels: Int, onFrame: (IntArray) -> Unit): GifInfo =
        try {
            Reader(bytes, maxFrames, maxPixels, onFrame).read()
        } catch (e: IndexOutOfBoundsException) {
            throw GifFormatException("truncated GIF")
        }

    /**
     * How many frames [bytes] holds, walking its blocks without decoding a pixel: cheap enough to
     * size the decoded frames before decoding them. Throws [GifFormatException] like [decode].
     */
    fun countFrames(bytes: ByteArray, maxFrames: Int): Int =
        try {
            Reader(bytes, maxFrames, Int.MAX_VALUE) {}.count()
        } catch (e: IndexOutOfBoundsException) {
            throw GifFormatException("truncated GIF")
        }

    private class Reader(val b: ByteArray, val maxFrames: Int, val maxPixels: Int, val onFrame: (IntArray) -> Unit) {
        var p = 0

        fun u8(): Int = b[p++].toInt() and 0xFF
        fun u16(): Int = u8() or (u8() shl 8)

        fun table(size: Int): IntArray = IntArray(size) { 0xFF000000.toInt() or (u8() shl 16) or (u8() shl 8) or u8() }

        fun skipBlocks() {
            while (true) {
                val n = u8()
                if (n == 0) return
                p += n
                if (p > b.size) throw IndexOutOfBoundsException()
            }
        }

        /** Reads the header up to the global colour table: sets [width] and [height], returns the flags. */
        fun header(): Int {
            if (b.size < 13 || String(b, 0, 3, Charsets.US_ASCII) != "GIF") throw GifFormatException("not a GIF file")
            p = 6
            width = u16()
            height = u16()
            if (width <= 0 || height <= 0) throw GifFormatException("empty GIF canvas")
            if (width.toLong() * height > maxPixels) throw GifFormatException("GIF canvas $width x $height is too large")
            val flags = u8()
            p += 2   // background index (drawn transparent, as browsers do) and aspect
            return flags
        }

        var width = 0
        var height = 0

        fun count(): Int {
            val flags = header()
            if (flags and 0x80 != 0) p += 3 * (2 shl (flags and 7))
            var frames = 0
            loop@ while (p < b.size) {
                when (u8()) {
                    0x21 -> { u8(); skipBlocks() }
                    0x2C -> {
                        if (frames == maxFrames) throw GifFormatException("GIF has more than $maxFrames frames")
                        p += 8
                        val imageFlags = u8()
                        if (imageFlags and 0x80 != 0) p += 3 * (2 shl (imageFlags and 7))
                        u8()   // LZW code size
                        skipBlocks()
                        frames++
                    }
                    0x3B -> break@loop
                    0x00 -> continue@loop
                    else -> throw GifFormatException("unexpected block in GIF")
                }
            }
            if (p > b.size) throw IndexOutOfBoundsException()
            if (frames == 0) throw GifFormatException("GIF has no frame")
            return frames
        }

        fun read(): GifInfo {
            val flags = header()
            val global = if (flags and 0x80 != 0) table(2 shl (flags and 7)) else null

            val canvas = IntArray(width * height)
            var saved: IntArray? = null
            val delays = ArrayList<Int>()
            // Graphic control of the next image, and what the last image asked to leave behind.
            var delay = 0
            var transparent = -1
            var disposal = 0
            var lastDisposal = 0
            var lastRect = IntArray(4)

            loop@ while (p < b.size) {
                when (u8()) {
                    0x21 -> {
                        val label = u8()
                        if (label == 0xF9) {
                            val n = u8()
                            val start = p
                            val packed = u8()
                            delay = u16()
                            val index = u8()
                            transparent = if (packed and 1 != 0) index else -1
                            disposal = (packed shr 2) and 7
                            p = start + n
                            skipBlocks()
                        } else {
                            skipBlocks()
                        }
                    }
                    0x2C -> {
                        if (delays.size == maxFrames) throw GifFormatException("GIF has more than $maxFrames frames")
                        // What the previous frame left.
                        when (lastDisposal) {
                            2 -> clear(canvas, width, height, lastRect)
                            3 -> saved?.copyInto(canvas)
                        }
                        val left = u16()
                        val top = u16()
                        val w = u16()
                        val h = u16()
                        // Checked before anything is allocated: the frame must lie on the canvas,
                        // so its pixels never outnumber the canvas's (which is within maxPixels).
                        if (w == 0 || h == 0) throw GifFormatException("empty GIF frame")
                        if (left + w > width || top + h > height) {
                            throw GifFormatException("GIF frame $w x $h at $left,$top is outside the $width x $height canvas")
                        }
                        val imageFlags = u8()
                        val local = if (imageFlags and 0x80 != 0) table(2 shl (imageFlags and 7)) else null
                        val colours = local ?: global ?: throw GifFormatException("GIF frame without a colour table")
                        if (disposal == 3) saved = (saved ?: IntArray(canvas.size)).also { canvas.copyInto(it) }
                        val indices = lzw(w * h)
                        draw(canvas, width, height, indices, left, top, w, h, imageFlags and 0x40 != 0, colours, transparent)
                        delays += gifDelayMillis(delay)
                        onFrame(canvas)
                        lastDisposal = disposal
                        lastRect = intArrayOf(left, top, w, h)
                        delay = 0
                        transparent = -1
                        disposal = 0
                    }
                    0x3B -> break@loop
                    0x00 -> continue@loop   // stray padding some writers leave
                    else -> throw GifFormatException("unexpected block in GIF")
                }
            }
            if (delays.isEmpty()) throw GifFormatException("GIF has no frame")
            return GifInfo(width, height, delays.size, delays.toIntArray())
        }

        fun clear(canvas: IntArray, width: Int, height: Int, r: IntArray) {
            for (y in maxOf(0, r[1]) until minOf(height, r[1] + r[3])) {
                for (x in maxOf(0, r[0]) until minOf(width, r[0] + r[2])) canvas[y * width + x] = 0
            }
        }

        fun draw(
            canvas: IntArray, width: Int, height: Int, indices: ByteArray,
            left: Int, top: Int, w: Int, h: Int, interlaced: Boolean, colours: IntArray, transparent: Int,
        ) {
            var pass = 0
            var step = if (interlaced) 8 else 1
            var row = 0
            for (i in 0 until h) {
                val y = top + row
                if (y in 0 until height) {
                    for (x in 0 until w) {
                        val cx = left + x
                        if (cx !in 0 until width) continue
                        val index = indices[i * w + x].toInt() and 0xFF
                        if (index == transparent || index >= colours.size) continue
                        canvas[y * width + cx] = colours[index]
                    }
                }
                row += step
                if (interlaced) {
                    while (row >= h && pass < 3) {
                        pass++
                        row = intArrayOf(0, 4, 2, 1)[pass]
                        step = intArrayOf(8, 8, 4, 2)[pass]
                    }
                }
            }
        }

        /** The LZW image data of [count] pixels; short data leaves the rest at index 0. */
        fun lzw(count: Int): ByteArray {
            val minCode = u8()
            if (minCode !in 2..8) throw GifFormatException("bad GIF code size")
            val out = ByteArray(count)
            val prefix = ShortArray(MAX_CODES)
            val suffix = ByteArray(MAX_CODES)
            val stack = ByteArray(MAX_CODES + 1)
            val clear = 1 shl minCode
            val end = clear + 1
            var size = minCode + 1
            var mask = (1 shl size) - 1
            var next = clear + 2
            var old = -1
            var first = 0
            for (c in 0 until clear) suffix[c] = c.toByte()

            var acc = 0
            var bits = 0
            var block = 0
            var written = 0
            var done = false
            while (!done) {
                if (block == 0) {
                    block = u8()
                    if (block == 0) break   // data ended without an end code
                }
                acc = acc or (u8() shl bits)
                bits += 8
                block--
                while (bits >= size && !done) {
                    val code = acc and mask
                    acc = acc ushr size
                    bits -= size
                    when {
                        code == clear -> {
                            size = minCode + 1; mask = (1 shl size) - 1; next = clear + 2; old = -1
                        }
                        code == end -> done = true
                        old == -1 -> {
                            if (code >= clear) throw GifFormatException("bad GIF data")
                            if (written < count) out[written++] = suffix[code]
                            old = code; first = code
                        }
                        else -> {
                            var c = code
                            var top = 0
                            if (c >= next) {
                                if (c > next) throw GifFormatException("bad GIF data")
                                stack[top++] = first.toByte()
                                c = old
                            }
                            while (c >= clear) {
                                stack[top++] = suffix[c]
                                c = prefix[c].toInt()
                                if (top >= MAX_CODES) throw GifFormatException("bad GIF data")
                            }
                            first = suffix[c].toInt() and 0xFF
                            stack[top++] = first.toByte()
                            while (top > 0 && written < count) out[written++] = stack[--top]
                            if (next < MAX_CODES) {
                                prefix[next] = old.toShort()
                                suffix[next] = first.toByte()
                                next++
                                if (next > mask && size < 12) { size++; mask = (1 shl size) - 1 }
                            }
                            old = code
                        }
                    }
                }
            }
            // Skip what is left of the data blocks (after an end code, or the rest of a block).
            if (done) { p += block; skipBlocks() }
            return out
        }
    }
}
