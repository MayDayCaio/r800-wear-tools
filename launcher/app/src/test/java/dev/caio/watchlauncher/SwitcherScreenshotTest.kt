package dev.caio.watchlauncher

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherTheme
import dev.caio.watchlauncher.core.LocalMascotChoice
import dev.caio.watchlauncher.core.MascotChoice
import dev.caio.watchlauncher.core.MascotPose
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.mascotPackFileBase
import dev.caio.watchlauncher.core.resolveMascotPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.Duration

/**
 * Renders the style switcher off-device at the watch's real geometry (360 x 360 px, 300 dpi,
 * round) and writes one PNG per scenario to `launcher/screenshots/switcher/`, plus a contact
 * sheet in `sheets/`. Everything outside the round screen is painted grey. The pictures are for eyes; what is
 * asserted is that nothing is drawn in the last pixels before the round edge.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w192dp-h192dp-round-300dpi")
class SwitcherScreenshotTest {
    private companion object {
        const val SCREEN_PX = 360
        const val CAPTION_PX = 26
        const val COLUMNS = 4
        /** Nothing may be lit this close to the round edge: the bezel lip hides it. */
        const val EDGE_MARGIN_PX = 4
    }

    private val dir = File(System.getProperty("switcher.screenshots.dir") ?: "build/screenshots").apply { mkdirs() }
    private val styles = StyleRegistry.styles
    private val granted = Permissions(calendar = true, activity = true)

    /** A style the registry does not have, with a name too long for one line at full size. */
    private val longName = object : HomeStyle {
        override val key = "long"
        override val nameRes = R.string.launch_failed // "No se pudo abrir %1$s": long on purpose
        @Composable override fun Content(state: LauncherState, actions: LauncherActions, modifier: Modifier) = Unit
    }

    private fun shot(
        name: String,
        currentKey: String,
        focus: String? = null,
        permissions: Permissions = granted,
        frozenPosition: Float? = null,
        fontScale: Float = 1f,
        list: List<HomeStyle> = styles,
        mascot: SwitcherEntry.Mascot? = null,
        mascotChoice: MascotChoice = MascotChoice.Tic,
    ) {
        RuntimeEnvironment.setFontScale(fontScale)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        // The switcher opens on the style in use, so "focus" is reached by pretending it is in use
        // and freezing the page there while the real current style keeps its amber dot.
        val entries = switcherEntries(list, currentKey, permissions, mascot)
        val at = frozenPosition ?: when (focus) {
            null -> null
            "permissions" -> (entries.size - 1).toFloat()
            "mascot" -> entries.indexOfFirst { it is SwitcherEntry.Mascot }.toFloat()
            else -> list.indexOfFirst { it.key == focus }.toFloat()
        }
        val view = ComposeView(activity).apply {
            setContent {
                LauncherTheme {
                    CompositionLocalProvider(LocalMascotChoice provides mascotChoice) {
                        StyleSwitcher(list, currentKey, permissions, onPick = {}, onRequestPermissions = {}, frozenPosition = at, mascot = mascot)
                    }
                }
            }
        }
        activity.setContentView(view)
        fun layoutSquare() {
            val exact = View.MeasureSpec.makeMeasureSpec(SCREEN_PX, View.MeasureSpec.EXACTLY)
            view.measure(exact, exact)
            view.layout(0, 0, SCREEN_PX, SCREEN_PX)
        }
        repeat(3) {
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(32))
            layoutSquare()
        }
        val raw = Bitmap.createBitmap(SCREEN_PX, SCREEN_PX, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(raw))
        assertEdgeIsDark(name, raw)
        save(roundMasked(raw), File(dir, "$name.png"))
        controller.pause().stop().destroy()
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun assertEdgeIsDark(name: String, bitmap: Bitmap) {
        val r = SCREEN_PX / 2.0
        var lit = 0
        for (y in 0 until SCREEN_PX) for (x in 0 until SCREEN_PX) {
            val d2 = (x + 0.5 - r) * (x + 0.5 - r) + (y + 0.5 - r) * (y + 0.5 - r)
            if (d2 > r * r || d2 < (r - EDGE_MARGIN_PX) * (r - EDGE_MARGIN_PX)) continue
            val c = bitmap.getPixel(x, y)
            if (maxOf((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF) > 24) lit++
        }
        assertEquals("$name draws in the last $EDGE_MARGIN_PX px before the round edge", 0, lit)
    }

    private fun save(bitmap: Bitmap, file: File) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun roundMasked(source: Bitmap): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val corners = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), Path.Direction.CW)
            addCircle(out.width / 2f, out.height / 2f, out.width / 2f, Path.Direction.CW)
        }
        Canvas(out).drawPath(corners, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A3A3A.toInt() })
        return out
    }

    private fun sheet() {
        val files = dir.listFiles { f -> f.extension == "png" }.orEmpty().sortedBy { it.name }
        assertTrue(files.isNotEmpty())
        val cell = SCREEN_PX + CAPTION_PX
        val rows = (files.size + COLUMNS - 1) / COLUMNS
        val sheet = Bitmap.createBitmap(COLUMNS * SCREEN_PX, rows * cell, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xFF3A3A3A.toInt())
        val caption = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 18f }
        files.forEachIndexed { i, file ->
            val x = i % COLUMNS * SCREEN_PX
            val y = i / COLUMNS * cell
            canvas.drawBitmap(BitmapFactory.decodeFile(file.path), null, Rect(x, y + CAPTION_PX, x + SCREEN_PX, y + cell), null)
            canvas.drawText(file.nameWithoutExtension, x + 8f, y + 19f, caption)
        }
        save(sheet, File(dir, "sheets/switcher.png"))
    }

    /** One test on purpose: Compose binds its frame clock to the first Robolectric environment it sees. */
    @Test fun screenshots() {
        dir.listFiles { f -> f.extension == "png" }?.forEach { it.delete() }
        // Each style as the one in use: the page the switcher opens on.
        styles.forEachIndexed { i, style -> shot("${i + 1}-${style.key}-in-use", currentKey = style.key) }
        // Browsing away from the style in use.
        shot("browse-first", currentKey = "dial", focus = "tarjetas")
        shot("browse-middle", currentKey = "tarjetas", focus = "dial")
        shot("browse-last", currentKey = "tarjetas", focus = "companero")
        shot("browse-last-with-permissions-below", currentKey = "tarjetas", focus = "companero", permissions = Permissions())
        shot("permissions-page", currentKey = "tarjetas", focus = "permissions", permissions = Permissions(calendar = true, activity = false))
        // A bezel click part-way: leaving a page, the midpoint, arriving.
        shot("turn-a-leaving", currentKey = "tarjetas", frozenPosition = 1.25f)
        shot("turn-b-midpoint", currentKey = "tarjetas", frozenPosition = 1.5f)
        shot("turn-c-arriving", currentKey = "tarjetas", frozenPosition = 1.75f)
        // System font scale, and a name too long for one line at full size.
        shot("font-1_3-in-use", currentKey = "atlas", fontScale = 1.3f)
        shot("font-1_3-browse", currentKey = "tarjetas", focus = "constelacion", fontScale = 1.3f, permissions = Permissions())
        shot("font-0_85", currentKey = "terminal", fontScale = 0.85f)
        shot("long-name", currentKey = "tarjetas", focus = "long", list = styles + longName)
        shot("one-style", currentKey = "dial", list = styles.filter { it.key == "dial" })
        // The mascot page: Tic with and without packs on the watch, a custom pack (an original test
        // pack of coloured blocks), a pack without its idle picture, and the page seen from the last style.
        val bloque = resolveMascotPack("bloque", MascotPose.entries.map { "${mascotPackFileBase(it)}.png" }, "{\"name\": \"Bloque\"}")
        val medio = resolveMascotPack("medio", listOf("waving.png"), null)
        shot("mascot-tic", currentKey = "dial", focus = "mascot", mascot = SwitcherEntry.Mascot(null, canChange = true))
        shot("mascot-tic-no-packs", currentKey = "dial", focus = "mascot", mascot = SwitcherEntry.Mascot(null, canChange = false))
        shot("mascot-pack", currentKey = "dial", focus = "mascot", mascot = SwitcherEntry.Mascot(bloque, canChange = true), mascotChoice = TestMascotPack.choice)
        // Without an idle picture the still on this page is Tic, as in the styles.
        shot("mascot-pack-incomplete", currentKey = "dial", focus = "mascot", mascot = SwitcherEntry.Mascot(medio, canChange = true))
        shot("mascot-below-last-style", currentKey = "companero", mascot = SwitcherEntry.Mascot(bloque, canChange = true), mascotChoice = TestMascotPack.choice)
        shot("mascot-font-1_3", currentKey = "dial", focus = "mascot", fontScale = 1.3f, mascot = SwitcherEntry.Mascot(medio, canChange = true), permissions = Permissions())
        sheet()
    }
}
