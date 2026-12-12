package dev.caio.claudewatch

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.foundation.SwipeToDismissKeys
import androidx.wear.compose.material3.SwipeToDismissBox
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One opening of the app: a launch, a return from the background, a tap on a notification or on
 * the tile. [atMs] is `elapsedRealtime` at that moment.
 */
data class Opening(val seq: Int, val atMs: Long)

class MainActivity : ComponentActivity() {
    /** Session asked for by a notification or the tile; cleared once the app has opened it. */
    private val wanted = mutableStateOf<String?>(null)
    private val opening = mutableStateOf(Opening(0, 0L))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) wanted.value = intent?.getStringExtra(EXTRA_SESSION)
        setContent { ClaudeApp(wanted, opening, onExit = ::finish) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_SESSION)?.let {
            wanted.value = it
            opened()
        }
    }

    override fun onStart() {
        super.onStart()
        Bridge.acquire(this)
        Bridge.foreground.value = true
        // The alert service may be deep in a back-off wait; whoever opens the app wants it now.
        Bridge.retryNow()
        // The toggle is on by default: opening the app once is what starts the alerts.
        AlertService.sync(this)
        opened()
    }

    override fun onStop() {
        Bridge.foreground.value = false
        Bridge.release()
        super.onStop()
    }

    private fun opened() {
        opening.value = Opening(opening.value.seq + 1, SystemClock.elapsedRealtime())
    }
}

/** Where the user is. The back stack is a plain list of these. */
sealed interface Screen {
    data object Sessions : Screen
    data object Settings : Screen
    data class Detail(val sessionId: String) : Screen
    data class Permission(val sessionId: String, val pendingId: String) : Screen
    data class Message(val sessionId: String) : Screen
    data class Keyboard(val sessionId: String) : Screen
    data class Confirm(val sessionId: String, val text: String) : Screen
}

/**
 * The back stack after an opening lands on [landing]. Normally it is the list, the session and,
 * if it asks for permission, the request on top, so that "back" walks out the usual way.
 * [explicit]: the user asked for this session (notification, tile). Otherwise, a user who was
 * writing a message keeps it: the request goes on top and answering it returns to the message.
 */
fun stackFor(stack: List<Screen>, landing: Landing, explicit: Boolean): List<Screen> {
    val request = landing.pendingId?.let { Screen.Permission(landing.sessionId, it) }
    val top = stack.lastOrNull()
    val writing = top is Screen.Message || top is Screen.Keyboard || top is Screen.Confirm
    return when {
        // Already there (the app comes back with the request still open): nothing moves.
        request != null && top == request -> stack
        !explicit && writing && request != null -> stack + request
        else -> listOfNotNull(Screen.Sessions, Screen.Detail(landing.sessionId), request)
    }
}

/** Ids of the permission requests that are open right now. */
fun liveRequests(state: BridgeState, now: Long): Set<String> =
    state.sessions.mapNotNullTo(HashSet()) { it.livePending(now)?.id }

/**
 * A permission request that is open and that the app has not shown yet ([known] holds the ones
 * it has): of several, the one that expires first. Null when there is none.
 */
fun newRequest(state: BridgeState, known: Set<String>, now: Long): Landing? =
    state.sessions
        .mapNotNull { session -> session.livePending(now)?.takeIf { it.id !in known }?.let { session to it } }
        .minWithOrNull(compareBy({ it.second.expiresAt }, { it.first.id }))
        ?.let { (session, pending) -> Landing(session.id, pending.id) }

/**
 * The back stack after a request appears while the app is already on screen. It goes on top of
 * wherever the user is, so answering it returns there, message being written included. It waits
 * its turn behind another request on screen, open or showing how it ended (that screen closes
 * itself), and behind the keyboard, which would lose what was typed.
 */
fun stackWithRequest(stack: List<Screen>, landing: Landing): List<Screen> {
    val request = Screen.Permission(landing.sessionId, landing.pendingId ?: return stack)
    return when (stack.lastOrNull()) {
        is Screen.Permission, is Screen.Keyboard -> stack
        else -> stack + request
    }
}

/** [known] plus the request on top of [stack], if any: on screen means shown, however it got there. */
fun shownRequests(known: Set<String>, stack: List<Screen>): Set<String> =
    (stack.lastOrNull() as? Screen.Permission)?.let { known + it.pendingId } ?: known

/** How long after an opening a permission request still takes the screen by itself. */
private const val OPENING_WINDOW_MS = 4_000L

/** How long the screen must go untouched before a new request may take it. */
private const val QUIET_MS = 1_200L

@Composable
fun ClaudeApp(wanted: MutableState<String?>, openings: State<Opening>, onExit: () -> Unit) {
    val opening = openings.value
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val ui by Bridge.ui.collectAsState()
    // The Mac's clock, ticking once a second for countdowns and "hace 5 min".
    val now by produceState(ui.now(), ui) {
        while (true) {
            value = ui.now()
            delay(1_000)
        }
    }
    val stack = remember { mutableStateListOf<Screen>(Screen.Sessions) }
    // Counts what the user does with the stack, to tell it from what an opening does.
    var moves by remember { mutableIntStateOf(0) }
    // Requests the app has already had the chance to show: a new one takes the screen once.
    val known = remember { HashSet<String>() }
    // The last opening whose effect has finished. Compared with [openings] read directly, so the
    // jump below holds back from the moment onStart runs, not a frame later.
    var openingDone by remember { mutableIntStateOf(0) }
    var touching by remember { mutableStateOf(false) }
    val lastTouchMs = remember { longArrayOf(0L) }

    fun pop() {
        moves++
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    // Every time the app is opened (launched, brought back, or from a notification or the tile)
    // it goes to the session that was asked for and, above all, straight to a permission request
    // that is waiting: that is what the user raised the wrist for, and it is on a timer. The
    // state on screen may be older than the request, so this keeps looking for a few seconds,
    // until the first fresh state has had time to arrive, and stops as soon as the user does
    // anything: the screen never changes under a finger.
    LaunchedEffect(opening.seq) {
        if (opening.seq == 0) return@LaunchedEffect
        val movesAtOpening = moves
        var target = wanted.value
        val openAtStart = Bridge.ui.value.let { latest -> latest.state?.let { liveRequests(it, latest.now()) } }.orEmpty()
        try {
            withTimeoutOrNull(OPENING_WINDOW_MS) {
                Bridge.ui.first { latest ->
                    if (moves != movesAtOpening) return@first true
                    wanted.value?.let { target = it }
                    val state = latest.state ?: return@first false
                    val landing = landing(state, target, latest.now()) ?: return@first false
                    val next = stackFor(stack, landing, explicit = wanted.value != null)
                    wanted.value = null
                    if (stack.toList() != next) {
                        stack.clear()
                        stack.addAll(next)
                    }
                    // A session that was asked for may start asking for permission a moment later.
                    landing.pendingId != null
                }
            }
        } finally {
            // What the opening could show had its chance; only later requests jump in. If the
            // user took over, the opening stopped looking: what came in since is still new.
            val openNow = Bridge.ui.value.let { latest -> latest.state?.let { liveRequests(it, latest.now()) } }.orEmpty()
            known += if (moves != movesAtOpening) openAtStart else openNow
            openingDone = opening.seq
        }
        wanted.value = null
    }

    // While the app is on screen, a request that appears after the opening takes the screen
    // too: the user is looking at the watch and the request is on a timer. It waits for the
    // screen to go untouched for a moment, never takes away a decision under way on another
    // request, and goes on top of wherever the user is, so answering it returns there.
    LaunchedEffect(Unit) {
        combine(
            Bridge.ui,
            Bridge.foreground,
            snapshotFlow { Triple(stack.lastOrNull(), touching, openings.value.seq != openingDone) },
        ) { latest, inApp, gate -> Triple(latest, inApp, gate) }
            .collectLatest { (latest, inApp, gate) ->
                val (_, finger, _) = gate
                // Read now, not from the flow: an opening that onStart has just begun is not in
                // it until the next snapshot apply, and must already hold the jump back.
                fun opening() = openings.value.seq != openingDone
                known.addAll(shownRequests(known, stack))
                val state = latest.state ?: return@collectLatest
                if (!inApp || opening() || latest.link != Link.ONLINE) return@collectLatest
                // Forget what is over, so the set stays as small as what is open.
                known.retainAll(liveRequests(state, latest.now()) + shownRequests(emptySet(), stack))
                if (finger || newRequest(state, known, latest.now()) == null) return@collectLatest
                val quiet = QUIET_MS - (SystemClock.elapsedRealtime() - lastTouchMs[0])
                if (quiet > 0) delay(quiet)
                if (opening() || !Bridge.foreground.value) return@collectLatest
                // Look again: the request may have been answered on the Mac in the meantime.
                val fresh = Bridge.ui.value.let { now -> now.state?.let { newRequest(it, known, now.now()) } } ?: return@collectLatest
                val next = stackWithRequest(stack, fresh)
                if (next == stack.toList()) return@collectLatest
                fresh.pendingId?.let { known += it }
                stack.clear()
                stack.addAll(next)
            }
    }

    BackHandler(enabled = stack.size > 1) { pop() }

    val top = stack.last()
    val below = stack.getOrNull(stack.size - 2)
    SwipeToDismissBox(
        modifier = Modifier.pointerInput(Unit) {
            // Only watches: every touch still reaches the screen below.
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    touching = event.changes.any { it.pressed }
                    lastTouchMs[0] = SystemClock.elapsedRealtime()
                }
            }
        },
        onDismissed = { if (stack.size > 1) pop() else onExit() },
        backgroundKey = below ?: SwipeToDismissKeys.Background,
        contentKey = top,
    ) { isBackground ->
        val screen = if (isBackground) below else top
        Box(Modifier.fillMaxSize().background(Ink.Black)) {
            if (screen != null) {
                Show(
                    screen = screen,
                    ui = ui,
                    now = now,
                    active = !isBackground,
                    push = {
                        moves++
                        stack += it
                    },
                    pop = ::pop,
                    popTo = { keep ->
                        moves++
                        while (stack.size > 1 && stack.last() != keep) stack.removeAt(stack.lastIndex)
                    },
                    reconnect = { scope.launch { Bridge.reconnect(context) } },
                )
            }
        }
    }
}

@Composable
private fun Show(
    screen: Screen,
    ui: BridgeUi,
    now: Long,
    active: Boolean,
    push: (Screen) -> Unit,
    pop: () -> Unit,
    popTo: (Screen) -> Unit,
    reconnect: () -> Unit,
) {
    val offline = ui.link != Link.ONLINE
    fun session(id: String): Session? = ui.state?.sessions?.firstOrNull { it.id == id }

    when (screen) {
        Screen.Sessions -> SessionsScreen(
            ui = ui,
            now = now,
            active = active,
            onOpen = { push(Screen.Detail(it.id)) },
            onSettings = { push(Screen.Settings) },
            onRetry = reconnect,
        )
        Screen.Settings -> SettingsScreen(link = ui.link, active = active, onReconnect = reconnect)
        is Screen.Detail -> {
            val session = session(screen.sessionId)
            if (session == null) {
                // No state at all means the Mac went away, not the session.
                if (ui.state == null) Notice(Texts.UNREACHABLE, Texts.UNREACHABLE_HINT) else Notice(Texts.GONE, hint = null)
            } else {
                DetailScreen(
                    session = session,
                    now = now,
                    offline = offline,
                    active = active,
                    onAnswer = { push(Screen.Permission(session.id, it.id)) },
                    onWrite = { push(Screen.Message(session.id)) },
                )
            }
        }
        is Screen.Permission -> PermissionScreen(
            session = session(screen.sessionId),
            pendingId = screen.pendingId,
            now = now,
            active = active,
            onDone = pop,
        )
        is Screen.Message -> MessageScreen(
            active = active,
            onText = { push(Screen.Confirm(screen.sessionId, it)) },
            onKeyboard = { push(Screen.Keyboard(screen.sessionId)) },
        )
        is Screen.Keyboard -> KeyboardScreen(
            onText = {
                pop()
                push(Screen.Confirm(screen.sessionId, it))
            },
        )
        is Screen.Confirm -> ConfirmScreen(
            session = session(screen.sessionId),
            sessionId = screen.sessionId,
            text = screen.text,
            active = active,
            onSent = { popTo(Screen.Detail(screen.sessionId)) },
        )
    }
}
