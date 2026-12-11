package dev.caio.claudewatch

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws every screen and state to PNG files at the watch's real size (360 x 360 px, 300 dpi,
 * round), so the look can be reviewed without a device: `./gradlew testDebugUnitTest`, then open
 * `claudewatch/screenshots/`. The README says what the files are.
 *
 * Nothing is asserted about pixels: the test only fails when a screen cannot be drawn or a file
 * does not come out at 360 x 360. All scenarios run in one test method on purpose: Compose binds
 * its frame clock to the first Robolectric environment.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w192dp-h192dp-small-notlong-round-300dpi")
class ScreenshotTest {

    private val dir = File(System.getProperty("claudewatch.screenshots.dir") ?: "build/screenshots").apply { mkdirs() }
    private val shots = mutableListOf<File>()

    // --- data -------------------------------------------------------------------------------

    private val now = 1_797_000_000L

    private fun pending(tool: String = "Bash", summary: String = "touch desde-el-reloj.txt", left: Long = 38, complete: Boolean = true) =
        Pending("p1", tool, summary, createdAt = now + left - 60, expiresAt = now + left, complete = complete)

    private fun session(
        id: String,
        status: Status,
        title: String = "Run this exact shell command and nothing else",
        project: String = "e2e-watch",
        activity: String? = null,
        message: String = "",
        ago: Long = 0,
        pending: Pending? = null,
    ) = Session(id, title, project, status, activity, message, now - ago, pending)

    private val done = "Hecho. He creado `desde-el-reloj.txt` en la carpeta del proyecto.\n\n" +
        "Si quieres, también puedo:\n- añadirlo al `.gitignore`\n- borrarlo cuando acabes la prueba"

    private val asking = session("ask", Status.WAITING, pending = pending())
    private val waiting = session("wait", Status.WAITING, title = "Arregla el test de login", project = "web", message = "¿Uso la rama main o creo una nueva?")
    private val working = session("work", Status.WORKING, title = "Migra la base de datos a la versión nueva del esquema", project = "backend-facturacion-2026", activity = "Bash")
    private val idle = session("idle", Status.IDLE, title = "Arregla el test de login", project = "web", message = done, ago = 5 * 60)
    private val ended = session("end", Status.ENDED, message = done, ago = 3 * 3600)
    private val unknown = session("unk", Status.UNKNOWN, title = "Revisa el PR 42", project = "reloj")

    private fun ui(vararg sessions: Session, link: Link = Link.ONLINE) =
        BridgeUi(link, BridgeState(1, now, sessions.toList()), 0L)

    // --- harness ----------------------------------------------------------------------------

    private fun shot(name: String, content: @Composable () -> Unit) {
        val file = File(dir, "$name.png")
        captureRoboImage(file.path) {
            // Square and black like a screenshot from the watch, with the screen's circle cut out of it.
            Box(Modifier.fillMaxSize().background(Ink.Black)) {
                Box(Modifier.fillMaxSize().clip(CircleShape).background(Ink.Black)) { content() }
            }
        }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }
        assertEquals("$name width", 360, size.outWidth)
        assertEquals("$name height", 360, size.outHeight)
        shots += file
    }

    private fun list(name: String, ui: BridgeUi, index: Int = 0) = shot(name) {
        SessionsScreen(ui, now, active = true, onOpen = {}, onSettings = {}, onRetry = {}, startIndex = index)
    }

    private fun detail(name: String, session: Session, offline: Boolean = false, scroll: Dp = 0.dp) = shot(name) {
        DetailScreen(session, now, offline, active = true, onAnswer = {}, onWrite = {}, startScroll = scroll)
    }

    private fun permission(name: String, session: Session) = shot(name) {
        PermissionScreen(session, session.pending!!.id, now, active = true, onDone = {}, armDelayMs = 0)
    }

    /**
     * Contact sheets of six, three across. On them the corners outside the round screen are grey,
     * so anything that reaches the rim shows cut against it.
     */
    private fun sheets() {
        val outside = Paint().apply { color = 0xFF3A3A3A.toInt() }
        val inside = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
        val mask = Paint(Paint.ANTI_ALIAS_FLAG)
        File(dir, "sheets").apply { mkdirs() }.also { sheetDir ->
            sheetDir.listFiles()?.forEach { it.delete() }
            shots.chunked(6).forEachIndexed { number, group ->
                val sheet = Bitmap.createBitmap(3 * 364 + 4, 2 * 364 + 4, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(sheet)
                canvas.drawRect(0f, 0f, sheet.width.toFloat(), sheet.height.toFloat(), outside)
                group.forEachIndexed { i, file ->
                    val x = 4f + (i % 3) * 364
                    val y = 4f + (i / 3) * 364
                    val source = BitmapFactory.decodeFile(file.path)
                    val round = Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888)
                    Canvas(round).apply {
                        drawCircle(180f, 180f, 180f, inside)
                        mask.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
                        drawBitmap(source, 0f, 0f, mask)
                    }
                    canvas.drawBitmap(round, x, y, null)
                }
                FileOutputStream(File(sheetDir, "sheet-${number + 1}.png")).use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    // --- scenarios --------------------------------------------------------------------------

    @Test
    fun screens() {
        // Sheet 1: the list.
        list("list-1-asking", ui(asking))
        list("list-2-three", ui(working, idle, asking))
        list("list-3-three-second", ui(working, idle, asking), index = 1)
        list("list-4-three-last", ui(working, idle, asking), index = 2)
        list("list-5-settings", ui(working, idle, asking), index = 3)
        list("list-6-ended-offline", ui(ended, link = Link.UNREACHABLE))

        // Sheet 2: the session, every state.
        detail("session-1-asking", asking)
        detail("session-2-waiting", waiting)
        detail("session-3-working", working)
        detail("session-4-idle", idle)
        detail("session-5-ended", ended)
        detail("session-6-unknown", unknown)

        // Sheet 3: the session scrolled, and edge cases.
        detail("session-7-asking-scrolled", asking, scroll = 70.dp)
        detail("session-8-idle-scrolled", idle, scroll = 96.dp)
        detail("session-9-idle-end", idle, scroll = 2000.dp)
        detail("session-10-offline", idle, offline = true)
        detail("session-11-short-title", session("s", Status.WORKING, title = "Tests", project = "", activity = null))
        detail("session-12-long-word", session("l", Status.IDLE, title = "Supercalifragilisticoespialidoso-y-mas.kt", project = "un-proyecto-de-nombre-interminable", message = "Vale.", ago = 26 * 3600))

        // Sheet 4: permission requests and their outcomes.
        permission("permission-1-bash", asking)
        permission("permission-2-deny-only", asking.copy(pending = pending("WebFetch", "WebFetch", complete = false)))
        permission("permission-3-long", asking.copy(pending = pending(summary = "git commit -am \"arregla el test de login\" && git push origin main --force-with-lease", left = 7)))
        shot("permission-4-allowed") { Notice(Texts.ALLOWED, hint = "touch desde-el-reloj.txt", lit = true, hintLines = 2, code = true) }
        shot("permission-5-expired") { Notice(Texts.EXPIRED, hint = "touch desde-el-reloj.txt", lit = false, hintLines = 2, code = true) }
        list("list-7-waiting", ui(waiting, ended))

        // Sheet 5: writing to a session.
        shot("message-1-choices") { MessageScreen(active = true, onText = {}, onKeyboard = {}) }
        shot("message-2-replies") { MessageScreen(active = true, onText = {}, onKeyboard = {}, startIndex = 2) }
        shot("message-3-confirm") { ConfirmScreen(idle, idle.id, "Continúa", active = true, onSent = {}) }
        shot("message-4-confirm-long") {
            ConfirmScreen(idle, idle.id, "Usa la rama main y cuando acabes ejecuta los tests de integración otra vez", active = true, onSent = {})
        }
        shot("message-5-sent") { Notice(Texts.SENT, hint = displayTitle(idle)) }
        shot("message-6-keyboard") { KeyboardScreen(onText = {}) }

        // Sheet 6: nothing to list, and settings.
        list("empty-1-no-sessions", BridgeUi(Link.ONLINE, BridgeState(1, now, emptyList()), 0L))
        list("empty-2-connecting", BridgeUi(Link.CONNECTING, null, 0L))
        list("empty-3-not-configured", BridgeUi(Link.NOT_CONFIGURED, null, 0L))
        list("empty-4-unreachable", BridgeUi(Link.UNREACHABLE, null, 0L))
        shot("settings-1") { SettingsScreen(Link.ONLINE, active = true, onReconnect = {}) }
        shot("settings-2-end") { SettingsScreen(Link.UNREACHABLE, active = true, onReconnect = {}, startScroll = 2000.dp) }

        sheets()
    }
}
