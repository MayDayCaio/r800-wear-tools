package dev.caio.claudewatch

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.focusable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

object RotaryDefaults {
    /**
     * Scroll distance that counts as one step. The SM-R800 bezel sends one large event per click,
     * which [DetentAccumulator] caps to one step; a smooth crown (emulator) adds up to this distance.
     */
    val DetentDistance: Dp = 24.dp
    /** A pause this long forgets a half-turned step. */
    const val IDLE_RESET_MILLIS = 400L
}

/**
 * Turns raw rotary scroll distances into discrete steps: +1 clockwise, -1 counter-clockwise.
 *
 * - Small events add up until they reach [pixelsPerDetent].
 * - One event never yields more than [maxStepsPerEvent] steps, and what it overshoots is dropped,
 *   so one physical bezel click is one step however many pixels the system reports for it.
 * - Reversing direction, or pausing longer than [idleResetMillis], forgets the partial step.
 */
class DetentAccumulator(
    private val pixelsPerDetent: Float,
    private val idleResetMillis: Long = RotaryDefaults.IDLE_RESET_MILLIS,
    private val maxStepsPerEvent: Int = 1,
) {
    private var accumulated = 0f
    private var lastEventMillis = Long.MIN_VALUE

    init {
        require(pixelsPerDetent > 0f) { "pixelsPerDetent must be positive" }
        require(maxStepsPerEvent >= 1) { "maxStepsPerEvent must be at least 1" }
    }

    /** Feeds one event ([pixels] > 0 is clockwise) and returns the signed number of steps it completes. */
    fun add(pixels: Float, uptimeMillis: Long): Int {
        if (pixels == 0f || pixels.isNaN()) return 0
        val idle = lastEventMillis != Long.MIN_VALUE && uptimeMillis - lastEventMillis > idleResetMillis
        if (idle || sign(pixels) != sign(accumulated)) accumulated = 0f
        lastEventMillis = uptimeMillis
        accumulated += pixels
        val direction = sign(accumulated).toInt()
        val whole = (abs(accumulated) / pixelsPerDetent).toInt()
        if (whole == 0) return 0
        val steps = min(whole, maxStepsPerEvent)
        accumulated = if (whole > maxStepsPerEvent) 0f else accumulated - direction * whole * pixelsPerDetent
        return direction * steps
    }

    fun reset() {
        accumulated = 0f
        lastEventMillis = Long.MIN_VALUE
    }
}

/**
 * Receives the rotating bezel as discrete steps: [onDetent] gets +1 (clockwise) or -1 per click
 * and returns whether the step moved anything; a step that did gets a haptic tick, so the end of
 * a list feels like an end. Takes input focus itself, and again whenever the window regains it.
 *
 * Put it on ONE node per screen; two focused rotary nodes would fight. Pass `enabled = false`
 * for a screen drawn behind another (the swipe-back preview).
 */
fun Modifier.rotaryDetents(
    enabled: Boolean = true,
    haptic: Boolean = true,
    detentDistance: Dp = RotaryDefaults.DetentDistance,
    onDetent: (Int) -> Boolean,
): Modifier = composed {
    val pixels = with(LocalDensity.current) { detentDistance.toPx() }
    val accumulator = remember(pixels) { DetentAccumulator(pixels) }
    val focusRequester = remember { FocusRequester() }
    val view = LocalView.current
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val callback = rememberUpdatedState(onDetent)
    val active = rememberUpdatedState(enabled)
    val ticks = rememberUpdatedState(haptic)
    LaunchedEffect(windowFocused, enabled) {
        if (windowFocused && enabled) runCatching { focusRequester.requestFocus() }
    }
    this
        .onRotaryScrollEvent { event ->
            if (!active.value) return@onRotaryScrollEvent false
            val steps = accumulator.add(event.verticalScrollPixels, event.uptimeMillis)
            if (steps != 0 && callback.value(steps) && ticks.value) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            true
        }
        .focusRequester(focusRequester)
        .focusable()
}
