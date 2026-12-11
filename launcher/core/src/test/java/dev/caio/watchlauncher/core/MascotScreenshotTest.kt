package dev.caio.watchlauncher.core

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Text
import com.github.takahirom.roborazzi.captureRoboImage
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws the mascot to launcher/screenshots/mascot/ as the watch would: 360 x 360 px at 300 dpi,
 * round, on black (grey outside the round screen). One picture per pose (frames at 4 px and
 * 3 px a cell, and its ambient contour), one with every mood together, one in other palettes,
 * and under `sheets/` the whole animation of each pose frame by frame.
 *
 * The pictures are for eyes. Asserted: their size, that the ambient contours stay dim and
 * sparse, and that a composed mascot is exactly the pixels of its grid.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w192dp-h192dp-round-watch-xhdpi")
class MascotScreenshotTest {
    private val dir = File(System.getProperty("mascot.screenshots.dir") ?: "build/screenshots/mascot")

    private fun px(value: Int) = (value / DENSITY).dp

    private fun shot(name: String, content: @Composable () -> Unit): BufferedImage {
        val file = File(dir, "$name.png")
        captureRoboImage(file.path) {
            CompositionLocalProvider(LocalDensity provides Density(DENSITY, 1f)) {
                Box(Modifier.size(192.dp).background(OUTSIDE)) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(Color.Black), contentAlignment = Alignment.Center) {
                        LauncherTheme { content() }
                    }
                }
            }
        }
        val image = ImageIO.read(file)
        assertEquals("$name: width", SIDE, image.width)
        assertEquals("$name: height", SIDE, image.height)
        return image
    }

    private fun level(image: BufferedImage, x: Int, y: Int): Int {
        val rgb = image.getRGB(x, y)
        return maxOf((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)
    }

    @Composable
    private fun Caption(text: String) =
        Text(text, style = LauncherType.Label, color = LauncherColors.ChalkDim)

    @Test fun sheets() {
        dir.deleteRecursively()
        dir.mkdirs()

        // One picture per pose: three moments large, four small, and the ambient contour.
        MascotPose.entries.forEach { pose ->
            val period = mascotPeriod(pose)
            val moments = TELLING.getValue(pose)
            shot("pose-${pose.name.lowercase()}") {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Caption(pose.name.lowercase())
                    Spacer(Modifier.height(px(6)))
                    Row { moments.take(3).forEach { f -> Mascot(pose, { f }, pixelPx = 4) } }
                    Spacer(Modifier.height(px(8)))
                    Row { List(4) { it * period / 4 + 1 }.forEach { f -> Mascot(pose, { f }, pixelPx = 3) } }
                    Spacer(Modifier.height(px(8)))
                    Row(horizontalArrangement = Arrangement.spacedBy(px(12))) {
                        Mascot(pose, { 0 }, pixelPx = 3, ambient = true)
                        Mascot(pose, { 0 }, pixelPx = 2)
                    }
                }
            }
        }

        // Every mood side by side, as a style would call it.
        val moods = MascotMood.entries
        shot("moods") {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                listOf(moods.subList(0, 2), moods.subList(2, 5), moods.subList(5, 7)).forEach { row ->
                    Row { row.forEach { mood -> Mascot(mood, frame = TELLING.getValue(mascotPose(mood))[0], pixelPx = 4) } }
                    Spacer(Modifier.height(px(10)))
                }
            }
        }
        shot("moods-night") {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                listOf(moods.subList(0, 2), moods.subList(2, 5), moods.subList(5, 7)).forEach { row ->
                    Row { row.forEach { mood -> Mascot(mood, frame = TELLING.getValue(mascotPose(mood, true))[0], pixelPx = 4, night = true) } }
                    Spacer(Modifier.height(px(10)))
                }
            }
        }

        // The same character tinted by a style.
        val palettes = listOf(
            MascotPalette.Default,
            MascotPalette(body = LauncherColors.Teal, accent = LauncherColors.Chalk),
            MascotPalette(body = Color(0xFF6FD08C), accent = Color(0xFFEAFBEF)),
            MascotPalette(body = LauncherColors.Amber, accent = LauncherColors.Chalk),
            MascotPalette(body = Color(0xFFB9A7FF), accent = LauncherColors.Teal),
            MascotPalette(body = Color(0xFF7FB6E8), accent = LauncherColors.Vermilion),
        )
        shot("palettes") {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                palettes.chunked(3).forEachIndexed { i, row ->
                    Row { row.forEachIndexed { j, p -> Mascot(MascotPose.entries[1 + i * 3 + j], { TELLING.getValue(MascotPose.entries[1 + i * 3 + j])[0] }, palette = p, pixelPx = 4) } }
                    Spacer(Modifier.height(px(12)))
                }
            }
        }

        // Ambient: every pose as its still contour. Dim, sparse, and the same whatever the frame.
        val ambient = shot("ambient") {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                listOf(MascotPose.entries.subList(0, 2), MascotPose.entries.subList(2, 5), MascotPose.entries.subList(5, 7)).forEach { row ->
                    Row { row.forEach { pose -> Mascot(pose, { 7 }, pixelPx = 4, ambient = true) } }
                    Spacer(Modifier.height(px(10)))
                }
            }
        }
        var lit = 0
        var brightest = 0
        var all = 0
        val c = (SIDE - 1) / 2f
        for (y in 0 until SIDE) for (x in 0 until SIDE) if (hypot(x - c, y - c) < SIDE / 2f - 1f) {
            all++
            val l = level(ambient, x, y)
            if (l > 24) lit++
            brightest = maxOf(brightest, l)
        }
        // Seven mascots light this much together; one alone is a seventh of it.
        println("AMBIENT mascots: ${"%.2f".format(lit * 100.0 / all)} % lit for seven, brightest level $brightest")
        assertTrue("seven ambient mascots light ${lit * 100.0 / all} %", lit * 100.0 / all < 7 * AMBIENT_MAX_LIT_EACH)
        assertTrue("ambient is as bright as $brightest", brightest <= AMBIENT_MAX_LEVEL)

        // A composed mascot is its grid, pixel for pixel: no blur, no resampling.
        val one = shot("single-idle") { Mascot(MascotMood.IDLE, frame = 0, pixelPx = 4) }
        val grid = mascotFrame(MascotPose.IDLE, 0)
        val origin = (SIDE - MASCOT_GRID * 4) / 2
        for (gy in 0 until MASCOT_GRID) for (gx in 0 until MASCOT_GRID) {
            val expected = MascotPalette.Default.colorOf(grid[gx, gy])
            for (dy in 0 until 4) for (dx in 0 until 4) {
                val rgb = one.getRGB(origin + gx * 4 + dx, origin + gy * 4 + dy)
                val want = if (grid[gx, gy] == MascotCell.EMPTY) 0 else
                    ((expected.red * 255 + 0.5f).toInt() shl 16) or ((expected.green * 255 + 0.5f).toInt() shl 8) or (expected.blue * 255 + 0.5f).toInt()
                assertEquals("cell $gx,$gy pixel $dx,$dy", want, rgb and 0xFFFFFF)
            }
        }

        filmStrips()
        contactSheets()
    }

    /** Every round picture in one image, full size and at half size (about what the wrist sees): `sheets/contact*.png`. */
    private fun contactSheets() {
        val files = dir.listFiles { f -> f.extension == "png" }!!.sortedBy { it.name }
        val columns = 4
        val rows = (files.size + columns - 1) / columns
        val full = BufferedImage(columns * SIDE, rows * SIDE, BufferedImage.TYPE_INT_RGB)
        val g = full.createGraphics()
        files.forEachIndexed { i, f -> g.drawImage(ImageIO.read(f), i % columns * SIDE, i / columns * SIDE, null) }
        g.dispose()
        ImageIO.write(full, "png", File(dir, "sheets/contact.png"))
        val half = BufferedImage(full.width / 2, full.height / 2, BufferedImage.TYPE_INT_RGB)
        val h = half.createGraphics()
        h.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        h.drawImage(full, 0, 0, half.width, half.height, null)
        h.dispose()
        ImageIO.write(half, "png", File(dir, "sheets/contact-half.png"))
    }

    /** Every frame of every pose in reading order, straight from the grids: `sheets/film-<pose>.png`. */
    private fun filmStrips() {
        val sheets = File(dir, "sheets").apply { mkdirs() }
        val cell = 4
        val tile = MASCOT_GRID * cell + 8
        val palette = MascotPalette.Default
        MascotPose.entries.forEach { pose ->
            val period = mascotPeriod(pose)
            val columns = 12
            val rows = (period + columns - 1) / columns
            val image = BufferedImage(columns * tile, rows * tile, BufferedImage.TYPE_INT_RGB)
            repeat(period) { f ->
                val frame = mascotFrame(pose, f)
                val ox = f % columns * tile + 4
                val oy = f / columns * tile + 4
                for (y in 0 until MASCOT_GRID) for (x in 0 until MASCOT_GRID) {
                    val color = palette.colorOf(frame[x, y])
                    if (frame[x, y] == MascotCell.EMPTY) continue
                    val rgb = ((color.red * 255).toInt() shl 16) or ((color.green * 255).toInt() shl 8) or (color.blue * 255).toInt()
                    for (dy in 0 until cell) for (dx in 0 until cell) image.setRGB(ox + x * cell + dx, oy + y * cell + dy, rgb)
                }
            }
            ImageIO.write(image, "png", File(sheets, "film-${pose.name.lowercase()}.png"))
        }
    }

    private companion object {
        const val SIDE = 360
        const val DENSITY = 1.875f
        val OUTSIDE = Color(0xFF3A3A3A)

        /** One ambient mascot at 4 px a cell may light this share of the round screen, in percent. */
        const val AMBIENT_MAX_LIT_EACH = 1.4

        /** No ambient pixel brighter than this channel level. */
        const val AMBIENT_MAX_LEVEL = 0xC8

        /** Three frames of each pose that show what it does. */
        val TELLING = mapOf(
            MascotPose.SLEEPING to listOf(12, 20, 28),
            MascotPose.IDLE to listOf(0, 60, 86),
            MascotPose.TYPING to listOf(0, 1, 40),
            MascotPose.WAVING to listOf(0, 3, 10),
            MascotPose.ASKING to listOf(0, 1, 2),
            MascotPose.CELEBRATING to listOf(2, 0, 4),
            MascotPose.UNPLUGGED to listOf(0, 20, 10),
        )
    }
}
