package dev.caio.watchlauncher.core

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Which mascot the owner chose in the switcher. The host provides it through [LocalMascotChoice]. */
sealed interface MascotChoice {
    /** The built-in robot. */
    data object Tic : MascotChoice

    /** A pack is saved but the folder is still being read (cold start): nothing is drawn yet, so Tic does not flash. */
    data object Pending : MascotChoice

    /** A custom pack found on the watch. */
    class Pack(val source: MascotPackSource) : MascotChoice
}

/** The chosen mascot. Default Tic: styles rendered without the host (tests, previews) show Tic. */
val LocalMascotChoice = staticCompositionLocalOf<MascotChoice> { MascotChoice.Tic }

/** Ambient: a pack's picture at about 40 % of its luminance. */
private const val AMBIENT_LUMINANCE = 0.4f

/**
 * Ambient: a pack's picture fits half the box's side, so it lights at most a quarter of what it
 * lights awake and the always-on screen stays within the styles' budget (under 8 % lit). The
 * art itself is untouched: same pixels, a smaller whole scale.
 */
private const val AMBIENT_BOX_FRACTION = 0.5f

private val AmbientDim = ColorFilter.colorMatrix(
    ColorMatrix().apply { setToScale(AMBIENT_LUMINANCE, AMBIENT_LUMINANCE, AMBIENT_LUMINANCE, 1f) },
)

/** Tic's exclamation mark in his asking pose, in grid cells (x, y, width, height): drawn beside a pack too. */
private val ASK_MARK = arrayOf(intArrayOf(0, 2, 2, 6), intArrayOf(0, 9, 2, 2))

/** The chosen mascot for [mood], with its own clock: the custom-pack counterpart of `Mascot(mood, ...)`. */
@Composable
fun ChosenMascot(
    mood: MascotMood,
    modifier: Modifier = Modifier,
    palette: MascotPalette = MascotPalette.Default,
    pixelPx: Int = 4,
    night: Boolean = false,
    ambient: Boolean = false,
) {
    val frame = rememberMascotFrame(running = !ambient && LocalMascotChoice.current is MascotChoice.Tic)
    ChosenMascot(mascotPose(mood, night), { frame.value }, modifier, palette, pixelPx, ambient)
}

/**
 * The mascot the owner chose, in the box Tic would take: `MASCOT_GRID * pixelPx` px square, or
 * [size]. Tic is drawn as `Mascot(pose, frame, ...)`, or by [tic] when the style draws him its own
 * way in this spot; [frame] only applies to him. A pack's picture is centred in the box, nearest
 * neighbour, at a whole scale when it fits (pack.json "scale"), animated at the pack's pace only
 * while [animate] and not [ambient] and the activity is resumed. In [ambient] it is its first
 * frame, dimmed to about 40 %, at half the box's side. A pose the pack cannot show (no file, a
 * broken one) is Tic.
 *
 * Asking must look urgent whoever is drawn: with a pack, Tic's exclamation mark is drawn over the
 * box's left edge, where he has it, in [palette]'s accent (dimmed in ambient). [askMark] = false
 * leaves it out where the style already shows its own mark beside the mascot.
 */
@Composable
fun ChosenMascot(
    pose: MascotPose,
    frame: () -> Int,
    modifier: Modifier = Modifier,
    palette: MascotPalette = MascotPalette.Default,
    pixelPx: Int = 4,
    ambient: Boolean = false,
    animate: Boolean = !ambient,
    size: DpSize? = null,
    askMark: Boolean = true,
    tic: (@Composable BoxScope.() -> Unit)? = null,
) {
    val cell = pixelPx.coerceAtLeast(1)
    val density = LocalDensity.current
    val box = size ?: with(density) { (MASCOT_GRID * cell).toDp().let { DpSize(it, it) } }
    val drawTic: @Composable BoxScope.() -> Unit = tic ?: { Mascot(pose, frame, Modifier, palette, cell, ambient) }
    val source = when (val choice = LocalMascotChoice.current) {
        MascotChoice.Tic -> null
        MascotChoice.Pending -> {
            Box(modifier.size(box))
            return
        }
        is MascotChoice.Pack -> choice.source.takeIf { pose in it.info.files }
    }
    if (source == null) {
        // Exactly what the styles drew before custom packs existed.
        if (tic == null && size == null) Mascot(pose, frame, modifier, palette, cell, ambient)
        else Box(modifier.size(box), contentAlignment = Alignment.Center) { drawTic() }
        return
    }
    val px = with(density) { IntSize(box.width.roundToPx(), box.height.roundToPx()) }
    // Keyed state (not produceState, whose state outlives its keys): a new pose starts from its own cache entry.
    val loadState: MutableState<StripLoad> = remember(source, pose, px) {
        mutableStateOf<StripLoad>(source.cached(pose, px)?.let { StripLoad.Ready(it) } ?: StripLoad.Loading)
    }
    LaunchedEffect(loadState) {
        if (loadState.value is StripLoad.Ready) return@LaunchedEffect
        // Decoding is disk and CPU work: never on the main thread.
        loadState.value = withContext(Dispatchers.IO) { source.load(pose, px) }?.let { StripLoad.Ready(it) } ?: StripLoad.Failed
    }
    val load by loadState
    Box(modifier.size(box), contentAlignment = Alignment.Center) {
        when (val state = load) {
            StripLoad.Loading -> Unit
            StripLoad.Failed -> drawTic()
            is StripLoad.Ready -> {
                PackFrames(state.strip, source.info.scale, ambient, animate)
                if (askMark && pose == MascotPose.ASKING) AskMark(palette, ambient)
            }
        }
    }
}

private sealed interface StripLoad {
    data object Loading : StripLoad
    data object Failed : StripLoad
    class Ready(val strip: MascotStrip) : StripLoad
}

@Composable
private fun AskMark(palette: MascotPalette, ambient: Boolean) {
    val colour = if (ambient) lerp(palette.accent, Color.Black, 1f - AMBIENT_LUMINANCE) else palette.accent
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        // Whole pixels per cell, as Tic is drawn.
        val cell = (size.minDimension / MASCOT_GRID).toInt().coerceAtLeast(1).toFloat()
        for ((x, y, w, h) in ASK_MARK) drawRect(colour, Offset(x * cell, y * cell), Size(w * cell, h * cell))
    }
}

@Composable
private fun PackFrames(strip: MascotStrip, scale: MascotPackScale, ambient: Boolean, animate: Boolean) {
    val moving = animate && !ambient && strip.frames.size > 1
    val clock = rememberMascotFrame(strip.tickFps, running = moving)
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        // Read the clock while drawing: a new frame redraws this node only.
        val index = if (moving) strip.frameAtTick(clock.value).coerceIn(0, strip.frames.lastIndex) else 0
        val image = strip.frames[index]
        val room = if (ambient) size * AMBIENT_BOX_FRACTION else size
        val target = mascotPackDrawSize(image.width, image.height, room.width.toInt(), room.height.toInt(), scale)
        // Whole pixels, so the nearest-neighbour grid stays crisp.
        val at = IntOffset(((size.width - target.width) / 2f).toInt(), ((size.height - target.height) / 2f).toInt())
        drawImage(
            image = image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(image.width, image.height),
            dstOffset = at,
            dstSize = target,
            colorFilter = if (ambient) AmbientDim else null,
            filterQuality = FilterQuality.None,
        )
    }
}
