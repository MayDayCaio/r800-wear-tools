package dev.caio.claudewatch

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------
// Geometry of a round screen
// ---------------------------------------------------------------------------------------------

/** Width of a circle of [diameter] at [y] below its top. Zero outside it. */
fun chordAt(diameter: Float, y: Float): Float {
    val radius = diameter / 2f
    val fromCenter = abs(y - radius)
    return if (fromCenter >= radius) 0f else 2f * sqrt(radius * radius - fromCenter * fromCenter)
}

/**
 * The largest scale, from [floor] to 1, at which a box of [width] by [height] whose middle is at
 * [centerY] (and at the middle of the screen horizontally) stays [margin] clear of the rim of a
 * circle of [diameter]. The box shrinks around its own middle, so a wide thing that scrolls
 * towards the top or the bottom of a round screen narrows with the screen instead of being cut.
 */
fun fitScale(diameter: Float, centerY: Float, width: Float, height: Float, margin: Float, floor: Float = 0.7f): Float {
    if (width <= 0f || diameter <= 0f) return 1f
    val radius = diameter / 2f
    fun fits(scale: Float): Boolean {
        // The corner farthest from the middle of the screen is the one that touches the rim first.
        val far = abs(centerY - radius) + scale * height / 2f
        val half = scale * width / 2f + margin
        return far < radius && half * half + far * far <= radius * radius
    }
    if (fits(1f)) return 1f
    if (!fits(floor)) return floor
    var low = floor
    var high = 1f
    repeat(12) {
        val middle = (low + high) / 2f
        if (fits(middle)) low = middle else high = middle
    }
    return low
}

// ---------------------------------------------------------------------------------------------
// A scrolling page composed for a round screen
// ---------------------------------------------------------------------------------------------

object RoundDefaults {
    /** Widest a line may be: it fits the circle of the SM-R800 across its middle 100 dp. */
    val MaxWidth: Dp = 156.dp

    /** Clear space kept between anything and the rim. */
    val Margin: Dp = 7.dp

    /** How far the first thing sits from the top when the page is taller than the screen. */
    val Top: Dp = 20.dp

    /** How much of what follows the opening block shows at the bottom, to say there is more. */
    val Peek: Dp = 24.dp

    /**
     * Depth of the fade to black at the top and the bottom. An item at its smallest scale can
     * still be wider than the circle in its last 20 dp; there it is already fading out.
     */
    val Fade: Dp = 20.dp

    /** One click of the bezel. */
    val Step: Dp = 56.dp
}

/**
 * A page that scrolls by touch and, one step per click, with the bezel. Everything is centred.
 *
 * [hero] is what the screen opens on: its children are centred as a block in the round screen,
 * leaving a little of [more] in sight at the bottom. [more] follows below. Every direct child of
 * either is one item: as it scrolls towards the top or the bottom, where the circle narrows, it
 * shrinks just enough to stay inside the rim ([fitScale]); in the middle it has its full size.
 * So emit long text one line per item, not as one block.
 *
 * The page ends with room for its last item to rise to the middle of the screen.
 */
@Composable
fun RoundColumn(
    active: Boolean,
    startScroll: Dp = 0.dp,
    more: @Composable () -> Unit = {},
    hero: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val viewport = constraints.maxHeight
        val diameter = constraints.maxWidth.toFloat()
        val scroll = rememberScrollState(with(density) { startScroll.roundToPx() })
        val scope = rememberCoroutineScope()
        val step = with(density) { RoundDefaults.Step.toPx() }
        // Where the bezel is heading; several quick clicks add up before the scroll catches up.
        var goal by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(scroll.isScrollInProgress) {
            if (!scroll.isScrollInProgress) goal = scroll.value.toFloat()
        }
        Layout(
            contents = listOf(hero, more),
            modifier = Modifier
                .fillMaxSize()
                .edgeFade(RoundDefaults.Fade)
                .rotaryDetents(enabled = active) { steps ->
                    val next = (goal + steps * step).coerceIn(0f, scroll.maxValue.toFloat())
                    if (next == goal) {
                        false
                    } else {
                        goal = next
                        scope.launch { scroll.animateScrollTo(next.toInt()) }
                        true
                    }
                }
                .verticalScroll(scroll),
        ) { (heroItems, moreItems), outer ->
            val item = Constraints(maxWidth = RoundDefaults.MaxWidth.roundToPx())
            val heroPlaced = heroItems.map { it.measure(item) }
            val morePlaced = moreItems.map { it.measure(item) }
            val all = heroPlaced + morePlaced
            val heroHeight = heroPlaced.sumOf { it.height }
            val contentHeight = all.sumOf { it.height }
            val margin = RoundDefaults.Margin.toPx()
            val minTop = RoundDefaults.Top.roundToPx()
            val peek = if (morePlaced.isEmpty()) 0 else RoundDefaults.Peek.roundToPx()
            val top = max(minTop, (viewport - peek - heroHeight) / 2)
            // A page that fits whole does not scroll; any other ends with its last item mid-screen.
            val fitsWhole = morePlaced.isEmpty() && top + contentHeight + minTop <= viewport
            val bottom = if (fitsWhole) 0 else max(minTop, (viewport - (all.lastOrNull()?.height ?: 0)) / 2)
            val width = outer.maxWidth
            layout(width, max(viewport, top + contentHeight + bottom)) {
                var y = top
                for (placeable in all) {
                    val itemTop = y
                    placeable.placeWithLayer((width - placeable.width) / 2, itemTop) {
                        // Read here, in the draw phase: scrolling moves layers, it lays nothing out.
                        val center = itemTop + placeable.height / 2f - scroll.value
                        val scale = fitScale(diameter, center, placeable.width.toFloat(), placeable.height.toFloat(), margin)
                        scaleX = scale
                        scaleY = scale
                    }
                    y += placeable.height
                }
            }
        }
    }
}
