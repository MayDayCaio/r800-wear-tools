package dev.caio.watchlauncher.style.atlas

import android.os.SystemClock
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.rotaryDetents
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * "Atlas con pestañas": a star atlas with index tabs down the right edge. The bezel turns from one
 * tab to the next; the leaf on the left shows that tab. "Todas las apps" takes the whole screen:
 * there the bezel walks the app list, and turning back past its top returns to the tabs.
 *
 * The app registry refers to this object by name, so keep the name, package and [key].
 */
object AtlasStyle : HomeStyle {
    override val key: String = "atlas"
    override val nameRes: Int = R.string.style_atlas_name

    @Composable
    override fun Content(state: LauncherState, actions: LauncherActions, modifier: Modifier) {
        AtlasScreen(state, actions, modifier)
    }
}

/**
 * Frames that last an instant on the watch, held still for the screenshot tests:
 * [turnProgress] of the way from [turnFrom] to the opening view, the "Hoy" tab still at full
 * colour right after a click ([justChosen]), the letter shown during a fast spin ([fastSpin]),
 * and the app list after it gave up waiting ([appsTimedOut]).
 */
internal data class AtlasFrozen(
    val turnFrom: AtlasView? = null,
    val turnProgress: Float = 1f,
    val turnDirection: Int = 1,
    val justChosen: Boolean = false,
    val fastSpin: Boolean = false,
    val appsTimedOut: Boolean = false,
)

/** The whole style. [initialNav] and [frozen] exist for the screenshot tests. */
@Composable
internal fun AtlasScreen(
    state: LauncherState,
    actions: LauncherActions,
    modifier: Modifier = Modifier,
    initialNav: AtlasNav = AtlasNav(),
    frozen: AtlasFrozen? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current
    // With system animations off nothing glides: every change is a cut.
    val motion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }

    var nav by remember { mutableStateOf(initialNav) }
    val entries = remember(state.apps) { allEntries(state.apps) }
    val latestState by rememberUpdatedState(state)
    val latestEntries by rememberUpdatedState(entries)
    val latestActions by rememberUpdatedState(actions)

    // A turn: the leaf cross-fades from one view to the next while the rail's tabs trade places.
    var turnFrom by remember { mutableStateOf(frozen?.turnFrom ?: initialNav.view) }
    var turnDirection by remember { mutableIntStateOf(frozen?.turnDirection ?: 1) }
    val turnProgress = remember { mutableFloatStateOf(frozen?.turnProgress ?: 1f) }
    var turnId by remember { mutableIntStateOf(0) }
    // "Hoy" shows its full cream for a moment after it is chosen, then settles (see AtlasBackdrop).
    val settle = remember { mutableFloatStateOf(if (frozen?.justChosen == true) 0f else 1f) }
    var flashId by remember { mutableIntStateOf(0) }
    // The large letter of a fast spin through the app list.
    var fastSpin by remember { mutableStateOf(frozen?.fastSpin == true) }
    val spinMeter = remember { FastTurn() }
    var spinId by remember { mutableIntStateOf(0) }

    fun navigate(target: AtlasNav, direction: Int) {
        val current = nav
        if (target == current) return
        if (target.view != current.view) {
            turnFrom = current.view
            turnDirection = if (direction < 0) -1 else 1
            if (motion) {
                turnProgress.floatValue = 0f
                turnId++
                if (target.tab == AtlasTab.HOY && current.tab != AtlasTab.HOY) {
                    settle.floatValue = 0f
                    flashId++
                }
            }
            fastSpin = false
        }
        nav = target
    }
    LaunchedEffect(turnId) {
        if (turnId > 0) animate(0f, 1f, animationSpec = tween(TURN_MILLIS, easing = FastOutSlowInEasing)) { value, _ -> turnProgress.floatValue = value }
    }
    LaunchedEffect(flashId) {
        if (flashId > 0) {
            delay(FLASH_MILLIS)
            animate(0f, 1f, animationSpec = tween(SETTLE_MILLIS)) { value, _ -> settle.floatValue = value }
        }
    }
    LaunchedEffect(spinId) {
        if (spinId > 0) {
            delay(SPIN_LETTER_MILLIS)
            fastSpin = false
        }
    }

    // Touch mirrors the bezel, with the same tick.
    fun touch(target: AtlasNav, direction: Int) {
        if (target != nav) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            navigate(target, direction)
        }
    }

    // Home, pressed while already home, returns to "Hoy" from anywhere.
    val seenHomePresses = remember { intArrayOf(state.homePresses) }
    LaunchedEffect(state.homePresses) {
        if (seenHomePresses[0] != state.homePresses) {
            seenHomePresses[0] = state.homePresses
            navigate(AtlasNav(), -1)
        }
    }
    LaunchedEffect(entries.size) { nav = nav.clamped(entries.size) }
    // Back closes the full app list; elsewhere it stays the host's.
    BackHandler(enabled = nav.allApps && !state.ambient) { navigate(nav.closeAllApps(), -1) }

    // The app list arrives a moment after start-up; only after a real wait is it called empty.
    var appsTimedOut by remember { mutableStateOf(frozen?.appsTimedOut == true) }
    LaunchedEffect(state.apps.isEmpty()) {
        if (state.apps.isEmpty()) {
            delay(APPS_PATIENCE_MILLIS)
            appsTimedOut = true
        } else {
            appsTimedOut = false
        }
    }

    // Waking up: the always-on screen is centred on the glass, the leaf is not. The day slides
    // back from the centre to its leaf while the rest fades in. Going to sleep is a cut, because
    // nothing guarantees frames once the screen is ambient.
    val everAmbient = remember { booleanArrayOf(false) }
    val wake = remember(state.ambient) { mutableFloatStateOf(if (!state.ambient && everAmbient[0] && motion) 0f else 1f) }
    SideEffect { if (state.ambient) everAmbient[0] = true }
    LaunchedEffect(wake) {
        if (wake.floatValue < 1f) animate(0f, 1f, animationSpec = tween(WAKE_MILLIS, easing = FastOutSlowInEasing)) { value, _ -> wake.floatValue = value }
    }
    // The always-on screen is "Hoy"; so is what the user finds on waking the watch.
    LaunchedEffect(state.ambient) {
        if (state.ambient) {
            nav = AtlasNav()
            turnProgress.floatValue = 1f
            settle.floatValue = 1f
            fastSpin = false
        }
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(LauncherColors.Black)
            .rotaryDetents(enabled = !state.ambient) { step ->
                val current = nav
                if (current.allApps) {
                    if (spinMeter.onDetent(SystemClock.uptimeMillis())) {
                        fastSpin = true
                        spinId++
                    }
                }
                navigate(current.onDetent(step, latestEntries.size), step)
            }
            .pointerInput(Unit) {
                detectTapGestures { position ->
                    val current = latestState
                    val at = nav
                    if (current.ambient || at.allApps) return@detectTapGestures
                    val side = minOf(size.width, size.height).toFloat()
                    val x = position.x - (size.width - side) / 2f
                    val y = position.y - (size.height - side) / 2f
                    val tab = AtlasGeometry.tabAt(x, y, side)
                    when {
                        tab != null -> touch(at.select(tab), if (tab.ordinal < at.tab.ordinal) -1 else 1)
                        at.tab == AtlasTab.HOY -> when (AtlasGeometry.hoyZoneAt(x, y, side)) {
                            HoyZone.DAY -> when {
                                current.events != null -> touch(at.select(AtlasTab.AGENDA), 1)
                                current.permissions.calendar -> latestActions.refresh()
                                else -> latestActions.requestPermissions()
                            }
                            HoyZone.STATS -> touch(at.select(AtlasTab.DIA), 1)
                            null -> Unit
                        }
                        // The leaf of a tab with several pages turns to the next one.
                        at.tab.pages > 1 && AtlasGeometry.insideLeaf(x, y, side) -> touch(at.select(at.tab), 1)
                    }
                }
            }
            .pointerInput(Unit) {
                val threshold = SWIPE_DISTANCE.toPx()
                var travelled = 0f
                detectHorizontalDragGestures(
                    onDragStart = { travelled = 0f },
                    onDragEnd = {
                        // Leftwards pulls the next leaf in, like turning a page.
                        if (!latestState.ambient && abs(travelled) >= threshold) {
                            val step = if (travelled < 0f) 1 else -1
                            touch(nav.onSwipe(step), step)
                        }
                    },
                ) { _, delta -> travelled += delta }
            },
        contentAlignment = Alignment.Center,
    ) {
        val side = min(maxWidth, maxHeight)
        // The system font scale is honoured up to the point where the leaf cannot hold the day.
        val density = LocalDensity.current
        val fontScale = density.fontScale.coerceAtMost(MAX_FONT_SCALE)
        val leafDensity = remember(density.density, fontScale) { Density(density.density, fontScale) }
        val m = remember(side, fontScale) { AtlasMetrics(side / AtlasGeometry.DESIGN, fontScale) }
        val type = remember(m) { AtlasType(m) }

        if (state.ambient) {
            val face = remember(state.now, state.events, state.battery) { ambientFace(state) }
            val shift = remember(state.now) { ambientShift(state.now.hour * 60 + state.now.minute) }
            CompositionLocalProvider(LocalDensity provides leafDensity) {
                AmbientLeaf(face, shift, type, m, Modifier.size(side))
            }
            return@BoxWithConstraints
        }

        val hoy = stringResource(R.string.style_atlas_tab_hoy)
        val agenda = stringResource(R.string.style_atlas_tab_agenda)
        val dia = stringResource(R.string.style_atlas_tab_dia)
        val apps = stringResource(R.string.style_atlas_tab_apps)
        val claude = stringResource(R.string.style_atlas_tab_claude)
        // In AtlasTab order.
        val labels = remember(hoy, agenda, dia, apps, claude) { listOf(hoy, agenda, dia, apps, claude).map { it.uppercase() } }

        val to = nav.view
        val turning by remember { derivedStateOf { turnProgress.floatValue < 1f } }
        val from = if (turning && turnFrom != to) turnFrom else null
        // Between a leaf and the full-screen list the leaf and the rail fade as one, and are gone
        // before the list appears; between two leaves the frame stays put and only what is
        // written on it changes.
        val leafShown: () -> Float = {
            when {
                from == null || from.allApps == to.allApps -> if (to.allApps) 0f else 1f
                to.allApps -> turnOutAlpha(turnProgress.floatValue)
                else -> turnInAlpha(turnProgress.floatValue)
            }
        }
        val wheelShown: () -> Float = {
            when {
                from == null || from.allApps == to.allApps -> if (to.allApps) 1f else 0f
                to.allApps -> turnInAlpha(turnProgress.floatValue)
                else -> turnOutAlpha(turnProgress.floatValue)
            }
        }
        val dim = remember(state.now.hour) { railDim(state.now.toLocalTime()) }

        Box(
            Modifier.size(side).graphicsLayer { alpha = wake.floatValue },
        ) {
            AtlasBackdrop(
                weight = { tab -> tabWeight(tab, from ?: to, to, turnProgress.floatValue) },
                settle = { settle.floatValue },
                visibility = leafShown,
                dim = dim,
                labels = labels,
                modifier = Modifier.fillMaxSize(),
            )
            CompositionLocalProvider(LocalDensity provides leafDensity) {
                if (!to.allApps || (from != null && !from.allApps)) {
                    Leaf(m, shown = leafShown, wake = { wake.floatValue }) {
                        val slide = from != null && !from.allApps && !to.allApps
                        if (from != null && !from.allApps) {
                            key(from) {
                                LeafPage(
                                    alpha = { if (slide) turnOutAlpha(turnProgress.floatValue) else 1f },
                                    shift = { if (slide) -turnDirection * TURN_SLIDE * turnProgress.floatValue else 0f },
                                ) { LeafContent(from, state, actions, appsTimedOut, type, m, onOpenAllApps = {}) }
                            }
                        }
                        if (!to.allApps) {
                            key(to) {
                                LeafPage(
                                    alpha = { if (slide) turnInAlpha(turnProgress.floatValue) else 1f },
                                    shift = { if (slide) turnDirection * TURN_SLIDE * (1f - turnProgress.floatValue) else 0f },
                                ) { LeafContent(to, state, actions, appsTimedOut, type, m, onOpenAllApps = { touch(nav.openAllApps(), 1) }) }
                            }
                        }
                    }
                }
                if (to.allApps || from?.allApps == true) {
                    AllAppsWheel(
                        entries = entries,
                        selected = nav.selected,
                        letter = if (fastSpin && nav.allApps) entryLetter(entries.getOrNull(nav.selected)) else null,
                        appsTimedOut = appsTimedOut,
                        onSelect = { index -> nav = nav.selecting(index, latestEntries.size) },
                        onLaunch = actions::launch,
                        onBack = { touch(nav.closeAllApps(), -1) },
                        onSwitcher = actions::openStyleSwitcher,
                        onRetry = actions::refresh,
                        type = type,
                        m = m,
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = wheelShown() },
                    )
                }
            }
        }
    }
}

private val SWIPE_DISTANCE = 32.dp
private const val MAX_FONT_SCALE = 1.3f
/** A turn of the bezel: a cross-fade this long, with the incoming leaf rising [TURN_SLIDE] design px. */
private const val TURN_MILLIS = 180
private const val TURN_SLIDE = 16f
private const val FLASH_MILLIS = 400L
private const val SETTLE_MILLIS = 320
private const val SPIN_LETTER_MILLIS = 650L
private const val WAKE_MILLIS = 240
/** How much lower, in design px, the always-on screen has the time than the "Hoy" leaf does. */
private const val AMBIENT_DROP = 38f
private const val APPS_PATIENCE_MILLIS = 4_000L

/**
 * The leaf's frame: an almost black sheet with a thin blue edge. It never moves; a change of tab
 * changes only what is written on it (see [LeafPage]). [shown] fades it out for the full-screen list.
 */
@Composable
private fun Leaf(m: AtlasMetrics, shown: () -> Float, wake: () -> Float, content: @Composable () -> Unit) {
    Box(
        Modifier
            .offset(x = m.d(AtlasGeometry.LEAF_LEFT), y = m.d(AtlasGeometry.LEAF_TOP))
            .size(m.d(AtlasGeometry.LEAF_WIDTH), m.d(AtlasGeometry.LEAF_HEIGHT))
            .graphicsLayer {
                alpha = shown()
                // On waking, the day travels back from where the always-on screen had it.
                val asleep = 1f - wake()
                val k = size.width / AtlasGeometry.LEAF_WIDTH
                translationX = AtlasGeometry.LEAF_OFF_CENTRE * k * asleep
                translationY = AMBIENT_DROP * k * asleep
            }
            .drawBehind {
                drawRoundRect(AtlasColors.Leaf, cornerRadius = CornerRadius(AtlasGeometry.LEAF_CORNER * size.width / AtlasGeometry.LEAF_WIDTH))
            }
            // What is written on the leaf, scrolling or sliding, stays inside its outline...
            .clip(RoundedCornerShape(m.d(AtlasGeometry.LEAF_CORNER)))
            // ...and passes under its edge.
            .drawWithContent {
                drawContent()
                val corner = AtlasGeometry.LEAF_CORNER * size.width / AtlasGeometry.LEAF_WIDTH
                val edge = 1.dp.toPx()
                drawRoundRect(
                    AtlasColors.LeafEdge,
                    topLeft = Offset(edge / 2f, edge / 2f),
                    size = Size(size.width - edge, size.height - edge),
                    cornerRadius = CornerRadius(corner - edge / 2f),
                    style = Stroke(edge),
                )
            },
    ) { content() }
}

/** One view's writing on the leaf. During a turn the outgoing one fades and rises, the incoming one follows it up. */
@Composable
private fun LeafPage(alpha: () -> Float, shift: () -> Float, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            this.alpha = alpha()
            translationY = shift() * size.width / AtlasGeometry.LEAF_WIDTH
        },
    ) { content() }
}

@Composable
private fun LeafContent(
    view: AtlasView,
    state: LauncherState,
    actions: LauncherActions,
    appsTimedOut: Boolean,
    type: AtlasType,
    m: AtlasMetrics,
    onOpenAllApps: () -> Unit,
) {
    when (view.tab) {
        AtlasTab.HOY -> {
            val time = remember(state.now) { Es.time(state.now.toLocalTime()) }
            val next = remember(state.events, state.now, state.permissions.calendar) { nextUp(state.events, state.now, state.permissions.calendar) }
            val stats = remember(state.battery, state.steps, state.weather, state.daylight, state.now) { hoyStats(state) }
            HoyLeaf(state.now.toLocalDate(), time, next, stats, type, m)
        }
        AtlasTab.AGENDA -> {
            val rows = remember(state.events, state.now) { agendaRows(state.events, state.now) }
            AgendaLeaf(
                rows,
                onGrant = if (state.permissions.calendar) null else actions::requestPermissions,
                onRetry = actions::refresh,
                type, m,
            )
        }
        AtlasTab.DIA ->
            if (view.page == 0) {
                val light = remember(state.daylight, state.now) { lightMetric(state.now.toLocalTime(), state.daylight) }
                SkyLeaf(weatherWords(state), light, view.page, type, m)
            } else {
                val steps = remember(state.steps) { stepsMetric(state.steps) }
                StepsLeaf(steps, onGrant = if (state.permissions.activity) null else actions::requestPermissions, view.page, type, m)
            }
        AtlasTab.APPS -> {
            val shortList = remember(state.apps) { frequentApps(state.apps) }
            AppsLeaf(
                shortList, state.apps.size, appsTimedOut,
                onLaunch = actions::launch,
                onAll = onOpenAllApps,
                onRetry = actions::refresh,
                onSwitcher = actions::openStyleSwitcher,
                type, m,
            )
        }
        AtlasTab.CLAUDE -> {
            val tech = remember(state.tech) { techLines(state.tech) }
            ClaudeLeaf(state.claude, tech, type, m)
        }
    }
}

/** Words of the weather measure; the condition's Spanish label lives in :core's resources. */
@Composable
private fun weatherWords(state: LauncherState): WeatherWords? {
    val weather = state.weather ?: return null
    val condition = weather.condition?.let { stringResource(it.labelRes) }
    val rainAt = remember(weather, state.now) { weather.nextRain(state.now.toLocalDateTime())?.let { Es.time(it.time.toLocalTime()) } }
    val rain = rainAt?.let { stringResource(R.string.style_atlas_weather_rain, it) }
    return remember(weather, condition, rain) {
        WeatherWords(trueMinus(Es.temperature(weather.temperatureC)), condition, temperatureRange(weather), rain)
    }
}
