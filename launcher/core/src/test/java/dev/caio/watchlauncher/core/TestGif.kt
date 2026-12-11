package dev.caio.watchlauncher.core

import java.io.ByteArrayOutputStream

/**
 * A tiny GIF writer for tests: it makes the original test packs (flat coloured squares), so no
 * image file is ever copied into the repository. Frames are palette indices, row by row.
 */
object TestGif {
    class Frame(
        val indices: IntArray,
        val left: Int = 0,
        val top: Int = 0,
        val width: Int,
        val height: Int,
        /** Hundredths of a second. */
        val delay: Int = 10,
        val transparentIndex: Int? = null,
        /** 0/1 leave, 2 restore to background, 3 restore to previous. */
        val disposal: Int = 1,
        val interlaced: Boolean = false,
    )

    /** [palette] in 0xRRGGBB, at most 256 colours; every frame uses the global table. */
    fun encode(width: Int, height: Int, palette: IntArray, frames: List<Frame>, loop: Boolean = true, trailer: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        fun u16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
        val bits = (1..8).first { (1 shl it) >= palette.size }
        out.write("GIF89a".toByteArray())
        u16(width); u16(height)
        out.write(0x80 or ((bits - 1) shl 4) or (bits - 1))   // global table, colour resolution, table size
        out.write(0); out.write(0)
        for (i in 0 until (1 shl bits)) {
            val c = palette.getOrElse(i) { 0 }
            out.write((c shr 16) and 0xFF); out.write((c shr 8) and 0xFF); out.write(c and 0xFF)
        }
        if (loop) {
            out.write(0x21); out.write(0xFF); out.write(11); out.write("NETSCAPE2.0".toByteArray())
            out.write(3); out.write(1); u16(0); out.write(0)
        }
        for (f in frames) {
            out.write(0x21); out.write(0xF9); out.write(4)
            out.write((f.disposal shl 2) or (if (f.transparentIndex != null) 1 else 0))
            u16(f.delay); out.write(f.transparentIndex ?: 0); out.write(0)
            out.write(0x2C); u16(f.left); u16(f.top); u16(f.width); u16(f.height)
            out.write(if (f.interlaced) 0x40 else 0)
            val rows = if (f.interlaced) interlaceOrder(f.height) else (0 until f.height).toList()
            val ordered = IntArray(f.indices.size)
            rows.forEachIndexed { i, row -> System.arraycopy(f.indices, row * f.width, ordered, i * f.width, f.width) }
            val minCode = maxOf(2, bits)
            out.write(minCode)
            val data = lzw(ordered, minCode)
            var p = 0
            while (p < data.size) {
                val n = minOf(255, data.size - p)
                out.write(n); out.write(data, p, n); p += n
            }
            out.write(0)
        }
        if (trailer) out.write(0x3B)
        return out.toByteArray()
    }

    private fun interlaceOrder(height: Int): List<Int> =
        (0 until height step 8) + (4 until height step 8) + (2 until height step 4) + (1 until height step 2)

    /** LZW with a clear code often enough that the code size never grows: valid, if not small. */
    private fun lzw(indices: IntArray, minCode: Int): ByteArray {
        val clear = 1 shl minCode
        val end = clear + 1
        val size = minCode + 1
        val out = ByteArrayOutputStream()
        var acc = 0
        var n = 0
        fun put(code: Int) {
            acc = acc or (code shl n); n += size
            while (n >= 8) { out.write(acc and 0xFF); acc = acc ushr 8; n -= 8 }
        }
        val run = clear - 2
        put(clear)
        indices.forEachIndexed { i, v ->
            if (i > 0 && i % run == 0) put(clear)
            put(v)
        }
        put(end)
        if (n > 0) out.write(acc and 0xFF)
        return out.toByteArray()
    }

    /** One flat square frame of [side] px in palette colour [index]. */
    fun square(side: Int, index: Int, delay: Int = 10) = Frame(IntArray(side * side) { index }, width = side, height = side, delay = delay)
}
