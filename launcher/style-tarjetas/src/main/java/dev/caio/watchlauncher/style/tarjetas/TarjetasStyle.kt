package dev.caio.watchlauncher.style.tarjetas

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.mostUsed
import dev.caio.watchlauncher.core.rotaryDetents
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.temporal.ChronoField
import kotlin.math.abs
import kotlin.math.min

/**
 * "Pila de tarjetas": a vertical pile of cards that answers "how is my day going" at a glance.
 * "Now" is always on top; each bezel click folds the focused card away and opens the next one
 * (weather, body, notices) until the last card, the apps, where the bezel moves the app focus.
 * The time is on every screen, and always-on shows only the time, the next event and the date.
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
        val entryCount = apps.size + 1 // the style switcher is the last stop of the bezel

        var nav by remember { mutableStateOf(Nav()) }
        val position = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        val view = LocalView.current
        // When the user last touched the screen or turned the bezel, on the clock that keeps
        // counting while the watch sleeps.
        val touched = remember { longArrayOf(SystemClock.elapsedRealtime()) }
        val dimmed = remember { booleanArrayOf(false) }

        LaunchedEffect(state.homePresses) { nav = Nav() }
        LaunchedEffect(entryCount) { nav = nav.clamped(entryCount) }
        // The only animation of the style: 180 ms per card change, slowing into place so a fast
        // spin of the bezel stays legible. Nothing moves while idle.
        LaunchedEffect(nav.card) {
            position.animateTo(nav.card.toFloat(), tween(durationMillis = 180, easing = LinearOutSlowInEasing))
        }
        // Always-on never shows the card that was open; and waking up more than a moment after
        // the last touch starts from "now" again, without replaying the animation.
        LaunchedEffect(state.ambient, state.now) {
            suspend fun backToNow() {
                nav = Nav()
                position.snapTo(0f)
            }
            if (state.ambient) {
                dimmed[0] = true
                delay((RESUME_MILLIS - (SystemClock.elapsedRealtime() - touched[0])).coerceAtLeast(0L))
                backToNow()
            } else if (dimmed[0]) {
                dimmed[0] = false
                if (wakesOnNow(SystemClock.elapsedRealtime() - touched[0])) backToNow()
            }
        }
        // Coming back from an app the day is on top again.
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

        // One tick per touch, however many things it does (move the focus and open an app).
        val ticked = remember { longArrayOf(0L) }
        fun answer() {
            val at = SystemClock.uptimeMillis()
            if (at - ticked[0] < TICK_GAP_MILLIS) return
            ticked[0] = at
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }

        fun move(to: Nav, tick: Boolean) {
            touched[0] = SystemClock.elapsedRealtime()
            if (to == nav) return
            nav = to
            if (tick) answer()
        }

        // Nothing on screen has a pressed state: a tap that does something answers on the wrist,
        // before the app or the dialog takes its time to come up.
        val answering = remember(actions, view) {
            object : LauncherActions {
                override fun launch(app: AppInfo) { answer(); actions.launch(app) }
                override fun openStyleSwitcher() { answer(); actions.openStyleSwitcher() }
                override fun requestPermissions() { answer(); actions.requestPermissions() }
                override fun refresh() { answer(); actions.refresh() }
            }
        }

        val systemDensity = LocalDensity.current
        val swipeDistance = with(systemDensity) { 16.dp.toPx() }
        val swipeVelocity = with(systemDensity) { 250.dp.toPx() }
        val dragged = remember { floatArrayOf(0f) }

        TarjetasScreen(
            state = state,
            apps = apps,
            nav = nav,
            position = position.asState(),
            actions = answering,
            onMove = { move(it, tick = true) },
            modifier = modifier
                // The bezel ticks by itself in the core helper; touch gets the same tick in move().
                .rotaryDetents(enabled = !state.ambient) { step -> move(nav.rotated(step, entryCount), tick = false) }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        touched[0] = SystemClock.elapsedRealtime()
                    }
                }
                .draggable(
                    state = rememberDraggableState { dragged[0] += it },
                    orientation = Orientation.Vertical,
                    enabled = !state.ambient,
                    onDragStarted = { dragged[0] = 0f },
                    onDragStopped = { velocity ->
                        val total = dragged[0]
                        if (abs(total) > swipeDistance || abs(velocity) > swipeVelocity) {
                            val direction = if ((if (abs(total) > swipeDistance) total else velocity) < 0f) 1 else -1
                            move(nav.swiped(direction, entryCount), tick = true)
                        }
                    },
                ),
        )
    }
}

/** Two ticks closer than this are one touch. */
private const val TICK_GAP_MILLIS = 60L

/**
 * The whole style for a given [nav] and animated stack [position], without any input handling of
 * its own beyond taps: the screenshot tests render it directly at any point of a transition.
 */
@Composable
internal fun TarjetasScreen(
    state: LauncherState,
    apps: List<AppInfo>,
    nav: Nav,
    position: State<Float>,
    actions: LauncherActions,
    onMove: (Nav) -> Unit,
    modifier: Modifier = Modifier,
) {
    val entryCount = apps.size + 1
    val systemDensity = LocalDensity.current
    BoxWithConstraints(
        modifier.fillMaxSize().background(LauncherColors.Black),
        contentAlignment = Alignment.Center,
    ) {
        // One dp, and one sp, is one pixel of the 360 px mock-up from here on, whatever the real
        // density. The system font scale is applied by the type itself, as far as the cards hold it.
        val side = min(constraints.maxWidth, constraints.maxHeight).coerceAtLeast(1)
        val design = remember(side) { Density(side / DESIGN_SIZE, 1f) }
        val type = remember(systemDensity.fontScale) { TarjetasType(cappedFontScale(systemDensity.fontScale)) }
        val labels = rememberLabels()

        CompositionLocalProvider(LocalDensity provides design) {
            if (state.ambient) {
                val ambient = remember(state.now, state.events, state.battery, labels) { ambientModel(state, labels) }
                Box(Modifier.size(DESIGN_SIZE.dp)) {
                    AmbientFace(ambient, state.now.get(ChronoField.MINUTE_OF_DAY), type)
                }
            } else {
                Stack(state, apps, nav, entryCount, position, actions, onMove, type, labels)
            }
        }
    }
}

@Composable
private fun Stack(
    state: LauncherState,
    apps: List<AppInfo>,
    nav: Nav,
    entryCount: Int,
    position: State<Float>,
    actions: LauncherActions,
    onMove: (Nav) -> Unit,
    type: TarjetasType,
    labels: Labels,
) {
    val now = remember(state.now, state.events, state.permissions, state.battery, labels) { nowModel(state, labels) }
    val weather = remember(state.now, state.weather, state.daylight, labels) { weatherModel(state, labels) }
    val body = remember(state.battery, state.steps, state.permissions, labels) { bodyModel(state, labels) }
    val notices = remember(state.now, state.tech, state.weather, state.battery, state.claude, labels) {
        noticesModel(state, labels)
    }
    val appsLine = remember(apps.size, labels) { appsSummary(apps.size, labels) }
    val appsOpen by remember(position) { derivedStateOf { position.value > APPS_CARD - 1 + 0.01f } }

    // The faces nobody is looking at yet are composed one frame after the first, so they do not
    // hold up start-up and a bezel click finds them ready.
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        warm = true
    }

    // Taps on the stack are resolved by horizontal bands, not by the small card boxes.
    val onTap = rememberUpdatedState { y: Float ->
        if (nav.card != APPS_CARD) {
            val target = tapTarget(nav.card, y)
            when {
                target != nav.card -> onMove(Nav(target))
                target == 0 && now.action == NowAction.REQUEST_PERMISSIONS -> actions.requestPermissions()
                target == 0 && now.action == NowAction.REFRESH -> actions.refresh()
                target == 1 && weather.degrees == null -> actions.refresh()
                target == 2 && body.needsPermission -> actions.requestPermissions()
                target == NOTICES_CARD -> actions.refresh()
            }
        }
    }

    Box(Modifier.size(DESIGN_SIZE.dp).pointerInput(Unit) { detectTapGestures { onTap.value(it.y / density) } }) {
        val focus = nav.entry.coerceIn(0, entryCount - 1)
        // Under the cards: the notices card slides off the grid, which grows in behind it.
        if (appsOpen) {
            AppsView(
                apps = apps,
                focus = focus,
                clock = now.clock,
                tech = state.tech,
                position = position,
                type = type,
                labels = labels,
                onOpen = { index ->
                    val app = apps.getOrNull(index)
                    if (nav.card == APPS_CARD) onMove(nav.copy(entry = index.coerceIn(0, entryCount - 1)))
                    if (app != null) actions.launch(app) else actions.openStyleSwitcher()
                },
            )
        }
        StackCard(1, position, warm) { role -> WeatherCard(weather, role, type, labels) }
        StackCard(2, position, warm) { role -> BodyCard(body, role, type, labels) }
        StackCard(NOTICES_CARD, position, warm) { role -> NoticesCard(notices, role, type) }
        StackCard(APPS_CARD, position, warm) { _ -> PeekLine(appsLine, type) }
        // Last, so the cards that fold away slip behind the clock.
        StackCard(0, position, warm, overlay = { TravellingClock(now, position, type) }) { role -> NowCard(now, role, type) }
        if (nav.card != APPS_CARD) {
            TapBands(
                focus = nav.card,
                // What a tap on the open card does, as resolved in [onTap]; null when it does nothing.
                pending = when (nav.card) {
                    0 -> when (now.action) {
                        NowAction.REQUEST_PERMISSIONS -> R.string.style_tarjetas_a11y_grant
                        NowAction.REFRESH -> R.string.style_tarjetas_a11y_retry
                        NowAction.NONE -> null
                    }
                    1 -> if (weather.degrees == null) R.string.style_tarjetas_a11y_retry else null
                    2 -> if (body.needsPermission) R.string.style_tarjetas_a11y_grant else null
                    else -> R.string.style_tarjetas_a11y_refresh
                },
                onTap = { onTap.value(it) },
            )
        }
        PositionTrack(
            position = position,
            warnings = notices.warnings,
            markColor = if (notices.urgent) TarjetasColors.Warn else TarjetasColors.Amber,
            pages = pageCount(apps.size),
            page = pageOf(focus, apps.size),
        )
    }
}

/**
 * The tap bands of the stack ([tapBands]) as a screen reader finds them: one button per band,
 * named after its card, saying which one is open and what a tap does. Nothing is drawn and no
 * touch is taken here: taps stay with the screen.
 */
@Composable
private fun TapBands(focus: Int, pending: Int?, onTap: (Float) -> Unit) {
    val names = listOf(
        stringResource(R.string.style_tarjetas_a11y_now), stringResource(R.string.style_tarjetas_a11y_weather),
        stringResource(R.string.style_tarjetas_a11y_body), stringResource(R.string.style_tarjetas_a11y_notices),
        stringResource(R.string.style_tarjetas_a11y_apps),
    )
    val opened = stringResource(R.string.style_tarjetas_a11y_opened)
    val open = stringResource(R.string.style_tarjetas_a11y_open)
    val act = pending?.let { stringResource(it) }
    for (band in remember(focus) { tapBands(focus) }) {
        val isOpen = band.card == focus
        val action = if (isOpen) act else open
        Spacer(
            Modifier.offset(y = band.top.dp).fillMaxWidth().height((band.bottom - band.top).dp).semantics {
                contentDescription = names[band.card]
                if (isOpen) stateDescription = opened
                if (action != null) {
                    role = SemanticsRole.Button
                    onClick(label = action) {
                        onTap((band.top + band.bottom) / 2f)
                        true
                    }
                }
            },
        )
    }
}

/**
 * The track at 3 o'clock: one segment per card, the amber one where the stack is, and the notices
 * segment tinted in [markColor] while a warning waits there. Inside the apps, with more than one
 * page, the same arc counts pages instead. The ring of bezel ticks turns and shows only while the
 * stack moves from one card to the next.
 */
@Composable
private fun PositionTrack(position: State<Float>, warnings: Int, markColor: Color, pages: Int, page: Int) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            val inset = (DESIGN_SIZE / 2f - TRACK_RADIUS).dp.toPx()
            val arcTopLeft = Offset(inset, inset)
            val arcSize = Size(size.width - 2 * inset, size.height - 2 * inset)
            val tickRadius = size.minDimension / 2f - 3.dp.toPx()
            val tickPeriod = (2f * Math.PI.toFloat() * tickRadius) / 100f
            val ticks = Stroke(
                width = 4.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.5.dp.toPx(), tickPeriod - 1.5.dp.toPx())),
            )
            fun DrawScope.segments(count: Int, thumb: Float, alpha: Float, tinted: Int) {
                val sweep = segmentSweep(count)
                // Compose arcs start at 3 o'clock; the layout maths uses clock degrees.
                for (i in 0 until count) {
                    val tint = i == tinted
                    drawArc(
                        if (tint) markColor else TarjetasColors.Track, segmentStart(i.toFloat(), count) - 90f, sweep, false,
                        arcTopLeft, arcSize, alpha = if (tint) 0.6f * alpha else alpha, style = stroke,
                    )
                }
                drawArc(TarjetasColors.Amber, segmentStart(thumb, count) - 90f, sweep, false, arcTopLeft, arcSize, alpha = alpha, style = stroke)
            }
            onDrawBehind {
                val p = position.value
                val inApps = if (pages > 1) appsAlpha(p) else 0f
                if (inApps < 1f) segments(CARD_COUNT, p, 1f - inApps, if (showsNoticeMark(warnings, p)) NOTICES_CARD else -1)
                if (inApps > 0f) segments(pages, page.toFloat(), inApps, -1)
                val moving = transitionAmount(p)
                if (moving > 0f) {
                    rotate(p * 30f) { drawCircle(TarjetasColors.Ticks, tickRadius, style = ticks, alpha = moving) }
                }
            }
        },
    )
}
