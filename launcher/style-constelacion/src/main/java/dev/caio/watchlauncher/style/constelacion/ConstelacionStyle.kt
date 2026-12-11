package dev.caio.watchlauncher.style.constelacion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.rotaryDetents
import kotlin.math.min

/**
 * "Constelación" home style: the day on a 24 h ring with noon on top, and the apps as a sky that
 * the bezel turns one star per click. The star on the meridian is named under the horizon with a
 * live datum; a tap opens it.
 *
 * The bezel walks one ring: home, every star, home again. Touch does the same: tap or swipe on
 * home opens the sky, a horizontal drag turns it, a tap on a star brings it to the meridian, a tap
 * on the selected star or under the horizon opens it, a swipe down goes home.
 *
 * The app registry refers to this object by name, so keep the name, package and [key].
 */
object ConstelacionStyle : HomeStyle {
    override val key: String = "constelacion"
    override val nameRes: Int = R.string.style_constelacion_name

    @Composable
    override fun Content(state: LauncherState, actions: LauncherActions, modifier: Modifier) {
        val words = rememberWords()
        val sky = remember(state.apps, words.switcherLabel) { buildSky(state.apps, words.switcherLabel) }

        // The selection is kept by key so it survives a re-sorted or reloaded app list; null is home.
        var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
        // Ambient shows the day only.
        val selected = if (state.ambient) -1 else sky.indexOf(selectedKey)
        LaunchedEffect(state.homePresses) { selectedKey = null }

        val turn: (Int) -> Unit = { step ->
            val current = sky.indexOf(selectedKey).takeIf { it >= 0 }
            selectedKey = stepSelection(sky.stars.size, current, step)?.let { sky.stars[it].key }
        }

        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .background(LauncherColors.Black)
                .rotaryDetents(enabled = !state.ambient) { step -> turn(step) },
            contentAlignment = Alignment.Center,
        ) {
            val sidePx = min(constraints.maxWidth, constraints.maxHeight)
            val density = LocalDensity.current
            val metrics = remember(sidePx, density.density, density.fontScale) {
                Metrics(px = sidePx / SkyGeometry.SIZE, density = density.density, systemFontScale = density.fontScale)
            }
            Box(Modifier.size(metrics.dp(SkyGeometry.SIZE))) {
                if (selected < 0) {
                    HomeScreen(
                        state = state,
                        words = words,
                        m = metrics,
                        onOpenSky = { turn(1) },
                        onAskPermission = actions::requestPermissions,
                    )
                } else {
                    SkyScreen(
                        sky = sky,
                        selected = selected,
                        state = state,
                        words = words,
                        m = metrics,
                        onTurn = turn,
                        onSelect = { index -> selectedKey = sky.stars.getOrNull(index)?.key },
                        onActivate = { star -> star.app?.let(actions::launch) ?: actions.openStyleSwitcher() },
                        onHome = { selectedKey = null },
                    )
                }
            }
        }
    }
}

/**
 * Converts mockup units (the 360 x 360 drawing) to this screen. [px] is pixels per unit.
 * Text sizes are given in units too and already include the capped font scale [type], so [sp]
 * cancels the system scale instead of applying it twice.
 */
@Immutable
internal class Metrics(val px: Float, private val density: Float, systemFontScale: Float) {
    /** The system font scale within what the round screen holds. */
    val type: Float = effectiveFontScale(systemFontScale)
    private val spPerUnit = px / (density * systemFontScale)

    fun dp(units: Float): Dp = (units * px / density).dp
    fun sp(units: Float): TextUnit = (units * spPerUnit).sp
}

/** Colours the mockup adds to the shared palette: its greys lean violet, like a night sky. */
internal object SkyColors {
    val Soft = Color(0xFFB9B7C9)
    val Dim = Color(0xFF8F93A8)
    val Grid = Color(0xFF23273A)
    val Rim = Color(0xFF3A3F58)
}

internal fun Tone.color(): Color = when (this) {
    Tone.ACCENT -> LauncherColors.Amber
    Tone.PLAIN -> LauncherColors.Chalk
    Tone.SOFT -> SkyColors.Soft
    Tone.MUTED -> SkyColors.Dim
    Tone.WARNING -> LauncherColors.Vermilion
}

@Composable
private fun rememberWords(): Words {
    val context = LocalContext.current
    // Re-read when the configuration (language) changes.
    return remember(context, LocalConfiguration.current) {
        Words(
            noCalendar = context.getString(R.string.style_constelacion_no_calendar),
            tapToAllow = context.getString(R.string.style_constelacion_tap_to_allow),
            calendarUnavailable = context.getString(R.string.style_constelacion_calendar_unavailable),
            free = context.getString(R.string.style_constelacion_free),
            next24h = context.getString(R.string.style_constelacion_next_24h),
            allDay = context.getString(R.string.style_constelacion_all_day),
            nowUntil = context.getString(R.string.style_constelacion_now_until),
            tomorrow = context.getString(R.string.style_constelacion_tomorrow),
            noLight = context.getString(R.string.style_constelacion_no_light),
            noDayData = context.getString(R.string.style_constelacion_no_day_data),
            noSteps = context.getString(R.string.style_constelacion_no_steps),
            noWeather = context.getString(R.string.style_constelacion_no_weather),
            tunnelUp = context.getString(R.string.style_constelacion_tunnel_up),
            tunnelDown = context.getString(R.string.style_constelacion_tunnel_down),
            rootLocked = context.getString(R.string.style_constelacion_root_locked),
            rootOpen = context.getString(R.string.style_constelacion_root_open),
            rootUnknown = context.getString(R.string.style_constelacion_root_unknown),
            noClaude = context.getString(R.string.style_constelacion_no_claude),
            battery = context.getString(R.string.style_constelacion_battery),
            charging = context.getString(R.string.style_constelacion_charging),
            noBattery = context.getString(R.string.style_constelacion_no_battery),
            switchStyle = context.getString(R.string.style_constelacion_switch_style),
            switcherLabel = context.getString(R.string.style_constelacion_switcher),
            neverOpened = context.getString(R.string.style_constelacion_never_opened),
            openedOnce = context.getString(R.string.style_constelacion_opened_once),
            openedMany = context.getString(R.string.style_constelacion_opened_many),
            constellations = mapOf(
                Constellation.DIA to context.getString(R.string.style_constelacion_group_dia),
                Constellation.FUERA to context.getString(R.string.style_constelacion_group_fuera),
                Constellation.TALLER to context.getString(R.string.style_constelacion_group_taller),
                Constellation.SISTEMA to context.getString(R.string.style_constelacion_group_sistema),
            ),
            condition = { context.getString(it.labelRes) },
        )
    }
}
