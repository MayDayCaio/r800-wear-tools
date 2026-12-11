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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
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
    return info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - center) }?.index ?: 0
}

/**
 * A list for a round screen: one row sits in the middle, where the screen is widest, and it is
 * the selected one. Each click of the bezel moves one row, with a tick; touch scrolls and
 * snaps the same way. A thin arc on the right edge shows where the selection is.
 */
@Composable
private fun Wheel(
    count: Int,
    rowHeight: Dp,
    active: Boolean,
    onClick: (Int) -> Unit,
    key: (Int) -> Any = { it },
    row: @Composable (index: Int, selected: Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val edge = ((maxHeight - rowHeight) / 2).coerceAtLeast(0.dp)
        val state = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val centered by remember { derivedStateOf { centeredIndex(state) } }
        // Where the bezel is heading; several quick clicks add up before the scroll catches up.
        var goal by remember { mutableIntStateOf(0) }
        LaunchedEffect(state.isScrollInProgress, centered) {
            if (!state.isScrollInProgress) goal = centered
        }
        LazyColumn(
            state = state,
            contentPadding = PaddingValues(vertical = edge),
            flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center),
            modifier = Modifier
                .fillMaxSize()
                .edgeFade(16.dp)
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
                Box(
                    modifier = Modifier.fillMaxWidth().height(rowHeight).tap { onClick(index) },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    row(index, index == centered)
                }
            }
        }
        if (count > 1) PositionArc(centered, count)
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
 * A row of a [Wheel]: an amber rule marks the selected one; the others step back and dim.
 * The selected row sits on the widest part of the screen and uses it; the rows above and below
 * are where the circle narrows, so they keep clear of the rim on both sides.
 */
@Composable
private fun WheelRow(selected: Boolean, content: @Composable () -> Unit) {
    val inset by animateDpAsState(if (selected) 26.dp else 44.dp, label = "inset")
    val outset by animateDpAsState(if (selected) 20.dp else 46.dp, label = "outset")
    val fade by animateFloatAsState(if (selected) 1f else 0.55f, label = "fade")
    Row(
        modifier = Modifier.fillMaxSize().padding(start = inset, end = outset).alpha(fade),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(2.dp).fillMaxHeight(0.62f).background(if (selected) Ink.Amber else Ink.Black))
        Spacer(Modifier.width(10.dp))
        Column(verticalArrangement = Arrangement.Center) { content() }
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
                Serif(headline, Modifier.width(132.dp), size = 22.sp, maxLines = 2, align = TextAlign.Center)
                if (hint != null) {
                    Spacer(Modifier.height(4.dp))
                    Mono(hint, Modifier.width(148.dp), maxLines = hintLines, align = TextAlign.Center, color = Ink.Dim)
                }
                if (action != null) {
                    Spacer(Modifier.height(8.dp))
                    Target(action, Modifier.width(124.dp), onClick = onAction)
                }
                if (footer != null) {
                    Mono(
                        footer,
                        Modifier.tap(onClick = onFooter).padding(horizontal = 18.dp, vertical = 10.dp),
                        color = Ink.Dim,
                    )
                }
            }
        }
    }
}

/** Mono line "project · status", with the status in amber when the session waits for the user. */
private fun statusText(session: Session, now: Long, withProject: Boolean): AnnotatedString = buildAnnotatedString {
    if (withProject && session.project.isNotBlank()) append("${session.project} · ")
    withStyle(SpanStyle(color = if (needsUser(session)) Ink.Amber else Ink.Dim)) { append(statusLine(session, now)) }
}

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
                    rowHeight = 62.dp,
                    active = active,
                    onClick = { index -> sessions.getOrNull(index)?.let(onOpen) ?: onSettings() },
                    key = { index -> sessions.getOrNull(index)?.id ?: "settings" },
                ) { index, selected ->
                    val session = sessions.getOrNull(index)
                    WheelRow(selected) {
                        if (session == null) {
                            Mono(Texts.SETTINGS, size = 13.sp, color = Ink.Chalk2)
                        } else {
                            Serif(displayTitle(session), size = if (selected) 21.sp else 18.sp)
                            Spacer(Modifier.height(2.dp))
                            Mono(statusText(session, now, withProject = true))
                        }
                    }
                }
                if (ui.link != Link.ONLINE) {
                    Mono(
                        Texts.OFFLINE,
                        Modifier.align(Alignment.TopCenter).padding(top = 14.dp).background(Ink.Black).padding(horizontal = 6.dp),
                        size = 10.sp,
                        color = Ink.Ember,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// (b) Session detail
// ---------------------------------------------------------------------------------------------

/** A column that scrolls with touch and, one step per click, with the bezel. */
@Composable
private fun BezelColumn(active: Boolean, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 56.dp.toPx() }
    var goal by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(scroll.isScrollInProgress) {
        if (!scroll.isScrollInProgress) goal = scroll.value.toFloat()
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .edgeFade(26.dp)
            .rotaryDetents(enabled = active) { steps ->
                val next = (goal + steps * step).coerceIn(0f, scroll.maxValue.toFloat())
                if (next == goal) {
                    false
                } else {
                    goal = next
                    scope.launch { scroll.animateScrollTo(next.toInt()) }
                    true
                }
            }
            .verticalScroll(scroll)
            // Top and bottom are the narrow parts of a round screen: start lower, end higher.
            // 132 dp of width fit the circle from 26 dp below its top to 26 dp above its bottom.
            .padding(start = 30.dp, end = 30.dp, top = 34.dp, bottom = 64.dp),
    ) {
        content()
    }
}

@Composable
private fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Ink.Line))
}

@Composable
fun DetailScreen(
    session: Session,
    now: Long,
    offline: Boolean,
    active: Boolean,
    onAnswer: (Pending) -> Unit,
    onWrite: () -> Unit,
) {
    val pending = session.livePending(now)
    BezelColumn(active) {
        Mono(
            if (offline) AnnotatedString(Texts.OFFLINE) else statusText(session, now, withProject = true),
            color = if (offline) Ink.Ember else Ink.Dim,
        )
        Spacer(Modifier.height(3.dp))
        Serif(displayTitle(session), size = 22.sp, maxLines = 2)
        Spacer(Modifier.height(10.dp))

        // The action comes first, in the wide middle of the screen: neither a long title nor a
        // long answer may push it out of reach.
        when {
            pending != null -> {
                Target(Texts.ANSWER, Modifier.fillMaxWidth(), primary = true, enabled = !offline) { onAnswer(pending) }
                Spacer(Modifier.height(8.dp))
                Mono("${pending.tool} · ${countdownText(remainingSeconds(pending, now))}", color = Ink.Amber)
                Spacer(Modifier.height(2.dp))
                Mono(pending.summary, maxLines = 3, color = Ink.Chalk2)
            }
            session.status == Status.IDLE ->
                Target(Texts.WRITE, Modifier.fillMaxWidth(), primary = true, enabled = !offline, onClick = onWrite)
            session.status == Status.WAITING -> Mono(Texts.ANSWER_ON_MAC, maxLines = 2, color = Ink.Amber)
            session.status == Status.WORKING -> Mono(Texts.WORKING_NOTE, maxLines = 2, color = Ink.Faint)
            session.status == Status.ENDED -> Mono(Texts.ENDED_NOTE, color = Ink.Faint)
            else -> Unit
        }

        Spacer(Modifier.height(14.dp))
        Hairline()
        Spacer(Modifier.height(12.dp))
        if (session.lastMessage.isBlank()) {
            Mono(Texts.NO_MESSAGE, color = Ink.Faint)
        } else {
            Serif(session.lastMessage.trim(), size = 17.sp, color = Ink.Chalk2, italic = false, maxLines = Int.MAX_VALUE)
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
fun PermissionScreen(session: Session?, pendingId: String, now: Long, active: Boolean, onDone: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    var phase by remember { mutableStateOf<Asking>(Asking.Open) }
    var armed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // The request as last seen, so the screen keeps its text while the outcome is shown.
    val pending = session?.pending?.takeIf { it.id == pendingId }
    val lastSeen = remember { arrayOfNulls<Pending>(1) }
    if (pending != null) lastSeen[0] = pending
    val shown = lastSeen[0]

    LaunchedEffect(Unit) {
        delay(600)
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
        Notice(closed.text, hint = shown?.let { it.summary.ifBlank { it.tool } }, lit = closed.good, hintLines = 1)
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
            Mono(
                if (busy) Texts.SENDING else countdownText(left),
                Modifier.height(17.dp),
                size = 12.sp,
                color = if (hurry && !busy) Ink.Ember else Ink.Amber,
                bold = true,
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
                Mono(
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
                        Mono(Texts.ALLOW_ON_MAC, color = Ink.Dim, maxLines = 2, align = TextAlign.Center)
                    }
                }
            }
            // What is left of the circle below the targets: narrow, good for one short line.
            Box(Modifier.width(d * 0.58f).height(d * 0.224f).padding(top = 4.dp), contentAlignment = Alignment.TopCenter) {
                val problem = error
                if (problem != null) {
                    Mono(problem, size = 10.sp, color = Ink.Ember, maxLines = 2, align = TextAlign.Center)
                } else {
                    Serif(session?.let(::displayTitle).orEmpty(), size = 14.sp, color = Ink.Dim, align = TextAlign.Center)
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
fun MessageScreen(active: Boolean, onText: (String) -> Unit, onKeyboard: () -> Unit) {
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
        rowHeight = 50.dp,
        active = active,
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
    ) { index, selected ->
        WheelRow(selected) {
            when (val choice = choices[index]) {
                Choice.Dictate -> Mono(Texts.DICTATE.lowercase(), size = 14.sp, color = Ink.Amber)
                Choice.Keyboard -> Mono(Texts.KEYBOARD.lowercase(), size = 14.sp, color = Ink.Chalk2)
                is Choice.Quick -> Serif(choice.text, size = 22.sp)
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
        Mono(Texts.MESSAGE_LABEL.lowercase(), color = Ink.Faint)
        Spacer(Modifier.height(6.dp))
        BasicTextField(
            value = text,
            onValueChange = { text = it.take(MAX_PROMPT_CHARS) },
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            textStyle = TextStyle(color = Ink.Chalk, fontFamily = Type.Mono, fontSize = 14.sp, lineHeight = 19.sp),
            cursorBrush = SolidColor(Ink.Amber),
            maxLines = 3,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { done() }),
        )
        Spacer(Modifier.height(4.dp))
        Hairline()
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

    BezelColumn(active) {
        Mono("para ${session?.let(::displayTitle) ?: "…"}", color = Ink.Faint, maxLines = 2)
        Spacer(Modifier.height(6.dp))
        Serif(text, size = 21.sp, maxLines = Int.MAX_VALUE)
        Spacer(Modifier.height(12.dp))
        // Next to the button that was just pressed, wherever a long message has scrolled it.
        error?.let {
            Mono(it, color = Ink.Ember, maxLines = 3)
            Spacer(Modifier.height(8.dp))
        }
        Target(
            if (phase == Sending.Busy) Texts.SENDING else Texts.SEND,
            Modifier.fillMaxWidth(),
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
fun SettingsScreen(link: Link, active: Boolean, onReconnect: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var alerts by remember { mutableStateOf(Prefs.alertsEnabled(context)) }
    BezelColumn(active) {
        Serif(Texts.ALERTS, size = 22.sp)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(48.dp).tap {
                alerts = !alerts
                Prefs.setAlertsEnabled(context, alerts)
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Mono(if (alerts) Texts.ALERTS_ON else Texts.ALERTS_OFF, size = 13.sp, color = if (alerts) Ink.Amber else Ink.Dim)
            Switch(alerts)
        }
        Mono(Texts.ALERTS_NOTE, maxLines = 4, color = Ink.Dim, size = 10.sp)
        Spacer(Modifier.height(14.dp))
        Hairline()
        Spacer(Modifier.height(12.dp))
        Mono(
            when (link) {
                Link.ONLINE -> "mac · en línea"
                Link.CONNECTING -> "mac · conectando"
                Link.NOT_CONFIGURED -> "mac · sin conectar"
                Link.UNAUTHORIZED -> "mac · clave caducada"
                Link.UNREACHABLE -> "mac · ${Texts.OFFLINE}"
            },
            color = if (link == Link.ONLINE) Ink.Dim else Ink.Ember,
        )
        Spacer(Modifier.height(8.dp))
        Target(Texts.RECONNECT, Modifier.fillMaxWidth(), onClick = onReconnect)
    }
}

/** A drawn switch: a thin track and a point that is amber when on. */
@Composable
private fun Switch(on: Boolean) {
    val position by animateFloatAsState(if (on) 1f else 0f, label = "switch")
    Canvas(Modifier.size(width = 36.dp, height = 20.dp)) {
        val radius = size.height / 2
        drawRoundRect(
            if (on) Ink.Amber else Ink.Rule,
            style = Stroke(1.dp.toPx()),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius),
        )
        val x = radius + (size.width - 2 * radius) * position
        drawCircle(if (on) Ink.Amber else Ink.Faint, radius - 4.dp.toPx(), Offset(x, radius))
    }
}
