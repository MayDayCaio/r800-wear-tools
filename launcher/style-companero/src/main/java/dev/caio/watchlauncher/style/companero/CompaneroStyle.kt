package dev.caio.watchlauncher.style.companero

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.em
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.MASCOT_GRID
import dev.caio.watchlauncher.core.ChosenMascot
import dev.caio.watchlauncher.core.MascotCell
import dev.caio.watchlauncher.core.MascotPose
import dev.caio.watchlauncher.core.RoundScreen
import dev.caio.watchlauncher.core.mascotFrame
import dev.caio.watchlauncher.core.night
import dev.caio.watchlauncher.core.rememberAppIcon
import dev.caio.watchlauncher.core.rememberMascotFrame
import dev.caio.watchlauncher.core.rotaryDetents
import kotlin.math.roundToInt

/**
 * "Compañero": the home of someone who works next to an assistant. The mascot of :core lives at
 * the bottom of the screen and always does what the sessions do; above it, the time, the date and
 * the one thing that matters now. The bezel goes on to the sessions, the agenda, the day and the apps.
 */
object CompaneroStyle : HomeStyle {
    override val key = "companero"
    override val nameRes = R.string.style_companero_name

    @Composable
    override fun Content(state: LauncherState, actions: LauncherActions, modifier: Modifier) =
        CompaneroScreen(state, actions, modifier)
}

/** Test tag of the root node. */
internal const val COMPANERO_TAG = "companero"

/** Finger travel, in design units, that counts as one bezel click when dragging up or down. */
private const val DRAG_PER_STEP = 56f

/**
 * The whole style. [initialNav] and [frozenFrame] exist for the screenshot tests: a view to open
 * on, and a mascot frame held still.
 */
@Composable
internal fun CompaneroScreen(
    state: LauncherState,
    actions: LauncherActions,
    modifier: Modifier = Modifier,
    initialNav: Nav = Nav(),
    frozenFrame: Int? = null,
) {
    val shape = navShape(state)
    var nav by remember { mutableStateOf(initialNav) }
    val current = (if (state.ambient) Nav() else nav).clamped(shape)

    // Home goes home; so does the always-on screen.
    val pressesAtStart = remember { state.homePresses }
    LaunchedEffect(state.homePresses) { if (state.homePresses != pressesAtStart) nav = Nav() }
    LaunchedEffect(state.ambient) { if (state.ambient) nav = Nav() }

    val view = LocalView.current
    val latestShape = rememberUpdatedState(shape)
    val ambient = rememberUpdatedState(state.ambient)
    // Reads the position when the click arrives, not the one of the last composition: two clicks
    // of the bezel inside one frame are two steps.
    val turn = remember(view) {
        { steps: Int ->
            if (!ambient.value) {
                val here = nav.clamped(latestShape.value)
                val next = here.moved(steps, latestShape.value)
                if (next != here) {
                    nav = next
                    // Only a click that moved something ticks: the line has two ends.
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
        }
    }
    val clock = rememberMascotFrame(running = !state.ambient && frozenFrame == null)
    val frame: () -> Int = if (frozenFrame != null) ({ frozenFrame }) else ({ clock.value })

    // What a screen reader says the view is, and where inside it the bezel stands.
    val title = stringResource(
        when (current.section) {
            Section.HOME -> R.string.style_companero_name
            Section.SESSIONS -> R.string.style_companero_sessions
            Section.AGENDA -> R.string.style_companero_agenda
            Section.DAY -> R.string.style_companero_day
            Section.APPS -> R.string.style_companero_apps
        },
    )
    val stops = shape.stops(current.section)
    val place = if (stops > 1) stringResource(R.string.style_companero_page_of, current.index + 1, stops) else null
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(LauncherColors.Black)
            .testTag(COMPANERO_TAG)
            .semantics {
                paneTitle = title
                if (place != null) stateDescription = place
            }
            .rotaryDetents(enabled = !state.ambient, haptic = false) { turn(it) },
    ) {
        val density = LocalDensity.current
        val sidePx = with(density) { minOf(maxWidth, maxHeight).toPx() }
        val m = remember(sidePx, density) { Metrics(sidePx, density) }
        Box(
            Modifier
                .align(Alignment.Center)
                .size(m.dp(CompaneroLayout.DESIGN))
                .pointerInput(m, state.ambient) {
                    if (state.ambient) return@pointerInput
                    var dragged = 0f
                    detectVerticalDragGestures(onDragStart = { dragged = 0f }) { _, amount ->
                        // Dragging up goes on, like pushing a list.
                        dragged -= amount
                        val steps = (dragged / m.px(DRAG_PER_STEP)).toInt()
                        if (steps != 0) {
                            dragged -= steps * m.px(DRAG_PER_STEP)
                            turn(steps)
                        }
                    }
                },
        ) {
            if (state.ambient) {
                AmbientView(state, m)
            } else {
                // A custom mascot pack keeps its own clock: it moves only when Tic would.
                CompositionLocalProvider(LocalMascotMoving provides (frozenFrame == null)) {
                    when (current.section) {
                        Section.HOME -> HomeView(state, actions, m, frame) { nav = it }
                        Section.SESSIONS -> SessionsView(state, actions, current.index, shape.sessionPages, m, frame)
                        Section.AGENDA -> AgendaView(state, actions, current.index, m, frame)
                        Section.DAY -> DayView(state, actions, m, frame)
                        Section.APPS -> AppsView(state, actions, current.index, m, frame)
                    }
                }
                PositionIndicator(current.section, current.index, stops, m)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Text that fits
// ---------------------------------------------------------------------------------------------

@Composable
private fun Words.resolve(): String = raw ?: stringResource(res, *args.toTypedArray())

/** A text as it will be drawn on one line: narrowed, made smaller or, last of all, cut. */
private data class Fitted(val text: AnnotatedString, val style: TextStyle) {
    /** False when the text had to be cut. */
    fun whole(original: String): Boolean = text.text == original.trim()
}

/**
 * [text] ready to draw: the font's "…" is three full stops wide apart, so it is set smaller, close
 * to the word it ends. Measured the way it is drawn.
 */
private fun marked(text: String): AnnotatedString {
    if (ELLIPSIS !in text) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        var at = text.indexOf(ELLIPSIS)
        while (at >= 0) {
            addStyle(ELLIPSIS_STYLE, at, at + ELLIPSIS.length)
            at = text.indexOf(ELLIPSIS, at + 1)
        }
    }
}

private val ELLIPSIS_STYLE = SpanStyle(fontSize = 0.7.em)

/**
 * [text] on one line no wider than [maxWidthPx]. Tried in order: each of [styles] (the wanted one
 * first, then smaller ones) at the width axis [from], then narrower; if nothing fits, the last
 * style at its narrowest with the text cut at a word and one "…". [keepEnd] cuts in the middle.
 */
@Composable
private fun fitted(
    text: String,
    styles: List<TextStyle>,
    maxWidthPx: Float,
    from: Float = 90f,
    keepEnd: Boolean = false,
    short: String? = null,
): Fitted {
    val measurer = rememberTextMeasurer(cacheSize = 8)
    return remember(text, styles, maxWidthPx, from, keepEnd, short) {
        fun fits(t: String, style: TextStyle) = measurer.measure(marked(t), style, maxLines = 1, softWrap = false).size.width <= maxWidthPx
        val candidates = styles.flatMap { style ->
            listOf(from, 82f, LauncherType.WIDTH_CONDENSED).filter { it <= from }.map { style.copy(fontFamily = LauncherType.sans(it)) }
        }
        val clean = text.trim()
        val whole = candidates.firstOrNull { fits(clean, it) }?.let { Fitted(marked(clean), it) }
        // Shorter words said whole beat longer ones cut.
        val shorter = if (whole == null && short != null) candidates.firstOrNull { fits(short, it) }?.let { Fitted(marked(short), it) } else null
        whole ?: shorter ?: candidates.last().let { style ->
            Fitted(marked(if (keepEnd) ellipsizedMiddle(clean) { fits(it, style) } else ellipsized(clean) { fits(it, style) }), style)
        }
    }
}

@Composable
private fun fitted(text: String, style: TextStyle, maxWidthPx: Float, from: Float = 90f, keepEnd: Boolean = false, short: String? = null): Fitted =
    fitted(text, listOf(style), maxWidthPx, from, keepEnd, short)

/** One line, already fitted: never wrapped, never cut by the layout. */
@Composable
private fun OneLine(fit: Fitted, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) {
    BasicText(fit.text, modifier, style = fit.style.copy(textAlign = align), maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
}

/**
 * One centred line in a slot [top]..[top]+[height] design units, never wider than the round screen
 * there. [spoken] = false when a button next to it already says these words to a screen reader.
 */
@Composable
private fun BoxScope.Line(
    text: String,
    top: Float,
    height: Float,
    style: TextStyle,
    m: Metrics,
    width: Float = CompaneroLayout.safeWidth(top, top + height),
    narrow: Boolean = false,
    keepEnd: Boolean = false,
    spoken: Boolean = true,
    from: Float = 90f,
    short: String? = null,
) {
    val fit = if (narrow) fitted(text, style, m.px(width), from, keepEnd, short) else Fitted(AnnotatedString(text), style)
    Box(
        Modifier.align(Alignment.TopCenter).offset(y = m.dp(top)).size(m.dp(width), m.dp(height)),
        contentAlignment = Alignment.Center,
    ) {
        OneLine(
            fit,
            Modifier.fillMaxWidth().wrapContentHeight(unbounded = true).then(if (spoken) Modifier else Modifier.clearAndSetSemantics { }),
            TextAlign.Center,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Shared pieces
// ---------------------------------------------------------------------------------------------

/** Whether the mascot may move: false while a picture holds a frame. */
private val LocalMascotMoving = staticCompositionLocalOf { true }

/**
 * The mascot on whole pixels: [left] and [top] in design units, [cellUnits] design units per cell.
 * A screen reader hears what it is doing: its pose is never the only place a state is told.
 */
@Composable
private fun BoxScope.MascotAt(pose: MascotPose, frame: () -> Int, left: Float, top: Float, cellUnits: Int, m: Metrics) {
    val doing = stringResource(R.string.style_companero_mascot, stringResource(poseLabel(pose)))
    Box(
        Modifier.align(Alignment.TopStart)
            .offset { IntOffset(m.px(left).roundToInt(), m.px(top).roundToInt()) }
            .semantics { contentDescription = doing },
    ) {
        ChosenMascot(pose = pose, frame = frame, palette = Ink.Mascot, pixelPx = m.cell(cellUnits), animate = LocalMascotMoving.current)
    }
}

/** A speech bubble beside the head of a mascot drawn at [left], [top]: where its "!" appears when it asks. */
@Composable
private fun BoxScope.Bubble(left: Float, top: Float, cellUnits: Int, m: Metrics) {
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        val cell = m.cell(cellUnits)
        sprite(Sprites.BUBBLE, cell, bubbleOrigin(m.px(left), m.px(top), cell), ink = Ink.Cream)
    }
}

/** The bubble ends where the head begins, a cell below the top of the mascot's grid. */
private fun bubbleOrigin(left: Float, top: Float, cell: Int): Offset =
    Offset(left + (BUBBLE_HEAD_COLUMN - Sprites.BUBBLE[0].length) * cell - cell / 2f, top + cell)

/** Grid column where the mascot's head starts (its left ear). */
private const val BUBBLE_HEAD_COLUMN = 4

/** A touch target without a ripple: what it opens is the answer. [description] names it for a screen reader. */
private fun Modifier.tap(description: String?, label: String?, onClick: (() -> Unit)?): Modifier =
    if (onClick == null) this
    else this
        .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
        .clickable(interactionSource = null, indication = null, onClickLabel = label, role = Role.Button, onClick = onClick)

/**
 * Where the bezel is. Along the top of the rim, five pips, one per view: the current one a long
 * bright pill. At the top a clockwise turn moves it left to right, the way the views are read.
 * A view with several stops of its own (pages of sessions or of the agenda, the apps) also draws
 * a short curved bar on the right edge; its thumb goes down as the bezel turns clockwise.
 */
@Composable
private fun BoxScope.PositionIndicator(section: Section, index: Int, stops: Int, m: Metrics) {
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = m.px(INDICATOR_RADIUS)
        val count = Section.entries.size
        Section.entries.forEachIndexed { i, each ->
            val angle = (i - (count - 1) / 2f) * INDICATOR_STEP
            if (each == section) {
                val sweep = Math.toDegrees(((PILL_LENGTH - PIP) / INDICATOR_RADIUS).toDouble()).toFloat()
                drawArc(
                    color = Ink.Terracotta,
                    startAngle = angle - 90f - sweep / 2f, sweepAngle = sweep, useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius), size = Size(radius * 2f, radius * 2f),
                    style = Stroke(m.px(PIP), cap = StrokeCap.Round),
                )
            } else {
                drawCircle(Ink.Clay, m.px(PIP / 2f), RoundScreen.polar(center, radius, angle))
            }
        }
        if (stops > 1) {
            val bar = m.px(SCROLL_RADIUS)
            val box = Offset(center.x - bar, center.y - bar)
            val boxSize = Size(bar * 2f, bar * 2f)
            val stroke = Stroke(m.px(SCROLL_WIDTH), cap = StrokeCap.Round)
            // Compose measures angles from 3 o'clock, clockwise: the bar is centred there.
            drawArc(Ink.Earth, -SCROLL_SWEEP / 2f, SCROLL_SWEEP, false, box, boxSize, style = stroke)
            val thumb = (SCROLL_SWEEP / stops).coerceAtLeast(SCROLL_THUMB_MIN)
            val start = -SCROLL_SWEEP / 2f + (SCROLL_SWEEP - thumb) * index.coerceIn(0, stops - 1) / (stops - 1)
            drawArc(Ink.Terracotta, start, thumb, false, box, boxSize, style = stroke)
        }
    }
}

private const val INDICATOR_RADIUS = 168f
private const val INDICATOR_STEP = 9f
private const val PIP = 8f
private const val PILL_LENGTH = 24f
private const val SCROLL_RADIUS = 170f
private const val SCROLL_WIDTH = 4f
private const val SCROLL_SWEEP = 44f
private const val SCROLL_THUMB_MIN = 9f

/**
 * The small title of a view, at the top. With [head], the mascot's head sits beside it, doing what
 * the sessions do, so the companion is on every view; [alert] adds the "!" of a session that needs the user.
 */
@Composable
private fun BoxScope.Header(text: String, m: Metrics, head: MascotPose? = null, frame: () -> Int = { 0 }, alert: Boolean = false) {
    val width = CompaneroLayout.safeWidth(HEADER_TOP + 4f, HEADER_TOP + HEADER_HEIGHT, margin = 12f)
    val crop = remember(head) { head?.let(::headCrop) }
    val headWidth = if (crop == null) 0f else crop.columns * HEAD_CELL + HEAD_GAP + if (alert) ALERT_WIDTH + ALERT_GAP else 0f
    val fit = fitted(text, m.type("header", Ink.Clay, width = 92f), m.px(width - headWidth), from = 92f)
    Row(
        Modifier.align(Alignment.TopCenter).offset(y = m.dp(HEADER_TOP)).size(m.dp(width), m.dp(HEADER_HEIGHT)),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (head != null && crop != null) {
            if (alert) {
                Alert(m, Modifier.offset(y = m.dp(-2f)))
                Spacer(Modifier.width(m.dp(ALERT_GAP)))
            }
            val doing = stringResource(R.string.style_companero_mascot, stringResource(poseLabel(head)))
            // Taller than the title's slot on purpose: the antenna stands above it.
            // A custom mascot is drawn whole in the head's box: it has no head to crop.
            ChosenMascot(
                pose = head, frame = frame,
                modifier = Modifier.wrapContentHeight(unbounded = true)
                    .offset(y = m.dp(-HEAD_RAISE))
                    .semantics { contentDescription = doing },
                animate = LocalMascotMoving.current,
                size = DpSize(m.dp(crop.columns * HEAD_CELL.toFloat()), m.dp(crop.rows * HEAD_CELL.toFloat())),
                // The header shows its own "!" beside the head ([Alert]).
                askMark = false,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val cell = m.cell(HEAD_CELL)
                    val drawing = mascotFrame(head, frame())
                    // The lamp is the only accent that belongs to the head: the two columns over the middle of the visor.
                    val middle = crop.left + crop.columns / 2
                    for (y in 0 until crop.rows) {
                        val row = drawing.rows[crop.top + y]
                        for (x in 0 until crop.columns) {
                            val gx = crop.left + x
                            val c = row[gx]
                            val mark = c == MascotCell.ACCENT || c == MascotCell.LIGHT
                            if (c == MascotCell.EMPTY || (mark && gx !in middle - 1..middle)) continue
                            drawRect(Ink.Mascot.colorOf(c), Offset((x * cell).toFloat(), (y * cell).toFloat()), Size(cell.toFloat(), cell.toFloat()))
                        }
                    }
                }
            }
            Spacer(Modifier.width(m.dp(HEAD_GAP)))
        }
        OneLine(fit, Modifier.wrapContentHeight(unbounded = true))
    }
}

private const val HEADER_TOP = 30f
private const val HEADER_HEIGHT = 34f
private const val HEAD_CELL = 3
private const val HEAD_GAP = 9f
/** The head is drawn this much above the middle of the title: its antenna is not part of its weight. */
private const val HEAD_RAISE = 5f
private const val ALERT_WIDTH = 8f
private const val ALERT_GAP = 6f

/** A pixel "!": someone needs you. As tall as two lines of a row. */
@Composable
private fun Alert(m: Metrics, modifier: Modifier = Modifier, scale: Float = 1f) {
    Canvas(modifier.size(m.dp(ALERT_WIDTH), m.dp(ALERT_HEIGHT * scale)).clearAndSetSemantics { }) {
        val w = size.width
        val dot = w
        drawRect(Ink.Ember, Offset.Zero, Size(w, size.height - dot - m.px(5f)))
        drawRect(Ink.Ember, Offset(0f, size.height - dot), Size(w, dot))
    }
}

private const val ALERT_HEIGHT = 30f

/** Mascot, a headline and a line under it: a view with one thing to say (an empty state, the only session, the only event). */
@Composable
private fun BoxScope.Hero(
    pose: MascotPose,
    frame: () -> Int,
    headline: String,
    detail: String,
    m: Metrics,
    headlineColor: Color = Ink.Cream,
    detailColor: Color = Ink.Clay,
    detailWeight: Int = 500,
    detailShort: String? = null,
    onClick: (() -> Unit)? = null,
    clickLabel: String? = null,
) {
    Box(Modifier.fillMaxSize().tap("$headline, $detail", clickLabel, onClick))
    // The button above already says both lines.
    val quiet = if (onClick != null) Modifier.clearAndSetSemantics { } else Modifier
    // A title too long for one line, even narrowed, takes two: this view has the room.
    val headlineStyle = m.type("headline", headlineColor, width = 86f)
    val measurer = rememberTextMeasurer(cacheSize = 4)
    val one = fitted(headline, headlineStyle, m.px(HERO_WIDTH), from = 86f)
    val fits = one.whole(headline)
    val twoLines = remember(headline, one, fits) {
        if (fits) null
        else {
            val style = one.style.copy(textAlign = TextAlign.Center)
            val box = Constraints(maxWidth = m.px(HERO_WIDTH_TWO_LINES).roundToInt())
            marked(ellipsized(headline) { measurer.measure(marked(it), style, constraints = box).lineCount <= 2 })
        }
    }
    // Two lines of headline need room: the whole block goes up, and the last line keeps clear of the round edge.
    val mascotTop = if (fits) HERO_MASCOT_TOP else HERO_MASCOT_TOP_TWO_LINES
    val textTop = if (fits) HERO_TEXT_TOP else HERO_TEXT_TOP_TWO_LINES
    val side = MASCOT_GRID * HERO_CELL
    val left = (CompaneroLayout.DESIGN - side) / 2f
    if (pose == MascotPose.WAVING) Bubble(left, mascotTop, HERO_CELL, m)
    MascotAt(pose, frame, left, mascotTop, HERO_CELL, m)
    val lineHeight = CompaneroType.size("headline").px * m.textScale * HERO_LINE
    val detailTop = textTop + (if (fits) 1 else 2) * lineHeight
    val detailWidth = CompaneroLayout.safeWidth(detailTop, detailTop + CompaneroType.size("detail").px * m.textScale * HERO_LINE).coerceAtMost(HERO_WIDTH)
    Column(
        Modifier.align(Alignment.TopCenter).offset(y = m.dp(textTop)).width(m.dp(HERO_WIDTH)).then(quiet),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (twoLines == null) {
            Box(Modifier.height(m.dp(lineHeight)), contentAlignment = Alignment.Center) {
                OneLine(one, Modifier.wrapContentHeight(unbounded = true), TextAlign.Center)
            }
        } else {
            Box(Modifier.size(m.dp(HERO_WIDTH_TWO_LINES), m.dp(2 * lineHeight)), contentAlignment = Alignment.Center) {
                BasicText(
                    twoLines, Modifier.fillMaxWidth().wrapContentHeight(unbounded = true),
                    style = one.style.copy(textAlign = TextAlign.Center, lineHeight = with(LocalDensity.current) { m.px(lineHeight).toSp() }),
                    maxLines = 2, overflow = TextOverflow.Clip,
                )
            }
        }
        Box(Modifier.height(m.dp(lineHeight)), contentAlignment = Alignment.Center) {
            OneLine(
                fitted(detail, m.type("detail", detailColor, weight = detailWeight), m.px(detailWidth), short = detailShort),
                Modifier.wrapContentHeight(unbounded = true), TextAlign.Center,
            )
        }
    }
}

private const val HERO_CELL = 5
private const val HERO_MASCOT_TOP = 72f
private const val HERO_TEXT_TOP = 188f
private const val HERO_MASCOT_TOP_TWO_LINES = 62f
private const val HERO_TEXT_TOP_TWO_LINES = 174f
private const val HERO_WIDTH = 300f
private const val HERO_WIDTH_TWO_LINES = 268f
/** Height of a hero line, in font sizes. */
private const val HERO_LINE = 1.14f

// ---------------------------------------------------------------------------------------------
// Home
// ---------------------------------------------------------------------------------------------

private object HomeLayout {
    const val DATE_TOP = 28f
    const val DATE_HEIGHT = 30f
    const val TIME_TOP = 54f
    const val TIME_HEIGHT = 76f
    const val HEADLINE_TOP = 130f
    const val HEADLINE_HEIGHT = 40f
    const val DETAIL_TOP = 169f
    const val DETAIL_HEIGHT = 34f
    /** The sessions in words, while the two lines above talk about the calendar. */
    const val STATUS_TOP = 199f
    const val STATUS_HEIGHT = 30f
    const val CELL = 5
    const val AMBIENT_CELL = 3
    const val MASCOT_TOP = 228f
    const val MASCOT_LEFT = (CompaneroLayout.DESIGN - MASCOT_GRID * CELL) / 2f
    /** Top of the two little shelves the furniture stands on, either side of the mascot. */
    const val SHELF_TOP = 304f
    const val SHELF_LEFT = 62f
    const val SHELF_RIGHT = 258f
    const val SHELF_CELLS = 8
    const val MOON_LEFT = 298f
    const val MOON_TOP = 232f
}

@Composable
private fun BoxScope.HomeView(state: LauncherState, actions: LauncherActions, m: Metrics, frame: () -> Int, go: (Nav) -> Unit) {
    val card = nowCard(state)
    val scene = scene(state)
    val urgent = card.kind == NowKind.PERMISSION || card.kind == NowKind.WAITING
    val onClick: (() -> Unit)? = when (card.action) {
        NowAction.OPEN_CLAUDE -> ({ claudeApp(state.apps)?.let(actions::launch) ?: go(Nav(Section.SESSIONS)) })
        NowAction.OPEN_AGENDA -> ({ go(Nav(Section.AGENDA)) })
        NowAction.GRANT -> actions::requestPermissions
        NowAction.NONE -> null
    }
    val label = when (card.action) {
        NowAction.OPEN_CLAUDE -> stringResource(R.string.style_companero_open_claude)
        NowAction.OPEN_AGENDA -> stringResource(R.string.style_companero_open_agenda)
        NowAction.GRANT -> stringResource(R.string.style_companero_grant_action)
        NowAction.NONE -> null
    }
    val headline = card.headline.resolve()
    val detail = card.detail.resolve()
    val status = homeStatus(state)?.resolve()
    val short = sessionLineShort(state)?.resolve()
    // The button says what it is about; the lines under it are then not read a second time.
    Box(Modifier.fillMaxSize().tap(listOfNotNull(headline, detail, status).joinToString(", "), label, onClick))
    val spoken = onClick == null

    Line(Es.shortDate(state.now.toLocalDate()), HomeLayout.DATE_TOP, HomeLayout.DATE_HEIGHT, m.type("date", Ink.Clay, width = 92f), m)
    Line(
        Es.time(state.now.toLocalTime()), HomeLayout.TIME_TOP, HomeLayout.TIME_HEIGHT,
        m.type("time", Ink.Cream, width = 88f, scaled = false), m,
    )
    Line(
        headline, HomeLayout.HEADLINE_TOP, HomeLayout.HEADLINE_HEIGHT,
        m.type("headline", if (urgent) Ink.Ember else Ink.Cream, width = 86f), m, narrow = true, spoken = spoken,
    )
    Line(
        detail, HomeLayout.DETAIL_TOP, HomeLayout.DETAIL_HEIGHT,
        m.type("detail", if (urgent) Ink.Cream else Ink.Clay), m, narrow = true, spoken = spoken,
        short = short.takeIf { card.kind == NowKind.FREE },
    )
    if (status != null) {
        // The sessions' colour: this line is theirs, the two above are the calendar's.
        Line(
            status, HomeLayout.STATUS_TOP, HomeLayout.STATUS_HEIGHT, m.type("detail", Ink.Terracotta, weight = 600), m,
            width = CompaneroLayout.safeWidth(HomeLayout.STATUS_TOP, HomeLayout.STATUS_TOP + HomeLayout.STATUS_HEIGHT, margin = 14f),
            narrow = true, spoken = spoken, short = short,
        )
    }
    Furniture(scene, m, frame)
    if (scene.bubble) Bubble(HomeLayout.MASCOT_LEFT, HomeLayout.MASCOT_TOP, HomeLayout.CELL, m)
    MascotAt(scene.pose, frame, HomeLayout.MASCOT_LEFT, HomeLayout.MASCOT_TOP, HomeLayout.CELL, m)
}

/** A desk lamp that is on while a session works, a mug that steams by day, a moon at night; lamp and mug each on its shelf. */
@Composable
private fun BoxScope.Furniture(scene: Scene, m: Metrics, frame: () -> Int) {
    // The steam changes shape a little more than once a second: this canvas is redrawn only then.
    val steamPhase by remember(frame) { derivedStateOf { frame() / 8 % Sprites.STEAM.size } }
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        val cell = m.cell(HomeLayout.CELL)
        val shelfTop = m.px(HomeLayout.SHELF_TOP).roundToInt().toFloat()
        val shelf = Size(HomeLayout.SHELF_CELLS * cell.toFloat(), (cell / 2f).roundToInt().toFloat())
        val leftShelf = m.px(HomeLayout.SHELF_LEFT).roundToInt().toFloat()
        val rightShelf = m.px(HomeLayout.SHELF_RIGHT).roundToInt().toFloat()
        drawRect(Ink.Umber, Offset(leftShelf, shelfTop), shelf)
        drawRect(Ink.Umber, Offset(rightShelf, shelfTop), shelf)

        val lampLeft = rightShelf + (cell / 2f).roundToInt()
        val lampTop = shelfTop - Sprites.LAMP.size * cell
        if (scene.lampOn) {
            // One soft halo around the bulb: a single gradient, nothing animated.
            val bulb = Offset(lampLeft + 3.5f * cell, lampTop + 4.5f * cell)
            val reach = 7f * cell
            drawCircle(Brush.radialGradient(listOf(Ink.Glow.copy(alpha = 0.30f), Color.Transparent), bulb, reach), reach, bulb)
        }
        sprite(
            Sprites.LAMP, cell, Offset(lampLeft, lampTop),
            ink = if (scene.lampOn) Ink.Ember else Ink.Umber,
            accent = if (scene.lampOn) Ink.Glow else Ink.Umber,
            second = Ink.Umber,
        )
        if (!scene.lampOn) {
            // Switched off, the shade still catches a little light along its rim: a lamp, not a block.
            drawRect(Ink.Cream.copy(alpha = 0.7f), Offset(lampLeft, lampTop + 4f * cell), Size(7f * cell, m.px(1f).coerceAtLeast(1f)))
        }

        val mugLeft = leftShelf + cell
        val mugTop = shelfTop - Sprites.MUG.size * cell
        sprite(Sprites.MUG, cell, Offset(mugLeft, mugTop), ink = if (scene.moon) Ink.Umber else Ink.Terracotta)
        if (scene.moon) {
            // Up on the right, over the lamp: the sky is not on the shelf with the mug.
            sprite(Sprites.MOON, cell, Offset(m.px(HomeLayout.MOON_LEFT), m.px(HomeLayout.MOON_TOP)), ink = Ink.Clay)
            val star = Size(cell / 2f, cell / 2f)
            drawRect(Ink.Clay, Offset(m.px(HomeLayout.MOON_LEFT - 16f).roundToInt().toFloat(), m.px(HomeLayout.MOON_TOP + 6f).roundToInt().toFloat()), star)
            drawRect(Ink.Umber, Offset(m.px(HomeLayout.MOON_LEFT + 22f).roundToInt().toFloat(), m.px(HomeLayout.MOON_TOP + 40f).roundToInt().toFloat()), star)
        } else {
            val steam = Sprites.STEAM[steamPhase]
            sprite(steam, cell, Offset(mugLeft, mugTop - (steam.size + 1) * cell), ink = Ink.Umber, accent = Ink.Umber)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Always-on
// ---------------------------------------------------------------------------------------------

/** Still, dim and sparse: the date, the time, one line and the mascot in outline, moved a little every minute. */
@Composable
private fun BoxScope.AmbientView(state: LauncherState, m: Metrics) {
    val (dx, dy) = ambientShift(state.now.minute)
    val scene = scene(state)
    Box(Modifier.fillMaxSize().offset { IntOffset(m.px(dx.toFloat()).roundToInt(), m.px(dy.toFloat()).roundToInt()) }) {
        Line(ambientDate(state), HomeLayout.DATE_TOP, HomeLayout.DATE_HEIGHT, m.type("date", Ink.Ambient, width = 92f), m)
        Line(
            Es.time(state.now.toLocalTime()), HomeLayout.TIME_TOP, HomeLayout.TIME_HEIGHT,
            m.type("time", Ink.Clay, width = 88f, scaled = false, weight = FontWeight.Light.weight), m,
        )
        Line(
            ambientLine(state).resolve(), HomeLayout.HEADLINE_TOP + 4f, HomeLayout.DETAIL_HEIGHT,
            m.type("ambient", Ink.Clay), m, width = CompaneroLayout.safeWidth(132f, 166f, margin = 26f), narrow = true,
            // Always condensed here: more of the line fits, and fewer pixels are lit to say it.
            keepEnd = ambientKeepsEnd(state), from = LauncherType.WIDTH_CONDENSED,
            short = sessionLineShort(state)?.resolve().takeIf { nowCard(state).kind == NowKind.FREE },
        )
        // On the floor it stands on in the home view, a size smaller: the always-on screen may only light so much.
        val cell = m.cell(HomeLayout.AMBIENT_CELL)
        val side = MASCOT_GRID * HomeLayout.AMBIENT_CELL
        val left = (CompaneroLayout.DESIGN - side) / 2f
        val top = HomeLayout.MASCOT_TOP + MASCOT_GRID * HomeLayout.CELL - side
        val doing = stringResource(R.string.style_companero_mascot, stringResource(poseLabel(scene.pose)))
        // Tic keeps this style's own ambient drawing; a custom mascot is its first frame, dimmed (:core).
        ChosenMascot(
            pose = scene.pose, frame = { 0 },
            modifier = Modifier.align(Alignment.TopStart)
                .offset { IntOffset(m.px(left).roundToInt(), m.px(top).roundToInt()) }
                .semantics { contentDescription = doing },
            pixelPx = cell, ambient = true,
        ) {
            Canvas(Modifier.fillMaxSize()) { ambientMascot(ambientSprite(scene.pose), cell) }
        }
        if (scene.bubble) {
            Canvas(
                Modifier.align(Alignment.TopStart)
                    .offset { IntOffset(m.px(left).roundToInt(), m.px(top).roundToInt()) }
                    .size(with(LocalDensity.current) { (MASCOT_GRID * cell).toDp() })
                    .clearAndSetSemantics { },
            ) {
                sprite(Sprites.BUBBLE_OUTLINE, cell, bubbleOrigin(0f, 0f, cell), ink = Ink.AmbientLine, accent = Ink.AmbientMark)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Lists
// ---------------------------------------------------------------------------------------------

private const val LIST_LEFT = 46f
private const val LIST_CENTER = 186f

private fun rowTop(index: Int, count: Int, pitch: Float): Float = LIST_CENTER - count * pitch / 2f + index * pitch

/** Width of a row at [top] from [LIST_LEFT]: the screen is round, so the middle rows are wider. */
private fun rowWidth(top: Float, height: Float): Float {
    val safe = CompaneroLayout.safeWidth(top + 14f, top + height - 14f)
    return (CompaneroLayout.DESIGN / 2f + safe / 2f - LIST_LEFT).coerceAtMost(292f)
}

/** A row [height] tall at [top], from the left margin of the lists; a touch target when it has an [onClick]. */
@Composable
private fun BoxScope.ListRow(
    top: Float,
    height: Float,
    m: Metrics,
    onClick: (() -> Unit)? = null,
    clickLabel: String? = null,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier.align(Alignment.TopStart)
            .offset(x = m.dp(LIST_LEFT), y = m.dp(top))
            .size(m.dp(rowWidth(top, height)), m.dp(height))
            .tap(null, clickLabel, onClick),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Two lines of a row, left aligned: each narrowed before it is cut, each in a box of its own height. */
@Composable
private fun TwoLines(first: Fitted, firstPitch: Float, second: Fitted, secondPitch: Float) {
    Column(Modifier.fillMaxWidth().wrapContentHeight(unbounded = true)) {
        FixedLine(first, firstPitch)
        FixedLine(second, secondPitch)
    }
}

/**
 * One line in a box [pitch] times its font size. Compose never makes a line shorter than the
 * font's natural height (about 1.3 here), which would push two lines out of a row.
 */
@Composable
private fun FixedLine(fit: Fitted, pitch: Float = LINE_PITCH) {
    val height = with(LocalDensity.current) { (fit.style.fontSize.toPx() * pitch).toDp() }
    Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.CenterStart) {
        OneLine(fit, Modifier.fillMaxWidth().wrapContentHeight(unbounded = true))
    }
}

private const val LINE_PITCH = 1.1f
/** A time label sits close over its title: what belongs together is closer than what does not. */
private const val LABEL_PITCH = 0.96f

// ---------------------------------------------------------------------------------------------
// Sessions
// ---------------------------------------------------------------------------------------------

/** Whether the header of a list view carries the "!": a session needs the user. */
private fun needsUser(pose: MascotPose) = pose == MascotPose.ASKING || pose == MascotPose.WAVING

@Composable
private fun BoxScope.SessionsView(state: LauncherState, actions: LauncherActions, page: Int, pages: Int, m: Metrics, frame: () -> Int) {
    val open: (() -> Unit)? = claudeApp(state.apps)?.let { app -> { actions.launch(app) } }
    val openLabel = stringResource(R.string.style_companero_open_claude)
    val title = stringResource(R.string.style_companero_sessions)
    val empty = sessionsEmpty(state.claudeState, state.night)
    if (empty != null) {
        // Nothing to open when there is nothing to see: the tap stays free.
        Header(title, m)
        Hero(empty.pose, frame, empty.headline.resolve(), empty.detail.resolve(), m)
        return
    }
    val rows = sessionRows(state, page)
    val pose = scene(state).pose
    if (pages == 1 && rows.size == 1) {
        // The usual case today: one session. It gets the whole view, and the mascot does what it does.
        val row = rows[0]
        Header(title, m)
        Hero(
            pose, frame, row.title.resolve(), row.status.resolve(), m,
            headlineColor = if (row.tone == Tone.URGENT) Ink.Ember else Ink.Cream,
            detailColor = if (row.tone == Tone.URGENT) Ink.Cream else Ink.Clay,
            onClick = open, clickLabel = openLabel, detailShort = row.short?.resolve(),
        )
        return
    }
    Header(title, m, head = pose, frame = frame, alert = needsUser(pose))
    // One button for the whole list: every row opens the same app, so none pretends to open its own session.
    Box(Modifier.fillMaxSize().tap(title, openLabel, open))
    val pitch = CompaneroLayout.rowPitch(m.textScale)
    rows.forEachIndexed { i, row ->
        val top = rowTop(i, rows.size, pitch)
        ListRow(top, pitch, m) {
            // Read before its words are: a "!" for the one that needs you, a bar for one at work, a dim bar at rest.
            when (row.tone) {
                Tone.URGENT -> Alert(m, scale = 1.4f * m.textScale)
                else -> Box(
                    Modifier.padding(horizontal = m.dp((ALERT_WIDTH - SESSION_BAR) / 2f))
                        .size(m.dp(SESSION_BAR), m.dp(46f * m.textScale))
                        .background(if (row.tone == Tone.BUSY) Ink.Terracotta else Ink.Umber),
                )
            }
            Spacer(Modifier.width(m.dp(SESSION_GAP)))
            val width = m.px(rowWidth(top, pitch) - ALERT_WIDTH - SESSION_GAP)
            val titleColor = when (row.tone) { Tone.URGENT -> Ink.Ember; Tone.BUSY -> Ink.Cream; Tone.QUIET -> Ink.Clay }
            val statusColor = if (row.tone == Tone.URGENT) Ink.Cream else Ink.Clay
            TwoLines(
                fitted(row.title.resolve(), m.type("rowTitle", titleColor, width = 88f), width, from = 88f), LINE_PITCH,
                fitted(row.status.resolve(), m.type("rowSub", statusColor), width, short = row.short?.resolve()), LINE_PITCH,
            )
        }
    }
}

private const val SESSION_BAR = 6f
private const val SESSION_GAP = 11f

// ---------------------------------------------------------------------------------------------
// Agenda
// ---------------------------------------------------------------------------------------------

@Composable
private fun BoxScope.AgendaView(state: LauncherState, actions: LauncherActions, page: Int, m: Metrics, frame: () -> Int) {
    val title = stringResource(R.string.style_companero_agenda)
    val agenda = agenda(state, page)
    val pose = scene(state).pose
    val empty = agenda.empty
    if (empty != null) {
        Header(title, m)
        Hero(
            empty.pose, frame, empty.headline.resolve(), empty.detail.resolve(), m,
            onClick = if (agenda.canGrant) actions::requestPermissions else null,
            clickLabel = stringResource(R.string.style_companero_grant_action),
        )
        return
    }
    val single = agenda.single
    if (single != null) {
        // One event gets the whole view, like one session does: what, and under it when.
        Header(title, m)
        Hero(
            dayScene(state).pose, frame, single.title, single.time.resolve(), m,
            detailColor = if (single.now) Ink.Ember else Ink.Terracotta, detailWeight = 600,
        )
        return
    }
    Header(title, m, head = pose, frame = frame, alert = needsUser(pose))
    val pitch = CompaneroLayout.rowPitch(m.textScale)
    agenda.rows.forEachIndexed { i, row ->
        val top = rowTop(i, agenda.rows.size, pitch)
        ListRow(top, pitch, m) {
            val width = m.px(rowWidth(top, pitch))
            TwoLines(
                fitted(row.time.resolve(), m.type("rowSub", if (row.now) Ink.Ember else Ink.Terracotta, width = 95f, weight = 600), width, from = 95f), LABEL_PITCH,
                fitted(row.title, m.type("rowTitle", Ink.Cream, width = 88f), width, from = 88f), LINE_PITCH,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The day
// ---------------------------------------------------------------------------------------------

private object DayLayout {
    const val TOP = 68f
    const val ROW = 64f
    /** Cell of the icons: nine cells make 45 units. */
    const val ICON_CELL = 5
    const val ICON = 45f
    const val GAP = 12f
    const val FIGURE_GAP = 10f
    const val MASCOT_CELL = 3
    const val MASCOT_TOP = 270f
    const val MASCOT_LEFT = (CompaneroLayout.DESIGN - MASCOT_GRID * MASCOT_CELL) / 2f
    /** The calm start of the idle loop: it breathes and blinks, and keeps its arms down under the umbrella. */
    const val CALM_FRAMES = 36
}

@Composable
private fun BoxScope.DayView(state: LauncherState, actions: LauncherActions, m: Metrics, frame: () -> Int) {
    Header(stringResource(R.string.style_companero_day), m)
    val rows = dayRows(state, state.weather?.condition?.let { stringResource(it.labelRes) })
    val grant = stringResource(R.string.style_companero_grant_action)
    // A low battery blinks, slowly: three steps of the mascot's clock on, three off.
    val blink by remember(frame) { derivedStateOf { frame() / 3 % 2 == 1 } }
    rows.forEachIndexed { i, row ->
        val top = DayLayout.TOP + i * DayLayout.ROW
        ListRow(top, DayLayout.ROW, m, if (row.grants) actions::requestPermissions else null, grant) {
            val known = row.value != null
            val level = if (row.icon == DayIcon.BATTERY) state.battery?.level else null
            Canvas(Modifier.size(m.dp(DayLayout.ICON)).clearAndSetSemantics { }) {
                val cell = m.cell(DayLayout.ICON_CELL)
                val dim = row.low && blink
                val ink = when {
                    !known -> Ink.Umber
                    row.low -> if (dim) Ink.Umber else Ink.Ember
                    else -> Ink.Cream
                }
                sprite(Sprites.day(row.icon), cell, Offset.Zero, ink = ink, accent = if (known) Ink.Terracotta else Ink.Umber)
                if (level != null) {
                    // The charge inside the battery: six cells wide when full, at least one while anything is left.
                    val cells = if (level <= 0) 0 else (level * 6 / 100f).roundToInt().coerceIn(1, 6)
                    drawRect(if (row.low) ink else Ink.Terracotta, Offset(cell.toFloat(), 3f * cell), Size(cells * cell.toFloat(), 3f * cell))
                }
            }
            Spacer(Modifier.width(m.dp(DayLayout.GAP)))
            val label = row.label.resolve()
            // The figure is large already: only the word next to it grows with the font scale.
            val figure = m.type("figure", if (row.low) Ink.Ember else Ink.Cream, width = 92f, scaled = false)
            val measurer = rememberTextMeasurer(cacheSize = 2)
            val figureWidth = remember(row.value, figure) {
                row.value?.let { measurer.measure(it, figure, maxLines = 1, softWrap = false).size.width + m.px(DayLayout.FIGURE_GAP) } ?: 0f
            }
            val labelWidth = m.px(rowWidth(top, DayLayout.ROW) - DayLayout.ICON - DayLayout.GAP) - figureWidth
            // Words that are an action look like one: the accent, not the grey of a caption.
            val labelStyle = m.type("rowSub", if (row.grants) Ink.Terracotta else Ink.Clay, weight = if (known) 500 else 600)
            Row(Modifier.weight(1f).wrapContentHeight(unbounded = true)) {
                if (row.value != null) {
                    BasicText(row.value, Modifier.alignByBaseline(), style = figure, maxLines = 1)
                    Spacer(Modifier.width(m.dp(DayLayout.FIGURE_GAP)))
                }
                // Larger text gets a larger word while it fits; a word that would be cut goes back to its usual size.
                val usual = m.type("rowSub", labelStyle.color, weight = labelStyle.fontWeight?.weight, scaled = false)
                OneLine(fitted(label, listOf(labelStyle, usual), labelWidth), Modifier.alignByBaseline())
            }
        }
    }
    DayMascot(dayScene(state), m, frame)
}

/** The mascot in today's weather, under the three rows. */
@Composable
private fun BoxScope.DayMascot(scene: DayScene, m: Metrics, frame: () -> Int) {
    val calm = scene.prop != DayProp.NONE
    val step: () -> Int = if (calm) ({ Math.floorMod(frame(), DayLayout.CALM_FRAMES) }) else frame
    if (scene.prop != DayProp.NONE) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
            val cell = m.cell(DayLayout.MASCOT_CELL)
            val left = m.px(DayLayout.MASCOT_LEFT).roundToInt().toFloat()
            val top = m.px(DayLayout.MASCOT_TOP).roundToInt().toFloat()
            val side = MASCOT_GRID * cell.toFloat()
            // Rain and snow fall two steps a second: two drawings, alternated.
            val phase = step() / 3 % 2
            fun fleck(dx: Int, dy: Int, w: Int, h: Int, color: Color) {
                val y = (dy + phase * 2) % 16
                drawRect(color, Offset(left + dx * cell, top + (3 + y) * cell), Size(w * cell.toFloat(), h * cell.toFloat()))
            }
            when (scene.prop) {
                DayProp.UMBRELLA, DayProp.STORM -> {
                    // The canopy rests on the tip of the antenna and follows it as the mascot breathes.
                    val drawing = mascotFrame(scene.pose, step())
                    val tip = drawing.rows.indexOfFirst { row -> (MASCOT_GRID / 2 - 1..MASCOT_GRID / 2).any { row[it] != MascotCell.EMPTY } }.coerceAtLeast(0)
                    val canopy = Sprites.UMBRELLA
                    sprite(canopy, cell, Offset(left + (side - canopy[0].length * cell) / 2f, top + (tip - canopy.size) * cell), ink = Ink.Terracotta)
                    for ((dx, dy) in RAIN) fleck(dx, dy, 1, 2, Ink.Clay)
                    if (scene.prop == DayProp.STORM) sprite(BOLT, cell, Offset(left + side + 2f * cell, top + 4f * cell), ink = Ink.Ember)
                }
                DayProp.SNOW -> for ((dx, dy) in SNOW) fleck(dx, dy, 1, 1, Ink.Cream)
                DayProp.SUN -> sprite(Sprites.day(DayIcon.SUN), cell, Offset(left + side, top + cell), ink = Ink.Ember, accent = Ink.Terracotta)
                DayProp.MOON -> sprite(Sprites.day(DayIcon.MOON), cell, Offset(left + side, top + cell), ink = Ink.Clay)
                DayProp.CLOUD -> sprite(Sprites.day(DayIcon.CLOUD), cell, Offset(left + side - cell, top - cell), ink = Ink.Clay)
                DayProp.NONE -> Unit
            }
        }
    }
    if (scene.pose == MascotPose.WAVING) Bubble(DayLayout.MASCOT_LEFT, DayLayout.MASCOT_TOP, DayLayout.MASCOT_CELL, m)
    MascotAt(scene.pose, step, DayLayout.MASCOT_LEFT, DayLayout.MASCOT_TOP, DayLayout.MASCOT_CELL, m)
}

/** Drops either side of the umbrella, in mascot cells from the grid's left edge and below its antenna tip. */
private val RAIN = listOf(-5 to 1, -3 to 7, -7 to 10, -2 to 13, 23 to 3, 26 to 9, 24 to 13, 28 to 5)
private val SNOW = listOf(-6 to 2, -3 to 8, -8 to 11, -1 to 14, 22 to 1, 25 to 6, 28 to 11, 23 to 13, 1 to 0, 19 to 15)
private val BOLT = arrayOf("..##", ".##.", "####", ".##.", "##..", "#...")

// ---------------------------------------------------------------------------------------------
// Apps
// ---------------------------------------------------------------------------------------------

private object AppsLayout {
    const val ROW = 68f
    const val CENTER = 186f
    const val LEFT = 48f
    const val ICON = 48f
    const val ICON_SIDE = 40f
    const val TEXT_LEFT = 114f
    const val RIGHT = 324f
}

@Composable
private fun BoxScope.AppsView(state: LauncherState, actions: LauncherActions, selected: Int, m: Metrics, frame: () -> Int) {
    val entries = remember(state.apps) { appEntries(state) }
    val index = selected.coerceIn(0, entries.lastIndex)
    val pose = scene(state).pose
    Header(stringResource(R.string.style_companero_apps), m, head = pose, frame = frame, alert = needsUser(pose))
    if (state.apps.isEmpty()) {
        Line(stringResource(R.string.style_companero_apps_none), AppsLayout.CENTER - 1.5f * AppsLayout.ROW + 14f, 40f, m.type("rowSub", Ink.Clay), m)
    }
    // The bed of the selected row.
    Box(
        Modifier.align(Alignment.TopStart)
            .offset(x = m.dp(AppsLayout.LEFT - 12f), y = m.dp(AppsLayout.CENTER - AppsLayout.ROW / 2f + 2f))
            .size(m.dp(AppsLayout.RIGHT - AppsLayout.LEFT + 24f), m.dp(AppsLayout.ROW - 4f))
            .clip(RoundedCornerShape(50))
            .background(Ink.Bed),
    )
    for (offset in -1..1) {
        val entry = entries.getOrNull(index + offset) ?: continue
        // "Cambiar estilo" is not one of the apps: a line keeps it apart from them.
        if (entry == AppEntry.Switcher && offset == 1 && state.apps.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.TopStart)
                    .offset(x = m.dp(AppsLayout.LEFT + 8f), y = m.dp(AppsLayout.CENTER + AppsLayout.ROW / 2f + 3f))
                    .size(m.dp(AppsLayout.RIGHT - AppsLayout.LEFT - 28f), m.dp(2f))
                    .background(Ink.Earth),
            )
        }
        key(offset, (entry as? AppEntry.App)?.app?.key) { AppRow(entry, offset, m, actions) }
    }
}

@Composable
private fun BoxScope.AppRow(entry: AppEntry, offset: Int, m: Metrics, actions: LauncherActions) {
    val current = offset == 0
    val top = AppsLayout.CENTER - AppsLayout.ROW / 2f + offset * AppsLayout.ROW
    val label = when (entry) {
        is AppEntry.App -> entry.app.label
        AppEntry.Switcher -> stringResource(R.string.style_companero_switcher)
    }
    val onClick: () -> Unit = when (entry) {
        is AppEntry.App -> ({ actions.launch(entry.app) })
        AppEntry.Switcher -> actions::openStyleSwitcher
    }
    // Rows above and below the middle are narrower: the screen is round.
    val right = if (current) AppsLayout.RIGHT else AppsLayout.RIGHT - 8f
    val iconSide = if (current) AppsLayout.ICON else AppsLayout.ICON_SIDE
    Row(
        Modifier.align(Alignment.TopStart)
            .offset(x = m.dp(AppsLayout.LEFT), y = m.dp(top))
            .size(m.dp(right - AppsLayout.LEFT), m.dp(AppsLayout.ROW))
            .tap(null, null, onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(m.dp(AppsLayout.ICON)), contentAlignment = Alignment.Center) {
            when (entry) {
                is AppEntry.App -> AppIcon(entry.app, iconSide, current, m)
                AppEntry.Switcher -> Canvas(Modifier.size(m.dp(28f)).clearAndSetSemantics { }) {
                    sprite(Sprites.TILES, m.cell(4), Offset.Zero, ink = if (current) Ink.Cream else Ink.Clay, accent = Ink.Terracotta)
                }
            }
        }
        Spacer(Modifier.width(m.dp(AppsLayout.TEXT_LEFT - AppsLayout.LEFT - AppsLayout.ICON)))
        val width = m.px(right - AppsLayout.TEXT_LEFT - 6f)
        if (current) {
            // The selected name is never cut while it can be read whole: smaller first, then on two lines.
            val styles = listOf(m.type("selected", Ink.Cream, width = 88f), m.type("selectedSmall", Ink.Cream, width = 88f))
            val one = fitted(label, styles, width, from = 88f)
            if (one.whole(label)) {
                OneLine(one, Modifier.weight(1f).wrapContentHeight(unbounded = true))
            } else {
                val two = m.type("selectedTwoLines", Ink.Cream, width = 82f)
                val measurer = rememberTextMeasurer(cacheSize = 2)
                val text = remember(label, two, width) {
                    val box = Constraints(maxWidth = width.roundToInt())
                    marked(ellipsized(label) { measurer.measure(marked(it), two, constraints = box).lineCount <= 2 })
                }
                BasicText(text, Modifier.weight(1f).wrapContentHeight(unbounded = true), style = two, maxLines = 2, overflow = TextOverflow.Clip)
            }
        } else {
            val styles = listOf(m.type("rowTitle", Ink.Clay, width = 88f, weight = 500), m.type("rowSmall", Ink.Clay, width = 88f))
            OneLine(fitted(label, styles, width, from = 88f), Modifier.weight(1f).wrapContentHeight(unbounded = true))
        }
    }
}

@Composable
private fun AppIcon(app: AppInfo, side: Float, current: Boolean, m: Metrics) {
    val icon = rememberAppIcon(app, m.dp(AppsLayout.ICON))
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = Modifier.size(m.dp(side)), alpha = if (current) 1f else 0.7f)
    } else {
        // No icon (yet): its initial on a disc of earth.
        Box(Modifier.size(m.dp(side)).clip(RoundedCornerShape(50)).background(Ink.Earth), contentAlignment = Alignment.Center) {
            BasicText(
                app.label.take(1).uppercase(),
                style = m.type("rowSub", if (current) Ink.Cream else Ink.Clay, weight = 600, scaled = false),
            )
        }
    }
}
