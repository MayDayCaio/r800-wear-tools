package dev.caio.watchlauncher.style.atlas

import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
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
 * tab to the next; the acetate leaf on the left shows that tab. Inside "Todas las apps" the bezel
 * walks the app list instead, and turning back past its top returns to the tabs.
 *
 * The app registry refers to this object by name, so keep the name, package and [key].
 */
object AtlasStyle : HomeStyle {
    override val key: String = "atlas"
    override val nameRes: Int = R.string.style_atlas_name

    @Composable
    override fun Content(state: LauncherState, actions: LauncherActions, modifier: Modifier) {
        var nav by remember { mutableStateOf(AtlasNav()) }
        val entries = remember(state.apps) { allEntries(state.apps) }
        val latestState by rememberUpdatedState(state)
        val latestEntries by rememberUpdatedState(entries)
        val latestActions by rememberUpdatedState(actions)
        val view = LocalView.current

        LaunchedEffect(state.homePresses) { nav = AtlasNav() }
        LaunchedEffect(entries.size) { nav = nav.clamped(entries.size) }

        // Touch mirrors the bezel: tap a tab to jump, swipe sideways to step, each with the same tick.
        fun go(target: AtlasNav) {
            if (target != nav) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                nav = target
            }
        }

        BoxWithConstraints(
            modifier
                .fillMaxSize()
                .background(LauncherColors.Black)
                .rotaryDetents(enabled = !state.ambient) { step -> nav = nav.onDetent(step, latestEntries.size) }
                .pointerInput(Unit) {
                    detectTapGestures { position ->
                        val current = latestState
                        if (current.ambient) return@detectTapGestures
                        val side = minOf(size.width, size.height).toFloat()
                        val x = position.x - (size.width - side) / 2f
                        val y = position.y - (size.height - side) / 2f
                        val tab = AtlasGeometry.tabAt(x, y, side)
                        when {
                            tab != null -> go(nav.select(tab))
                            nav.tab == AtlasTab.HOY -> when (AtlasGeometry.hoyZoneAt(x, y, side)) {
                                HoyZone.DAY ->
                                    if (current.events == null && !current.permissions.calendar) latestActions.requestPermissions()
                                    else go(nav.select(AtlasTab.AGENDA))
                                HoyZone.STATS -> go(nav.select(AtlasTab.SALUD))
                                null -> Unit
                            }
                        }
                    }
                }
                .pointerInput(Unit) {
                    val threshold = SWIPE_DISTANCE.toPx()
                    var travelled = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { travelled = 0f },
                        onDragEnd = {
                            // Leftwards pulls the next tab in, like turning a page.
                            if (!latestState.ambient && abs(travelled) >= threshold) go(nav.onSwipe(if (travelled < 0f) 1 else -1))
                        },
                    ) { _, delta -> travelled += delta }
                },
            contentAlignment = Alignment.Center,
        ) {
            val side = min(maxWidth, maxHeight)
            val m = remember(side) { AtlasMetrics(side / AtlasGeometry.DESIGN) }
            val type = remember(m) { AtlasType(m) }
            val hoy = stringResource(R.string.style_atlas_tab_hoy)
            val agenda = stringResource(R.string.style_atlas_tab_agenda)
            val salud = stringResource(R.string.style_atlas_tab_salud)
            val apps = stringResource(R.string.style_atlas_tab_apps)
            val claude = stringResource(R.string.style_atlas_tab_claude)
            // In AtlasTab order. Remembered so the rail's cached paths survive recomposition.
            val labels = remember(hoy, agenda, salud, apps, claude) { listOf(hoy, agenda, salud, apps, claude).map { it.uppercase() } }
            val shown = if (state.ambient) AtlasNav() else nav

            // The system font scale is honoured up to the point where the leaf cannot hold the day.
            val density = LocalDensity.current
            val leafDensity = remember(density) { Density(density.density, density.fontScale.coerceAtMost(MAX_FONT_SCALE)) }

            Box(Modifier.size(side)) {
                AtlasBackdrop(active = { if (latestState.ambient) AtlasTab.HOY else nav.tab }, ambient = state.ambient, labels = labels, modifier = Modifier.fillMaxSize())
                CompositionLocalProvider(LocalDensity provides leafDensity) {
                    Leaf(shown, state.ambient, m) {
                        LeafContent(shown, state, entries, actions, type, m, onNav = { nav = it })
                    }
                }
            }
        }
    }
}

private val SWIPE_DISTANCE = 32.dp
private const val MAX_FONT_SCALE = 1.3f
private const val HINGE_MILLIS = 90L

/**
 * The acetate leaf: a translucent sheet with two binder holes on its left edge. When the page
 * changes it swings in on that edge in two steps (the mock-up's 90 ms hinge), then rests.
 */
@Composable
private fun Leaf(nav: AtlasNav, ambient: Boolean, m: AtlasMetrics, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val motion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
    var swung by remember { mutableStateOf(false) }
    val seen = remember { booleanArrayOf(false) }
    LaunchedEffect(nav.tab, nav.allApps) {
        if (!seen[0]) {
            seen[0] = true
        } else if (motion && !ambient) {
            swung = true
            delay(HINGE_MILLIS / 2)
            swung = false
        }
    }
    Box(
        Modifier
            .offset(x = m.d(AtlasGeometry.LEAF_LEFT), y = m.d(AtlasGeometry.LEAF_TOP))
            .size(m.d(AtlasGeometry.LEAF_WIDTH), m.d(AtlasGeometry.LEAF_HEIGHT))
            .graphicsLayer {
                if (swung) {
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    rotationY = -62f
                    alpha = 0.55f
                }
            }
            .drawBehind {
                if (ambient) return@drawBehind
                val k = size.width / AtlasGeometry.LEAF_WIDTH
                val corner = CornerRadius(AtlasGeometry.LEAF_CORNER * k)
                drawRoundRect(AtlasColors.Leaf, cornerRadius = corner)
                drawRoundRect(AtlasColors.LeafEdge, cornerRadius = corner, style = Stroke(1.dp.toPx()))
                drawCircle(LauncherColors.Black, 3f * k, Offset(10f * k, 43f * k))
                drawCircle(LauncherColors.Black, 3f * k, Offset(10f * k, size.height - 43f * k))
            },
    ) { content() }
}

@Composable
private fun LeafContent(
    nav: AtlasNav,
    state: LauncherState,
    entries: List<AllEntry>,
    actions: LauncherActions,
    type: AtlasType,
    m: AtlasMetrics,
    onNav: (AtlasNav) -> Unit,
) {
    when (nav.tab) {
        AtlasTab.HOY -> {
            val date = remember(state.now.toLocalDate()) { dateLine(state.now.toLocalDate()) }
            val time = remember(state.now) { Es.time(state.now.toLocalTime()) }
            val next = remember(state.events, state.now) { nextUp(state.events, state.now) }
            val stats = remember(state.battery, state.steps, state.weather) { hoyStats(state) }
            HoyLeaf(date, time, next, canAskCalendar = !state.permissions.calendar, stats, state.ambient, type, m)
        }
        AtlasTab.AGENDA -> {
            val rows = remember(state.events, state.now) { agendaRows(state.events, state.now) }
            AgendaLeaf(rows, onGrant = if (state.permissions.calendar) null else actions::requestPermissions, type, m)
        }
        AtlasTab.SALUD -> {
            val steps = remember(state.steps) { stepsMetric(state.steps) }
            val light = remember(state.daylight, state.now) { lightMetric(state.now.toLocalTime(), state.daylight) }
            SaludLeaf(
                steps,
                onGrantSteps = if (state.permissions.activity) null else actions::requestPermissions,
                light,
                weatherWords(state),
                type, m,
            )
        }
        AtlasTab.APPS ->
            if (nav.allApps) {
                AllAppsLeaf(
                    entries, nav.selected,
                    onLaunch = actions::launch,
                    onBack = { onNav(AtlasNav(AtlasTab.APPS)) },
                    onSwitcher = actions::openStyleSwitcher,
                    type, m,
                )
            } else {
                val shortList = remember(state.apps) { frequentApps(state.apps) }
                val frequent = remember(state.apps) { hasUsage(state.apps) }
                AppsLeaf(
                    shortList, frequent, state.apps.size,
                    onLaunch = actions::launch,
                    onAll = { onNav(nav.openAllApps(entries.size)) },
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

/** Words of the weather metric; the condition's Spanish label lives in :core's resources. */
@Composable
private fun weatherWords(state: LauncherState): WeatherWords? {
    val weather = state.weather ?: return null
    val condition = weather.condition?.let { stringResource(it.labelRes) }
    val rainAt = remember(weather, state.now) { weather.nextRain(state.now.toLocalDateTime())?.let { Es.time(it.time.toLocalTime()) } }
    val rain = rainAt?.let { stringResource(R.string.style_atlas_weather_rain, it) }
    return remember(weather, condition, rain) {
        val detail = listOfNotNull(condition, temperatureRange(weather)).joinToString(" · ").ifEmpty { null }
        WeatherWords(Es.temperature(weather.temperatureC), detail, rain)
    }
}
