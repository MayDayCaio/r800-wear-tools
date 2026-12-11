package dev.caio.watchlauncher.core

import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream

/**
 * An original test pack, drawn here: a flat square "block" with two eye dots, one colour per
 * pose, that bobs a pixel per frame. Nothing is copied from anywhere; nothing is committed.
 */
object TestPack {
    const val SIDE = 16

    /** One colour per pose, in [MascotPose] order (0xRRGGBB). */
    val COLOURS = intArrayOf(0x3D5AFE, 0x00C853, 0xFFAB00, 0xFF4081, 0xFF1744, 0xAA00FF, 0x78909C)

    fun colour(pose: MascotPose): Int = COLOURS[pose.ordinal]

    /** Frame [f] of [pose] as ARGB pixels, [SIDE] x [SIDE]: transparent around a block with eyes. */
    fun pixels(pose: MascotPose, f: Int): IntArray {
        val body = 0xFF000000.toInt() or colour(pose)
        val eye = 0xFF101010.toInt()
        val bob = f % 2
        return IntArray(SIDE * SIDE) { i ->
            val x = i % SIDE
            val y = i / SIDE - bob
            when {
                x !in 2..13 || y !in 3..14 -> 0
                (x == 5 || x == 10) && y in 6..7 -> eye
                else -> body
            }
        }
    }

    /** A horizontal PNG strip of [frames] frames of [pose]. */
    fun strip(pose: MascotPose, frames: Int): Bitmap {
        val out = Bitmap.createBitmap(SIDE * frames, SIDE, Bitmap.Config.ARGB_8888)
        repeat(frames) { f -> out.setPixels(pixels(pose, f), 0, SIDE, f * SIDE, 0, SIDE, SIDE) }
        return out
    }

    fun writePng(file: File, bitmap: Bitmap) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A GIF of [frames] frames of [pose], [delay] hundredths each, palette: transparent, body, eye. */
    fun gif(pose: MascotPose, frames: Int, delay: Int = 10): ByteArray {
        val palette = intArrayOf(0x000000, colour(pose), 0x101010)
        val list = List(frames) { f ->
            val indices = pixels(pose, f).map { c -> when (c) { 0 -> 0; 0xFF101010.toInt() -> 2; else -> 1 } }.toIntArray()
            TestGif.Frame(indices, width = SIDE, height = SIDE, delay = delay, transparentIndex = 0, disposal = 2)
        }
        return TestGif.encode(SIDE, SIDE, palette, list)
    }

    /** A whole pack in [dir]: PNG strips for most poses, a GIF for waving, and a pack.json. */
    fun write(dir: File, name: String = "Bloque", fps: Int = 6, poses: Collection<MascotPose> = MascotPose.entries) {
        dir.mkdirs()
        for (pose in poses) {
            if (pose == MascotPose.WAVING) File(dir, "waving.gif").writeBytes(gif(pose, 4))
            else writePng(File(dir, "${mascotPackFileBase(pose)}.png"), strip(pose, 4))
        }
        File(dir, MASCOT_PACK_CONFIG).writeText("""{"name": "$name", "fps": $fps, "scale": "integer"}""")
    }
}
