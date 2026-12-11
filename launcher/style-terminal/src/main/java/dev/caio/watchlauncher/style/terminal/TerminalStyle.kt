package dev.caio.watchlauncher.style.terminal

import android.content.res.Resources
import android.os.SystemClock
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.wear.compose.material3.Text
import dev.caio.watchlauncher.core.DetentAccumulator
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.MASCOT_FPS
import dev.caio.watchlauncher.core.MASCOT_GRID
import dev.caio.watchlauncher.core.ChosenMascot
import dev.caio.watchlauncher.core.MascotPalette
import dev.caio.watchlauncher.core.MascotPose
import dev.caio.watchlauncher.core.rememberMascotFrame
import dev.caio.watchlauncher.core.rotaryDetents
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * "Terminal" home style: a shell session on the wrist. The time is the header of the session;
 * under it every screen is one command and the few lines it prints, in monospace.
 *
 * - "$ hoy" is the day at a glance: the next event (or why there is none), when, and one status
 *   line. A prompt waits at the foot with a blinking block cursor, and Tic, the launcher's
 *   mascot, lives next to it doing whatever the Claude sessions have him doing.
 * - Turn the bezel (or swipe) and the next command runs: "$ tiempo", "$ estado", "$ red",
 *   "$ claude", then the apps as a list of commands, one line per click. The arc at 3 o'clock
 *   says where you are; in the apps it is the scroll bar.
 * - In the apps the prompt takes the initial of the selected command; a fast spin jumps from
 *   initial to initial. Tap the highlighted line to run it, another to move to it. The style
 *   switcher is the last command.
 * - A tap on a page mends what it is missing (a permission, an answer) or opens its app; a tap on
 *   the waiting prompt goes straight to the apps. Back and Home return to "$ hoy". Each of those
 *   bands is a button for a screen reader, with its own action.
 * - Ambient: its own still face, the clock and next to nothing else, the mascot as a contour.
 *
 * At rest the only things that move are the cursor and the mascot, both stepped by one 6 fps
 * clock that stops when the activity is not resumed and in ambient, and both drawn without
 * recomposing anything. With the system's animations turned off nothing moves at all.
 *
 * Everything is laid out in units (one per pixel of the 360 x 360 watch) and scaled to the real
 * screen. All the decisions live in TerminalModel.kt.
 *
 * The app registry refers to this object by name, so keep the name, package and [key].
 */
object TerminalStyle : HomeStyle {
    override val key: String = "terminal"
    override val nameRes: Int = R.string.style_terminal_name

    @Composable
    override fun Content(state: LauncherState, actions: LauncherActions, modifier: Modifier) {
        TerminalScreen(state, actions, modifier)
    }
}

/**
 * The palette. On black, outdoors: values are chalk, labels and secondary text never darker
 * than [Dim] (6.9:1). A value that is missing is still text and is set in [Absent] (5.4:1);
 * [Faint] (3.4:1) is for ornaments only (the rule, the idle marks of the arc), never for letters.
 */
private object Ink {
    val Text = LauncherColors.Chalk
    val Soft = Color(0xFFB9B7C9)
    val Dim = Color(0xFF8F93A8)
    val Faint = Color(0xFF5D6072)
    val Absent = Color(0xFF7D8196)
    val Amber = LauncherColors.Amber
    val Ok = Color(0xFF8FD3A8)
    val Warn = LauncherColors.Vermilion
    /** The waiting prompt at the foot of a page: there, but not the brightest accent on the screen. */
    val Prompt = lerp(LauncherColors.Amber, Color.Black, 0.4f)
    /** The track of the scroll bar: it has to be seen outdoors for the thumb to say how far along the list is. */
    val Track = Faint
    val Selection = Color(0xFF221A0A)
    val SelectionBorder = Color(0xFF3A2C0C)
    val SelectionText = Color(0xFFFFF4D6)

    /** Ambient: read all day, so legible; but nothing at full white and the accent turned down. */
    val AmbientClock = Color(0xFFD9D6CF)
    val AmbientAmber = Color(0xFFB07A14)
}

/** Tic in the terminal's own colours: a chalk shell with the lavender of the secondary text in its shadows, amber lamp and eyes. */
private val TicPalette = MascotPalette(body = Ink.Text, accent = Ink.Amber, shade = Ink.Dim, ambient = Ink.Absent, ambientEye = Ink.AmbientAmber)

private val Tone.color: Color
    get() = when (this) {
        Tone.PRIMARY -> Ink.Text
        Tone.SOFT -> Ink.Soft
        Tone.DIM -> Ink.Dim
        Tone.FAINT -> Ink.Absent
        Tone.AMBER -> Ink.Amber
        Tone.OK -> Ink.Ok
        Tone.WARN -> Ink.Warn
    }

/** The same roles on the always-on face. */
private val Tone.ambient: Color
    get() = when (this) {
        Tone.AMBER -> Ink.AmbientAmber
        Tone.WARN -> Ink.Warn.copy(alpha = 0.8f)
        else -> Ink.Dim
    }

/*
 * Type: one family, Atkinson Hyperlegible Mono from :core ([LauncherType.Mono]), and four sizes.
 * Everything that is read is [TEXT_SIZE] units (26 px on the watch, 14 sp): commands, output,
 * the date, the counters. The line a page is about is [FOCAL_SIZE] (28 px, 15 sp), the name of
 * the selected app [SELECTED_SIZE] (34 px, 18 sp) and the clock [CLOCK_SIZE]. Nothing is smaller
 * than 26 px and nothing lighter than SemiBold, except on the always-on face (Medium lines, and
 * the clock in Light, 60 px numerals).
 *
 * The face is 0.632 em wide; [TRACKING] brings a 26 px character to 14.4 px, so a line between
 * [TEXT_LEFT] and [TEXT_RIGHT] holds 20 characters: an IPv4 address next to its key.
 */
private const val CLOCK_SIZE = 62f
private val Emphasis = FontWeight.Bold
private val TRACKING = (-0.075).em
/** How much of its cell the clock's colon gives up on each side: a full mono cell reads as "16 : 40". */
private const val COLON_TRIM_EM = 0.18f

/**
 * Converts units to the real screen. Text follows the system font scale within the limits of
 * [typeScale]; the clock does not grow. The sizes it hands out are final: the content is composed
 * with a font scale of 1 (see [TerminalScreen]), so every text grows by exactly the same factor.
 */
@Immutable
private class Metrics(sidePx: Int, private val density: Float, fontScale: Float) {
    val unitPx: Float = sidePx / 360f
    val typeScale: Float = typeScale(fontScale)

    fun px(units: Float): Float = units * unitPx
    fun dp(units: Float): Dp = (units * unitPx / density).dp
    fun sp(units: Float): TextUnit = (units * unitPx * typeScale / density).sp
    fun fixedSp(units: Float): TextUnit = (units * unitPx / density).sp
    /** The focal line: a step over the rest at the base scale; a bigger type catches up with it. */
    fun focalSp(): TextUnit = fixedSp(max(FOCAL_SIZE, TEXT_SIZE * typeScale))
    /** Whole real pixels per cell of the mascot: a pixel grid is never resampled. */
    fun cell(units: Int): Int = (units * unitPx).roundToInt().coerceAtLeast(1)

    override fun equals(other: Any?): Boolean = other is Metrics && other.unitPx == unitPx &&
        other.density == density && other.typeScale == typeScale

    override fun hashCode(): Int = 31 * (31 * unitPx.hashCode() + density.hashCode()) + typeScale.hashCode()
}

/** Text styles, shapes and strokes, built once per screen size. */
@Immutable
private class Look(m: Metrics) {
    /** Every line: the [LauncherType.DataMono] role, 14 sp SemiBold. */
    val row = LauncherType.DataMono.copy(fontSize = m.sp(TEXT_SIZE), lineHeight = TextUnit.Unspecified, letterSpacing = TRACKING)
    /** The line a page is about, and what is typed at the prompt. */
    val strong = row.copy(fontWeight = Emphasis)
    /** The line a page is about. */
    val focal = strong.copy(fontSize = m.focalSp())
    /** The same on two lines, one [linePitch] apart. */
    val wrapped = focal.copy(lineHeight = m.fixedSp(linePitch(m.typeScale)))
    /** A table that only fits at the base size: see [PageModel.compact]. */
    val rowBase = row.copy(fontSize = m.fixedSp(TEXT_SIZE))
    /** The selected app, alone at this size; and on two lines when its name is long. */
    val selected = strong.copy(fontSize = m.sp(SELECTED_SIZE))
    val selectedWrapped = strong.copy(lineHeight = m.sp(30f))
    /** The [LauncherType.TimeMono] role. */
    val clock = LauncherType.TimeMono.copy(fontSize = m.fixedSp(CLOCK_SIZE), lineHeight = TextUnit.Unspecified)
    /** Ambient: the light cut. It lights fewer pixels per stroke. */
    val clockAmbient = clock.copy(fontWeight = FontWeight.Light)
    /** Ambient lines: the same size a step lighter, so the face lights fewer pixels. */
    val ambient = row.copy(fontWeight = FontWeight.Medium)
    val corner = RoundedCornerShape(m.dp(8f))
    val hairline = m.px(1.5f)
    val stroke2Round = Stroke(m.px(2f), cap = StrokeCap.Round)
    val arc = Stroke(m.px(4f), cap = StrokeCap.Round)
}

private const val ADVANCE_SAMPLE = "00000000000000000000"

/** The measured advance of one character of each size: what fits is counted, not guessed. */
@Immutable
private data class Chars(val row: Float, val selected: Float, val focal: Float, val base: Float)

/** Read once per configuration, not on every bezel click. */
@Composable
private fun rememberStrings(): TerminalStrings {
    val resources = LocalContext.current.resources
    val configuration = LocalConfiguration.current
    return remember(resources, configuration) { terminalStrings(resources) }
}

private fun terminalStrings(r: Resources) = TerminalStrings(
    noPermission = r.getString(R.string.style_terminal_no_permission),
    grantHint = r.getString(R.string.style_terminal_grant_hint),
    calendarSilent = r.getString(R.string.style_terminal_calendar_silent),
    retryHint = r.getString(R.string.style_terminal_retry_hint),
    free = r.getString(R.string.style_terminal_free),
    freeRest = r.getString(R.string.style_terminal_free_rest),
    freeNight = r.getString(R.string.style_terminal_free_night),
    today = r.getString(R.string.style_terminal_today),
    tomorrow = r.getString(R.string.style_terminal_tomorrow),
    allDay = r.getString(R.string.style_terminal_all_day),
    now = r.getString(R.string.style_terminal_now),
    until = r.getString(R.string.style_terminal_until),
    inTime = r.getString(R.string.style_terminal_in_time),
    noData = r.getString(R.string.style_terminal_no_data),
    weatherNone = r.getString(R.string.style_terminal_weather_none),
    sunset = r.getString(R.string.style_terminal_sunset),
    sunrise = r.getString(R.string.style_terminal_sunrise),
    charging = r.getString(R.string.style_terminal_charging),
    chargingShort = r.getString(R.string.style_terminal_charging_short),
    low = r.getString(R.string.style_terminal_low),
    noNetwork = r.getString(R.string.style_terminal_no_network),
    noPermissionShort = r.getString(R.string.style_terminal_no_permission_short),
    range = r.getString(R.string.style_terminal_range),
    wind = r.getString(R.string.style_terminal_wind),
    rainAt = r.getString(R.string.style_terminal_rain_at),
    rootLocked = r.getString(R.string.style_terminal_root_locked),
    rootOpen = r.getString(R.string.style_terminal_root_open),
    rootUnknown = r.getString(R.string.style_terminal_root_unknown),
    down = r.getString(R.string.style_terminal_down),
    labelBattery = r.getString(R.string.style_terminal_label_battery),
    labelSteps = r.getString(R.string.style_terminal_label_steps),
    labelLight = r.getString(R.string.style_terminal_label_light),
    labelWifi = r.getString(R.string.style_terminal_label_wifi),
    labelVpn = r.getString(R.string.style_terminal_label_vpn),
    labelRoot = r.getString(R.string.style_terminal_label_root),
    labelClaude = r.getString(R.string.style_terminal_label_claude),
    cmdToday = r.getString(R.string.style_terminal_cmd_today),
    cmdWeather = r.getString(R.string.style_terminal_cmd_weather),
    cmdStatus = r.getString(R.string.style_terminal_cmd_status),
    cmdNet = r.getString(R.string.style_terminal_cmd_net),
    cmdClaude = r.getString(R.string.style_terminal_cmd_claude),
    claudeNone = r.getString(R.string.style_terminal_claude_none),
    claudeNoneHint = r.getString(R.string.style_terminal_claude_none_hint),
    claudeDenied = r.getString(R.string.style_terminal_claude_denied),
    claudeDeniedHint = r.getString(R.string.style_terminal_claude_denied_hint),
    claudeMissing = r.getString(R.string.style_terminal_claude_missing),
    claudeMissingHint = r.getString(R.string.style_terminal_claude_missing_hint),
    claudeUnreachable = r.getString(R.string.style_terminal_claude_unreachable),
    claudeUnreachableHint = r.getString(R.string.style_terminal_claude_unreachable_hint),
    claudeDone = r.getString(R.string.style_terminal_claude_done),
    more = r.getString(R.string.style_terminal_more),
    styles = r.getString(R.string.style_terminal_styles),
    appsOne = r.getString(R.string.style_terminal_apps_one),
    appsMany = r.getString(R.string.style_terminal_apps_many),
    end = r.getString(R.string.style_terminal_end),
    endShort = r.getString(R.string.style_terminal_end_short),
)

/** True when the owner has turned the system's animations off ("quitar animaciones"). */
private fun animationsOff(resolver: android.content.ContentResolver): Boolean =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/**
 * The whole style. [initialNav] is where it starts: always "$ hoy" in the app; the screenshot
 * tests use it to render each screen directly, and [frozenFrame] to stop the cursor and the
 * mascot on one frame instead of running their clock.
 */
@Composable
internal fun TerminalScreen(
    state: LauncherState,
    actions: LauncherActions,
    modifier: Modifier = Modifier,
    initialNav: Nav = Nav(),
    frozenFrame: Int? = null,
) {
    val strings = rememberStrings()
    val commands = remember(state.apps, strings) { buildCommands(state.apps, strings) }
    var rawNav by remember { mutableStateOf(initialNav) }
    // The always-on screen is the day, whatever was open when the wrist went down.
    val nav = remember(rawNav, commands, state.ambient) { if (state.ambient) Nav() else rawNav.reconcile(commands) }
    val spin = remember { SpinDetector() }
    val view = LocalView.current
    // With the system's animations off nothing moves: the cursor stays solid and Tic holds one frame.
    val resolver = LocalContext.current.contentResolver
    var still by remember { mutableStateOf(animationsOff(resolver)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { still = animationsOff(resolver) }
    // One clock for everything that moves: it stops in ambient and whenever the activity is not resumed.
    val ticks = if (frozenFrame != null) remember { mutableStateOf(frozenFrame) } else rememberMascotFrame(MASCOT_FPS, running = !state.ambient && !still)
    val frame = remember(ticks, still, frozenFrame) { { if (still && frozenFrame == null) 0 else ticks.value } }

    val currentNav by rememberUpdatedState(nav)
    val currentCommands by rememberUpdatedState(commands)
    val currentState by rememberUpdatedState(state)
    val currentActions by rememberUpdatedState(actions)
    val currentStrings by rememberUpdatedState(strings)

    // Home always returns to the day. (Not on the first run: that would undo [initialNav].)
    val pressesAtStart = remember { state.homePresses }
    LaunchedEffect(state.homePresses) { if (state.homePresses != pressesAtStart) rawNav = Nav() }
    LaunchedEffect(state.ambient) { if (state.ambient) rawNav = Nav() }
    // So does leaving: after opening an app, or with the screen off, the next look is the day.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { rawNav = Nav() }
    BackHandler(enabled = nav != Nav()) { rawNav = currentNav.back() }

    fun tick() = view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

    /** Moves by bezel or by drag. A step that moved something ticks; one against either end is felt as a refusal. */
    fun turn(step: Int, fast: Boolean) {
        val before = currentNav
        val after = before.detent(step, fast && before.screen == Screen.APPS, currentCommands)
        if (after == before) {
            view.performHapticFeedback(HapticFeedbackConstants.REJECT)
            return
        }
        // A brisk turn through the pages must land on the first app, not jump a group of them.
        if (after.screen != before.screen) spin.reset()
        rawNav = after
        tick()
    }

    fun onHit(hit: Hit) {
        val at = currentNav
        val list = currentCommands
        when (hit) {
            Hit.EnterApps -> rawNav = Nav.Apps
            Hit.Body -> when (val action = pageAction(Page.entries[at.position.coerceAtMost(Page.entries.lastIndex)], currentState, currentStrings)) {
                PageAction.RequestPermissions -> currentActions.requestPermissions()
                PageAction.Refresh -> currentActions.refresh()
                is PageAction.Launch -> currentActions.launch(action.app)
            }
            Hit.Prompt -> rawNav = at.back()
            is Hit.Row -> {
                val index = at.selected + hit.offset
                when {
                    hit.offset == 0 -> list.getOrNull(index)?.let { activate(it, currentActions) } ?: return
                    // The line over the first command leads back to the pages.
                    index < 0 -> rawNav = at.detent(-1, fast = false, list)
                    index in list.indices -> rawNav = at.select(index, list)
                    else -> return
                }
            }
        }
        tick()
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(LauncherColors.Black)
            .rotaryDetents(enabled = !state.ambient, haptic = false) { step ->
                turn(step, spin.isFast(step, SystemClock.uptimeMillis()))
            },
        contentAlignment = Alignment.Center,
    ) {
        val system = LocalDensity.current
        val side = min(constraints.maxWidth, constraints.maxHeight)
        val m = remember(side, system.density, system.fontScale) { Metrics(side, system.density, system.fontScale) }
        val look = remember(m) { Look(m) }
        // [Metrics] has already applied the font scale, once and evenly, so the content is composed without one.
        val flat = remember(system.density) { Density(system.density, 1f) }
        // A custom mascot pack keeps its own clock: it moves only when Tic would.
        CompositionLocalProvider(LocalDensity provides flat, LocalTicMoving provides (frozenFrame == null && !still && !state.ambient)) {
            val measurer = rememberTextMeasurer(cacheSize = 0)
            val chars = remember(look) {
                // A run, not one character: the tracking between characters is part of the advance,
                // and a single measured character is rounded to a whole pixel.
                fun advance(style: TextStyle) = measurer.measure(ADVANCE_SAMPLE, style).size.width.toFloat() / ADVANCE_SAMPLE.length
                Chars(advance(look.strong), advance(look.selected), advance(look.focal), advance(look.rowBase))
            }
            Box(
                Modifier
                    .size(m.dp(360f))
                    .pointerInput(m) {
                        detectTapGestures(onTap = { p ->
                            if (!currentState.ambient) onHit(hitTest(p.y / m.unitPx, currentNav))
                        })
                    }
                    .pointerInput(m) {
                        // In the apps, one step per line dragged; on the pages, one page per swipe.
                        // Dragging up goes on, like scrolling.
                        val rows = DetentAccumulator(m.px(ROW_HEIGHT), idleResetMillis = Long.MAX_VALUE)
                        val gate = SwipeGate()
                        detectVerticalDragGestures(onDragStart = { rows.reset(); gate.begin(currentNav.screen) }) { change, dragAmount ->
                            val steps = gate.take(rows.add(-dragAmount, change.uptimeMillis))
                            if (steps != 0 && !currentState.ambient) {
                                change.consume()
                                turn(steps, fast = false)
                            }
                        }
                    },
            ) {
                when {
                    state.ambient -> AmbientScreen(state, strings, m, look)
                    nav.screen == Screen.DAY -> DayScreen(state, Page.entries[nav.page], strings, m, look, chars, frame, ::onHit)
                    else -> AppsScreen(state, nav, commands, strings, m, look, chars, frame, ::onHit)
                }
            }
        }
    }
}

private fun activate(command: Command, actions: LauncherActions) {
    val app = command.app
    if (app != null) actions.launch(app) else actions.openStyleSwitcher()
}

// ---------------------------------------------------------------------------------------------
// Building blocks
// ---------------------------------------------------------------------------------------------

/** Places a child at mockup coordinates inside the 360-unit square. */
private fun Modifier.at(m: Metrics, x: Float, y: Float, w: Float, h: Float): Modifier =
    absoluteOffset(m.dp(x), m.dp(y)).size(m.dp(w), m.dp(h))

/** One line of text, never wrapped, cut with an ellipsis, centred in the height it is given. */
@Composable
private fun Line(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start,
) {
    Text(
        text = text,
        modifier = modifier.wrapContentHeight(Alignment.CenterVertically, unbounded = true),
        color = color,
        textAlign = align,
        overflow = TextOverflow.Ellipsis,
        softWrap = false,
        maxLines = 1,
        style = style,
    )
}

/**
 * "16:40", centred in its box. The digits keep their tabular cells; the colon is laid out in a
 * narrower one ([COLON_TRIM_EM] off each side), so the hour and the minutes read as one figure.
 */
@Composable
private fun Clock(time: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val trim = with(LocalDensity.current) { (style.fontSize * COLON_TRIM_EM).roundToPx() }
    Row(
        // One node for a screen reader, read as a time: not "16", ":" and "40".
        modifier.wrapContentHeight(Alignment.CenterVertically, unbounded = true).clearAndSetSemantics { contentDescription = time },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(time.substringBefore(':'), color = color, softWrap = false, maxLines = 1, style = style)
        Text(
            ":",
            Modifier.layout { measurable, constraints ->
                val colon = measurable.measure(constraints)
                layout((colon.width - 2 * trim).coerceAtLeast(0), colon.height) { colon.place(-trim, 0) }
            },
            color = color, softWrap = false, maxLines = 1, style = style,
        )
        Text(time.substringAfter(':'), color = color, softWrap = false, maxLines = 1, style = style)
    }
}

/** Text that may take [lines] lines before it is cut with an ellipsis, centred in its height. */
@Composable
private fun Block(text: AnnotatedString, style: TextStyle, lines: Int, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.wrapContentHeight(Alignment.CenterVertically, unbounded = true),
        color = Ink.Text,
        overflow = TextOverflow.Ellipsis,
        softWrap = lines > 1,
        maxLines = lines,
        style = style,
    )
}

private fun annotate(spans: List<Span>, color: (Tone) -> Color = { it.color }): AnnotatedString = buildAnnotatedString {
    for (span in spans) withStyle(SpanStyle(color = color(span.tone))) { append(span.text) }
}

/**
 * A [FitLine] in the width it is given: the fixed parts are laid out first and whole, and the
 * flexible one takes what is left and ends in an ellipsis if that is not enough. Nothing is
 * ever clipped mid-glyph.
 */
@Composable
private fun Fit(
    line: FitLine,
    style: TextStyle,
    modifier: Modifier = Modifier,
    centred: Boolean = false,
    color: (Tone) -> Color = { it.color },
) {
    Row(
        modifier,
        horizontalArrangement = if (centred) Arrangement.Center else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (line.lead.isNotEmpty()) Fixed(annotate(line.lead, color), style)
        val flex = line.flex
        if (flex != null) Line(flex.text, style, color(flex.tone), Modifier.weight(1f, fill = false))
        if (line.tail.isNotEmpty()) Fixed(annotate(line.tail, color), style)
    }
}

@Composable
private fun RowScope.Fixed(text: AnnotatedString, style: TextStyle) {
    Text(text = text, color = Ink.Text, overflow = TextOverflow.Ellipsis, softWrap = false, maxLines = 1, style = style)
}

/** The block cursor: solid while [frame] says so, or [hollow] and still on the always-on face. */
@Composable
private fun Cursor(m: Metrics, frame: () -> Int, modifier: Modifier = Modifier, hollow: Boolean = false, color: Color = Ink.Amber) {
    Canvas(modifier.size(m.dp(CURSOR_W * m.typeScale), m.dp(CURSOR_H * m.typeScale)).clearAndSetSemantics { }) {
        when {
            hollow -> drawRect(Ink.AmbientAmber, style = Stroke(m.px(1.5f)))
            cursorOn(frame()) -> drawRect(color)
        }
    }
}

/** Whether the mascot may move: false while frozen for a picture, with animations off, or in ambient. */
private val LocalTicMoving = staticCompositionLocalOf { true }

/**
 * Tic at ([x], [y]) units, or the custom mascot the owner chose in his place (:core's
 * [ChosenMascot]; the palette only tints Tic). :core hides the drawing from a screen reader;
 * the box around it says what he stands for ([description]).
 */
@Composable
private fun Tic(pose: MascotPose, frame: () -> Int, m: Metrics, x: Float, y: Float, description: String, ambient: Boolean = false) {
    Box(Modifier.absoluteOffset(m.dp(x), m.dp(y)).semantics { contentDescription = description }) {
        ChosenMascot(pose, { ticFrame(pose, frame()) }, Modifier, TicPalette, m.cell(TIC_CELL), ambient, animate = LocalTicMoving.current && !ambient)
    }
}

/**
 * A horizontal band of the screen as a screen reader sees it: a button called [description] whose
 * action is [action]. Touch does not go through it; the bands of [hitTest] are the same ones.
 */
@Composable
private fun Band(m: Metrics, top: Float, bottom: Float, description: String, action: String, onClick: () -> Unit) {
    Box(
        Modifier.at(m, 0f, top, 360f, bottom - top).semantics {
            role = Role.Button
            contentDescription = description
            onClick(action) { onClick(); true }
        },
    )
}

private const val CURSOR_W = 14f
private const val CURSOR_H = 26f

/** "$ " in the accent: the start of every command line. */
@Composable
private fun Dollar(look: Look, color: Color = Ink.Amber) {
    Text("$ ", color = color, softWrap = false, maxLines = 1, style = look.strong)
}

/**
 * What every awake screen shares: the time as the header of the session, the rule under it, and
 * the position arc at 3 o'clock ([marks], the lit one being [lit]; or [thumb], the scroll bar).
 */
@Composable
private fun BoxScope.Chrome(state: LauncherState, m: Metrics, look: Look, lit: Int, thumb: ArcSpan?) {
    val time = state.now.toLocalTime()
    val clock = remember(time.hour, time.minute) { Es.time(time) }
    Clock(clock, look.clock, Ink.Text, Modifier.at(m, 20f, CLOCK_TOP, 320f, CLOCK_BOX))
    val marks = remember { positionMarks(POSITIONS) }
    val spoken = stringResource(R.string.style_terminal_position_description, lit + 1, POSITIONS)
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = spoken }) {
        // The rule runs exactly as far as the lines under it do.
        val y = m.px(RULE_Y)
        drawLine(Ink.Faint, Offset(m.px(TEXT_LEFT), y), Offset(m.px(TEXT_RIGHT), y), look.hairline)
        val r = m.px(ARC_RADIUS)
        val topLeft = Offset(center.x - r, center.y - r)
        val box = Size(r * 2f, r * 2f)
        if (thumb != null) {
            drawArc(Ink.Track, ARC_CENTER - ARC_SPAN / 2f - 90f, ARC_SPAN, false, topLeft, box, style = look.arc)
            drawArc(Ink.Amber, thumb.start - 90f, thumb.sweep, false, topLeft, box, style = look.arc)
        } else {
            marks.forEachIndexed { index, mark ->
                drawArc(if (index == lit) Ink.Amber else Ink.Faint, mark.start - 90f, mark.sweep, false, topLeft, box, style = look.arc)
            }
        }
    }
}

/** "$ command" at the left end of the first line and [aside] at the right. */
@Composable
private fun BoxScope.CommandLine(command: String, aside: String, m: Metrics, look: Look, cursor: (@Composable () -> Unit)? = null) {
    val top = lineTop(0, m.typeScale)
    val bottom = top + linePitch(m.typeScale)
    val left = leftEdge(top, bottom, TEXT_LEFT)
    Row(Modifier.at(m, left, top, rightEdge(top, bottom, TEXT_RIGHT) - left, bottom - top), verticalAlignment = Alignment.CenterVertically) {
        Dollar(look)
        Line(command, look.strong, Ink.Text)
        cursor?.invoke()
        Spacer(Modifier.weight(1f))
        Line(aside, look.row, Ink.Dim)
    }
}

// ---------------------------------------------------------------------------------------------
// 1 · The day: one command per page
// ---------------------------------------------------------------------------------------------

@Composable
private fun BoxScope.DayScreen(
    state: LauncherState,
    page: Page,
    strings: TerminalStrings,
    m: Metrics,
    look: Look,
    chars: Chars,
    frame: () -> Int,
    onHit: (Hit) -> Unit,
) {
    val scale = m.typeScale
    val pitch = linePitch(scale)
    val condition = state.weather?.condition?.let { stringResource(it.labelRes) }
    val width = m.px(TEXT_RIGHT - TEXT_LEFT)
    val capacity = monoCapacity(width, chars.row)
    val focalCapacity = monoCapacity(width, chars.focal)
    val baseCapacity = monoCapacity(width, chars.base)
    val model = remember(page, state, condition, strings, capacity, focalCapacity, baseCapacity) {
        pageModel(page, state, condition, strings, capacity, focalCapacity, baseCapacity)
    }
    val pose = ticPose(state)
    val spoken = remember(state.claude, state.claudeState, state.now, strings) { ticDescription(state, strings) }

    Chrome(state, m, look, lit = page.ordinal, thumb = null)
    CommandLine(model.command, model.aside, m, look)

    if (page == Page.CLAUDE) {
        ClaudeOutput(state, pose, spoken, strings, m, look, chars, frame)
    } else {
        val plain = if (model.compact) look.rowBase else look.row
        var slot = 1
        for (line in model.lines) {
            val top = lineTop(slot, scale)
            val height = pitch * line.rows
            val left = leftEdge(top, top + height, TEXT_LEFT)
            val right = rightEdge(top, top + height, TEXT_RIGHT)
            val style = if (line.focal) look.focal else if (line.strong) look.strong else plain
            when {
                line.rows > 1 -> Block(annotate(listOfNotNull(line.value.flex)), look.wrapped, line.rows, Modifier.at(m, left, top, right - left, height))
                line.label.isNotEmpty() -> {
                    val key = model.labelChars * (if (model.compact) chars.base else chars.row) / m.unitPx
                    Line(line.label, plain, Ink.Dim, Modifier.at(m, left, top, key, height))
                    Fit(line.value, style, Modifier.at(m, left + key, top, right - left - key, height))
                }
                else -> Fit(line.value, style, Modifier.at(m, left, top, right - left, height))
            }
            slot += line.rows
        }
        Tic(pose, frame, m, TIC_LEFT, TIC_TOP, spoken)
    }

    // The prompt, waiting: the one thing that blinks. While Tic asks, his "!" stands where the
    // cursor would be and the two would read as one typed "█!": the cursor gives way.
    val asking = pose == MascotPose.ASKING && page != Page.CLAUDE
    Row(Modifier.at(m, if (page == Page.CLAUDE) PROMPT_LEFT_ALONE else PROMPT_LEFT, PROMPT_TOP, 60f, 30f), verticalAlignment = Alignment.CenterVertically) {
        Dollar(look, Ink.Prompt)
        if (!asking) Cursor(m, frame, color = Ink.Prompt)
    }

    // The two bands a finger has ([hitTest]), as buttons for a screen reader.
    val action = remember(page, state, strings) { pageAction(page, state, strings) }
    val does = when (action) {
        PageAction.RequestPermissions -> stringResource(R.string.style_terminal_do_grant)
        PageAction.Refresh -> stringResource(R.string.style_terminal_do_refresh)
        is PageAction.Launch -> stringResource(R.string.style_terminal_do_open, action.app.label)
    }
    val split = promptTop(page.ordinal)
    Band(m, 0f, split, model.command, does) { onHit(Hit.Body) }
    Band(m, split, 360f, stringResource(R.string.style_terminal_apps_description), stringResource(R.string.style_terminal_do_apps)) { onHit(Hit.EnterApps) }
}

/**
 * "$ claude": Tic moves up next to what the most urgent session says. Every state keeps the same
 * grid: the status on the first line beside him, then two lines for the title of the session or,
 * without one, for what that means; and one line under him.
 */
@Composable
private fun BoxScope.ClaudeOutput(
    state: LauncherState,
    pose: MascotPose,
    spoken: String,
    strings: TerminalStrings,
    m: Metrics,
    look: Look,
    chars: Chars,
    frame: () -> Int,
) {
    val capacity = monoCapacity(m.px(TEXT_RIGHT - TEXT_LEFT), chars.row)
    val model = remember(state.claude, state.claudeState, state.now, strings, capacity) { claudePage(state, strings, capacity) }
    val scale = m.typeScale
    val pitch = linePitch(scale)
    val side = MASCOT_GRID * TIC_CELL.toFloat()
    val top = lineTop(1, scale)
    Tic(pose, frame, m, TIC_SIDE_LEFT, top, spoken)

    val x = CLAUDE_TEXT_LEFT
    val right = rightEdge(top, top + side, TEXT_RIGHT)
    // The status is the focal line when it fits at that size; a longer one keeps the reading size.
    val status = if (model.status.text.length <= monoCapacity(m.px(right - x), chars.focal)) look.focal else look.strong
    Line(model.status.text, status, model.status.tone.color, Modifier.at(m, x, top + 2f, right - x, pitch))
    val titleLine = pitch - 3f
    val detail = model.detail
    if (detail != null) {
        Text(
            detail.text,
            Modifier.at(m, x, top + 2f + pitch, right - x, side - pitch).wrapContentHeight(Alignment.Top, unbounded = true),
            color = detail.tone.color, overflow = TextOverflow.Ellipsis, maxLines = 2, style = look.row.copy(lineHeight = m.fixedSp(titleLine)),
        )
    }
    val extra = model.extra ?: return
    // Under him, or under the second line of the title when a bigger type pushes it further down.
    val extraTop = max(top + side + CLAUDE_EXTRA_GAP, if (detail == null) 0f else top + 2f + pitch + 2f * titleLine + 2f)
    val left = leftEdge(extraTop, extraTop + pitch, TEXT_LEFT)
    Fit(extra, look.row, Modifier.at(m, left, extraTop, rightEdge(extraTop, extraTop + pitch, TEXT_RIGHT) - left, pitch))
}

/**
 * Always-on, the face the watch wears most of the day: its own still composition. The clock in
 * the middle, the date over it, under it the next event (only if there is one), a Claude session
 * that needs the owner and the battery (only if it is low or charging): see [ambientLines]. At
 * the foot, the prompt with a hollow cursor and Tic as a contour. No fills; the whole face moves
 * a couple of pixels every minute.
 */
@Composable
private fun BoxScope.AmbientScreen(state: LauncherState, strings: TerminalStrings, m: Metrics, look: Look) {
    val time = state.now.toLocalTime()
    val today = state.now.toLocalDate()
    val date = remember(today) { Es.shortDate(today) }
    val clock = remember(time.hour, time.minute) { Es.time(time) }
    val shift = remember(time.minute) { ambientShift(time.minute) }
    val dx = shift.first.toFloat()
    val dy = shift.second.toFloat()

    Line(date, look.ambient, Ink.Dim, Modifier.at(m, 55f + dx, AMBIENT_DATE_TOP + dy, 250f, AMBIENT_LINE), TextAlign.Center)
    Clock(clock, look.clockAmbient, Ink.AmbientClock, Modifier.at(m, 20f + dx, AMBIENT_CLOCK_TOP + dy, 320f, CLOCK_BOX))

    // Under the clock, only what there is to say.
    val lines = remember(state.events, state.now, state.permissions, state.battery, state.claude, state.claudeState, strings) { ambientLines(state, strings) }
    lines.forEachIndexed { index, line ->
        Fit(line, look.ambient, Modifier.at(m, 30f + dx, AMBIENT_FIRST_LINE + index * AMBIENT_LINE + dy, 300f, AMBIENT_LINE), centred = true, color = { it.ambient })
    }

    val pose = ticPose(state)
    Row(Modifier.at(m, PROMPT_LEFT + dx, PROMPT_TOP + dy, 60f, 30f), verticalAlignment = Alignment.CenterVertically) {
        Text("$ ", color = Ink.AmbientAmber, softWrap = false, maxLines = 1, style = look.ambient)
        // As on the lit screen: his "!" takes the cursor's place.
        if (pose != MascotPose.ASKING) Cursor(m, { 0 }, hollow = true)
    }
    val spoken = remember(state.claude, state.claudeState, state.now, strings) { ticDescription(state, strings) }
    Tic(pose, { 0 }, m, TIC_LEFT + dx, TIC_TOP + dy, spoken, ambient = true)
}

private const val AMBIENT_DATE_TOP = 50f
private const val AMBIENT_CLOCK_TOP = 80f
private const val AMBIENT_FIRST_LINE = 148f
private const val AMBIENT_LINE = 31f

// ---------------------------------------------------------------------------------------------
// 2 · Apps as commands
// ---------------------------------------------------------------------------------------------

@Composable
private fun BoxScope.AppsScreen(
    state: LauncherState,
    nav: Nav,
    commands: List<Command>,
    strings: TerminalStrings,
    m: Metrics,
    look: Look,
    chars: Chars,
    frame: () -> Int,
    onHit: (Hit) -> Unit,
) {
    val selected = commands.getOrNull(nav.selected) ?: return
    val loading = state.apps.isEmpty()
    Chrome(state, m, look, lit = nav.position, thumb = remember(nav.selected, commands.size) { scrollThumb(nav.selected, commands.size) })

    // The prompt: the initial of the selected command, as if typed, and how many apps there are.
    CommandLine(selected.initial.toString(), appsAside(commands, loading, strings), m, look) { Cursor(m, frame, Modifier.absoluteOffset(x = m.dp(3f))) }

    val select = stringResource(R.string.style_terminal_do_select)
    Band(m, 0f, rowTop(0) - MIN_TOUCH, strings.cmdToday, stringResource(R.string.style_terminal_do_back)) { onHit(Hit.Prompt) }

    val bigChars = monoCapacity(m.px(TEXT_RIGHT - LIST_TEXT_X - 8f), chars.selected)
    for (offset in -1..1) {
        val index = nav.selected + offset
        val top = rowTop(offset)
        val height = if (offset == 0) SELECTED_ROW_HEIGHT else ROW_HEIGHT
        val right = rightEdge(top, top + height, TEXT_RIGHT)
        val place = Modifier.at(m, LIST_TEXT_X, top, right - LIST_TEXT_X, height)
        // The band of each line a finger can hit, as a button; the name drawn under it is then not read twice.
        val bandTop = if (offset < 0) top + height - MIN_TOUCH else top
        val bandBottom = if (offset > 0) 360f else top + height
        when {
            offset == 0 -> Band(m, bandTop, bandBottom, selected.name, stringResource(R.string.style_terminal_do_open_selected)) { onHit(Hit.Row(0)) }
            index in commands.indices -> Band(m, bandTop, bandBottom, commands[index].name, select) { onHit(Hit.Row(offset)) }
            index == -1 -> Band(m, bandTop, bandBottom, strings.cmdClaude, stringResource(R.string.style_terminal_do_pages)) { onHit(Hit.Row(offset)) }
        }
        when {
            offset == 0 -> {
                Box(
                    Modifier.at(m, LIST_BOX_X, top, TEXT_RIGHT - LIST_BOX_X, height)
                        .background(Ink.Selection, look.corner).border(m.dp(1f), Ink.SelectionBorder, look.corner),
                )
                Chevron(m, look, Modifier.at(m, LIST_BOX_X + 11f, top + (height - CHEVRON_H) / 2f, CHEVRON_W, CHEVRON_H))
                val rows = nameRows(selected.name, bigChars)
                Text(
                    selected.name,
                    Modifier.at(m, LIST_TEXT_X, top, TEXT_RIGHT - LIST_TEXT_X - 8f, height).clearAndSetSemantics { }
                        .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
                    color = Ink.SelectionText, overflow = TextOverflow.Ellipsis, softWrap = rows > 1, maxLines = rows,
                    style = if (rows > 1) look.selectedWrapped else look.selected,
                )
            }
            index in commands.indices -> Line(commands[index].name, look.row, Ink.Soft, place.clearAndSetSemantics { })
            // The line over the first command leads back to the pages.
            index == -1 -> Row(place.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
                UpArrow(m, look, chars.row)
                Line(strings.cmdClaude, look.row, Ink.Dim)
            }
            // The app list has not arrived yet: say so instead of showing a lonely command.
            loading -> Line(stringResource(R.string.style_terminal_loading_apps), look.row, Ink.Dim, place)
            // And the one under the last says that this is all of them.
            else -> Line(endLine(commands, strings, monoCapacity(m.px(right - LIST_TEXT_X), chars.row)), look.row, Ink.Dim, place)
        }
    }
}

/** "›" drawn: the mark of the selected command, the same at every type size. */
@Composable
private fun Chevron(m: Metrics, look: Look, modifier: Modifier) {
    Canvas(modifier) {
        val w = m.px(3.5f)
        val inset = w / 2f
        val tip = Offset(size.width - inset, size.height / 2f)
        drawLine(Ink.Amber, Offset(inset, inset), tip, w, StrokeCap.Round)
        drawLine(Ink.Amber, Offset(inset, size.height - inset), tip, w, StrokeCap.Round)
    }
}

private const val CHEVRON_W = 10f
private const val CHEVRON_H = 20f

/**
 * "↑ " drawn, two character cells wide: the face has no arrows, and a glyph borrowed from
 * whatever the system falls back to would match neither its weight nor its height.
 */
@Composable
private fun UpArrow(m: Metrics, look: Look, cellPx: Float) {
    val cell = with(LocalDensity.current) { cellPx.toDp() }
    Canvas(Modifier.size(cell, m.dp(ARROW_HEIGHT * m.typeScale))) {
        val x = size.width / 2f
        val top = look.stroke2Round.width / 2f
        val head = size.height * ARROW_HEAD
        drawLine(Ink.Dim, Offset(x, size.height), Offset(x, top), look.stroke2Round.width, StrokeCap.Round)
        drawLine(Ink.Dim, Offset(x, top), Offset(x - head, top + head), look.stroke2Round.width, StrokeCap.Round)
        drawLine(Ink.Dim, Offset(x, top), Offset(x + head, top + head), look.stroke2Round.width, StrokeCap.Round)
    }
    Spacer(Modifier.size(cell, m.dp(1f)))
}

/** As tall as a capital of the list names; the head is this share of the height, to each side and down. */
private const val ARROW_HEIGHT = 16f
private const val ARROW_HEAD = 0.36f
