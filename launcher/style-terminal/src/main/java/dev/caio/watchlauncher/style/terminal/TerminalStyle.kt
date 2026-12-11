package dev.caio.watchlauncher.style.terminal

import android.content.res.Resources
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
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
import dev.caio.watchlauncher.core.RoundScreen
import dev.caio.watchlauncher.core.rotaryDetents
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * "Terminal" home style: the day as status lines in monospace, the apps as commands.
 *
 * - Home: date, clock, next event and the status rows that have something to say; the arc over
 *   the clock is today's daylight. The block is laid out for what it holds (TerminalModel.kt).
 * - Turn the bezel (or swipe up, or tap the bottom of the screen) and the apps become a list of
 *   commands, one line per click. Tap the highlighted line to run it; tap another to move to it.
 * - Spin it fast and the prompt takes the initial ("t*") while the list is cut down to that
 *   letter and a trail on the ring shows which way it went; when the bezel stops, the selected
 *   command opens as a card. A tap on a letter of the ring does the same in one go.
 * - Back (the button, the prompt line, or under the card) undoes one level; Home returns to the day.
 * - Ambient: its own face, the clock in the middle and next to nothing else.
 *
 * Nothing is drawn in a loop: the screen changes when the state does. The one exception is the
 * cursor that blinks while the app list is still loading.
 *
 * Everything is laid out in the mockup's units (a 360 x 360 canvas, one unit per pixel of the
 * watch) and scaled to the real screen. All the decisions live in TerminalModel.kt.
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
 * [Faint] (3.4:1) is for ornaments only (the bar of the next event), never for letters.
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
    val Track = Color(0xFF2A2C3A)
    val RingLetter = Color(0xFF7D8196)
    val Selection = Color(0xFF221A0A)
    val SelectionBorder = Color(0xFF3A2C0C)
    val SelectionText = Color(0xFFFFF4D6)
    val OnAmber = LauncherColors.AmberDeep

    /** Ambient: read all day, so legible; but nothing at full white and the accent turned down. */
    val AmbientClock = Color(0xFFD9D6CF)
    val AmbientAmber = Color(0xFFB07A14)
}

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
        Tone.WARN -> Ink.Warn.fade(0.8f)
        else -> Ink.Dim
    }

private fun Color.fade(alpha: Float): Color = if (alpha >= 1f) this else copy(alpha = alpha)

/*
 * Type: one family, Atkinson Hyperlegible Mono from :core ([LauncherType.Mono]), in two weights:
 * SemiBold for everything and Bold for the one thing a screen is about. Nothing here is big
 * (the line grid was drawn for 13-unit text), so nothing is set lighter than SemiBold.
 *
 * Its characters are 0.632 em wide, 5 % wider than the face the grid was drawn for, and every
 * size is one to three units up. [TRACKING] and [ROW_TRACKING] give that width back: each line
 * still holds the characters it held (26 in a status value, 26 in the event title, 22 in a command
 * of the detail card), whether the renderer snaps the advance to the pixel or not.
 *
 * It is a watch, read at a glance: wherever its box has the room, a text is set at 19 to 24
 * units instead (the date, the prompt, the names in the app list, the button of the card, the
 * hint under it, the always-on lines). Those hold fewer characters than the grid was drawn for:
 * a name in the app list has 16 to a line, not 22, and the selected one wraps to its second line.
 * Sizes are whole units: on the watch a unit is a pixel, and the type is not left to be rounded.
 */
private const val SIZE_ROW = 15f
private const val SIZE_SUB = 15f
private const val SIZE_COMMAND = 16f
private const val SIZE_TITLE = 17f
/**
 * Names in the app list, the main reading text of the launcher: as big as the 48-unit rows hold.
 * Two lines of the selected name (2 x [LIST_LINE_MAX]) are exactly its 52-unit box, so neither
 * the size nor the line height follows the font scale past these.
 */
private const val SIZE_LIST = 22f
private const val SIZE_LIST_MAX = 22.5f
private const val LIST_LINE = 25f
private const val LIST_LINE_MAX = 26f
private const val SIZE_RING = 16f
/** The current ring letter: the band between the edge and the list has no room for more. */
private const val SIZE_RING_ON = 18f
/** The date, over the clock: glance information, with a free band above it. */
private const val SIZE_DATE = 20f
private const val SIZE_DATE_MAX = 22f
/** How far the date line grows upward to hold [SIZE_DATE]; its bottom edge stays where it was. */
private const val DATE_RISE = 4f
/** The prompt and its counter: what the 24-unit prompt line holds. */
private const val SIZE_PROMPT = 20f
private const val SIZE_PROMPT_MAX = 22f
/** The label of the card's button: the one action of the card, in a 172 x 56 box. */
private const val SIZE_ACTION = 24f
private const val SIZE_ACTION_MAX = 26f
/** The line under the card. It does not grow with the font scale: the card under it does, and takes the room. */
private const val SIZE_HINT = 19f
/** Always-on: the date and the lines under the clock, read from further away than anything else. */
private const val SIZE_AMBIENT_DATE = 22f
private const val SIZE_AMBIENT_LINE = 20f
private val Emphasis = FontWeight.Bold
private val TRACKING = (-0.07).em
/** Six characters of a status key and a clear gap fit in the 62-unit key column up to this size, whatever the font scale. */
private const val SIZE_ROW_MAX = 16.1f
/** The status rows are a unit bigger in the same cells: the 26-character value must still fit in 213 units. */
private val ROW_TRACKING = (-0.09).em
/** The two lines of the card are looser: at [ROW_TRACKING] the digits of an address touch there. */
private val CARD_TRACKING = (-0.04).em
/** How much of its cell the clock's colon gives up on each side: a full mono cell reads as "16 : 40". */
private const val COLON_TRIM_EM = 0.18f

/**
 * Converts mockup units to the real screen. Text follows the system font scale within the
 * limits of [typeScale] and [displayScale]. The sizes it hands out are final: the content is
 * composed with a font scale of 1 (see [TerminalScreen]), so every text grows by exactly the
 * same factor and the line grid can be sized for it.
 */
@Immutable
private class Metrics(sidePx: Int, private val density: Float, fontScale: Float) {
    val unitPx: Float = sidePx / 360f
    val typeScale: Float = typeScale(fontScale)
    private val displayScale: Float = displayScale(fontScale)

    fun px(units: Float): Float = units * unitPx
    fun dp(units: Float): Dp = (units * unitPx / density).dp
    fun sp(units: Float): TextUnit = (units * unitPx * typeScale / density).sp
    /** As [sp], for text that has a ceiling: it grows with the font scale up to [maxUnits] and stops. */
    fun sp(units: Float, maxUnits: Float): TextUnit = (min(units * typeScale, maxUnits) * unitPx / density).sp
    fun displaySp(units: Float): TextUnit = (units * unitPx * displayScale / density).sp

    override fun equals(other: Any?): Boolean = other is Metrics && other.unitPx == unitPx &&
        other.density == density && other.typeScale == typeScale && other.displayScale == displayScale

    override fun hashCode(): Int = 31 * (31 * unitPx.hashCode() + density.hashCode()) + typeScale.hashCode()
}

/** Text styles, shapes and strokes, built once per screen size. */
@Immutable
private class Look(m: Metrics) {
    /**
     * Status rows, notes, hints: the face and weight of [LauncherType.DataMono], but not its size.
     * That role is 14 sp (26 px); the widest status value is 26 characters in 213 px, which holds
     * 15 px (8 sp) and no more. It is the smallest text of the style and is SemiBold for that reason.
     */
    val small = LauncherType.DataMono.copy(fontSize = m.sp(SIZE_ROW, SIZE_ROW_MAX), lineHeight = TextUnit.Unspecified, letterSpacing = ROW_TRACKING)
    val date = small.copy(fontSize = m.sp(SIZE_DATE, SIZE_DATE_MAX), letterSpacing = 0.02.em)
    /** The line under the event title: it carries the countdown. */
    val sub = small.copy(fontSize = m.sp(SIZE_SUB), letterSpacing = TRACKING)
    /** The prompt and the detail card: their boxes were drawn for this size. */
    val command = small.copy(fontSize = m.sp(SIZE_COMMAND), lineHeight = m.sp(19f), letterSpacing = TRACKING)
    val commandOn = command.copy(fontWeight = Emphasis)
    /** What is typed at the prompt, and the counter at its other end. */
    val prompt = command.copy(fontSize = m.sp(SIZE_PROMPT, SIZE_PROMPT_MAX), lineHeight = TextUnit.Unspecified)
    /** The label of the card's button. */
    val action = commandOn.copy(fontSize = m.sp(SIZE_ACTION, SIZE_ACTION_MAX), lineHeight = TextUnit.Unspecified, letterSpacing = 0.em)
    /** The two lines of the card. */
    val cardLine = small.copy(letterSpacing = CARD_TRACKING)
    val hint = small.copy(fontSize = m.sp(SIZE_HINT, SIZE_HINT), letterSpacing = TRACKING)
    /** A name in the app list. */
    val list = command.copy(fontSize = m.sp(SIZE_LIST, SIZE_LIST_MAX), lineHeight = m.sp(LIST_LINE, LIST_LINE_MAX))
    val listOn = list.copy(fontWeight = Emphasis)
    val title = small.copy(fontSize = m.sp(SIZE_TITLE), fontWeight = Emphasis, lineHeight = m.sp(20f), letterSpacing = TRACKING)
    val chevron = small.copy(fontSize = m.sp(18f), letterSpacing = TextUnit.Unspecified)
    /** The chevron of the selected line of the list, as big as its name. */
    val chevronList = chevron.copy(fontSize = m.sp(SIZE_LIST, SIZE_LIST_MAX))
    val ring = small.copy(fontSize = m.sp(SIZE_RING), letterSpacing = TextUnit.Unspecified)
    val ringOn = ring.copy(fontSize = m.sp(SIZE_RING_ON), fontWeight = Emphasis)
    /** The [LauncherType.TimeMono] role, at its own size (30 sp on the watch). */
    val clock = LauncherType.TimeMono.copy(fontSize = m.displaySp(CLOCK_SIZE), lineHeight = TextUnit.Unspecified)
    val clockBig = clock.copy(fontSize = m.displaySp(CLOCK_SIZE_BIG))
    /** Ambient: the light cut, bigger. It reads from further away and lights fewer pixels per stroke. */
    val clockAmbient = clock.copy(fontWeight = FontWeight.Light, fontSize = m.displaySp(CLOCK_SIZE_AMBIENT))
    val ambientDate = date.copy(fontSize = m.sp(SIZE_AMBIENT_DATE))
    val ambientLine = sub.copy(fontSize = m.sp(SIZE_AMBIENT_LINE))
    val corner6 = RoundedCornerShape(m.dp(6f))
    val corner8 = RoundedCornerShape(m.dp(8f))
    val stroke1Round = Stroke(m.px(1f), cap = StrokeCap.Round)
    val stroke15 = Stroke(m.px(1.5f))
    val stroke2Round = Stroke(m.px(2f), cap = StrokeCap.Round)
    val stroke3 = Stroke(m.px(3f))
    val stroke3Round = Stroke(m.px(3f), cap = StrokeCap.Round)
}

private const val ADVANCE_SAMPLE = "00000000000000000000"

/** The measured advance of one character of each monospaced style: what fits is counted, not guessed. */
@Immutable
private data class Chars(val small: Float, val title: Float, val command: Float, val list: Float, val card: Float)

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
    sunset = r.getString(R.string.style_terminal_sunset),
    sunrise = r.getString(R.string.style_terminal_sunrise),
    sunriseNext = r.getString(R.string.style_terminal_sunrise_next),
    charging = r.getString(R.string.style_terminal_charging),
    low = r.getString(R.string.style_terminal_low),
    wifi = r.getString(R.string.style_terminal_wifi),
    tailscale = r.getString(R.string.style_terminal_tailscale),
    noNetwork = r.getString(R.string.style_terminal_no_network),
    noPermissionShort = r.getString(R.string.style_terminal_no_permission_short),
    rootOpen = r.getString(R.string.style_terminal_root_open),
    rootUnknown = r.getString(R.string.style_terminal_root_unknown),
    labelSky = r.getString(R.string.style_terminal_label_sky),
    labelBattery = r.getString(R.string.style_terminal_label_battery),
    labelSteps = r.getString(R.string.style_terminal_label_steps),
    labelNet = r.getString(R.string.style_terminal_label_net),
    labelRoot = r.getString(R.string.style_terminal_label_root),
    labelClaude = r.getString(R.string.style_terminal_label_claude),
    without = r.getString(R.string.style_terminal_without),
    nor = r.getString(R.string.style_terminal_nor),
    agoPrefix = r.getString(R.string.style_terminal_ago_prefix),
    yesterday = r.getString(R.string.style_terminal_yesterday),
    up = r.getString(R.string.style_terminal_up),
    down = r.getString(R.string.style_terminal_down),
    styles = r.getString(R.string.style_terminal_styles),
    styleName = r.getString(R.string.style_terminal_style_name),
    stylesLine = r.getString(R.string.style_terminal_styles_line),
    stylesCurrent = r.getString(R.string.style_terminal_styles_current),
    neverOpened = r.getString(R.string.style_terminal_never_opened),
    openedOnce = r.getString(R.string.style_terminal_opened_once),
    openedMany = r.getString(R.string.style_terminal_opened_many),
    tunnelDown = r.getString(R.string.style_terminal_tunnel_down),
    open = r.getString(R.string.style_terminal_open),
    change = r.getString(R.string.style_terminal_change),
    matches = r.getString(R.string.style_terminal_matches),
    end = r.getString(R.string.style_terminal_end),
)

/** The open card: what it says and where its parts go. */
@Immutable
private data class CardModel(
    val command: Command,
    val note: Span?,
    val titleLines: Int,
    val lines: Pair<String, String>,
    val action: String,
    val layout: CardLayout,
)

private fun cardModel(command: Command, s: TerminalStrings, m: Metrics, chars: Chars): CardModel {
    val note = noteOf(command, s)
    val noteWidth = if (note == null) 0f else note.text.length * chars.small + m.px(8f)
    val titleChars = monoCapacity(m.px(CARD_TEXT_W) - noteWidth, chars.command)
    val titleLines = lineCount(command.name, titleChars)
    return CardModel(
        command, note, titleLines,
        detailOf(command, s, monoCapacity(m.px(CARD_TEXT_W), chars.card)),
        actionLabel(command, s),
        cardLayout(titleLines, m.typeScale),
    )
}

/** Only read while the apps are showing, where the home bands do not matter. */
private val NoHome = HomeZones(statusTop = 170f, appsTop = 268f)

/**
 * The whole style. [initialNav] is where it starts: always the day in the app; the screenshot
 * tests use it to render each state of the apps view directly.
 */
@Composable
internal fun TerminalScreen(
    state: LauncherState,
    actions: LauncherActions,
    modifier: Modifier = Modifier,
    initialNav: Nav = Nav(),
) {
    val strings = rememberStrings()
    val commands = remember(state.apps, state.tech.tailscaleIp, strings) {
        buildCommands(state.apps, state.tech, strings)
    }
    var rawNav by remember { mutableStateOf(initialNav) }
    // The always-on screen is the day, whatever was open when the wrist went down.
    val nav = remember(rawNav, commands, state.ambient) { if (state.ambient) Nav() else rawNav.reconcile(commands) }
    val spin = remember { SpinDetector() }
    val view = LocalView.current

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
    // A fast spin lists the group; once the bezel rests the command opens. One timer, no animation.
    LaunchedEffect(nav) {
        if (nav.spinning) {
            delay(SETTLE_MILLIS)
            rawNav = currentNav.settle()
        }
    }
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
            // The steps row is the one that can be missing for lack of a permission.
            Hit.Status -> if (currentState.steps == null && !currentState.permissions.activity) {
                currentActions.requestPermissions()
            } else {
                currentActions.refresh()
            }
            Hit.Prompt -> rawNav = at.back()
            Hit.Clear -> rawNav = at.clearFilter()
            Hit.Open -> list.getOrNull(at.selected)?.let { activate(it, currentActions) } ?: return
            is Hit.Row -> {
                val index = at.selected + hit.offset
                when {
                    hit.offset == 0 -> list.getOrNull(index)?.let { activate(it, currentActions) } ?: return
                    index == -1 && at.filter == null -> rawNav = Nav()
                    // While a spin filters, the lines of other initials are not on screen.
                    at.spinning && list.getOrNull(index)?.initial != at.filter -> return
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
            .rotaryDetents(enabled = !state.ambient) { step ->
                rawNav = currentNav.detent(step, spin.isFast(step, SystemClock.uptimeMillis()), currentCommands)
            },
        contentAlignment = Alignment.Center,
    ) {
        val system = LocalDensity.current
        val side = min(constraints.maxWidth, constraints.maxHeight)
        val m = remember(side, system.density, system.fontScale) { Metrics(side, system.density, system.fontScale) }
        val look = remember(m) { Look(m) }
        // [Metrics] has already applied the font scale, once and evenly, so the content is composed
        // without one. (Converting to sp and letting the system scale back was tried first: at a
        // font scale of 1.3 the 16-unit title grew and the 13-unit rows did not.)
        val flat = remember(system.density) { Density(system.density, 1f) }
        CompositionLocalProvider(LocalDensity provides flat) {
            val measurer = rememberTextMeasurer(cacheSize = 0)
            val chars = remember(look) {
                // A run, not one character: the tracking between characters is part of the advance,
                // and a single measured character is rounded to a whole pixel.
                fun advance(style: TextStyle) = measurer.measure(ADVANCE_SAMPLE, style).size.width.toFloat() / ADVANCE_SAMPLE.length
                Chars(advance(look.small), advance(look.title), advance(look.commandOn), advance(look.list), advance(look.cardLine))
            }
            val condition = state.weather?.condition?.let { stringResource(it.labelRes) }
            val home = if (nav.screen != Screen.HOME) null else remember(
                state.now, state.events, state.permissions, state.weather, state.daylight, state.battery,
                state.steps, state.tech, state.claude, condition, strings, m, chars,
            ) {
                homeModel(
                    state, condition, strings, m.typeScale,
                    valueChars = monoCapacity(m.px(HOME_RIGHT - STAT_VALUE_X), chars.small),
                    titleChars = monoCapacity(m.px(HOME_RIGHT - HOME_TEXT_X), chars.title),
                )
            }
            val selected = commands.getOrNull(nav.selected)
            val card = if (!nav.detail || selected == null) null else remember(selected, strings, m, chars) {
                cardModel(selected, strings, m, chars)
            }
            val currentHome by rememberUpdatedState(home)
            val currentCard by rememberUpdatedState(card)
            Box(
                Modifier
                    .size(m.dp(360f))
                    .pointerInput(m) {
                        detectTapGestures(onTap = { p ->
                            if (currentState.ambient) return@detectTapGestures
                            val zones = currentHome?.let { homeZones(it.layout) } ?: NoHome
                            val cardBottom = currentCard?.layout?.bottom ?: 0f
                            onHit(hitTest(p.x / m.unitPx, p.y / m.unitPx, currentNav, zones, cardBottom))
                        })
                    }
                    .pointerInput(m) {
                        // One line per row dragged; dragging up goes down the list, like scrolling.
                        val rows = DetentAccumulator(m.px(ROW_PITCH), idleResetMillis = Long.MAX_VALUE)
                        detectVerticalDragGestures(onDragStart = { rows.reset() }) { change, dragAmount ->
                            val steps = rows.add(-dragAmount, change.uptimeMillis)
                            if (steps != 0 && !currentState.ambient) {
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
                when {
                    home != null && state.ambient -> AmbientScreen(state, home, strings, m, look)
                    home != null -> HomeScreen(state, home, m, look)
                    else -> AppsScreen(state, nav, commands, card, strings, m, look, chars)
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

/** The block cursor after the prompt. */
@Composable
private fun Cursor(m: Metrics, width: Float = 9f, height: Float = 17f, color: Color = Ink.Amber) {
    Box(Modifier.padding(start = m.dp(2f)).size(m.dp(width), m.dp(height)).background(color))
}

/** The same cursor, blinking: only while something is on its way, so it never runs for long. */
@Composable
private fun BlinkingCursor(m: Metrics) {
    var on by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(BLINK_MILLIS)
            on = !on
        }
    }
    Cursor(m, width = 8f, height = 15f, color = if (on) Ink.Amber else Color.Transparent)
}

private const val BLINK_MILLIS = 530L

// ---------------------------------------------------------------------------------------------
// 1 · Home
// ---------------------------------------------------------------------------------------------

/*
 * The clock is the hero: nothing else on the screen is half its size. Its figures are lining and
 * tabular (every digit at full height and of one width), and stand as tall as the ones the
 * layout was drawn around, so the clock fills the same box.
 */
private const val CLOCK_SIZE = 56.25f
private const val CLOCK_SIZE_BIG = 70f
private const val CLOCK_SIZE_AMBIENT = 60f

/** The daylight arc: a little in from the edge, so the raised bezel does not hide it on a tilted wrist. */
private const val ARC_RADIUS = 169f
/** Canvas degrees (0 at 3 o'clock): from 10 to 2 o'clock, ending well above the next-event bar. */
private const val ARC_START = -145f
private const val ARC_SWEEP = 110f
/** Left edge of the home text, right of the event bar; and the right limit of every home line. */
private const val HOME_X = 55f
private const val HOME_TEXT_X = 69f
private const val HOME_RIGHT = 330f
private const val STAT_VALUE_X = 117f

/**
 * Today's daylight over the clock: sunrise at the left end, sunset at the right, the sun on it.
 * Before dawn the sun waits, hollow, at the left end of a faint trace. After sunset there is
 * nothing to show and nothing is drawn.
 */
@Composable
private fun DaylightArc(state: LauncherState, m: Metrics, look: Look) {
    val time = state.now.toLocalTime()
    val phase = remember(time, state.daylight) { sunPhase(time, state.daylight) }
    if (phase == null || phase == SunPhase.NIGHT) return
    val progress = remember(time, state.daylight) { sunProgress(time, state.daylight) ?: 0f }
    Canvas(Modifier.fillMaxSize()) {
        val r = m.px(ARC_RADIUS)
        val topLeft = Offset(center.x - r, center.y - r)
        val arc = Size(r * 2f, r * 2f)
        if (phase == SunPhase.BEFORE_DAWN) {
            drawArc(Ink.Track, ARC_START, ARC_SWEEP, false, topLeft, arc, style = look.stroke1Round)
            val sun = RoundScreen.polar(center, r, ARC_START + 90f)
            drawCircle(LauncherColors.Black, m.px(5f), sun)
            drawCircle(Ink.Dim, m.px(3.5f), sun, style = look.stroke15)
            return@Canvas
        }
        val gone = ARC_SWEEP * progress
        if (gone > 0f) drawArc(Ink.Track, ARC_START, gone, false, topLeft, arc, style = look.stroke2Round)
        drawArc(Ink.Amber, ARC_START + gone, ARC_SWEEP - gone, false, topLeft, arc, style = look.stroke2Round)
        drawCircle(Ink.Amber, m.px(4f), RoundScreen.polar(center, r, ARC_START + gone + 90f))
    }
}

@Composable
private fun BoxScope.HomeScreen(state: LauncherState, home: HomeModel, m: Metrics, look: Look) {
    val time = state.now.toLocalTime()
    val today = state.now.toLocalDate()
    val date = remember(today) { Es.shortDate(today) }
    val clock = remember(time.hour, time.minute) { Es.time(time) }
    val layout = home.layout

    DaylightArc(state, m, look)
    Line(date, look.date, Ink.Dim, Modifier.at(m, HOME_X, layout.dateTop - DATE_RISE, 250f, layout.dateHeight + DATE_RISE), TextAlign.Center)
    Clock(clock, if (layout.bigClock) look.clockBig else look.clock, Ink.Text, Modifier.at(m, 20f, layout.clockTop, 320f, layout.clockBox))

    // Next event, or its empty state. The bar takes the accent when there is something to do
    // about it: an event coming, or a permission to grant.
    val next = home.next
    val title = remember(next) {
        buildAnnotatedString {
            if (next.time != null) withStyle(SpanStyle(color = Ink.Amber)) { append(next.time + " ") }
            val color = when (next.kind) {
                NextKind.EVENT -> Ink.Text
                NextKind.FREE -> Ink.Soft
                NextKind.NO_PERMISSION, NextKind.SILENT -> Ink.Dim
            }
            withStyle(SpanStyle(color = color)) { append(next.title) }
        }
    }
    val bar = if (next.kind == NextKind.EVENT || next.kind == NextKind.NO_PERMISSION) Ink.Amber else Ink.Faint
    val eventRight = rightEdge(layout.eventTop, layout.eventBottom, HOME_RIGHT)
    Box(Modifier.at(m, HOME_X, layout.eventTop, 2f, layout.eventBottom - layout.eventTop).background(bar))
    Block(title, look.title, home.titleLines, Modifier.at(m, HOME_TEXT_X, layout.titleTop, eventRight - HOME_TEXT_X, layout.titleHeight))
    Fit(next.sub, look.sub, Modifier.at(m, HOME_TEXT_X, layout.subTop, eventRight - HOME_TEXT_X, layout.subHeight))

    // Status rows: label and value, each line as wide as the round screen allows at its height.
    home.rows.forEachIndexed { index, row ->
        val y = layout.statusTop + layout.rowHeight * index
        val right = rightEdge(y, y + layout.rowHeight, HOME_RIGHT)
        if (row.kind == RowKind.MISSING) {
            Fit(row.value, look.small, Modifier.at(m, HOME_X, y, right - HOME_X, layout.rowHeight))
        } else {
            Line(row.label, look.small, Ink.Dim, Modifier.at(m, HOME_X, y, STAT_VALUE_X - HOME_X, layout.rowHeight))
            Fit(row.value, look.small, Modifier.at(m, STAT_VALUE_X, y, right - STAT_VALUE_X, layout.rowHeight))
        }
    }

    // The signature: a prompt waiting on the status column. No instructions; the owner knows the bezel.
    val promptTop = layout.promptTop
    if (promptTop != null) {
        Row(Modifier.at(m, HOME_X, promptTop, 60f, layout.rowHeight), verticalAlignment = Alignment.CenterVertically) {
            Line("$", look.small, Ink.Amber)
            Cursor(m, width = 8f, height = 15f)
        }
    }
}

/**
 * Always-on, the face the watch wears most of the day: its own composition, not the home screen
 * with rows removed. The clock in the middle, the date over it, and under it the next event
 * (only if there is one) and the battery (only if it is low or charging). No arc, no bar, no
 * fills; the whole face moves a couple of pixels every minute.
 */
@Composable
private fun BoxScope.AmbientScreen(state: LauncherState, home: HomeModel, strings: TerminalStrings, m: Metrics, look: Look) {
    val time = state.now.toLocalTime()
    val today = state.now.toLocalDate()
    val date = remember(today) { Es.shortDate(today) }
    val clock = remember(time.hour, time.minute) { Es.time(time) }
    val shift = remember(time.minute) { ambientShift(time.minute) }
    val dx = shift.first.toFloat()
    val dy = shift.second.toFloat()

    Line(date, look.ambientDate, Ink.Dim, Modifier.at(m, 55f + dx, 82f + dy, 250f, 24f), TextAlign.Center)
    Clock(clock, look.clockAmbient, Ink.AmbientClock, Modifier.at(m, 20f + dx, 112f + dy, 320f, 70f))

    // Under the clock, one line each and only when there is something to say: the event, then
    // the battery. With no event the battery takes its place, so the face never has a hole.
    var slot = AMBIENT_FIRST_LINE
    val next = home.next
    if (next.live) {
        val line = remember(next) {
            FitLine(lead = listOfNotNull(next.time?.let { Span("$it ", Tone.AMBER) }), flex = Span(next.title, Tone.DIM))
        }
        // 300 units, centred as before: the 26 characters the line held at the smaller size.
        Fit(line, look.ambientLine, Modifier.at(m, 30f + dx, slot + dy, 300f, AMBIENT_LINE), centred = true, color = { it.ambient })
        slot += AMBIENT_LINE + 10f
    }
    val battery = remember(state.battery, strings) { ambientBattery(state, strings) }
    if (battery != null) {
        val line = remember(battery, strings) { FitLine(lead = listOf(Span(strings.labelBattery + " ", Tone.DIM)) + battery) }
        Fit(line, look.ambientLine, Modifier.at(m, 55f + dx, slot + dy, 250f, AMBIENT_LINE), centred = true, color = { it.ambient })
    }
}

private const val AMBIENT_FIRST_LINE = 194f
private const val AMBIENT_LINE = 24f

// ---------------------------------------------------------------------------------------------
// 2 · Apps as commands, 3 · filter and detail
// ---------------------------------------------------------------------------------------------

private const val LIST_X = 65f
private const val LIST_W = 230f
/** Where the names start, in the list and in everything aligned with it. */
private const val LIST_TEXT_X = LIST_X + 22f

/*
 * The prompt line sits inside the circle the ring letters are drawn on: low and narrow enough
 * that no letter comes within 24 units of it, however many initials there are.
 */
private const val PROMPT_LEFT = 95f
private const val PROMPT_RIGHT = 265f
private const val PROMPT_TOP = 50f
private const val PROMPT_HEIGHT = 24f
/** The amber mark and the trail run just inside the edge; the letters sit inside them. */
private const val RING_RADIUS = 173f
private const val RING_LETTER_RADIUS = 163f
/** The trail is drawn in pieces of about this many degrees, each a little stronger than the last. */
private const val TRAIL_PIECE = 3f
private const val TRAIL_ALPHA = 0.45f

private const val CARD_TEXT_X = CARD_X + CARD_PAD + 12f
private const val CARD_TEXT_W = CARD_W - 2f * CARD_PAD - 12f

@Composable
private fun BoxScope.AppsScreen(
    state: LauncherState,
    nav: Nav,
    commands: List<Command>,
    card: CardModel?,
    strings: TerminalStrings,
    m: Metrics,
    look: Look,
    chars: Chars,
) {
    val selected = commands.getOrNull(nav.selected) ?: return
    val loading = state.apps.isEmpty()
    val initials = remember(commands) { ringInitials(commands) }
    val ringIndex = initials.indexOf(selected.initial).coerceAtLeast(0)
    // The trail belongs to the turn: it is there while the bezel spins and gone once it rests.
    val trail = remember(nav.spinning, nav.trailFrom, nav.trailClockwise, ringIndex, initials) {
        val from = if (nav.spinning) nav.trailFrom?.let { initials.indexOf(it) } ?: -1 else -1
        if (from < 0) null else trailArc(from, ringIndex, initials.size, nav.trailClockwise)
    }
    Ring(initials, ringIndex, trail, m, look)

    // The prompt: what is "typed", and on the right what that leaves.
    val typed = remember(selected.initial, nav.filter) { " " + promptText(nav, selected.initial) }
    val counter = remember(nav, commands, loading, strings) { counter(nav, commands, loading, strings) }
    Row(
        Modifier.at(m, PROMPT_LEFT, PROMPT_TOP, PROMPT_RIGHT - PROMPT_LEFT, PROMPT_HEIGHT),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Line("$", look.prompt, Ink.Amber)
        Line(typed, look.prompt, Ink.Text)
        Cursor(m)
        Spacer(Modifier.weight(1f))
        if (counter != null) Line(counter.text, look.prompt, counter.tone.color)
    }

    if (card != null) {
        Detail(card, m, look)
        return
    }
    // The list: every command, or while a fast spin is filtering only those of its initial.
    val group = remember(nav.filter, commands) { nav.filter?.let { groupRange(commands, it) } }
    for (offset in -(VISIBLE_ROWS / 2)..VISIBLE_ROWS / 2) {
        val index = nav.selected + offset
        val on = offset == 0
        val height = if (on) SELECTED_ROW_HEIGHT else ROW_HEIGHT
        val y = LIST_CENTER + ROW_PITCH * offset - height / 2f
        val aside = Modifier.at(m, LIST_TEXT_X, y, LIST_W - 32f, height)
        when {
            index in commands.indices && (group == null || index in group) -> {
                val command = commands[index]
                CommandRow(
                    command, remember(command, strings) { noteOf(command, strings) }, m, look,
                    Modifier.at(m, LIST_X, y, LIST_W, height),
                    padStart = 22f, padEnd = 10f, chevronX = 7f,
                    selected = on, boxed = on, nameLines = if (on) 2 else 1, alpha = rowAlpha(offset),
                    nameStyle = if (on) look.listOn else look.list, chevronStyle = look.chevronList,
                )
            }
            group != null -> Unit
            // One line above the first command leads back to the day.
            index == -1 -> Row(aside, verticalAlignment = Alignment.CenterVertically) {
                UpArrow(m, look, chars.list)
                Line(stringResource(R.string.style_terminal_back_home), look.list, Ink.Dim)
            }
            // The app list has not arrived yet: say so instead of showing a lonely command.
            loading -> if (offset == 1) {
                Row(aside, verticalAlignment = Alignment.CenterVertically) {
                    Line(stringResource(R.string.style_terminal_loading_apps), look.small, Ink.Dim)
                    BlinkingCursor(m)
                }
            }
            // And one under the last says that this is all of them.
            index == commands.size -> Line("— " + strings.end.format(commands.size), look.small, Ink.Dim, aside)
        }
    }
}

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

/**
 * The ring: one letter per initial, the current one in amber with a mark behind it, and while
 * the bezel spins fast a trail that fades towards where the spin started.
 */
@Composable
private fun Ring(initials: List<Char>, selected: Int, trail: ArcSpan?, m: Metrics, look: Look) {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    // Measured once per list: the draw block below only places them.
    val letters = remember(initials, look) { initials.map { measurer.measure(it.toString(), look.ring) } }
    val current = remember(initials, selected, look) {
        initials.getOrNull(selected)?.let { measurer.measure(it.toString(), look.ringOn) }
    }
    val count = initials.size
    val half = ringHalfSweep(count)
    val angle = ringAngle(selected, count)
    // The letters are drawn, not composed: this is all a screen reader gets of them.
    val spoken = initials.getOrNull(selected)?.let { stringResource(R.string.style_terminal_ring_description, it.toString(), selected + 1, count) }
    Canvas(Modifier.fillMaxSize().semantics { if (spoken != null) contentDescription = spoken }) {
        val r = m.px(RING_RADIUS)
        val topLeft = Offset(center.x - r, center.y - r)
        val arc = Size(r * 2f, r * 2f)
        if (trail != null) {
            val pieces = max(1, (abs(trail.sweep) / TRAIL_PIECE).roundToInt())
            val piece = trail.sweep / pieces
            for (i in 0 until pieces) {
                drawArc(
                    Ink.Amber.copy(alpha = TRAIL_ALPHA * (i + 1) / pieces),
                    trail.start - 90f + piece * i, piece, false, topLeft, arc, style = look.stroke3,
                )
            }
        }
        drawArc(Ink.Amber, angle - half - 90f, half * 2f, false, topLeft, arc, style = look.stroke3Round)
        val letterRadius = m.px(RING_LETTER_RADIUS)
        for (i in 0 until count) {
            val on = i == selected && current != null
            val layout = if (on) current!! else letters[i]
            val p = RoundScreen.polar(center, letterRadius, ringAngle(i, count))
            drawText(
                layout,
                color = if (on) Ink.Amber else Ink.RingLetter.fade(ringLetterAlpha(ringDistance(i, selected, count))),
                topLeft = Offset(p.x - layout.size.width / 2f, p.y - layout.size.height / 2f),
            )
        }
    }
}

/** One command line: "› name            note". Selected, a long name may take [nameLines] lines. */
@Composable
private fun CommandRow(
    command: Command,
    note: Span?,
    m: Metrics,
    look: Look,
    modifier: Modifier,
    padStart: Float,
    padEnd: Float,
    chevronX: Float,
    selected: Boolean,
    boxed: Boolean,
    nameLines: Int,
    alpha: Float,
    nameStyle: TextStyle = if (selected) look.commandOn else look.command,
    chevronStyle: TextStyle = look.chevron,
) {
    val box = if (boxed) {
        modifier.background(Ink.Selection, look.corner8).border(m.dp(1f), Ink.SelectionBorder, look.corner8)
    } else {
        modifier
    }
    Box(box) {
        if (selected) {
            Line("›", chevronStyle, Ink.Amber, Modifier.align(Alignment.CenterStart).absoluteOffset(x = m.dp(chevronX)))
        }
        Row(
            Modifier.fillMaxSize().padding(start = m.dp(padStart), end = m.dp(padEnd)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = command.name,
                // Unbounded, as [Block]: two 25-unit lines are 50 of the 52 units of the selected
                // box, but the font's own ascent and descent on the outer lines add to that, and
                // a text that does not fit its height loses its second line to the ellipsis.
                modifier = Modifier.weight(1f).wrapContentHeight(Alignment.CenterVertically, unbounded = true),
                color = (if (selected) Ink.SelectionText else Ink.Soft).fade(alpha),
                overflow = TextOverflow.Ellipsis,
                softWrap = nameLines > 1,
                maxLines = nameLines,
                style = nameStyle,
            )
            if (note != null) {
                Line(
                    note.text, look.small,
                    // Selected, the datum takes the accent; unless it says that something is wrong.
                    // It is the smallest text of the row and does not recede with the name: a
                    // warning two lines away must read as well as one next to the selection.
                    if (selected && note.tone != Tone.WARN) Ink.Amber else note.tone.color,
                    Modifier.padding(start = m.dp(8f)),
                )
            }
        }
    }
}

/**
 * The selected command as a card: its whole name, what is known about it, and one button as
 * wide as the card. The card is a single target; going back is the back button's job, and the
 * line under the card says so (and does it, if tapped).
 */
@Composable
private fun BoxScope.Detail(card: CardModel, m: Metrics, look: Look) {
    val layout = card.layout
    Box(
        Modifier.at(m, CARD_X, CARD_TOP, CARD_W, layout.bottom - CARD_TOP)
            .background(Ink.Selection, look.corner8)
            .border(m.dp(1f), Ink.SelectionBorder, look.corner8),
    )
    CommandRow(
        card.command, card.note, m, look,
        Modifier.at(m, CARD_X + CARD_PAD, CARD_TOP + 2f, CARD_W - 2f * CARD_PAD, layout.titleHeight),
        padStart = 12f, padEnd = 0f, chevronX = -3f,
        selected = true, boxed = false, nameLines = card.titleLines, alpha = 1f,
    )
    // A tunnel without an address is the news of this card, not a footnote.
    Line(card.lines.first, look.cardLine, Ink.Soft, Modifier.at(m, CARD_TEXT_X, layout.linesTop, CARD_TEXT_W, layout.lineHeight))
    Line(card.lines.second, look.cardLine, Ink.Dim, Modifier.at(m, CARD_TEXT_X, layout.linesTop + layout.lineHeight, CARD_TEXT_W, layout.lineHeight))
    Box(
        Modifier.at(m, CARD_X + CARD_PAD, layout.buttonTop, CARD_W - 2f * CARD_PAD, CARD_BUTTON).background(Ink.Amber, look.corner6),
        contentAlignment = Alignment.Center,
    ) {
        Line(card.action, look.action, Ink.OnAmber)
    }
    Line(
        stringResource(R.string.style_terminal_hint_back), look.hint, Ink.Dim,
        Modifier.at(m, 60f, layout.bottom + 8f, 240f, 18f), TextAlign.Center,
    )
}
