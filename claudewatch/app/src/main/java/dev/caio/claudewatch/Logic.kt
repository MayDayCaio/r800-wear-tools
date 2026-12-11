package dev.caio.claudewatch

import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** State of the link to the bridge, as the app shows it. */
enum class Link { CONNECTING, ONLINE, NOT_CONFIGURED, UNAUTHORIZED, UNREACHABLE }

// ---------------------------------------------------------------------------------------------
// Time
// ---------------------------------------------------------------------------------------------

/**
 * The Mac's clock now, in Unix seconds. Countdowns use the Mac's own `serverTime` plus the time
 * elapsed on the watch since it arrived, so a watch with a wrong clock still counts right.
 * Without a server time (0) the watch's wall clock is the best there is.
 */
fun serverNow(serverTime: Long, receivedAtElapsedMs: Long, nowElapsedMs: Long, wallClockSec: Long): Long =
    if (serverTime <= 0L) wallClockSec else serverTime + max(0L, nowElapsedMs - receivedAtElapsedMs) / 1000L

fun remainingSeconds(pending: Pending, now: Long): Long = max(0L, pending.expiresAt - now)

/** Share of the request's lifetime that is left, 1 at creation and 0 at expiry. */
fun remainingFraction(pending: Pending, now: Long): Float {
    val total = pending.expiresAt - pending.createdAt
    if (total <= 0L) return 0f
    return (remainingSeconds(pending, now).toFloat() / total).coerceIn(0f, 1f)
}

/** The pending request, only while it can still be answered. */
fun Session.livePending(now: Long): Pending? = pending?.takeIf { status == Status.WAITING && it.expiresAt > now }

// ---------------------------------------------------------------------------------------------
// Order and urgency
// ---------------------------------------------------------------------------------------------

private fun rank(session: Session, now: Long): Int = when (session.status) {
    Status.WAITING -> if (session.livePending(now) != null) 0 else 1
    Status.WORKING -> 2
    Status.IDLE -> 3
    Status.UNKNOWN -> 4
    Status.ENDED -> 5
}

/** Whoever needs the user first: open permission requests, then waiting, working, idle, ended. */
fun sortSessions(sessions: List<Session>, now: Long): List<Session> =
    sessions.sortedWith(compareBy<Session> { rank(it, now) }.thenByDescending { it.updatedAt }.thenBy { it.id })

/** The session to show when there is room for one. Ended sessions are never urgent. */
fun mostUrgent(state: BridgeState?, now: Long): Session? =
    state?.sessions?.let { sortSessions(it, now) }?.firstOrNull { it.status != Status.ENDED }

/**
 * Where the app goes when it is opened. With [wanted] (the session a notification or the tile
 * asked for) it is that session, on its permission request if it holds one; null when the bridge
 * no longer lists it. On a plain opening it is the permission request that expires first, since
 * that is what the user raised the wrist for; null when nobody asks.
 */
data class Landing(val sessionId: String, val pendingId: String?)

fun landing(state: BridgeState, wanted: String?, now: Long): Landing? {
    if (wanted != null) {
        val session = state.sessions.firstOrNull { it.id == wanted } ?: return null
        return Landing(session.id, session.livePending(now)?.id)
    }
    return state.sessions
        .mapNotNull { session -> session.livePending(now)?.let { session to it } }
        .minWithOrNull(compareBy({ it.second.expiresAt }, { it.first.id }))
        ?.let { (session, pending) -> Landing(session.id, pending.id) }
}

// ---------------------------------------------------------------------------------------------
// Words (Spanish, Spain)
// ---------------------------------------------------------------------------------------------

object Texts {
    const val APP = "Claude"
    const val ALLOW = "Permitir"
    const val DENY = "Denegar"
    const val ALLOWED = "Permitido"
    const val DENIED = "Denegado"
    const val ALLOW_ON_MAC = "Permitir:\nen el Mac"
    const val EXPIRED = "Caducó: decide en el Mac"
    const val SOLVED_ELSEWHERE = "Resuelto en el Mac"
    const val SEND_FAILED = "No se envió. Prueba otra vez."
    const val SENDING = "Enviando…"
    const val SENT = "Enviado"
    const val BUSY = "La sesión está ocupada"
    const val CLAUDE_UNAVAILABLE = "Claude no está disponible en el Mac"
    const val GONE = "La sesión ya no existe"
    const val CONNECTING = "Conectando…"
    const val NOT_CONFIGURED = "Sin conectar"
    const val NOT_CONFIGURED_HINT = "Abre Reloj en el Mac y pulsa Conectar"
    const val UNAUTHORIZED = "Clave caducada"
    const val UNREACHABLE = "No llego al Mac"
    const val UNREACHABLE_HINT = "¿Está encendido? Revisa Tailscale o la wifi"
    const val NO_SESSIONS = "Nada en marcha"
    const val NO_SESSIONS_HINT = "Abre Claude Code en el Mac"
    const val RETRY = "Reintentar"
    const val OFFLINE = "sin conexión"
    const val SETTINGS = "ajustes"
    const val ANSWER = "Responder"
    const val WRITE = "Enviar mensaje"
    const val SEND = "Enviar"
    const val DICTATE = "Dictar"
    const val KEYBOARD = "Teclado"
    const val DONE = "Listo"
    const val MESSAGE_LABEL = "Mensaje"
    const val ANSWER_ON_MAC = "Te espera: responde en el Mac"
    const val ON_MAC_NOTE = "Responde en el Mac"
    const val UNKNOWN_NOTE = "Míralo en el Mac"
    const val WORKING_NOTE = "Cuando acabe podrás escribirle"
    const val SETTINGS_HINT = "avisos y conexión"
    const val TO = "para"
    const val NOW = "ahora"
    const val ALERTS = "Avisos"
    const val ALERTS_ON = "activados"
    const val ALERTS_OFF = "desactivados"
    const val ALERTS_NOTE = "Conexión abierta con el Mac: gasta algo más de batería."
    const val RECONNECT = "Reconectar"
    const val SERVICE_TITLE = "Avisos de Claude activos"
    const val FINISHED = "Ha terminado"
    const val WAITS_FOR_YOU = "Te espera"
    const val ASKS_PERMISSION = "Pide permiso"
    const val UNTITLED = "Sesión sin título"
    val QUICK_REPLIES = listOf("Continúa", "Sí", "No", "Para")
}

private val WHITESPACE = Regex("\\s+")

/** The title on one line: a raw first prompt can bring line breaks and runs of spaces. */
fun displayTitle(session: Session): String =
    session.title.trim().replace(WHITESPACE, " ").ifEmpty { session.project.trim().ifEmpty { Texts.UNTITLED } }

/** Marks left hanging when a sentence is cut after a word. */
private val HANGING = charArrayOf(',', ';', ':', '.', '…', '-', '–', '—', '(', '[', '«', '"', '\'', '¿', '¡')

/**
 * [text] when it [fits]; otherwise as many of its whole words as fit, with an ellipsis. A title
 * is never cut in the middle of a word. When not even the first word fits, [text] comes back
 * whole and the caller's own overflow rule applies.
 */
fun fitWords(text: String, fits: (String) -> Boolean): String {
    val flat = text.trim().replace(WHITESPACE, " ")
    if (flat.isEmpty() || fits(flat)) return flat
    val words = flat.split(' ')
    for (count in words.size - 1 downTo 1) {
        val candidate = words.take(count).joinToString(" ").trimEnd(*HANGING).trimEnd() + "…"
        if (candidate.length > 1 && fits(candidate)) return candidate
    }
    return flat
}

/**
 * [text] when it [fits]; otherwise its longest beginning that fits with an ellipsis after it.
 * For names (a project, a file), which have no words to cut between. Empty when nothing fits.
 */
fun fitChars(text: String, fits: (String) -> Boolean): String {
    val flat = text.trim()
    if (flat.isEmpty() || fits(flat)) return flat
    for (count in flat.length - 1 downTo 1) {
        // Never split a surrogate pair, and leave no space or mark hanging before the ellipsis.
        if (Character.isHighSurrogate(flat[count - 1])) continue
        val candidate = flat.take(count).trimEnd().trimEnd(*HANGING) + "…"
        if (candidate.length > 1 && fits(candidate)) return candidate
    }
    return ""
}

/**
 * A message from Claude as plain lines for a small screen: Markdown emphasis, code marks and
 * heading marks go away, list items start with a middle dot, blank lines collapse to one.
 */
fun plainProse(text: String): String =
    text.trim().lines().joinToString("\n") { raw ->
        val line = raw.trim()
        when {
            line.startsWith("```") -> ""
            else -> line
                .replace(Regex("^#{1,6}\\s+"), "")
                .replace(Regex("^[-*+]\\s+"), "· ")
                .replace("**", "")
                .replace("`", "")
        }
    }.replace(Regex("\n{3,}"), "\n\n").trim()

/** Short status in lower case, the way the mono lines read. */
fun statusLabel(session: Session, now: Long): String = when (session.status) {
    Status.WAITING -> if (session.livePending(now) != null) "pide permiso" else "te espera"
    Status.WORKING -> "trabajando"
    Status.IDLE -> "en reposo"
    Status.ENDED -> "terminada"
    Status.UNKNOWN -> "estado desconocido"
}

/** "hace 5 min" for a moment in the past; "ahora" under a minute or for a clock that disagrees. */
fun agoText(then: Long, now: Long): String {
    val seconds = now - then
    return when {
        then <= 0L || seconds < 60L -> "ahora"
        seconds < 3600L -> "hace ${seconds / 60L} min"
        seconds < 86_400L -> "hace ${seconds / 3600L} h"
        else -> "hace ${seconds / 86_400L} d"
    }
}

/** What goes with the status: what it is doing or, when it is not doing anything, since when. */
fun statusDetail(session: Session, now: Long): String? = when (session.status) {
    Status.WORKING -> session.activity
    Status.IDLE, Status.ENDED -> agoText(session.updatedAt, now)
    else -> null
}

/** Status and its detail on one line, the status first so that it is never the part cut. */
fun statusLine(session: Session, now: Long): String {
    val label = statusLabel(session, now)
    return statusDetail(session, now)?.let { "$label · $it" } ?: label
}

/** True when the row should carry the accent: the user is the one holding it up. */
fun needsUser(session: Session): Boolean = session.status == Status.WAITING

fun countdownText(remainingSeconds: Long): String =
    if (remainingSeconds <= 0L) "caducó" else "$remainingSeconds s"

/** Tools whose `summary` is what they act on: the command, or the path of the file. */
private val DESCRIBED_TOOLS = setOf("Bash", "Write", "Edit", "MultiEdit", "NotebookEdit")

/**
 * Whether "Permitir" may be offered on the watch. Allowing cannot be taken back, so it needs
 * the whole request in sight: a tool whose summary says what it will do, and the bridge's word
 * ([Pending.complete]) that the summary was not cut. Anything else can only be denied here, or
 * decided on the Mac.
 */
fun canAllowFromWatch(pending: Pending): Boolean =
    pending.complete && pending.tool in DESCRIBED_TOOLS && pending.summary.isNotBlank()

/** What to do with "Permitir" / "Denegar" tapped on a notification. */
enum class ActionCheck {
    /** The request is the one the session holds now: answer it. */
    SEND,

    /** The session holds something else, or the action is not on offer: do nothing at all. */
    IGNORE,

    /** Nothing is held any more: tell the user the Mac decides. */
    EXPIRED,
}

/**
 * A notification can outlive its request. Its action counts only while [sessionId] still holds
 * [pendingId]; and "Permitir" only while the watch may allow that request.
 */
fun checkAction(state: BridgeState, sessionId: String, pendingId: String, allow: Boolean, now: Long): ActionCheck {
    val held = state.sessions.firstOrNull { it.id == sessionId }?.livePending(now) ?: return ActionCheck.EXPIRED
    return when {
        held.id != pendingId -> ActionCheck.IGNORE
        allow && !canAllowFromWatch(held) -> ActionCheck.IGNORE
        else -> ActionCheck.SEND
    }
}

/** One line of at most [max] characters: whitespace collapsed, cut with an ellipsis. */
fun preview(text: String, max: Int = 140): String {
    val flat = text.trim().replace(Regex("\\s+"), " ")
    return if (flat.length <= max) flat else flat.take(max - 1).trimEnd() + "…"
}

const val MAX_PROMPT_CHARS = 2000

/** What may be sent as a prompt: trimmed, at most 2000 characters, null when empty. */
fun cleanPrompt(text: String?): String? =
    text?.trim()?.take(MAX_PROMPT_CHARS)?.trimEnd()?.ifEmpty { null }

// ---------------------------------------------------------------------------------------------
// Answers to the user's actions
// ---------------------------------------------------------------------------------------------

/** What to tell the user after answering a permission request. */
fun permissionResultText(reply: Reply<Unit>, allow: Boolean): String = when (reply) {
    is Reply.Ok -> if (allow) Texts.ALLOWED else Texts.DENIED
    // 404: the bridge no longer holds it, so the dialog on the Mac decides.
    is Reply.Rejected -> if (reply.code == 404) Texts.EXPIRED else Texts.SEND_FAILED
    Reply.Unauthorized -> Texts.UNAUTHORIZED
    Reply.Unreachable -> Texts.UNREACHABLE
}

/** What to tell the user after sending a prompt. */
fun promptResultText(reply: Reply<Unit>): String = when (reply) {
    is Reply.Ok -> Texts.SENT
    is Reply.Rejected -> when (reply.code) {
        409 -> Texts.BUSY
        404 -> Texts.GONE
        // The bridge could not start `claude` on the Mac.
        503 -> Texts.CLAUDE_UNAVAILABLE
        else -> Texts.SEND_FAILED
    }
    Reply.Unauthorized -> Texts.UNAUTHORIZED
    Reply.Unreachable -> Texts.UNREACHABLE
}

// ---------------------------------------------------------------------------------------------
// One-glance summary (tile) and what other apps may read (provider)
// ---------------------------------------------------------------------------------------------

/** What fits on a tile: two lines, whether it wants attention, and the session a tap opens. */
data class Glance(val headline: String, val detail: String, val sessionId: String?, val urgent: Boolean)

fun glance(link: Link, state: BridgeState?, now: Long): Glance {
    if (link == Link.NOT_CONFIGURED) return Glance(Texts.NOT_CONFIGURED, Texts.NOT_CONFIGURED_HINT, null, false)
    if (link == Link.UNAUTHORIZED) return Glance(Texts.UNAUTHORIZED, Texts.NOT_CONFIGURED_HINT, null, false)
    if (link != Link.ONLINE || state == null) return Glance(Texts.UNREACHABLE, Texts.UNREACHABLE_HINT, null, false)
    val session = mostUrgent(state, now) ?: return Glance(Texts.NO_SESSIONS, Texts.NO_SESSIONS_HINT, null, false)
    return Glance(displayTitle(session), statusLine(session, now), session.id, needsUser(session))
}

// What other apps may read. The provider is open to any app holding a normal-level permission,
// so only what the launcher's mascot needs leaves the app: a title, the wire status, the seconds
// left on an open permission request, the seconds since a turn ended, and whether the Mac answers.
// Never ids, projects, activity, messages, commands, paths or tokens.

/** Most rows the provider returns: the launcher keeps eight. */
const val PUBLIC_MAX_ROWS = 8

/** Longest countdown the provider sends; readers ignore anything above it. */
const val PUBLIC_MAX_PENDING_SECONDS = 86_400L

/** Column names of the provider, in their default order. */
object PublicColumns {
    const val TITLE = "title"
    const val STATUS = "status"
    const val PENDING_SECONDS = "pending_seconds"
    const val IDLE_SECONDS = "idle_seconds"
    const val EXTRA_LINK = "link"
    val ALL = listOf(TITLE, STATUS, PENDING_SECONDS, IDLE_SECONDS)
}

/** Value of the cursor's `link` extra. */
enum class PublicLink(val wire: String) {
    /** The bridge answered; the rows are current. */
    ONLINE("online"),
    /** A bridge is configured but the Mac could not be reached. */
    UNREACHABLE("unreachable"),
    /** No usable bridge configuration: never provisioned, or its key was refused. */
    UNCONFIGURED("unconfigured"),
}

/**
 * One public row. Times are absolute (the Mac's clock, Unix seconds), so the value does not change
 * by itself as time passes; the seconds are worked out when the provider is queried.
 */
data class PublicSession(
    val title: String,
    val status: String,
    /** Expiry of the open permission request; null without one. */
    val pendingExpiresAt: Long?,
    /** When the app saw this idle session's turn end; null when it does not know. */
    val idleSince: Long?,
) {
    /** Whole seconds left on the open request, 1..[PUBLIC_MAX_PENDING_SECONDS]; null once expired. */
    fun pendingSeconds(now: Long): Long? =
        pendingExpiresAt?.let { it - now }?.takeIf { it > 0 }?.coerceAtMost(PUBLIC_MAX_PENDING_SECONDS)

    /** Seconds since the turn ended, never negative; null when unknown. */
    fun idleSeconds(now: Long): Long? = idleSince?.let { max(0L, now - it) }
}

/** Everything the provider says: the link and the rows, most urgent first. */
data class PublicState(val link: PublicLink?, val sessions: List<PublicSession>)

/** The title for other apps: one line, and never the project as a fallback. */
private fun publicTitle(session: Session): String = session.title.trim().replace(WHITESPACE, " ").ifEmpty { Texts.UNTITLED }

/**
 * What the provider exposes for [link] and [state] at [now]. Rows only while the bridge answers:
 * live sessions in the app's urgency order, at most [PUBLIC_MAX_ROWS]. [idleSince] comes from
 * [trackIdleSince].
 */
fun publicState(link: Link, state: BridgeState?, now: Long, idleSince: Map<String, Long> = emptyMap()): PublicState {
    val publicLink = when (link) {
        Link.ONLINE -> PublicLink.ONLINE
        Link.UNREACHABLE -> PublicLink.UNREACHABLE
        Link.NOT_CONFIGURED, Link.UNAUTHORIZED -> PublicLink.UNCONFIGURED
        Link.CONNECTING -> null
    }
    if (link != Link.ONLINE || state == null) return PublicState(publicLink, emptyList())
    val rows = sortSessions(state.sessions, now)
        .asSequence()
        .filter { it.status != Status.ENDED }
        .take(PUBLIC_MAX_ROWS)
        .map { session ->
            PublicSession(
                title = publicTitle(session),
                status = session.status.wire,
                pendingExpiresAt = session.livePending(now)?.expiresAt,
                idleSince = idleSince[session.id]?.takeIf { session.status == Status.IDLE },
            )
        }
        .toList()
    return PublicState(publicLink, rows)
}

/**
 * When each idle session's turn ended, as far as the app saw it: a session that was working or
 * waiting in [previous] and is idle in [current] is recorded at its bridge `updatedAt` (the
 * state's server time when that is missing). A time in [known] is kept only while the session was
 * already idle in [previous] and still is, so later bumps of `updatedAt` do not move it; anything
 * no longer idle is forgotten.
 *
 * [continuous] says whether [current] directly follows [previous], with no change in between
 * that the app could have missed (a long-poll answer to the previous seq). When it does not (a
 * plain read after a gap, a provider query while nothing polls) the session may have run a whole
 * new turn unseen, so a kept time also needs the session's `updatedAt` unchanged; otherwise the
 * time is dropped as unknown rather than reported too old. A turn that ended while the app was
 * not looking is only known if the earlier state was kept.
 */
fun trackIdleSince(
    previous: BridgeState?,
    current: BridgeState,
    known: Map<String, Long>,
    continuous: Boolean = true,
): Map<String, Long> {
    val before = previous?.sessions?.associateBy { it.id }.orEmpty()
    val result = HashMap<String, Long>()
    for (session in current.sessions) {
        if (session.status != Status.IDLE) continue
        val old = before[session.id] ?: continue
        when (old.status) {
            Status.IDLE -> {
                val kept = known[session.id] ?: continue
                if (continuous || session.updatedAt == old.updatedAt) result[session.id] = kept
            }
            Status.WORKING, Status.WAITING ->
                result[session.id] = session.updatedAt.takeIf { it > 0L } ?: current.serverTime
            else -> Unit
        }
    }
    return result
}

/**
 * The provider's state as [ui] moves, emitted only when it changes. [now] gives the Mac's clock
 * for a value. Times are absolute, so a countdown running down or [BridgeUi.receivedAtMs] moving
 * is not a change, and neither is anything the provider does not expose (activity, project,
 * `updatedAt` bumps). The current value comes first, as with any [StateFlow].
 */
fun publicChanges(ui: Flow<BridgeUi>, now: (BridgeUi) -> Long): Flow<PublicState> =
    ui.map { publicState(it.link, it.state, now(it), it.idleSince) }.distinctUntilChanged()

/** Requested known columns in the requested order, once each; the default set when none is known. */
fun publicColumns(projection: Array<out String>?): List<String> =
    projection.orEmpty().filter { it in PublicColumns.ALL }.distinct().ifEmpty { PublicColumns.ALL }

/** The values of [session] for [columns], at [now]. */
fun publicValues(session: PublicSession, columns: List<String>, now: Long): List<Any?> = columns.map { column ->
    when (column) {
        PublicColumns.TITLE -> session.title
        PublicColumns.STATUS -> session.status
        PublicColumns.PENDING_SECONDS -> session.pendingSeconds(now)
        PublicColumns.IDLE_SECONDS -> session.idleSeconds(now)
        else -> null
    }
}

// ---------------------------------------------------------------------------------------------
// Alerts: what a change of state means for the notifications
// ---------------------------------------------------------------------------------------------

sealed interface Alert {
    val sessionId: String
    val title: String

    /**
     * What this alert is about, apart from its wording: the same key means the user was already
     * told. A request is its id; a wait or an end is the moment the session got there.
     */
    val key: String

    /** A permission request that can be answered from the watch. */
    data class Permission(override val sessionId: String, override val title: String, val pending: Pending) : Alert {
        override val key: String get() = "ask:${pending.id}"
    }

    /**
     * The session waits for the user and only the Mac can answer. [quiet]: it replaces a louder
     * alert. [at]: the session's `updatedAt`.
     */
    data class Waiting(
        override val sessionId: String,
        override val title: String,
        val message: String,
        val quiet: Boolean,
        val at: Long,
    ) : Alert {
        override val key: String get() = "wait:$at"
    }

    /** A turn ended. [at]: the session's `updatedAt`. */
    data class Finished(
        override val sessionId: String,
        override val title: String,
        val message: String,
        val at: Long,
    ) : Alert {
        override val key: String get() = "done:$at"
    }
}

/**
 * What the user was already alerted about: the last alert of each session, by [Alert.key]. It is
 * written through [save] on every change, so an alert service that starts again (the system
 * killed it, the watch restarted) stays quiet about what it had already announced.
 */
class AlertLedger(initial: Map<String, String>, private val save: (Map<String, String>) -> Unit) {
    private val notified = HashMap(initial)

    fun seen(alert: Alert): Boolean = notified[alert.sessionId] == alert.key

    fun record(alert: Alert) {
        if (notified.put(alert.sessionId, alert.key) != alert.key) save(HashMap(notified))
    }

    /** The session's alert went away; whatever it does next is news. */
    fun forget(sessionId: String) {
        if (notified.remove(sessionId) != null) save(HashMap(notified))
    }

    /** Drops sessions the bridge no longer lists. */
    fun retain(sessionIds: Set<String>) {
        if (notified.keys.retainAll(sessionIds)) save(HashMap(notified))
    }
}

sealed interface AlertChange {
    data class Post(val alert: Alert) : AlertChange
    data class Cancel(val sessionId: String) : AlertChange
}

private sealed interface Phase {
    data class Asking(val pendingId: String) : Phase
    data object Waiting : Phase
    data object Resting : Phase
    data object Busy : Phase
}

private fun phase(session: Session, now: Long): Phase {
    val pending = session.livePending(now)
    return when {
        pending != null -> Phase.Asking(pending.id)
        session.status == Status.WAITING -> Phase.Waiting
        session.status == Status.IDLE -> Phase.Resting
        else -> Phase.Busy
    }
}

/**
 * Notifications to post or cancel when the state goes from [previous] to [current].
 *
 * - A session that starts asking for permission, or asks for a new one: loud alert with actions.
 * - A session that starts waiting with nothing the watch can answer: alert; quiet when it only
 *   replaces a permission alert that expired.
 * - A turn that ends (working or waiting, then idle): short alert with the last message.
 * - A session that works again, ends or disappears: its alert goes away.
 *
 * With no [previous] state (the service just started) waiting sessions alert, since they are
 * still actionable, and finished turns do not: nobody knows when they ended.
 */
fun alertChanges(previous: BridgeState?, current: BridgeState, now: Long): List<AlertChange> {
    val before = previous?.sessions?.associateBy { it.id }.orEmpty()
    val changes = mutableListOf<AlertChange>()
    for (session in current.sessions) {
        val old = before[session.id]
        // The earlier phase is judged at its own time, so a request that expired since counts as a change.
        val was = old?.let { phase(it, previous?.serverTime ?: now) }
        val phase = phase(session, now)
        if (was == phase) continue
        val title = displayTitle(session)
        when (phase) {
            is Phase.Asking -> changes += AlertChange.Post(Alert.Permission(session.id, title, session.pending!!))
            Phase.Waiting -> changes += AlertChange.Post(
                Alert.Waiting(session.id, title, preview(session.lastMessage), quiet = was is Phase.Asking, at = session.updatedAt),
            )
            Phase.Resting ->
                if (old != null && (old.status == Status.WORKING || old.status == Status.WAITING)) {
                    changes += AlertChange.Post(
                        Alert.Finished(session.id, title, preview(session.lastMessage), at = session.updatedAt),
                    )
                }
            Phase.Busy -> changes += AlertChange.Cancel(session.id)
        }
    }
    val alive = current.sessions.mapTo(HashSet()) { it.id }
    before.keys.filterNot { it in alive }.forEach { changes += AlertChange.Cancel(it) }
    return changes
}

// ---------------------------------------------------------------------------------------------
// Polling pace
// ---------------------------------------------------------------------------------------------

/**
 * Wait before retrying after [failures] failures in a row: 2 s, 4 s, 8 s… up to one minute while
 * the user is [watching] the app. With nobody looking (only the alert service is polling) it
 * keeps growing up to ten minutes: a Mac that sleeps all night is not worth a round of
 * connection attempts every minute.
 */
fun backoffMs(failures: Int, watching: Boolean): Long {
    if (failures <= 0) return 0L
    return min(if (watching) 60_000L else 600_000L, 1000L shl min(failures, 10))
}

/**
 * Whether a failed round should read the provisioned file again, which costs a root shell
 * session. A refused token always does: only a new file can fix it. A bridge that does not
 * answer may have moved, so the first failure looks once; after that the Mac is most likely
 * asleep or away, and looking every tenth failure is enough.
 */
fun shouldReloadConfig(failures: Int, unauthorized: Boolean): Boolean =
    unauthorized || failures % 10 == 1

/**
 * Whether [current] differs from what was on screen. `seq` is compared for difference, never for
 * order: a bridge that restarted counts again from zero, and its state is the newer one.
 */
fun stateChanged(previous: BridgeState?, current: BridgeState): Boolean =
    previous == null || current.seq != previous.seq || current.sessions != previous.sessions

/**
 * Pause before the next long poll. A healthy bridge holds an unchanged poll for many seconds;
 * one that answers at once with nothing new would turn the loop into a storm, so every request
 * is at least half a second apart and an empty answer at least five.
 */
fun nextPollDelayMs(requestTookMs: Long, changed: Boolean): Long =
    max(0L, (if (changed) 500L else 5_000L) - max(0L, requestTookMs))
