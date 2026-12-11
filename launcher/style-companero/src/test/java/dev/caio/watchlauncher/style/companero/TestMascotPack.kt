package dev.caio.watchlauncher.style.companero

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import dev.caio.watchlauncher.core.MascotChoice
import dev.caio.watchlauncher.core.MascotPackSource
import dev.caio.watchlauncher.core.MascotPose
import dev.caio.watchlauncher.core.MascotStrip
import dev.caio.watchlauncher.core.mascotPackFileBase
import dev.caio.watchlauncher.core.resolveMascotPack

/**
 * An original test mascot pack, drawn here and kept in memory: a flat block with two eyes, one
 * colour per pose, two frames that bob a pixel. No image file is read or committed. The file
 * pipeline (folders, PNG strips, GIFs) is tested in :core (MascotPackStoreTest).
 */
internal object TestMascotPack {
    const val SIDE = 16

    /** One colour per pose, in [MascotPose] order (0xRRGGBB). */
    val COLOURS = intArrayOf(0x3D5AFE, 0x00C853, 0xFFAB00, 0xFF4081, 0xFF1744, 0xAA00FF, 0x78909C)

    private fun pixels(pose: MascotPose, f: Int): IntArray {
        val body = 0xFF000000.toInt() or COLOURS[pose.ordinal]
        return IntArray(SIDE * SIDE) { i ->
            val x = i % SIDE
            val y = i / SIDE - f % 2
            when {
                x !in 2..13 || y !in 3..14 -> 0
                (x == 5 || x == 10) && y in 6..7 -> 0xFF101010.toInt()
                else -> body
            }
        }
    }

    private val strips = HashMap<MascotPose, MascotStrip>()

    private fun strip(pose: MascotPose): MascotStrip = strips.getOrPut(pose) {
        val frames = List(2) { f -> Bitmap.createBitmap(pixels(pose, f), SIDE, SIDE, Bitmap.Config.ARGB_8888).asImageBitmap() }
        MascotStrip(frames, intArrayOf(166, 166), 6)
    }

    private val source = object : MascotPackSource {
        override val info = resolveMascotPack("bloque", MascotPose.entries.map { "${mascotPackFileBase(it)}.png" }, """{"name": "Bloque"}""")
        override fun cached(pose: MascotPose, box: IntSize) = strip(pose)
        override fun load(pose: MascotPose, box: IntSize) = strip(pose)
    }

    /** The pack as the host provides it. */
    val choice: MascotChoice get() = MascotChoice.Pack(source)
}
