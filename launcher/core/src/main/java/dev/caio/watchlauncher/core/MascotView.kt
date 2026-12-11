package dev.caio.watchlauncher.core

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/** The colours of the mascot. A style gives [body] and [accent]; the rest follows. */
@Immutable
data class MascotPalette(
    /** Head and body. */
    val body: Color = LauncherColors.Chalk,
    /** The lamp, the chest light, what it holds. */
    val accent: Color = LauncherColors.Amber,
    /** Arms, ears, feet: [body] darkened unless given. */
    val shade: Color = lerp(body, Color.Black, 0.45f),
    /** The eyes. */
    val eye: Color = accent,
    /** Small bright things: a flash of the lamp, a pressed key. */
    val light: Color = lerp(accent, Color.White, 0.75f),
    /** The visor; near black so the eyes glow on it. */
    val ink: Color = Color(0xFF16150F),
    /** Ambient contour: dim on purpose. */
    val ambient: Color = Color(0xFF7A7770),
    /** Ambient eyes: the eye colour, dimmed. */
    val ambientEye: Color = lerp(eye, Color.Black, 0.25f),
) {
    /** Ambient drawings use only [ambient] and [ambientEye]. */
    fun ambientColorOf(cell: Char): Color = when (cell) {
        MascotCell.EMPTY -> Color.Transparent
        MascotCell.EYE -> ambientEye
        else -> ambient
    }

    fun colorOf(cell: Char): Color = when (cell) {
        MascotCell.BODY -> body
        MascotCell.SHADE -> shade
        MascotCell.ACCENT -> accent
        MascotCell.EYE -> eye
        MascotCell.LIGHT -> light
        MascotCell.INK -> ink
        MascotCell.OUTLINE -> ambient
        else -> Color.Transparent
    }

    companion object {
        val Default = MascotPalette()
    }
}

/**
 * A counter that grows [fps] times a second while [running] and the activity is resumed, and
 * stands still otherwise (screen off, another app on top, ambient). Pass `running = !state.ambient`.
 * Read `.value` as late as you can: whoever reads it is redrawn on every step.
 */
@Composable
fun rememberMascotFrame(fps: Int = MASCOT_FPS, running: Boolean = true): State<Int> {
    val frame = remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, running, fps) {
        if (!running) return@LaunchedEffect
        val step = 1000L / fps.coerceIn(1, 12)
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(step)
                frame.intValue++
            }
        }
    }
    return frame
}

/**
 * The mascot, alive: it keeps its own clock, so only this node is redrawn on each step.
 * In [ambient] it is one still contour. Its size is [MASCOT_GRID] x [pixelPx] real pixels.
 */
@Composable
fun Mascot(
    mood: MascotMood,
    modifier: Modifier = Modifier,
    palette: MascotPalette = MascotPalette.Default,
    pixelPx: Int = 4,
    night: Boolean = false,
    ambient: Boolean = false,
) {
    val frame = rememberMascotFrame(running = !ambient)
    Mascot(mascotPose(mood, night), { frame.value }, modifier, palette, pixelPx, ambient)
}

/** The mascot at a frame you choose: for tests, screenshots and styles that own the clock. */
@Composable
fun Mascot(
    mood: MascotMood,
    frame: Int,
    modifier: Modifier = Modifier,
    palette: MascotPalette = MascotPalette.Default,
    pixelPx: Int = 4,
    night: Boolean = false,
    ambient: Boolean = false,
) = Mascot(mascotPose(mood, night), { frame }, modifier, palette, pixelPx, ambient)

/** A pose drawn directly. [frame] is read while drawing, so a moving frame costs no recomposition. */
@Composable
fun Mascot(
    pose: MascotPose,
    frame: () -> Int,
    modifier: Modifier = Modifier,
    palette: MascotPalette = MascotPalette.Default,
    pixelPx: Int = 4,
    ambient: Boolean = false,
) {
    val cell = pixelPx.coerceAtLeast(1)
    val side = with(LocalDensity.current) { (MASCOT_GRID * cell).toDp() }
    Canvas(modifier.size(side).clearAndSetSemantics { }) {
        val drawing = if (ambient) mascotAmbient(pose) else mascotFrame(pose, frame())
        // Whole pixels, whatever the node measured: a pixel grid must not be resampled.
        val left = ((size.width - MASCOT_GRID * cell) / 2f).toInt().toFloat()
        val top = ((size.height - MASCOT_GRID * cell) / 2f).toInt().toFloat()
        for (y in 0 until MASCOT_GRID) {
            val row = drawing.rows[y]
            var x = 0
            while (x < MASCOT_GRID) {
                val c = row[x]
                var end = x + 1
                while (end < MASCOT_GRID && row[end] == c) end++
                if (c != MascotCell.EMPTY) {
                    drawRect(
                        color = if (ambient) palette.ambientColorOf(c) else palette.colorOf(c),
                        topLeft = Offset(left + x * cell, top + y * cell),
                        size = Size(((end - x) * cell).toFloat(), cell.toFloat()),
                    )
                }
                x = end
            }
        }
    }
}
