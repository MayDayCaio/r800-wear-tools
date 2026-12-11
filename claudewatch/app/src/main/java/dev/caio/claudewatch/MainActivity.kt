package dev.caio.claudewatch

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.foundation.SwipeToDismissKeys
import androidx.wear.compose.material3.SwipeToDismissBox
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Session asked for by a notification or the tile; cleared once the app has opened it. */
    private val wanted = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) wanted.value = intent?.getStringExtra(EXTRA_SESSION)
        setContent { ClaudeApp(wanted, onExit = ::finish) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_SESSION)?.let { wanted.value = it }
    }

    override fun onStart() {
        super.onStart()
        Bridge.acquire(this)
        Bridge.foreground.value = true
        // The alert service may be deep in a back-off wait; whoever opens the app wants it now.
        Bridge.retryNow()
        // The toggle is on by default: opening the app once is what starts the alerts.
        AlertService.sync(this)
    }

    override fun onStop() {
        Bridge.foreground.value = false
        Bridge.release()
        super.onStop()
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

@Composable
fun ClaudeApp(wanted: MutableState<String?>, onExit: () -> Unit) {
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
    var opened by remember { mutableStateOf(false) }

    fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    // Open on the session a notification or the tile asked for. On a plain launch, go straight
    // to a permission request if one is waiting: that is what the user came for, and it is on a
    // timer. This happens once per launch, never while the user is already doing something.
    LaunchedEffect(wanted.value, ui.state != null) {
        val state = ui.state ?: return@LaunchedEffect
        val id = wanted.value
        val current = ui.now()
        val session = when {
            id != null -> state.sessions.firstOrNull { it.id == id }
            !opened -> state.sessions.firstOrNull { it.livePending(current) != null }
            else -> null
        }
        opened = true
        wanted.value = null
        if (session != null) {
            stack.clear()
            stack += Screen.Sessions
            stack += Screen.Detail(session.id)
            session.livePending(current)?.let { stack += Screen.Permission(session.id, it.id) }
        }
    }

    BackHandler(enabled = stack.size > 1) { pop() }

    val top = stack.last()
    val below = stack.getOrNull(stack.size - 2)
    SwipeToDismissBox(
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
                    push = { stack += it },
                    pop = ::pop,
                    popTo = { keep -> while (stack.size > 1 && stack.last() != keep) stack.removeAt(stack.lastIndex) },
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
