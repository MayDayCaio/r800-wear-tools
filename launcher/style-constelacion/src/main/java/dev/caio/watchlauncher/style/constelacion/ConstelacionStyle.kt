package dev.caio.watchlauncher.style.constelacion

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.rotaryDetents
import dev.caio.watchlauncher.core.R as CoreR
import kotlinx.coroutines.delay
import kotlin.math.min

/**
 * "Constelación" home style: the day on a 24 h ring with noon on top, and the apps as a sky that
 * the bezel turns one star per click. The star on the meridian is named under the horizon with a
 * live datum; a tap opens it.
 *
 * The bezel walks one ring: home, every star, home again. Touch does the same: tap or swipe on
 * home opens the sky, a horizontal drag turns it, a tap on a star brings it to the meridian, a tap
 * on the selected star or under the horizon opens it, a swipe down goes home. Home, ambient and
 * thirty seconds without a turn all return to the day.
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
        // Home, and coming back from ambient, return to the day.
        LaunchedEffect(state.homePresses, state.ambient) { selectedKey = null }
        // The day first: a sky left alone goes back to it, so the next glance is never a list of apps.
        LaunchedEffect(selectedKey) {
            if (selectedKey != null) {
                delay(SKY_IDLE_MILLIS)
                selectedKey = null
            }
        }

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
            val metrics = remember(sidePx, density) { Metrics(px = sidePx / SkyGeometry.SIZE, density = density) }
            // The star the sky keeps showing while it fades out towards the day.
            val lastStar = remember { intArrayOf(0) }
            if (selected >= 0) lastStar[0] = selected
            // One short fade between the day and the sky; nothing moves once it is over.
            Crossfade(
                targetState = selected >= 0,
                modifier = Modifier.size(metrics.dp(SkyGeometry.SIZE)),
                animationSpec = tween(SWITCH_MILLIS),
                label = "constelacion",
            ) { showSky ->
                if (!showSky) {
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
                        selected = (if (selected >= 0) selected else lastStar[0]).coerceIn(0, sky.stars.lastIndex),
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

private const val SWITCH_MILLIS = 160
/** How long the sky stays on a star nobody touches. */
internal const val SKY_IDLE_MILLIS = 30_000L

/**
 * Converts mockup units (the 360 x 360 drawing) to this screen. [px] is pixels per unit.
 * Text sizes are given in units too and already include the font scale [type], so [sp]
 * asks the density for the sp value that comes out at exactly that many pixels. Dividing by the
 * font scale is not enough: above 1.03 Compose scales large text less than small text.
 */
@Immutable
internal class Metrics(val px: Float, private val density: Density) {
    /** The system font scale as far as the round screen can follow it. */
    val type: Float = effectiveFontScale(density.fontScale)

    fun dp(units: Float): Dp = (units * px / density.density).dp
    fun sp(units: Float): TextUnit = with(density) { (units * px).toSp() }
}

/** Colours the mockup adds to the shared palette: its greys lean violet, like a night sky. */
internal object SkyColors {
    val Soft = Color(0xFFB9B7C9)
    val Dim = Color(0xFF8F93A8)
    val Grid = Color(0xFF23273A)
    val Rim = Color(0xFF3A3F58)
    /** The short rule of the home screen: a step above [Rim], or it is not seen at all. */
    val Rule = Color(0xFF5A6080)
}

/**
 * The two families at the weights this style sets them in. Both files are variable fonts: Cormorant's
 * default instance is Light (300), JetBrains Mono's is Regular (400).
 */
@OptIn(ExperimentalTextApi::class)
internal object SkyType {
    private fun weight(value: Int) = FontVariation.Settings(FontVariation.weight(value))
    val Serif = FontFamily(
        // Light is for the ambient clock only: less lit area on a screen that stays on.
        Font(CoreR.font.cormorant, FontWeight.Light, FontStyle.Normal, variationSettings = weight(300)),
        Font(CoreR.font.cormorant, FontWeight.Medium, FontStyle.Normal, variationSettings = weight(500)),
        Font(CoreR.font.cormorant_italic, FontWeight.Medium, FontStyle.Italic, variationSettings = weight(500)),
        // The amber lead: hairline italics do not survive sunlight.
        Font(CoreR.font.cormorant_italic, FontWeight.SemiBold, FontStyle.Italic, variationSettings = weight(600)),
    )
    val Mono = FontFamily(
        Font(CoreR.font.jetbrains_mono, FontWeight.Normal, variationSettings = weight(400)),
        Font(CoreR.font.jetbrains_mono, FontWeight.Medium, variationSettings = weight(500)),
    )
}

/** The colour of a line; in ambient nothing is brighter than a dim grey or a dimmed amber. */
internal fun Tone.color(ambient: Boolean = false): Color = if (ambient) {
    when (this) {
        Tone.ACCENT -> AmbientAmber
        Tone.WARNING -> LauncherColors.Vermilion.copy(alpha = 0.7f)
        Tone.PLAIN -> SkyColors.Soft
        else -> SkyColors.Dim
    }
} else {
    when (this) {
        Tone.ACCENT -> LauncherColors.Amber
        Tone.PLAIN -> LauncherColors.Chalk
        Tone.SOFT -> SkyColors.Soft
        Tone.MUTED -> SkyColors.Dim
        Tone.WARNING -> LauncherColors.Vermilion
    }
}

private val AmbientAmber = LauncherColors.Amber.copy(alpha = 0.7f)

@Composable
private fun rememberWords(): Words {
    val context = LocalContext.current
    // Re-read when the configuration (language) changes.
    return remember(context, LocalConfiguration.current) {
        Words(
            calendarNoPermission = context.getString(R.string.style_constelacion_calendar_no_permission),
            noPermission = context.getString(R.string.style_constelacion_no_permission),
            tapToAllow = context.getString(R.string.style_constelacion_tap_to_allow),
            noCalendar = context.getString(R.string.style_constelacion_no_calendar),
            noCalendarDetail = context.getString(R.string.style_constelacion_no_calendar_detail),
            free = context.getString(R.string.style_constelacion_free),
            next24h = context.getString(R.string.style_constelacion_next_24h),
            allDay = context.getString(R.string.style_constelacion_all_day),
            nowUntil = context.getString(R.string.style_constelacion_now_until),
            until = context.getString(R.string.style_constelacion_until),
            tomorrow = context.getString(R.string.style_constelacion_tomorrow),
            noLight = context.getString(R.string.style_constelacion_no_light),
            lightUntil = context.getString(R.string.style_constelacion_light_until),
            sunriseAt = context.getString(R.string.style_constelacion_sunrise_at),
            sunriseAround = context.getString(R.string.style_constelacion_sunrise_around),
            stepsPrompt = context.getString(R.string.style_constelacion_steps_prompt),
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
            noAlarm = context.getString(R.string.style_constelacion_no_alarm),
            switchFrom = context.getString(R.string.style_constelacion_switch_from),
            styleName = context.getString(R.string.style_constelacion_name),
            switcherLabel = context.getString(R.string.style_constelacion_switcher),
            neverOpened = context.getString(R.string.style_constelacion_never_opened),
            openedOnce = context.getString(R.string.style_constelacion_opened_once),
            openedMany = context.getString(R.string.style_constelacion_opened_many),
            emptySky = context.getString(R.string.style_constelacion_empty_sky),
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
