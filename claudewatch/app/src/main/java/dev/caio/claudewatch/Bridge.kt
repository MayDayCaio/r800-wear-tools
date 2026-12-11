package dev.caio.claudewatch

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What the app knows about the bridge right now. [receivedAtMs] is elapsedRealtime of [state].
 * [idleSince] holds, per idle session, when the app saw its turn end ([trackIdleSince]).
 */
data class BridgeUi(
    val link: Link,
    val state: BridgeState?,
    val receivedAtMs: Long,
    val idleSince: Map<String, Long> = emptyMap(),
) {
    /** The Mac's clock now. */
    fun now(): Long = serverNow(
        state?.serverTime ?: 0L, receivedAtMs, SystemClock.elapsedRealtime(), System.currentTimeMillis() / 1000L,
    )
}

/**
 * The one connection to the bridge, shared by the activity, the alert service, the tile and the
 * provider. Whoever needs live state calls [acquire]; a single long-poll loop runs while anyone
 * holds it, so the watch never polls twice at once.
 */
object Bridge {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pollThread = Executors.newCachedThreadPool { Thread(it, "bridge-poll").apply { isDaemon = true } }
    private val client = BridgeClient()
    private val quickClient = BridgeClient(connectTimeoutMs = 2_000, readTimeoutMs = 3_000)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val _ui = MutableStateFlow(BridgeUi(Link.CONNECTING, null, 0L))

    @Volatile private var store: ConfigStore? = null
    private var holders = 0
    private var loop: Job? = null
    private var publisher: Job? = null

    /** The last state a provider query fetched itself; idle tracking continues from it. */
    @Volatile private var lastSnapshot: BridgeUi? = null

    val ui: StateFlow<BridgeUi> = _ui.asStateFlow()

    /** True while the app is on screen: alerts are shown there, not as notifications. */
    val foreground = MutableStateFlow(false)

    private fun store(context: Context): ConfigStore =
        store ?: synchronized(this) {
            store ?: ConfigStore(File(context.applicationContext.filesDir, "bridge.json")).also { store = it }
        }

    @Synchronized
    fun acquire(context: Context) {
        val store = store(context)
        if (publisher == null) publisher = scope.launch { publish(context.applicationContext) }
        if (holders++ == 0) loop = scope.launch { poll(store) }
    }

    /**
     * Tells readers of [StateProvider] when what it would return changes. It rides on [ui], which
     * only moves when the poll loop (app on screen or alerts on) gets an answer or loses the Mac:
     * no polling of its own. [publicChanges] decides what counts as a change. Its first value is
     * the current one, so the first [acquire] notifies once; that is harmless and also covers a
     * reader that queried before the app started.
     */
    private suspend fun publish(context: Context) {
        publicChanges(ui) { it.now() }
            .collect { context.contentResolver.notifyChange(StateProvider.URI, null) }
    }

    @Synchronized
    fun release() {
        if (holders == 0) return
        if (--holders == 0) {
            loop?.cancel()
            loop = null
            client.cancelLongPoll()
        }
    }

    /** Skips the current back-off wait: the user asked to try again, or just opened the app. */
    fun retryNow() {
        wake.trySend(Unit)
    }

    /** Reads the provisioned file again (the user tapped "Volver a conectar") and retries. */
    suspend fun reconnect(context: Context) {
        val store = store(context)
        withContext(Dispatchers.IO) { store.reload() }
        retryNow()
    }

    suspend fun answer(context: Context, pendingId: String, allow: Boolean): Reply<Unit> =
        post(context) { client.permission(it, pendingId, allow) }

    suspend fun send(context: Context, sessionId: String, text: String): Reply<Unit> =
        post(context) { client.prompt(it, sessionId, text) }

    private suspend fun post(context: Context, call: (BridgeConfig) -> Reply<Unit>): Reply<Unit> {
        val store = store(context)
        val reply = withContext(Dispatchers.IO) {
            val config = store.current() ?: return@withContext Reply.Unreachable
            call(config)
        }
        // The state is about to change; do not sit out a back-off wait before seeing it.
        retryNow()
        return reply
    }

    /**
     * State for a caller that cannot wait for the loop (tile, provider). Uses the live state when
     * the loop has one from the last [FRESH_MS]; otherwise asks the bridge once, with short
     * timeouts. Blocks; never call it on the main thread.
     */
    fun snapshot(context: Context): BridgeUi {
        val live = _ui.value
        val age = SystemClock.elapsedRealtime() - live.receivedAtMs
        if (live.link == Link.ONLINE && live.state != null && age < FRESH_MS) return live
        val store = store(context)
        val config = store.current() ?: return BridgeUi(Link.NOT_CONFIGURED, null, 0L)
        // Track turn ends against the newest state the app has seen, from the loop or an earlier
        // query, so a value read twice stays put. It is not continuous: anything could have
        // happened since.
        val base = lastSnapshot?.takeIf { it.state != null && it.receivedAtMs > live.receivedAtMs } ?: live
        return when (val reply = quickClient.state(config)) {
            is Reply.Ok -> BridgeUi(
                Link.ONLINE, reply.value, SystemClock.elapsedRealtime(),
                base.state?.let { trackIdleSince(it, reply.value, base.idleSince, continuous = false) }.orEmpty(),
            ).also { lastSnapshot = it }
            Reply.Unauthorized -> BridgeUi(Link.UNAUTHORIZED, null, 0L)
            else -> BridgeUi(Link.UNREACHABLE, null, 0L)
        }
    }

    private suspend fun poll(store: ConfigStore) {
        var failures = 0
        // After any failure the next request is a plain read, the quickest way back to a known
        // state. A bridge that restarted unnoticed is covered too: it answers a long poll at
        // once when `since` is not its current seq, also when it is ahead of it.
        var resync = true
        while (currentCoroutineContext().isActive) {
            val config = withContext(Dispatchers.IO) { store.current() }
            if (config == null) {
                _ui.value = BridgeUi(Link.NOT_CONFIGURED, null, 0L)
                resync = true
                pause(backoffMs(++failures, foreground.value))
                continue
            }
            val previous = _ui.value.state
            val since = previous?.seq
            val started = SystemClock.elapsedRealtime()
            // A long poll answers the state that follows `since`; a plain read may skip changes.
            val continuous = !resync && since != null
            val reply = cancellable(onCancel = client::cancelLongPoll) {
                if (resync || since == null) client.state(config) else client.events(config, since)
            }
            val took = SystemClock.elapsedRealtime() - started
            when (reply) {
                is Reply.Ok -> {
                    failures = 0
                    resync = false
                    val changed = stateChanged(previous, reply.value) || _ui.value.link != Link.ONLINE
                    val idleSince = trackIdleSince(previous, reply.value, _ui.value.idleSince, continuous)
                    _ui.value = BridgeUi(Link.ONLINE, reply.value, SystemClock.elapsedRealtime(), idleSince)
                    delay(nextPollDelayMs(took, changed))
                }
                else -> {
                    resync = true
                    failures++
                    // The Mac may have a new address or token: read the provisioned file again,
                    // but not on every round of a long outage.
                    if (shouldReloadConfig(failures, reply == Reply.Unauthorized)) {
                        val reconfigured = withContext(Dispatchers.IO) { store.reload() }
                        if (reconfigured) continue
                    }
                    _ui.value = when (reply) {
                        Reply.Unauthorized -> BridgeUi(Link.UNAUTHORIZED, null, 0L)
                        // Keep the last state on screen, marked as stale by the link.
                        else -> _ui.value.copy(link = Link.UNREACHABLE)
                    }
                    pause(backoffMs(failures, foreground.value))
                }
            }
        }
    }

    /** Waits [ms], or less if [retryNow] is called. */
    private suspend fun pause(ms: Long) {
        withTimeoutOrNull(ms) { wake.receive() }
    }

    /** Runs a blocking call on a poll thread; cancelling the coroutine calls [onCancel] to unblock it. */
    private suspend fun <T> cancellable(onCancel: () -> Unit, block: () -> T): T =
        suspendCancellableCoroutine { continuation ->
            val future = pollThread.submit {
                val result = runCatching(block)
                if (continuation.isActive) continuation.resumeWith(result)
            }
            continuation.invokeOnCancellation {
                future.cancel(false)
                onCancel()
            }
        }

    private const val FRESH_MS = 90_000L
}
