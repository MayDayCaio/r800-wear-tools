package dev.caio.watchlauncher.style.terminal

import android.os.SystemClock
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import dev.caio.watchlauncher.core.DetentAccumulator
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.RoundScreen
import dev.caio.watchlauncher.core.rotaryDetents
import kotlin.math.min

/**
 * "Terminal" home style: the day as status lines in monospace, the apps as commands.
 *
 * - Home: date, clock, next event, five status rows; the arc over the clock is today's daylight.
 * - Turn the bezel (or swipe up) and the apps become a list of commands, one line per click.
 * - Spin it fast (or tap a letter on the ring) and the prompt takes the initial: the list is
 *   filtered to it and the selected command opens as a card with its actions.
 *
 * Everything is laid out in the mockup's units (a 360 x 360 canvas) and scaled to the real
 * screen, so proportions hold on any density. All the decisions live in TerminalModel.kt.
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

/** The mockup's palette; the shared tokens are reused where they are the same colour. */
private object Ink {
    val Text = LauncherColors.Chalk
    val Dim = Color(0xFF8F93A8)
    val Faint = Color(0xFF5D6072)
    val Amber = LauncherColors.Amber
    val Ok = Color(0xFF8FD3A8)
    val Warn = LauncherColors.Vermilion
    val Rule = Color(0xFF1D1F2A)
    val Track = Color(0xFF2A2C3A)
    val RingLetter = Color(0xFF4A4D5C)
    val Selection = Color(0xFF15110A)
    val SelectionText = Color(0xFFFFF4D6)
    val Detail = Color(0xFFB9B7C9)
    val Border = Color(0xFF3A3320)
    val OnAmber = LauncherColors.AmberDeep
    val Trail = Color(0xFFA05A40)
}

private val Tone.color: Color
    get() = when (this) {
        Tone.PRIMARY -> Ink.Text
        Tone.DIM -> Ink.Dim
        Tone.FAINT -> Ink.Faint
        Tone.AMBER -> Ink.Amber
        Tone.OK -> Ink.Ok
        Tone.WARN -> Ink.Warn
    }

private fun Color.fade(alpha: Float): Color = if (alpha >= 1f) this else copy(alpha = alpha)

/** Converts mockup units to the real screen. Font sizes follow the (clamped) system font scale. */
@Immutable
private class Metrics(sidePx: Int, private val density: Float, private val fontScale: Float) {
    val unitPx: Float = sidePx / 360f
    val typeScale: Float = typeScale(fontScale)
    private val displayScale: Float = displayScale(fontScale)

    /** 48 dp in units: the smallest touch target. */
    val minTargetUnits: Float = 48f * density / unitPx

    fun px(units: Float): Float = units * unitPx
    fun dp(units: Float): Dp = (units * unitPx / density).dp
    fun sp(units: Float): TextUnit = (units * unitPx * typeScale / (density * fontScale)).sp
    fun displaySp(units: Float): TextUnit = (units * unitPx * displayScale / (density * fontScale)).sp

    override fun equals(other: Any?): Boolean =
        other is Metrics && other.unitPx == unitPx && other.density == density && other.fontScale == fontScale

    override fun hashCode(): Int = 31 * (31 * unitPx.hashCode() + density.hashCode()) + fontScale.hashCode()
}

/** Text styles, shapes and strokes, built once per screen size. */
@Immutable
private class Look(m: Metrics) {
    val small = TextStyle(fontFamily = LauncherType.Mono, fontSize = m.sp(13f))
    val smallBold = small.copy(fontWeight = FontWeight.Bold)
    val date = small.copy(letterSpacing = 0.06.em)
    val command = TextStyle(fontFamily = LauncherType.Mono, fontSize = m.sp(15f))
    val commandOn = command.copy(fontWeight = FontWeight.SemiBold)
    val title = TextStyle(fontFamily = LauncherType.Mono, fontSize = m.sp(16f), fontWeight = FontWeight.SemiBold)
    val chevron = TextStyle(fontFamily = LauncherType.Mono, fontSize = m.sp(17f))
    val clock = TextStyle(
        fontFamily = LauncherType.Serif,
        fontStyle = FontStyle.Italic,
        fontWeight = FontWeight.Medium,
        fontSize = m.displaySp(46f),
        letterSpacing = 0.01.em,
    )
    val corner6 = RoundedCornerShape(m.dp(6f))
    val corner8 = RoundedCornerShape(m.dp(8f))
    val stroke2 = Stroke(m.px(2f))
    val stroke2Round = Stroke(m.px(2f), cap = StrokeCap.Round)
    val stroke3Round = Stroke(m.px(3f), cap = StrokeCap.Round)
    val strokeDashed = Stroke(
        m.px(2f),
        cap = StrokeCap.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(m.px(2f), m.px(7f))),
    )
}

@Composable
private fun rememberStrings(): TerminalStrings {
    val s = TerminalStrings(
        noAgenda = stringResource(R.string.style_terminal_no_agenda),
        grantHint = stringResource(R.string.style_terminal_grant_hint),
        calendarSilent = stringResource(R.string.style_terminal_calendar_silent),
        free = stringResource(R.string.style_terminal_free),
        freeSub = stringResource(R.string.style_terminal_free_sub),
        today = stringResource(R.string.style_terminal_today),
        tomorrow = stringResource(R.string.style_terminal_tomorrow),
        allDay = stringResource(R.string.style_terminal_all_day),
        now = stringResource(R.string.style_terminal_now),
        until = stringResource(R.string.style_terminal_until),
        noData = stringResource(R.string.style_terminal_no_data),
        sunset = stringResource(R.string.style_terminal_sunset),
        sunrise = stringResource(R.string.style_terminal_sunrise),
        night = stringResource(R.string.style_terminal_night),
        charging = stringResource(R.string.style_terminal_charging),
        low = stringResource(R.string.style_terminal_low),
        wifi = stringResource(R.string.style_terminal_wifi),
        tailscale = stringResource(R.string.style_terminal_tailscale),
        noNetwork = stringResource(R.string.style_terminal_no_network),
        rootLocked = stringResource(R.string.style_terminal_root_locked),
        rootOpen = stringResource(R.string.style_terminal_root_open),
        rootUnknown = stringResource(R.string.style_terminal_root_unknown),
        noSession = stringResource(R.string.style_terminal_no_session),
        up = stringResource(R.string.style_terminal_up),
        down = stringResource(R.string.style_terminal_down),
        styles = stringResource(R.string.style_terminal_styles),
        styleName = stringResource(R.string.style_terminal_style_name),
        stylesLine = stringResource(R.string.style_terminal_styles_line),
        stylesCurrent = stringResource(R.string.style_terminal_styles_current),
        neverOpened = stringResource(R.string.style_terminal_never_opened),
        openedOnce = stringResource(R.string.style_terminal_opened_once),
        openedMany = stringResource(R.string.style_terminal_opened_many),
        tunnelDown = stringResource(R.string.style_terminal_tunnel_down),
    )
    // A data class: the same texts give an equal value, so everything keyed on it stays cached.
    return remember(s) { s }
}

@Composable
private fun TerminalScreen(state: LauncherState, actions: LauncherActions, modifier: Modifier) {
    val strings = rememberStrings()
    val commands = remember(state.apps, state.tech.tailscaleIp, strings) {
        buildCommands(state.apps, state.tech, strings)
    }
    var rawNav by remember { mutableStateOf(Nav()) }
    val nav = remember(rawNav, commands) { rawNav.reconcile(commands) }
    val spin = remember { SpinDetector() }
    val view = LocalView.current

    val currentNav by rememberUpdatedState(nav)
    val currentCommands by rememberUpdatedState(commands)
    val currentState by rememberUpdatedState(state)
    val currentActions by rememberUpdatedState(actions)
    val currentStrings by rememberUpdatedState(strings)

    LaunchedEffect(state.homePresses) { rawNav = Nav() }
    BackHandler(enabled = nav.screen == Screen.APPS) { rawNav = currentNav.back() }

    fun tick() = view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

    fun onHit(hit: Hit) {
        val at = currentNav
        val list = currentCommands
        when (hit) {
            Hit.None -> return
            Hit.EnterApps -> rawNav = Nav(Screen.APPS, 0)
            Hit.Next -> when (nextLine(currentState, currentStrings).action) {
                NextAction.REQUEST_PERMISSIONS -> currentActions.requestPermissions()
                NextAction.REFRESH -> currentActions.refresh()
                NextAction.NONE -> return
            }
            Hit.Refresh -> currentActions.refresh()
            Hit.Prompt, Hit.Clear -> if (at.filter != null) rawNav = at.clearFilter() else return
            Hit.Open -> list.getOrNull(at.selected)?.let { activate(it, currentActions) } ?: return
            Hit.Rest -> rawNav = restIndex(at, list)?.let { at.select(it, list) } ?: return
            is Hit.Row -> {
                val index = at.selected + hit.offset
                when {
                    hit.offset == 0 -> list.getOrNull(index)?.let { activate(it, currentActions) } ?: return
                    index == -1 -> rawNav = Nav()
                    index in list.indices -> rawNav = at.select(index, list)
                    else -> return
                }
            }
            is Hit.Ring -> {
                val initials = ringInitials(list)
                if (initials.isEmpty()) return
                rawNav = at.jumpTo(initials[nearestRingIndex(hit.angle, initials.size)], list)
            }
        }
        tick()
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(LauncherColors.Black)
            .rotaryDetents { step ->
                rawNav = currentNav.detent(step, spin.isFast(step, SystemClock.uptimeMillis()), currentCommands)
            },
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val side = min(constraints.maxWidth, constraints.maxHeight)
        val m = remember(side, density.density, density.fontScale) { Metrics(side, density.density, density.fontScale) }
        val look = remember(m) { Look(m) }
        Box(
            Modifier
                .size(m.dp(360f))
                .pointerInput(m) {
                    detectTapGestures(onTap = { p ->
                        val hasRest = restIndex(currentNav, currentCommands) != null
                        onHit(hitTest(p.x / m.unitPx, p.y / m.unitPx, currentNav, hasRest, m.minTargetUnits))
                    })
                }
                .pointerInput(m) {
                    // One line per row height dragged; dragging up goes down the list, like scrolling.
                    val rows = DetentAccumulator(m.px(48f), idleResetMillis = Long.MAX_VALUE)
                    detectVerticalDragGestures(onDragStart = { rows.reset() }) { change, dragAmount ->
                        val steps = rows.add(-dragAmount, change.uptimeMillis)
                        if (steps != 0) {
                            change.consume()
                            val before = currentNav
                            val after = before.detent(steps, fast = false, currentCommands)
                            if (after != before) {
                                rawNav = after
                                tick()
                            }
                        }
                    }
                },
        ) {
            if (nav.screen == Screen.HOME) {
                HomeScreen(state, strings, m, look)
            } else {
                AppsScreen(state, nav, commands, strings, m, look)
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

@Composable
private fun Line(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.wrapContentHeight(Alignment.CenterVertically, unbounded = true),
        color = Ink.Text,
        textAlign = TextAlign.Start,
        overflow = TextOverflow.Ellipsis,
        softWrap = false,
        maxLines = 1,
        style = style,
    )
}

private fun annotate(spans: List<Span>): AnnotatedString = buildAnnotatedString {
    for (span in spans) withStyle(SpanStyle(color = span.tone.color)) { append(span.text) }
}

/** The block cursor after the prompt. It does not blink: nothing animates while idle. */
@Composable
private fun Cursor(m: Metrics, ambient: Boolean) {
    val box = Modifier.padding(start = m.dp(2f)).size(m.dp(9f), m.dp(17f))
    Box(if (ambient) box.border(m.dp(1f), Ink.Amber) else box.background(Ink.Amber))
}

// ---------------------------------------------------------------------------------------------
// 1 · Home
// ---------------------------------------------------------------------------------------------

/** Right edge of the home lines: past the 250-unit column, still inside the round screen. */
private const val HOME_RIGHT = 322f
private const val STAT_LABEL_X = 55f
private const val STAT_VALUE_X = 117f
private const val STAT_TOP = 159f
private const val STAT_ROW = 23f

@Composable
private fun BoxScope.HomeScreen(state: LauncherState, strings: TerminalStrings, m: Metrics, look: Look) {
    val time = state.now.toLocalTime()
    val today = state.now.toLocalDate()
    val date = remember(today) { Es.shortDate(today) }
    val clock = remember(time.hour, time.minute) { Es.time(time) }
    val progress = remember(time, state.daylight) { sunProgress(time, state.daylight) }
    val hasDaylight = state.daylight != null
    val ambient = state.ambient

    // The daylight arc over the clock (sunrise at the left end, sunset at the right) and the rule.
    Canvas(Modifier.fillMaxSize()) {
        if (hasDaylight) {
            val r = m.px(172f)
            val topLeft = Offset(center.x - r, center.y - r)
            val arc = Size(r * 2f, r * 2f)
            val gone = 120f * (progress ?: 1f)
            drawArc(Ink.Track, -150f, gone, false, topLeft, arc, style = look.stroke2)
            if (progress != null) {
                drawArc(Ink.Amber, -150f + gone, 120f - gone, false, topLeft, arc, style = look.stroke2Round)
                val sun = RoundScreen.polar(center, r, -60f + gone)
                if (ambient) {
                    drawCircle(LauncherColors.Black, m.px(4f), sun)
                    drawCircle(Ink.Amber, m.px(4f), sun, style = look.stroke2)
                } else {
                    drawCircle(Ink.Amber, m.px(4f), sun)
                }
            }
        }
        val ruleY = m.px(152.5f)
        drawLine(Ink.Rule, Offset(m.px(55f), ruleY), Offset(m.px(305f), ruleY), strokeWidth = m.px(1f).coerceAtLeast(1f))
    }

    Line(date, look.date, Ink.Dim, Modifier.at(m, 55f, 29f, 250f, 16f), TextAlign.Center)
    Line(clock, look.clock, Ink.Text, Modifier.at(m, 40f, 44f, 280f, 44f), TextAlign.Center)

    // Next event, or its empty state.
    val next = remember(state.events, state.now, state.permissions.calendar, strings) { nextLine(state, strings) }
    val title = remember(next) {
        buildAnnotatedString {
            if (next.time != null) withStyle(SpanStyle(color = Ink.Amber)) { append(next.time + " ") }
            withStyle(SpanStyle(color = if (next.live) Ink.Text else Ink.Dim)) { append(next.title) }
        }
    }
    Box(Modifier.at(m, 55f, 96f, 2f, 48f).background(if (next.live) Ink.Amber else Ink.Faint))
    Line(title, look.title, Modifier.at(m, 69f, 100f, HOME_RIGHT - 69f, 20f))
    Line(next.sub, look.small, Ink.Dim, Modifier.at(m, 69f, 122f, HOME_RIGHT - 69f, 19f))

    // Status rows.
    val capacity = remember(m) { monoCapacity(HOME_RIGHT - STAT_VALUE_X, 13f, m.typeScale) }
    val condition = state.weather?.condition?.let { stringResource(it.labelRes) }
    val sky = remember(state.weather, state.daylight, time, condition, strings, capacity) {
        annotate(skyLine(state, condition, strings, capacity))
    }
    val battery = remember(state.battery, strings) { annotate(batteryLine(state, strings)) }
    val ip = remember(state.tech, strings) { annotate(ipLine(state, strings)) }
    val root = remember(state.tech.rootLock, strings) { annotate(rootLine(state, strings)) }
    val claude = remember(state.claude, strings) { annotate(claudeLine(state, strings)) }
    StatRow(0, stringResource(R.string.style_terminal_label_sky), sky, m, look)
    StatRow(1, stringResource(R.string.style_terminal_label_battery), battery, m, look)
    StatRow(2, stringResource(R.string.style_terminal_label_ip), ip, m, look)
    StatRow(3, stringResource(R.string.style_terminal_label_root), root, m, look)
    StatRow(4, stringResource(R.string.style_terminal_label_claude), claude, m, look)

    Row(
        Modifier.at(m, 55f, 276f, 250f, 20f),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Line("$", look.small, Ink.Amber)
        Cursor(m, ambient)
        Spacer(Modifier.width(m.dp(16f)))
        Line(stringResource(R.string.style_terminal_hint_apps), look.small, Ink.Faint)
    }
}

@Composable
private fun StatRow(index: Int, label: String, value: AnnotatedString, m: Metrics, look: Look) {
    val y = STAT_TOP + STAT_ROW * index
    Line(label, look.small, Ink.Faint, Modifier.at(m, STAT_LABEL_X, y, STAT_VALUE_X - STAT_LABEL_X, STAT_ROW))
    Line(value, look.small, Modifier.at(m, STAT_VALUE_X, y, HOME_RIGHT - STAT_VALUE_X, STAT_ROW))
}

// ---------------------------------------------------------------------------------------------
// 2 · Apps as commands, 3 · filter and detail
// ---------------------------------------------------------------------------------------------

private const val LIST_X = 65f
private const val LIST_W = 230f
private const val LIST_TOP = 66f
private const val ROW = 48f

@Composable
private fun BoxScope.AppsScreen(
    state: LauncherState,
    nav: Nav,
    commands: List<Command>,
    strings: TerminalStrings,
    m: Metrics,
    look: Look,
) {
    val selected = commands.getOrNull(nav.selected) ?: return
    val initials = remember(commands) { ringInitials(commands) }
    val ringIndex = initials.indexOf(selected.initial).coerceAtLeast(0)
    val trail = remember(nav.trailFrom, nav.trailClockwise, ringIndex, initials) {
        val from = nav.trailFrom?.let { initials.indexOf(it) } ?: -1
        if (from < 0) null else trailArc(from, ringIndex, initials.size, nav.trailClockwise)
    }
    Ring(initials, ringIndex, trail, m, look)

    // The prompt: the initial being "typed" and where we are in the list.
    val typed = remember(selected.initial) { " " + selected.initial }
    val counter = remember(nav.selected, nav.filter, commands) { counterText(nav, commands) }
    Row(
        Modifier.at(m, LIST_X, 38f, LIST_W, 24f).padding(horizontal = m.dp(10f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Line("$", look.command, Ink.Amber)
        Line(typed, look.command, Ink.Text)
        Cursor(m, state.ambient)
        Spacer(Modifier.weight(1f))
        Line(counter, look.small, Ink.Faint)
    }

    if (nav.filter == null) {
        val rows = remember(nav.selected, commands.size) { visibleRows(nav.selected, commands.size) }
        for (slot in 0 until VISIBLE_ROWS) {
            val index = rows[slot]
            val offset = slot - VISIBLE_ROWS / 2
            val y = LIST_TOP + ROW * slot
            when {
                index >= 0 -> CommandRow(
                    commands[index], strings, m, look, LIST_X, y, LIST_W, ROW,
                    padStart = 22f, padEnd = 10f, chevronX = 7f,
                    selected = offset == 0, filled = true, alpha = rowAlpha(offset), ambient = state.ambient,
                )
                // One line above the first command leads back to the day.
                offset == -1 -> Line(
                    "↑ " + stringResource(R.string.style_terminal_back_home), look.command, Ink.Faint,
                    Modifier.at(m, LIST_X + 22f, y, LIST_W - 32f, ROW),
                )
                // The app list has not arrived yet: say so instead of showing a lonely command.
                offset == 1 && state.apps.isEmpty() -> Line(
                    stringResource(R.string.style_terminal_loading_apps), look.small, Ink.Faint,
                    Modifier.at(m, LIST_X + 22f, y, LIST_W - 32f, ROW),
                )
            }
        }
    } else {
        Detail(selected, restIndex(nav, commands)?.let { commands[it] }, strings, m, look, state.ambient)
    }
}

/** The ring: one letter per initial, an amber mark on the current one, the trail of a fast spin. */
@Composable
private fun Ring(initials: List<Char>, selected: Int, trail: ArcSpan?, m: Metrics, look: Look) {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    // Measured once per list: the draw loop below only places them.
    val letters = remember(initials, look) { initials.map { measurer.measure(it.toString(), look.small) } }
    val current = remember(initials, selected, look) {
        initials.getOrNull(selected)?.let { measurer.measure(it.toString(), look.smallBold) }
    }
    val count = initials.size
    val half = ringHalfSweep(count)
    val angle = ringAngle(selected, count)
    Canvas(Modifier.fillMaxSize()) {
        val r = m.px(175f)
        val topLeft = Offset(center.x - r, center.y - r)
        val arc = Size(r * 2f, r * 2f)
        drawCircle(Ink.Rule, r, style = look.stroke2)
        if (trail != null) drawArc(Ink.Trail, trail.start - 90f, trail.sweep, false, topLeft, arc, style = look.strokeDashed)
        drawArc(Ink.Amber, angle - half - 90f, half * 2f, false, topLeft, arc, style = look.stroke3Round)
        val letterRadius = m.px(160f)
        for (i in 0 until count) {
            val on = i == selected && current != null
            val layout = if (on) current!! else letters[i]
            val p = RoundScreen.polar(center, letterRadius, ringAngle(i, count))
            drawText(
                layout,
                color = if (on) Ink.Amber else Ink.RingLetter,
                topLeft = Offset(p.x - layout.size.width / 2f, p.y - layout.size.height / 2f),
            )
        }
    }
}

/** One command line: "› name            note". */
@Composable
private fun CommandRow(
    command: Command,
    strings: TerminalStrings,
    m: Metrics,
    look: Look,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    padStart: Float,
    padEnd: Float,
    chevronX: Float,
    selected: Boolean,
    filled: Boolean,
    alpha: Float,
    ambient: Boolean,
) {
    val note = remember(command, strings) { noteOf(command, strings) }
    val frame = Modifier.at(m, x, y, w, h)
    Box(
        when {
            !(selected && filled) -> frame
            ambient -> frame.border(m.dp(1f), Ink.Border, look.corner6)
            else -> frame.background(Ink.Selection, look.corner6)
        },
    ) {
        if (selected) {
            Line("›", look.chevron, Ink.Amber, Modifier.align(Alignment.CenterStart).absoluteOffset(x = m.dp(chevronX)))
        }
        Row(
            Modifier.fillMaxSize().padding(start = m.dp(padStart), end = m.dp(padEnd)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Line(
                command.name,
                if (selected) look.commandOn else look.command,
                (if (selected) Ink.SelectionText else Ink.Text).fade(alpha),
                Modifier.weight(1f),
            )
            if (note != null) {
                Line(
                    note.text, look.small,
                    (if (selected) Ink.Amber else note.tone.color).fade(alpha),
                    Modifier.padding(start = m.dp(8f)),
                )
            }
        }
    }
}

/** The selected command as a card with what is known about it and its two actions. */
@Composable
private fun BoxScope.Detail(
    command: Command,
    rest: Command?,
    strings: TerminalStrings,
    m: Metrics,
    look: Look,
    ambient: Boolean,
) {
    val detail = remember(command, strings) { detailOf(command, strings) }
    val card = Modifier.at(m, LIST_X, 68f, LIST_W, 150f)
    Box(if (ambient) card.border(m.dp(1f), Ink.Border, look.corner8) else card.background(Ink.Selection, look.corner8))
    CommandRow(
        command, strings, m, look, 75f, 68f, 210f, 40f,
        padStart = 12f, padEnd = 0f, chevronX = -3f,
        selected = true, filled = false, alpha = 1f, ambient = ambient,
    )
    Line(detail.first, look.small, Ink.Detail, Modifier.at(m, 87f, 108f, 198f, 20f))
    Line(detail.second, look.small, Ink.Dim, Modifier.at(m, 87f, 128f, 198f, 20f))

    val go = Modifier.at(m, 75f, 156f, 101f, 48f)
    Box(
        if (ambient) go.border(m.dp(1f), Ink.Amber, look.corner6) else go.background(Ink.Amber, look.corner6),
        contentAlignment = Alignment.Center,
    ) {
        Line(stringResource(R.string.style_terminal_open), look.smallBold, if (ambient) Ink.Amber else Ink.OnAmber)
    }
    Box(
        Modifier.at(m, 184f, 156f, 101f, 48f).border(m.dp(1f), Ink.Border, look.corner6),
        contentAlignment = Alignment.Center,
    ) {
        Line(stringResource(R.string.style_terminal_clear), look.small, Ink.Detail)
    }

    if (rest != null) {
        CommandRow(
            rest, strings, m, look, LIST_X, 220f, LIST_W, ROW,
            padStart = 22f, padEnd = 10f, chevronX = 7f,
            selected = false, filled = false, alpha = rowAlpha(1), ambient = ambient,
        )
    }
    Line(
        stringResource(R.string.style_terminal_hint_back), look.small, Ink.Faint,
        Modifier.at(m, 55f, 274f, 250f, 16f), TextAlign.Center,
    )
}
