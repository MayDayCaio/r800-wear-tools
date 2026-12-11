package dev.caio.watchlauncher.style.tarjetas

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.mostUsed
import dev.caio.watchlauncher.core.rotaryDetents
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min

/**
 * "Pila de tarjetas": a vertical pile of cards that answers "how is my day going" at a glance.
 * "Now" is always on top; each bezel click folds the focused card away and opens the next one
 * (weather, body, notices) until the last card, the apps, where the bezel moves the app focus.
 *
 * The app registry refers to this object by name, so keep the name, package and [key].
 */
object TarjetasStyle : HomeStyle {
    override val key: String = "tarjetas"
    override val nameRes: Int = R.string.style_tarjetas_name

    @Composable
    override fun Content(state: LauncherState, actions: LauncherActions, modifier: Modifier) {
        // Most used first, so the daily apps sit on the first page; ties stay alphabetical.
        val apps = remember(state.apps) { state.apps.mostUsed() }
        val entryCount = apps.size + 1 // the style switcher is the last entry

        var nav by remember { mutableStateOf(Nav()) }
        val position = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        val view = LocalView.current

        LaunchedEffect(state.homePresses) { nav = Nav() }
        LaunchedEffect(entryCount) { nav = nav.clamped(entryCount) }
        // The only animation of the style: 260 ms per card change, nothing while idle.
        LaunchedEffect(nav.card) {
            position.animateTo(nav.card.toFloat(), tween(durationMillis = 260, easing = FastOutSlowInEasing))
        }
        // Coming back from an app the day is on top again, without replaying the animation.
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(lifecycle) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    nav = Nav()
                    scope.launch { position.snapTo(0f) }
                }
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }

        fun move(to: Nav, tick: Boolean) {
            if (to == nav) return
            nav = to
            if (tick) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }

        val systemDensity = LocalDensity.current
        val swipeDistance = with(systemDensity) { 16.dp.toPx() }
        val swipeVelocity = with(systemDensity) { 250.dp.toPx() }
        val dragged = remember { floatArrayOf(0f) }

        BoxWithConstraints(
            modifier
                .fillMaxSize()
                .background(LauncherColors.Black)
                // The bezel ticks by itself in the core helper; touch gets the same tick below.
                .rotaryDetents { step -> move(nav.rotated(step, entryCount), tick = false) }
                .draggable(
                    state = rememberDraggableState { dragged[0] += it },
                    orientation = Orientation.Vertical,
                    onDragStarted = { dragged[0] = 0f },
                    onDragStopped = { velocity ->
                        val total = dragged[0]
                        if (abs(total) > swipeDistance || abs(velocity) > swipeVelocity) {
                            val direction = if ((if (abs(total) > swipeDistance) total else velocity) < 0f) 1 else -1
                            move(nav.swiped(direction, entryCount), tick = true)
                        }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            // One dp is one pixel of the 360 px mock-up from here on, whatever the real density.
            val side = min(constraints.maxWidth, constraints.maxHeight).coerceAtLeast(1)
            val design = remember(side, systemDensity.fontScale) {
                Density(side / DESIGN_SIZE, cappedFontScale(systemDensity.fontScale))
            }
            val type = remember(design) { TarjetasType(design) }
            val labels = rememberLabels()

            val now = remember(state.now, state.events, state.permissions, labels) { nowModel(state, labels) }
            val weather = remember(state.now, state.weather, state.daylight, labels) { weatherModel(state, labels) }
            val body = remember(state.battery, state.steps, state.permissions, labels) { bodyModel(state, labels) }
            val notices = remember(state.now, state.tech, state.weather, state.battery, state.claude, labels) {
                noticesModel(state, labels)
            }
            val appsLine = remember(apps.size, labels) { appsSummary(apps.size, labels) }
            val appsOpen by remember { derivedStateOf { position.value > APPS_CARD - 1 + 0.01f } }
            val settled = position.asState()

            CompositionLocalProvider(LocalDensity provides design) {
                Box(Modifier.size(DESIGN_SIZE.dp)) {
                    StackCard(0, settled, state.ambient, onClick = {
                        when {
                            nav.card != 0 -> move(Nav(0), tick = true)
                            now.action == NowAction.REQUEST_PERMISSIONS -> actions.requestPermissions()
                            now.action == NowAction.REFRESH -> actions.refresh()
                        }
                    }) { role -> NowCard(now, role, type) }

                    StackCard(1, settled, state.ambient, onClick = {
                        if (nav.card != 1) move(Nav(1), tick = true) else if (weather.temperature == null) actions.refresh()
                    }) { role -> WeatherCard(weather, role, type, labels) }

                    StackCard(2, settled, state.ambient, onClick = {
                        if (nav.card != 2) move(Nav(2), tick = true) else if (body.needsPermission) actions.requestPermissions()
                    }) { role -> BodyCard(body, role, type) }

                    StackCard(3, settled, state.ambient, onClick = {
                        if (nav.card != 3) move(Nav(3), tick = true) else actions.refresh()
                    }) { role -> NoticesCard(notices, role, type) }

                    StackCard(APPS_CARD, settled, state.ambient, onClick = {
                        if (nav.card != APPS_CARD) move(Nav(APPS_CARD), tick = true)
                    }) { _ -> PeekLine(appsLine, type) }

                    if (appsOpen) {
                        AppsView(
                            apps = apps,
                            focus = nav.entry.coerceIn(0, entryCount - 1),
                            tech = state.tech,
                            ambient = state.ambient,
                            position = settled,
                            type = type,
                            labels = labels,
                            onOpen = { index ->
                                val app = apps.getOrNull(index)
                                if (nav.card == APPS_CARD) nav = nav.copy(entry = index.coerceIn(0, entryCount - 1))
                                if (app != null) actions.launch(app) else actions.openStyleSwitcher()
                            },
                        )
                    }
                    StackIndicator(settled)
                }
            }
        }
    }
}

/**
 * The scroll track at 3 o'clock with its amber thumb, and the ring of bezel ticks that turns and
 * shows only while the stack moves from one card to the next.
 */
@Composable
private fun StackIndicator(position: State<Float>) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            val inset = 10.dp.toPx()
            val arcTopLeft = Offset(inset, inset)
            val arcSize = Size(size.width - 2 * inset, size.height - 2 * inset)
            val ticks = Stroke(
                width = 5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.5.dp.toPx(), 9.96.dp.toPx())),
            )
            val tickRadius = size.minDimension / 2f - 4.dp.toPx()
            onDrawBehind {
                val p = position.value
                // Compose arcs start at 3 o'clock; the layout maths uses clock degrees.
                drawArc(TarjetasColors.Track, TRACK_START_DEGREES - 90f, TRACK_SWEEP_DEGREES, false, arcTopLeft, arcSize, style = stroke)
                drawArc(TarjetasColors.Amber, thumbStartDegrees(p) - 90f, THUMB_SWEEP_DEGREES, false, arcTopLeft, arcSize, style = stroke)
                val moving = transitionAmount(p)
                if (moving > 0f) {
                    rotate(p * 30f) { drawCircle(TarjetasColors.Ticks, tickRadius, style = ticks, alpha = moving) }
                }
            }
        },
    )
}
