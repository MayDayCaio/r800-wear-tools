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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Text
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO

/**
 * A custom mascot pack drawn by [ChosenMascot] at the watch's geometry, to
 * `launcher/screenshots/mascot-packs/`. The pack is [TestPack]: original coloured blocks written
 * by the test. Asserted: the pose of every mood, nearest-neighbour pixels (only the pack's own
 * colours, no blends), the whole-number scale, the ambient dimming and the fallback to Tic.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w192dp-h192dp-round-watch-xhdpi")
class MascotPackScreenshotTest {
    private val dir = File(System.getProperty("mascot.screenshots.dir") ?: "build/screenshots/mascot").resolveSibling("mascot-packs")
    private val root: File = Files.createTempDirectory("mascots").toFile()
    private val store = MascotPackStore(root, log = {})
    private val box = IntSize(88, 88)

    @After fun tearDown() {
        root.deleteRecursively()
    }

    private fun px(value: Int) = (value / DENSITY).dp

    private fun shot(name: String, choice: MascotChoice, content: @Composable () -> Unit): BufferedImage {
        val file = File(dir, "$name.png")
        captureRoboImage(file.path) {
            CompositionLocalProvider(LocalDensity provides Density(DENSITY, 1f), LocalMascotChoice provides choice) {
                Box(Modifier.size(192.dp).background(OUTSIDE)) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(Color.Black), contentAlignment = Alignment.Center) {
                        LauncherTheme { content() }
                    }
                }
            }
        }
        return ImageIO.read(file)
    }

    /** Decodes every pose ahead, so the picture does not race the background decoding. */
    private fun warmed(info: MascotPackInfo, size: IntSize = box): MascotChoice {
        MascotPose.entries.forEach { store.load(info, it, size) }
        return MascotChoice.Pack(store.source(info))
    }

    private fun rgb(image: BufferedImage, x: Int, y: Int) = image.getRGB(x, y) and 0xFFFFFF

    /** Colours inside the [side]-px square centred on the picture. */
    private fun colours(image: BufferedImage, side: Int): Set<Int> {
        val start = (SIDE - side) / 2
        return (start until start + side).flatMap { y -> (start until start + side).map { x -> rgb(image, x, y) } }.toSet()
    }

    @Composable
    private fun Caption(text: String) = Text(text, style = LauncherType.Label, color = LauncherColors.ChalkDim)

    @Test fun pictures() {
        dir.deleteRecursively()
        dir.mkdirs()
        TestPack.write(File(root, "bloque"))
        File(root, "bloque-fit").let { TestPack.write(it); File(it, MASCOT_PACK_CONFIG).writeText("""{"scale": "fit"}""") }
        TestPack.write(File(root, "sinidle"), poses = listOf(MascotPose.WAVING))
        val packs = store.scan()
        val bloque = warmed(packs.first { it.id == "bloque" })

        // Every mood maps to the file of its pose, exactly like Tic's poses.
        val moods = MascotMood.entries
        shot("moods", bloque) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Caption("pack: bloque")
                listOf(moods.subList(0, 2), moods.subList(2, 5), moods.subList(5, 7)).forEach { row ->
                    Row { row.forEach { mood -> ChosenMascot(mood, pixelPx = 4) } }
                    Spacer(Modifier.height(px(6)))
                }
            }
        }

        for (mood in MascotMood.entries) for (night in listOf(false, true)) {
            val pose = mascotPose(mood, night)
            val image = shot("single-${mood.name.lowercase()}${if (night) "-night" else ""}", bloque) {
                ChosenMascot(mood, night = night, pixelPx = 4)
            }
            // 16 px frames in an 88 px box: a whole scale of 5, so 80 px, centred; frame 0 does not bob.
            assertEquals("$mood night=$night", TestPack.colour(pose), rgb(image, 180, 186))
            // Nearest neighbour: only the pack's colours on black, never a blend.
            // (Asking adds Tic's "!" in the palette's accent.)
            val mark = if (pose == MascotPose.ASKING) setOf(MascotPalette.Default.accent.toArgb() and 0xFFFFFF) else emptySet()
            assertEquals("$mood: colours", setOf(0x000000, TestPack.colour(pose), 0x101010) + mark, colours(image, 88))
            assertTrue("whole scale: the block starts 2 cells x 5 px in", rgb(image, 140 + 2 * 5, 180) != 0 && rgb(image, 140 + 2 * 5 - 1, 180) == 0)
        }

        // "fit" fills the box instead: 88 / 16 = 5.5 px a source pixel.
        val fit = warmed(packs.first { it.id == "bloque-fit" })
        val fitted = shot("scale-fit", fit) { ChosenMascot(MascotMood.IDLE, pixelPx = 4) }
        assertEquals(setOf(0x000000, TestPack.colour(MascotPose.IDLE), 0x101010), colours(fitted, 88))
        assertEquals(0, rgb(fitted, 136 + 10, 180))
        assertEquals(TestPack.colour(MascotPose.IDLE), rgb(fitted, 136 + 12, 180))

        // Ambient: one still first frame at about 40 % luminance.
        val ambient = shot("ambient", bloque) {
            Row(horizontalArrangement = Arrangement.spacedBy(px(8))) {
                ChosenMascot(MascotMood.WORKING, ambient = true, pixelPx = 4)
                ChosenMascot(MascotMood.WAITING, ambient = true, pixelPx = 3)
            }
        }
        val lit = ambient.getRGB(SIDE / 2 - 4 - 44, 185)
        val body = TestPack.colour(MascotPose.TYPING)
        for (shift in listOf(16, 8, 0)) {
            val dim = (lit shr shift) and 0xFF
            val full = (body shr shift) and 0xFF
            assertTrue("ambient channel $dim should be about 40 % of $full", kotlin.math.abs(dim - full * 0.4) <= 3)
        }
        // The picture itself is untouched (no row left out) but fits half the box's side: the
        // 16 px block is drawn at 2x (32 px) in the 88 px box, not 5x, so it lights a quarter as much.
        val litInBox = (88 until 176).flatMap { x -> (136 until 224).filter { y -> rgb(ambient, x, y) != 0 }.map { y -> x to y } }
        val spanX = litInBox.maxOf { it.first } - litInBox.minOf { it.first } + 1
        val spanY = litInBox.maxOf { it.second } - litInBox.minOf { it.second } + 1
        assertTrue("ambient picture is $spanX x $spanY px, over half the 88 px box", spanX <= 44 && spanY <= 44)
        assertEquals("every row of the block is lit", lit and 0xFFFFFF, rgb(ambient, SIDE / 2 - 4 - 44, 186))

        // Asking: Tic's "!" is drawn beside the pack too, in the palette's accent, where he has it.
        val asking = shot("asking-mark", bloque) { ChosenMascot(MascotMood.ASKING, pixelPx = 4) }
        val accent = MascotPalette.Default.accent.toArgb() and 0xFFFFFF
        assertEquals(accent, rgb(asking, 136 + 2, 136 + 2 * 4 + 2))     // cell (0, 2): top of the stroke
        assertEquals(accent, rgb(asking, 136 + 6, 136 + 9 * 4 + 2))     // cell (1, 9): the dot
        assertEquals(0x000000, rgb(asking, 136 + 2, 136 + 8 * 4 + 2))   // cell (0, 8): the gap
        assertEquals(TestPack.colour(MascotPose.ASKING), rgb(asking, 180, 186))

        // A pack without idle: its waving picture, and Tic for every other mood.
        val partial = warmed(packs.first { it.id == "sinidle" })
        val mixed = shot("incomplete-pack", partial) {
            Row {
                ChosenMascot(MascotMood.WAITING, pixelPx = 4)
                ChosenMascot(MascotMood.WORKING, pixelPx = 4)
            }
        }
        assertEquals(TestPack.colour(MascotPose.WAVING), rgb(mixed, 180 - 44, 186))
        val right = (180 until 268).flatMap { x -> (136 until 224).map { y -> rgb(mixed, x, y) } }.toSet() - 0x000000
        assertTrue("Tic is drawn on the right, in his own colours", right.size > 2 && TestPack.colour(MascotPose.TYPING) !in right)

        // Tic itself, untouched, and the pending state at cold start (nothing drawn).
        shot("tic", MascotChoice.Tic) { ChosenMascot(MascotMood.WORKING, pixelPx = 4) }
        val pending = shot("pending", MascotChoice.Pending) { ChosenMascot(MascotMood.WORKING, pixelPx = 4) }
        assertEquals(setOf(0x000000), colours(pending, 88))
    }

    private companion object {
        const val SIDE = 360
        const val DENSITY = 1.875f
        val OUTSIDE = Color(0xFF3A3A3A)
    }
}
