package dev.caio.claudewatch

import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------
// Shared pieces
// ---------------------------------------------------------------------------------------------

/** Index of the item whose middle is closest to the middle of the list. */
private fun centeredIndex(state: LazyListState): Int {
    val info = state.layoutInfo
    val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
    return info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - center) }?.index ?: state.firstVisibleItemIndex
}

/**
 * A list for a round screen: one row sits in the middle, where the screen is widest, and it is
 * the selected one. Each click of the bezel moves one row, with a tick; touch scrolls and
 * snaps the same way. A thin arc on the right edge shows where the selection is.
 *
 * [row] gets how far the row is from the selected one: 0 for it, negative above, positive below.
 * The rows above and below sit where the circle narrows, so they should draw something smaller
 * and keep to the side that faces the middle ([WheelRow]). [crown] is drawn at the top of the
 * screen while the first row is the selected one.
 */
@Composable
private fun Wheel(
    count: Int,
    rowHeight: Dp,
    active: Boolean,
    onClick: (Int) -> Unit,
    startIndex: Int = 0,
    key: (Int) -> Any = { it },
    crown: (@Composable () -> Unit)? = null,
    row: @Composable BoxScope.(index: Int, offset: Int) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val edge = ((maxHeight - rowHeight) / 2).coerceAtLeast(0.dp)
        val state = rememberLazyListState(startIndex.coerceIn(0, max(0, count - 1)))
        val scope = rememberCoroutineScope()
        val centered by remember { derivedStateOf { centeredIndex(state) } }
        // Where the bezel is heading; several quick clicks add up before the scroll catches up.
        var goal by remember { mutableIntStateOf(state.firstVisibleItemIndex) }
        LaunchedEffect(state.isScrollInProgress, centered) {
            if (!state.isScrollInProgress) goal = centered
        }
        LazyColumn(
            state = state,
            contentPadding = PaddingValues(vertical = edge),
            flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center),
            modifier = Modifier
                .fillMaxSize()
                .edgeFade(12.dp)
                .rotaryDetents(enabled = active) { step ->
                    val next = (goal + step).coerceIn(0, max(0, count - 1))
                    if (next == goal) {
                        false
                    } else {
                        goal = next
                        scope.launch { state.animateScrollToItem(next) }
                        true
                    }
                },
        ) {
            items(count, key = key) { index ->
                Box(Modifier.fillMaxWidth().height(rowHeight).tap { onClick(index) }) {
                    row(index, index - centered)
                }
            }
        }
        if (count > 1) PositionArc(centered, count)
        if (crown != null) {
            // Above the first row there is no other row: the space is the crown's.
            val shown by animateFloatAsState(if (centered == 0) 1f else 0f, label = "crown")
            Box(Modifier.align(Alignment.TopCenter).padding(top = 18.dp).alpha(shown)) { crown() }
        }
    }
}

/** The scroll position as a short arc on the rim at three o'clock. */
@Composable
private fun PositionArc(index: Int, count: Int) {
    val position by animateFloatAsState(index.toFloat(), label = "arc")
    Canvas(Modifier.fillMaxSize()) {
        val inset = 5.dp.toPx()
        val box = Size(size.width - 2 * inset, size.height - 2 * inset)
        val span = 44f
        val thumb = max(7f, span / count)
        val start = -span / 2 + (span - thumb) * (position / (count - 1).coerceAtLeast(1))
        drawArc(Ink.Line, -span / 2, span, false, Offset(inset, inset), box, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        drawArc(Ink.Amber, start, thumb, false, Offset(inset, inset), box, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

/**
 * The content of a row of a [Wheel], centred. The selected row ([offset] 0) is in the middle of
 * its row; the one above hangs from the bottom of its row and the one below from the top, so
 * both stay next to the selected one, in the part of the circle that still has width.
 */
@Composable
private fun BoxScope.WheelRow(offset: Int, content: @Composable () -> Unit) {
    val alignment = when {
        offset < 0 -> Alignment.BottomCenter
        offset > 0 -> Alignment.TopCenter
        else -> Alignment.Center
    }
    Column(
        // Next to the selected row, with air between the two.
        modifier = Modifier.align(alignment).padding(vertical = if (offset == 0) 0.dp else 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        content()
    }
}

/** A thin ring with one amber point: the app's mark on screens that have nothing to list. */
@Composable
private fun Mark(modifier: Modifier = Modifier, lit: Boolean = true) {
    Canvas(modifier.size(26.dp)) {
        val radius = size.minDimension / 2 - 1.dp.toPx()
        drawCircle(Ink.Rule, radius, style = Stroke(1.dp.toPx()))
        drawCircle(
            if (lit) Ink.Amber else Ink.Faint,
            2.5.dp.toPx(),
            Offset(center.x + radius * 0.7071f, center.y - radius * 0.7071f),
        )
    }
}

/**
 * A full-screen message: what is going on, what to do about it, and at most one action. The
 * block is centred, so the headline and the footer, its narrowest lines, are the ones nearest
 * the rim; if it ever outgrows the screen (a large system font) it scrolls instead of clipping.
 */
@Composable
fun Notice(
    headline: String,
    hint: String?,
    action: String? = null,
    onAction: () -> Unit = {},
    footer: String? = null,
    onFooter: () -> Unit = {},
    lit: Boolean = action == null,
    hintLines: Int = 3,
    code: Boolean = false,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = this@BoxWithConstraints.maxHeight),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (action == null) {
                    Mark(lit = lit)
                    Spacer(Modifier.height(8.dp))
                } else if (footer != null) {
                    // The footer is short and can sit low; this keeps the wide headline off the top.
                    Spacer(Modifier.height(14.dp))
                }
                Heading(headline, Modifier.width(136.dp), size = 20.sp, line = 24.64.sp, maxLines = 2, align = TextAlign.Center)
                if (hint != null) {
                    Spacer(Modifier.height(4.dp))
                    if (code) {
                        // What ran on the Mac stays in the mono face, on the same line height as a Hint.
                        Code(
                            AnnotatedString(hint),
                            Modifier.width(148.dp),
                            size = 12.sp,
                            line = 14.85.sp,
                            color = Ink.Chalk2,
                            maxLines = hintLines,
                            align = TextAlign.Center,
                        )
                    } else {
                        Hint(tied(hint), Modifier.width(148.dp), maxLines = hintLines)
                    }
                }
                if (action != null) {
                    Spacer(Modifier.height(8.dp))
                    Target(action, Modifier.width(124.dp), onClick = onAction)
                }
                if (footer != null) {
                    Label(
                        footer,
                        Modifier.tap(onClick = onFooter).padding(horizontal = 18.dp, vertical = 10.dp),
                        size = 14.sp,
                        color = Ink.Chalk2,
                    )
                }
            }
        }
    }
}

/** Keeps "el Mac" and "Claude Code" on one line when a centred hint wraps. */
private fun tied(text: String): String = text.replace(" el Mac", " el\u00A0Mac").replace("Claude Code", "Claude\u00A0Code")

/** The status on a line of its own, whole: amber when the session waits for the user. */
@Composable
private fun StatusLabel(session: Session, now: Long) {
    val waits = needsUser(session)
    Label(
        statusLabel(session, now),
        size = 14.sp,
        line = 14.85.sp,
        color = if (waits) Ink.Amber else Ink.Chalk2,
        weight = if (waits) FontWeight.Bold else FontWeight.SemiBold,
    )
}

/**
 * "project · detail" on one line no wider than [maxWidth]. The detail (what it is doing, since
 * when) is never cut: when the line is too long, the project name is the part that shrinks.
 */
@Composable
private fun ContextLine(project: String, detail: String?, maxWidth: Dp, color: Color = Ink.Dim, line: TextUnit = 13.5.sp) {
    val name = project.trim()
    if (name.isEmpty() && detail.isNullOrEmpty()) return
    val tail = when {
        detail.isNullOrEmpty() -> ""
        name.isEmpty() -> detail
        else -> " · $detail"
    }
    // The name is cut by measuring, so its label is exactly as wide as what it shows: a label
    // cut by its own ellipsis keeps the width it was given and leaves a hole before the detail.
    val measurer = rememberTextMeasurer()
    val nameStyle = labelStyle(line = line, color = color, family = Type.Narrow)
    val tailStyle = labelStyle(line = line, color = color)
    val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
    val shown = remember(name, tail, widthPx, nameStyle, tailStyle) {
        val room = widthPx - if (tail.isEmpty()) 0 else measurer.measure(tail, tailStyle, softWrap = false, maxLines = 1).size.width
        fitChars(name) { measurer.measure(it, nameStyle, softWrap = false, maxLines = 1).size.width <= room }
    }
    Row(Modifier.widthIn(max = maxWidth), verticalAlignment = Alignment.CenterVertically) {
        if (shown.isNotEmpty()) Label(shown, Modifier.weight(1f, fill = false), line = line, color = color, family = Type.Narrow)
        if (tail.isNotEmpty()) Label(tail, line = line, color = color)
    }
}

/** A short rule between two parts of a page. */
@Composable
private fun Hairline(width: Dp = 28.dp) {
    Box(Modifier.width(width).height(1.dp).background(Ink.Rule))
}

/** The project, unless the title already is it (a session with no title shows its project). */
private fun projectOf(session: Session): String =
    session.project.trim().takeIf { it != displayTitle(session) }.orEmpty()

// ---------------------------------------------------------------------------------------------
// (a) Sessions
// ---------------------------------------------------------------------------------------------

@Composable
fun SessionsScreen(
    ui: BridgeUi,
    now: Long,
    active: Boolean,
    onOpen: (Session) -> Unit,
    onSettings: () -> Unit,
    onRetry: () -> Unit,
    startIndex: Int = 0,
) {
    val state = ui.state
    when {
        ui.link == Link.NOT_CONFIGURED ->
            Notice(Texts.NOT_CONFIGURED, Texts.NOT_CONFIGURED_HINT, Texts.RETRY, onRetry, Texts.SETTINGS, onSettings)
        ui.link == Link.UNAUTHORIZED ->
            Notice(Texts.UNAUTHORIZED, Texts.NOT_CONFIGURED_HINT, Texts.RETRY, onRetry, Texts.SETTINGS, onSettings)
        state == null && ui.link == Link.UNREACHABLE ->
            Notice(Texts.UNREACHABLE, Texts.UNREACHABLE_HINT, Texts.RETRY, onRetry, Texts.SETTINGS, onSettings)
        state == null -> Notice(Texts.CONNECTING, hint = null)
        state.sessions.isEmpty() && ui.link == Link.ONLINE ->
            Notice(Texts.NO_SESSIONS, Texts.NO_SESSIONS_HINT, footer = Texts.SETTINGS, onFooter = onSettings)
        else -> {
            val sessions = sortSessions(state.sessions, now)
            Box(Modifier.fillMaxSize()) {
                // The last row is the way into settings; it reads as a command, not as a session.
                Wheel(
                    count = sessions.size + 1,
                    rowHeight = SESSION_ROW,
                    active = active,
                    onClick = { index -> sessions.getOrNull(index)?.let(onOpen) ?: onSettings() },
                    startIndex = startIndex,
                    key = { index -> sessions.getOrNull(index)?.id ?: "settings" },
                    crown = if (ui.link == Link.ONLINE) ({ Mark() }) else null,
                ) { index, offset ->
                    val session = sessions.getOrNull(index)
                    WheelRow(offset) {
                        if (session == null) SettingsRow(offset) else SessionRow(session, now, offset)
                    }
                }
                if (ui.link != Link.ONLINE) {
                    Label(
                        Texts.OFFLINE,
                        Modifier.align(Alignment.TopCenter).padding(top = 12.dp).background(Ink.Black).padding(horizontal = 6.dp),
                        line = 13.5.sp,
                        color = Ink.Ember,
                    )
                }
            }
        }
    }
}

/** Tall enough for a status, a title on two lines and the project, in the middle of the circle. */
private val SESSION_ROW = 86.dp

/**
 * Selected: the status on its own line, the title on up to two, then the project. Above or
 * below the selected one, where the circle is narrow, a session is its title on one line, with
 * an amber point when it waits for the user; one click of the bezel shows the rest.
 */
@Composable
private fun SessionRow(session: Session, now: Long, offset: Int) {
    val title = displayTitle(session)
    if (offset == 0) {
        StatusLabel(session, now)
        Spacer(Modifier.height(3.dp))
        Title(title, maxWidth = 156.dp, size = 19.sp, line = 23.52.sp)
        Spacer(Modifier.height(3.dp))
        // A request is on a timer: the time left takes the place of the detail.
        val detail = session.livePending(now)?.let { countdownText(remainingSeconds(it, now)) } ?: statusDetail(session, now)
        ContextLine(projectOf(session), detail, maxWidth = 136.dp)
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (needsUser(session)) {
                Box(Modifier.size(5.dp).background(Ink.Amber, CircleShape))
                Spacer(Modifier.width(6.dp))
            }
            Title(title, maxWidth = 106.dp, size = 14.sp, line = 17.92.sp, color = Ink.Dim, weight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun SettingsRow(offset: Int) {
    if (offset == 0) {
        Label(Texts.SETTINGS, size = 17.sp, line = 20.25.sp, color = Ink.Chalk)
        Spacer(Modifier.height(3.dp))
        Label(Texts.SETTINGS_HINT, line = 13.5.sp, color = Ink.Dim)
    } else {
        Label(Texts.SETTINGS, size = 14.sp, line = 16.2.sp, color = Ink.Dim)
    }
}

// ---------------------------------------------------------------------------------------------
// (b) Session detail
// ---------------------------------------------------------------------------------------------

/**
 * The screen opens on what matters now, centred in the circle: the status, the title, the one
 * action the watch can take (or a line saying why there is none), and the project. The last
 * message follows below; a little of it shows at the bottom to say it is there.
 */
@Composable
fun DetailScreen(
    session: Session,
    now: Long,
    offline: Boolean,
    active: Boolean,
    onAnswer: (Pending) -> Unit,
    onWrite: () -> Unit,
    startScroll: Dp = 0.dp,
) {
    val pending = session.livePending(now)
    val message = remember(session.lastMessage) { plainProse(session.lastMessage) }
    val asked = pending?.summary?.trim()?.takeIf { it.isNotEmpty() && it != pending.tool.trim() }
    RoundColumn(
        active = active,
        startScroll = startScroll,
        more = {
            // What it asks for comes before the older message: it is what "Responder" is about.
            if (asked != null) {
                Spacer(Modifier.height(12.dp))
                Hairline()
                Spacer(Modifier.height(10.dp))
                Code(AnnotatedString(asked), Modifier.width(140.dp), size = 12.sp, line = 14.85.sp, maxLines = 4, align = TextAlign.Center)
            }
            if (message.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Hairline()
                Spacer(Modifier.height(10.dp))
                ProseLines(message, width = 150.dp)
            }
        },
    ) {
        if (offline) {
            Label(Texts.OFFLINE, color = Ink.Ember)
        } else {
            StatusLabel(session, now)
        }
        Spacer(Modifier.height(4.dp))
        Title(displayTitle(session), maxWidth = 152.dp, size = 19.sp, line = 24.64.sp)
        when {
            pending != null -> {
                Spacer(Modifier.height(8.dp))
                Target(Texts.ANSWER, Modifier.width(132.dp), primary = true, enabled = !offline) { onAnswer(pending) }
                Spacer(Modifier.height(6.dp))
                ContextLine(pending.tool.trim(), countdownText(remainingSeconds(pending, now)), 112.dp, color = Ink.Amber, line = 14.85.sp)
            }
            session.status == Status.IDLE -> {
                Spacer(Modifier.height(8.dp))
                Target(Texts.WRITE, Modifier.width(132.dp), primary = true, enabled = !offline, onClick = onWrite)
                Spacer(Modifier.height(6.dp))
                ContextLine(projectOf(session), statusDetail(session, now), 112.dp)
            }
            else -> {
                val note = when (session.status) {
                    Status.WAITING -> Texts.ON_MAC_NOTE
                    Status.WORKING -> Texts.WORKING_NOTE
                    Status.UNKNOWN -> Texts.UNKNOWN_NOTE
                    else -> null
                }
                if (note != null) {
                    Spacer(Modifier.height(8.dp))
                    Hint(note, Modifier.width(140.dp), color = Ink.Chalk2, maxLines = 2)
                }
                Spacer(Modifier.height(8.dp))
                ContextLine(projectOf(session), statusDetail(session, now), 124.dp)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// (c) Permission request
// ---------------------------------------------------------------------------------------------

private sealed interface Asking {
    data object Open : Asking
    data class Sending(val allow: Boolean) : Asking
    data class Closed(val text: String, val good: Boolean) : Asking
}

/**
 * One decision, full screen. The two targets have the same size: "Permitir" lets a command run
 * on the Mac and cannot be taken back, so it is not made easier to hit than "Denegar"; it is
 * only told apart by colour. Both ignore touches for the first moments, so a tap meant for the
 * screen that was there before cannot answer. A wrong "Denegar" costs a retry, so it needs no
 * confirmation; a second confirmation for "Permitir" would eat the 60 seconds there are.
 *
 * The request is shown whole (it scrolls, also with the bezel) and the targets never move:
 * "Denegar" is always there, on the left. "Permitir" is there only when the watch has the whole
 * request to show ([canAllowFromWatch]); otherwise its place says where to allow.
 *
 * Laid out for a 192 dp circle: the targets sit just below the middle, where the screen is
 * wide enough for two of them; the countdown and the session's name take the narrow ends.
 */
@Composable
fun PermissionScreen(
    session: Session?,
    pendingId: String,
    now: Long,
    active: Boolean,
    onDone: () -> Unit,
    armDelayMs: Long = 600,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    var phase by remember { mutableStateOf<Asking>(Asking.Open) }
    var armed by remember { mutableStateOf(armDelayMs <= 0) }
    var error by remember { mutableStateOf<String?>(null) }
    // The request as last seen, so the screen keeps its text while the outcome is shown.
    val pending = session?.pending?.takeIf { it.id == pendingId }
    val lastSeen = remember { arrayOfNulls<Pending>(1) }
    if (pending != null) lastSeen[0] = pending
    val shown = lastSeen[0]

    LaunchedEffect(Unit) {
        delay(armDelayMs)
        armed = true
    }
    // Keep the screen awake while the clock runs.
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    // The request can end without the user: time runs out, or the Mac answers first.
    LaunchedEffect(phase, pending == null, pending?.let { remainingSeconds(it, now) == 0L }) {
        if (phase != Asking.Open) return@LaunchedEffect
        when {
            pending == null -> phase = Asking.Closed(if (shown == null) Texts.EXPIRED else Texts.SOLVED_ELSEWHERE, false)
            remainingSeconds(pending, now) == 0L -> phase = Asking.Closed(Texts.EXPIRED, false)
        }
    }
    LaunchedEffect(phase) {
        val closed = phase as? Asking.Closed ?: return@LaunchedEffect
        delay(if (closed.good) 1_400 else 3_000)
        if (active) onDone()
    }

    val request = shown
    val allowable = request != null && canAllowFromWatch(request)

    fun answer(allow: Boolean) {
        if (!armed || phase != Asking.Open) return
        if (allow && !allowable) return
        phase = Asking.Sending(allow)
        error = null
        scope.launch {
            val reply = Bridge.answer(context, pendingId, allow)
            val text = permissionResultText(reply, allow)
            when {
                reply is Reply.Ok -> phase = Asking.Closed(text, good = true)
                // Too late: the bridge let the request go and the dialog on the Mac decides.
                reply is Reply.Rejected && reply.code == 404 -> phase = Asking.Closed(text, good = false)
                else -> {
                    // Not delivered: the request is still open, let the user try again.
                    error = text
                    phase = Asking.Open
                }
            }
        }
    }

    val closed = phase as? Asking.Closed
    if (closed != null) {
        Notice(closed.text, hint = shown?.let { it.summary.ifBlank { it.tool } }, lit = closed.good, hintLines = 2, code = true)
        return
    }

    val left = request?.let { remainingSeconds(it, now) } ?: 0L
    val fraction by animateFloatAsState(request?.let { remainingFraction(it, now) } ?: 0f, label = "countdown")
    val busy = phase is Asking.Sending
    val hurry = left <= 10
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val d = maxWidth
        // The time left runs around the rim, where the bezel is.
        Canvas(Modifier.fillMaxSize()) {
            val inset = 4.dp.toPx()
            val box = Size(size.width - 2 * inset, size.height - 2 * inset)
            drawArc(Ink.Line, 0f, 360f, false, Offset(inset, inset), box, style = Stroke(2.dp.toPx()))
            drawArc(
                if (hurry) Ink.Ember else Ink.Amber, -90f, 360f * fraction, false, Offset(inset, inset), box,
                style = Stroke(3.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(d * 0.09f))
            Label(
                if (busy) Texts.SENDING else countdownText(left),
                Modifier.height(17.dp),
                size = 14.sp,
                color = if (hurry && !busy) Ink.Ember else Ink.Amber,
                weight = FontWeight.Bold,
            )
            // Never cut: what is out of sight scrolls into it, by touch or with the bezel.
            val scroll = rememberScrollState()
            val step = with(LocalDensity.current) { 32.dp.toPx() }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .width(d * 0.74f)
                    .padding(vertical = 3.dp)
                    .edgeFade(5.dp)
                    .rotaryDetents(enabled = active) { steps ->
                        val next = (scroll.value + steps * step).toInt().coerceIn(0, scroll.maxValue)
                        if (next == scroll.value) {
                            false
                        } else {
                            scope.launch { scroll.animateScrollTo(next) }
                            true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Code(
                    requestText(request),
                    Modifier.verticalScroll(scroll).padding(vertical = 4.dp),
                    size = 12.sp,
                    color = Ink.Chalk,
                    maxLines = Int.MAX_VALUE,
                    align = TextAlign.Center,
                )
            }
            Row(
                modifier = Modifier.width(d * 0.76f).height(48.dp).alpha(if (armed) 1f else 0.45f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Target(Texts.DENY, Modifier.weight(1f).fillMaxHeight(), enabled = !busy, tight = true) { answer(false) }
                if (allowable) {
                    Target(Texts.ALLOW, Modifier.weight(1f).fillMaxHeight(), primary = true, enabled = !busy, tight = true) {
                        answer(true)
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Label(Texts.ALLOW_ON_MAC, size = 14.sp, color = Ink.Chalk2, maxLines = 2, align = TextAlign.Center)
                    }
                }
            }
            // What is left of the circle below the targets: narrow, good for one short line.
            Box(Modifier.width(d * 0.58f).height(d * 0.224f).padding(top = 4.dp), contentAlignment = Alignment.TopCenter) {
                val problem = error
                if (problem != null) {
                    Label(problem, size = 12.sp, line = 13.5.sp, color = Ink.Ember, maxLines = 2, align = TextAlign.Center)
                } else {
                    Title(session?.let(::displayTitle).orEmpty(), maxWidth = d * 0.58f, size = 14.sp, line = 16.8.sp, color = Ink.Chalk2, maxLines = 1)
                }
            }
        }
    }
}

/** The tool in amber and, when the summary says more than its name, what it will act on. */
private fun requestText(request: Pending?): AnnotatedString = buildAnnotatedString {
    if (request == null) return@buildAnnotatedString
    val tool = request.tool.trim().ifEmpty { Texts.ASKS_PERMISSION }
    val summary = request.summary.trim()
    withStyle(SpanStyle(color = Ink.Amber, fontWeight = FontWeight.Bold)) { append(tool) }
    if (summary.isNotEmpty() && summary != tool) {
        append("\n")
        append(summary)
    }
}

// ---------------------------------------------------------------------------------------------
// (d) Message to an idle session
// ---------------------------------------------------------------------------------------------

private const val REMOTE_INPUT_ACTION = "android.support.wearable.input.action.REMOTE_INPUT"
private const val REMOTE_INPUT_EXTRA = "android.support.wearable.input.extra.REMOTE_INPUTS"
private const val REMOTE_INPUT_KEY = "text"

private fun dictationIntent(): Intent =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
        .putExtra(RecognizerIntent.EXTRA_PROMPT, Texts.MESSAGE_LABEL)

/** The Wear system text entry (keyboard, and voice or handwriting where the system has them). */
private fun remoteInputIntent(): Intent =
    Intent(REMOTE_INPUT_ACTION).putExtra(
        REMOTE_INPUT_EXTRA,
        arrayOf(RemoteInput.Builder(REMOTE_INPUT_KEY).setLabel(Texts.MESSAGE_LABEL).build()),
    )

private fun Context.canHandle(intent: Intent): Boolean = intent.resolveActivity(packageManager) != null

private sealed interface Choice {
    data object Dictate : Choice
    data object Keyboard : Choice
    data class Quick(val text: String) : Choice
}

/** Ways to say something: dictate when the watch can, type, or one of the short replies. */
@Composable
fun MessageScreen(active: Boolean, onText: (String) -> Unit, onKeyboard: () -> Unit, startIndex: Int = 0) {
    val context = LocalContext.current
    val canDictate = remember { context.canHandle(dictationIntent()) }
    val choices = remember(canDictate) {
        buildList {
            if (canDictate) add(Choice.Dictate)
            add(Choice.Keyboard)
            Texts.QUICK_REPLIES.forEach { add(Choice.Quick(it)) }
        }
    }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        cleanPrompt(result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull())?.let(onText)
    }
    val typed = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.let { RemoteInput.getResultsFromIntent(it) }?.getCharSequence(REMOTE_INPUT_KEY)
        cleanPrompt(text?.toString())?.let(onText)
    }

    fun type() {
        // Without the Wear text entry, an in-app field brings up whatever keyboard is installed.
        if (!context.canHandle(remoteInputIntent())) return onKeyboard()
        try {
            typed.launch(remoteInputIntent())
        } catch (e: ActivityNotFoundException) {
            onKeyboard()
        }
    }

    Wheel(
        count = choices.size,
        rowHeight = 52.dp,
        active = active,
        startIndex = startIndex,
        onClick = { index ->
            when (val choice = choices[index]) {
                Choice.Dictate -> try {
                    speech.launch(dictationIntent())
                } catch (e: ActivityNotFoundException) {
                    type()
                }
                Choice.Keyboard -> type()
                is Choice.Quick -> onText(choice.text)
            }
        },
    ) { index, offset ->
        // Every row is one short line, so all of them sit in the middle of their row.
        WheelRow(offset = 0) {
            val selected = offset == 0
            when (val choice = choices[index]) {
                Choice.Dictate ->
                    Label(Texts.DICTATE.lowercase(), size = if (selected) 17.sp else 14.sp, color = if (selected) Ink.Amber else Ink.Dim)
                Choice.Keyboard ->
                    Label(Texts.KEYBOARD.lowercase(), size = if (selected) 17.sp else 14.sp, color = if (selected) Ink.Chalk else Ink.Dim)
                is Choice.Quick ->
                    Heading(
                        choice.text,
                        size = if (selected) 21.sp else 16.sp,
                        line = if (selected) 26.88.sp else 20.16.sp,
                        color = if (selected) Ink.Chalk else Ink.Dim,
                        weight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    )
            }
        }
    }
}

/** Fallback text entry for a watch without the Wear one. */
@Composable
fun KeyboardScreen(onText: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun done() {
        cleanPrompt(text)?.let(onText)
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(start = 34.dp, end = 34.dp, top = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Label(Texts.MESSAGE_LABEL.lowercase(), color = Ink.Dim)
        Spacer(Modifier.height(6.dp))
        BasicTextField(
            value = text,
            onValueChange = { text = it.take(MAX_PROMPT_CHARS) },
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            textStyle = Type.Input.copy(color = Ink.Chalk),
            cursorBrush = SolidColor(Ink.Amber),
            maxLines = 3,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { done() }),
        )
        Spacer(Modifier.height(4.dp))
        Hairline(width = 124.dp)
        Spacer(Modifier.height(10.dp))
        Target(Texts.DONE, Modifier.width(110.dp), primary = true, enabled = text.isNotBlank(), onClick = ::done)
    }
}

private sealed interface Sending {
    data object Ready : Sending
    data object Busy : Sending
    data object Sent : Sending
}

/** Nothing reaches Claude before the user has read it back: dictation gets words wrong. */
@Composable
fun ConfirmScreen(session: Session?, sessionId: String, text: String, active: Boolean, onSent: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf<Sending>(Sending.Ready) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(phase) {
        if (phase == Sending.Sent) {
            delay(1_200)
            if (active) onSent()
        }
    }

    if (phase == Sending.Sent) {
        Notice(Texts.SENT, hint = session?.let(::displayTitle))
        return
    }

    RoundColumn(active) {
        Title("${Texts.TO} ${session?.let(::displayTitle) ?: "…"}", maxWidth = 116.dp, size = 14.sp, line = 16.8.sp, color = Ink.Dim, weight = FontWeight.Medium, maxLines = 1)
        Spacer(Modifier.height(6.dp))
        // A short reply reads as a title; a dictated paragraph needs the room.
        val short = text.length <= 40
        ProseLines(
            text,
            width = 152.dp,
            size = if (short) 20.sp else 15.sp,
            line = if (short) 26.64.sp else 21.8.sp,
            color = Ink.Chalk,
            weight = if (short) FontWeight.SemiBold else FontWeight.Medium,
        )
        Spacer(Modifier.height(10.dp))
        // Next to the button that was just pressed, wherever a long message has scrolled it.
        error?.let {
            Label(it, Modifier.width(140.dp), color = Ink.Ember, maxLines = 3, align = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
        }
        Target(
            if (phase == Sending.Busy) Texts.SENDING else Texts.SEND,
            Modifier.width(124.dp),
            primary = true,
            enabled = phase == Sending.Ready,
        ) {
            phase = Sending.Busy
            error = null
            scope.launch {
                val reply = Bridge.send(context, sessionId, text)
                if (reply is Reply.Ok) {
                    phase = Sending.Sent
                } else {
                    error = promptResultText(reply)
                    phase = Sending.Ready
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Settings
// ---------------------------------------------------------------------------------------------

@Composable
fun SettingsScreen(link: Link, active: Boolean, onReconnect: () -> Unit, startScroll: Dp = 0.dp) {
    val context = LocalContext.current.applicationContext
    var alerts by remember { mutableStateOf(Prefs.alertsEnabled(context)) }
    RoundColumn(
        active = active,
        startScroll = startScroll,
        more = {
            Spacer(Modifier.height(12.dp))
            Hairline()
            Spacer(Modifier.height(12.dp))
            Label(
                when (link) {
                    Link.ONLINE -> "mac · en línea"
                    Link.CONNECTING -> "mac · conectando"
                    Link.NOT_CONFIGURED -> "mac · sin conectar"
                    Link.UNAUTHORIZED -> "mac · clave caducada"
                    Link.UNREACHABLE -> "mac · ${Texts.OFFLINE}"
                },
                color = if (link == Link.ONLINE) Ink.Chalk2 else Ink.Ember,
            )
            Spacer(Modifier.height(8.dp))
            Target(Texts.RECONNECT, Modifier.width(132.dp), onClick = onReconnect)
        },
    ) {
        Heading(Texts.ALERTS, size = 21.sp, line = 25.76.sp)
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.width(132.dp).height(48.dp).toggle(alerts) {
                alerts = it
                Prefs.setAlertsEnabled(context, it)
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Label(if (alerts) Texts.ALERTS_ON else Texts.ALERTS_OFF, size = 15.sp, color = if (alerts) Ink.Amber else Ink.Chalk2)
            Switch(alerts)
        }
        Spacer(Modifier.height(2.dp))
        Label(
            Texts.ALERTS_NOTE,
            Modifier.width(148.dp),
            maxLines = 4,
            size = 14.sp,
            color = Ink.Chalk2,
            line = 14.85.sp,
            align = TextAlign.Center,
        )
    }
}

/** A drawn switch: a thin track and a point that is amber when on. */
@Composable
private fun Switch(on: Boolean) {
    val position by animateFloatAsState(if (on) 1f else 0f, label = "switch")
    Canvas(Modifier.size(width = 36.dp, height = 20.dp)) {
        val radius = size.height / 2
        drawRoundRect(
            if (on) Ink.Amber else Ink.Faint,
            style = Stroke(1.dp.toPx()),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius),
        )
        val x = radius + (size.width - 2 * radius) * position
        drawCircle(if (on) Ink.Amber else Ink.Dim, radius - 4.dp.toPx(), Offset(x, radius))
    }
}
