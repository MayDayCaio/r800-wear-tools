package dev.caio.claudewatch

import kotlin.math.max
import kotlin.math.min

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

// ---------------------------------------------------------------------------------------------
// Words (Spanish, Spain)
// ---------------------------------------------------------------------------------------------

object Texts {
    const val APP = "Claude"
    const val ALLOW = "Permitir"
    const val DENY = "Denegar"
    const val ALLOWED = "Permitido"
    const val DENIED = "Denegado"
    const val ALLOW_ON_MAC = "Para permitir, míralo en el Mac"
    const val EXPIRED = "Caducó: decide en el Mac"
    const val SOLVED_ELSEWHERE = "Resuelto en el Mac"
    const val SEND_FAILED = "No se envió. Prueba otra vez."
    const val SENDING = "Enviando…"
    const val SENT = "Enviado"
    const val BUSY = "La sesión está ocupada"
    const val GONE = "La sesión ya no existe"
    const val CONNECTING = "Conectando…"
    const val NOT_CONFIGURED = "Sin conectar"
    const val NOT_CONFIGURED_HINT = "Abre Reloj en el Mac y pulsa Conectar"
    const val UNAUTHORIZED = "Clave caducada"
    const val UNREACHABLE = "No llego al Mac"
    const val UNREACHABLE_HINT = "Mira que esté encendido y en la misma wifi o en Tailscale"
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
    const val NO_MESSAGE = "Sin mensajes todavía"
    const val ANSWER_ON_MAC = "Te espera: responde en el Mac"
    const val ENDED_NOTE = "Sesión terminada"
    const val WORKING_NOTE = "Cuando acabe podrás escribirle"
    const val NOW = "ahora"
    const val ALERTS = "Avisos"
    const val ALERTS_ON = "activados"
    const val ALERTS_OFF = "desactivados"
    const val ALERTS_NOTE = "Mantiene una conexión abierta con el Mac. Gasta algo más de batería."
    const val RECONNECT = "Volver a conectar"
    const val SERVICE_TITLE = "Avisos de Claude activos"
    const val FINISHED = "Ha terminado"
    const val WAITS_FOR_YOU = "Te espera"
    const val ASKS_PERMISSION = "Pide permiso"
    const val UNTITLED = "Sesión sin título"
    val QUICK_REPLIES = listOf("Continúa", "Sí", "No", "Para")
}

fun displayTitle(session: Session): String =
    session.title.trim().ifEmpty { session.project.trim().ifEmpty { Texts.UNTITLED } }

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

/** Second line of a row: what it is doing and, when it is not doing anything, since when. */
fun statusLine(session: Session, now: Long): String {
    val label = statusLabel(session, now)
    return when (session.status) {
        Status.WORKING -> session.activity?.let { "$label · $it" } ?: label
        Status.IDLE, Status.ENDED -> "$label · ${agoText(session.updatedAt, now)}"
        else -> label
    }
}

/** True when the row should carry the accent: the user is the one holding it up. */
fun needsUser(session: Session): Boolean = session.status == Status.WAITING

fun countdownText(remainingSeconds: Long): String =
    if (remainingSeconds <= 0L) "caducó" else "$remainingSeconds s"

/** Longest `summary` the bridge sends; one this long may have lost its tail. */
const val SUMMARY_LIMIT = 120

/** Tools whose `summary` is what they act on (the command, the file) and not only their name. */
private val DESCRIBED_TOOLS = setOf("Bash", "Write", "Edit")

/**
 * Whether "Permitir" may be offered on the watch. Allowing cannot be taken back, so it needs
 * the whole request in sight: a summary that says what the tool will do and that was not cut
 * on the way. Anything else can only be denied here, or decided on the Mac.
 */
fun canAllowFromWatch(pending: Pending): Boolean {
    val summary = pending.summary.trim()
    return pending.tool in DESCRIBED_TOOLS &&
        summary.isNotEmpty() &&
        pending.summary.length < SUMMARY_LIMIT &&
        !summary.endsWith("…") && !summary.endsWith("...")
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
    Reply.Unauthorized, Reply.Unreachable -> Texts.UNREACHABLE
}

/** What to tell the user after sending a prompt. */
fun promptResultText(reply: Reply<Unit>): String = when (reply) {
    is Reply.Ok -> Texts.SENT
    is Reply.Rejected -> when (reply.code) {
        409 -> Texts.BUSY
        404 -> Texts.GONE
        else -> Texts.SEND_FAILED
    }
    Reply.Unauthorized, Reply.Unreachable -> Texts.UNREACHABLE
}

// ---------------------------------------------------------------------------------------------
// One-glance summary (tile) and the row other apps may read (provider)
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

/** The only data that leaves the app: title and wire status of the most urgent session. */
data class PublicRow(val title: String, val status: String)

fun publicRow(link: Link, state: BridgeState?, now: Long): PublicRow? {
    if (link != Link.ONLINE) return null
    val session = mostUrgent(state, now) ?: return null
    return PublicRow(displayTitle(session), session.status.wire)
}

// ---------------------------------------------------------------------------------------------
// Alerts: what a change of state means for the notifications
// ---------------------------------------------------------------------------------------------

sealed interface Alert {
    val sessionId: String
    val title: String

    /** A permission request that can be answered from the watch. */
    data class Permission(override val sessionId: String, override val title: String, val pending: Pending) : Alert

    /** The session waits for the user and only the Mac can answer. [quiet]: it replaces a louder alert. */
    data class Waiting(
        override val sessionId: String,
        override val title: String,
        val message: String,
        val quiet: Boolean,
    ) : Alert

    /** A turn ended. */
    data class Finished(override val sessionId: String, override val title: String, val message: String) : Alert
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
                Alert.Waiting(session.id, title, preview(session.lastMessage), quiet = was is Phase.Asking),
            )
            Phase.Resting ->
                if (old != null && (old.status == Status.WORKING || old.status == Status.WAITING)) {
                    changes += AlertChange.Post(Alert.Finished(session.id, title, preview(session.lastMessage)))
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
 * Pause before the next long poll. A healthy bridge holds an unchanged poll for many seconds;
 * one that answers at once with nothing new would turn the loop into a storm, so every request
 * is at least half a second apart and an empty answer at least five.
 */
fun nextPollDelayMs(requestTookMs: Long, changed: Boolean): Long =
    max(0L, (if (changed) 500L else 5_000L) - max(0L, requestTookMs))
