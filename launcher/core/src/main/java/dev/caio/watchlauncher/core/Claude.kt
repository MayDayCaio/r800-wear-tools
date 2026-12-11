package dev.caio.watchlauncher.core

import androidx.compose.runtime.Immutable
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

/**
 * The Claude Code sessions of the Mac, as the companion app "claudewatch" lets the launcher see
 * them (its read-only provider, `content://dev.caio.claudewatch.state/urgent`). Everything in this
 * file is pure: [ClaudeSource] does the reading, [ClaudeState.after] turns what it read into state.
 */

/** A session's state as the bridge reports it. [UNKNOWN] is any value this version does not know. */
enum class ClaudeStatus(val wire: String) {
    /** It needs the user: a question, or a permission request (then [ClaudeSession.pendingUntil] is set). */
    WAITING("waiting"),
    WORKING("working"),
    IDLE("idle"),
    UNKNOWN("unknown");

    companion object {
        fun fromWire(value: String?): ClaudeStatus {
            val wire = value?.trim()?.lowercase()
            return entries.firstOrNull { it.wire == wire } ?: UNKNOWN
        }
    }
}

/** Why there are sessions, or why there are none. */
enum class ClaudeLink {
    /** Not read yet, or the read failed. */
    UNKNOWN,
    /** The companion app is not on the watch. */
    NOT_INSTALLED,
    /** The companion is there but the launcher may not read it (permission not granted). */
    DENIED,
    /**
     * The companion answered with no session. Today that means any of: nothing running on the Mac,
     * the bridge not configured, or the Mac out of reach; its provider does not say which.
     */
    SILENT,
    /** The companion said the Mac cannot be reached. Never produced by today's provider. */
    UNREACHABLE,
    /** At least one live session. */
    ONLINE,
}

/** What a mascot should be doing. Night is not a mood: see [isNight]. */
enum class MascotMood {
    /** No companion, no bridge or no sessions. */
    NONE,
    IDLE,
    WORKING,
    /** A session needs the user. */
    WAITING,
    /** A permission request is pending and still answerable. */
    ASKING,
    /** A turn finished less than [CLAUDE_DONE_WINDOW] ago. */
    DONE,
    /** The companion is installed but the Mac cannot be reached. */
    UNREACHABLE,
}

/**
 * One Claude Code session. [title] and [status] are what the first styles draw: [status] is a
 * short Spanish phrase ("trabajando", "te espera"). The rest is null when the provider does not
 * send it; claudewatch sends no project, activity or message, on purpose (privacy).
 */
@Immutable
data class ClaudeSession(
    val title: String,
    val status: String,
    val project: String? = null,
    val state: ClaudeStatus = ClaudeStatus.UNKNOWN,
    /** What it is doing right now, e.g. the tool it runs. */
    val activity: String? = null,
    val lastMessage: String? = null,
    /** When its pending permission request expires; null without a request. */
    val pendingUntil: Instant? = null,
    /** When an idle session finished its last turn, as the companion saw it; null when unknown. */
    val finishedAt: Instant? = null,
) {
    /** Whole seconds left to answer the pending permission request; null without one or once expired. */
    fun pendingSecondsLeft(now: Instant): Int? {
        val until = pendingUntil ?: return null
        val left = Duration.between(now, until).seconds
        return if (left > 0) left.coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else null
    }
}

/**
 * True when what this mood shows can stop being true on its own (a request answered, a turn
 * ended, a party over), so ambient mode re-reads the provider on its minute tick. Quiet moods
 * are not re-read in ambient, to keep the screen-off cost at zero.
 */
val MascotMood.staleInAmbient: Boolean
    get() = this == MascotMood.ASKING || this == MascotMood.WAITING ||
        this == MascotMood.WORKING || this == MascotMood.DONE

/** How long a finished turn is celebrated. */
val CLAUDE_DONE_WINDOW: Duration = Duration.ofMinutes(3)

/** More rows than this are ignored, and longer texts are cut: the provider is another app's word. */
const val CLAUDE_MAX_SESSIONS = 8
const val CLAUDE_MAX_TEXT = 240

/** Every session the launcher knows about, most urgent first, and why the list is what it is. */
@Immutable
data class ClaudeState(
    val link: ClaudeLink = ClaudeLink.UNKNOWN,
    val sessions: List<ClaudeSession> = emptyList(),
    /**
     * When the launcher saw a session go from working to idle; null if it never did. Only changes
     * seen while the home is on screen count: a turn that ends with the screen off is not known.
     */
    val finishedAt: Instant? = null,
) {
    /** The session to show when there is room for one. */
    val urgent: ClaudeSession? get() = sessions.firstOrNull()

    fun mood(now: Instant): MascotMood = when {
        link == ClaudeLink.UNREACHABLE -> MascotMood.UNREACHABLE
        link != ClaudeLink.ONLINE || sessions.isEmpty() -> MascotMood.NONE
        sessions.any { it.state == ClaudeStatus.WAITING && it.pendingSecondsLeft(now) != null } -> MascotMood.ASKING
        sessions.any { it.state == ClaudeStatus.WAITING } -> MascotMood.WAITING
        sessions.any { it.state == ClaudeStatus.WORKING } -> MascotMood.WORKING
        finishedAt != null && !now.isBefore(finishedAt) && Duration.between(finishedAt, now) < CLAUDE_DONE_WINDOW -> MascotMood.DONE
        else -> MascotMood.IDLE
    }

    /** The state after [read], taken at [at]. */
    fun after(read: ClaudeRead, at: Instant): ClaudeState = when (read) {
        ClaudeRead.NotInstalled -> ClaudeState(ClaudeLink.NOT_INSTALLED)
        ClaudeRead.Denied -> ClaudeState(ClaudeLink.DENIED)
        ClaudeRead.Failed -> ClaudeState(ClaudeLink.UNKNOWN)
        is ClaudeRead.Rows -> {
            val said = read.link?.trim()?.lowercase()
            val found = if (said == LINK_UNREACHABLE) emptyList() else claudeSessions(read.rows, at)
            val link = when {
                said == LINK_UNREACHABLE -> ClaudeLink.UNREACHABLE
                found.isNotEmpty() || said == LINK_ONLINE -> ClaudeLink.ONLINE
                else -> ClaudeLink.SILENT
            }
            val wasWorking = sessions.any { it.state == ClaudeStatus.WORKING }
            val busy = found.any { it.state == ClaudeStatus.WORKING || it.state == ClaudeStatus.WAITING }
            val finished = when {
                found.isEmpty() || busy -> null
                else -> listOfNotNull(
                    at.takeIf { wasWorking && found.any { it.state == ClaudeStatus.IDLE } },
                    finishedAt,
                    found.mapNotNull { it.finishedAt }.maxOrNull(),
                ).maxOrNull()
            }
            ClaudeState(link, found, finished)
        }
    }

    private companion object {
        const val LINK_UNREACHABLE = "unreachable"
        const val LINK_ONLINE = "online"
    }
}

/** What one query of the companion's provider gave. */
sealed interface ClaudeRead {
    /** No app on the watch owns the authority. */
    data object NotInstalled : ClaudeRead

    /** The provider refused: the read permission is not granted. */
    data object Denied : ClaudeRead

    /** The provider died, returned nothing or threw: nothing is known. */
    data object Failed : ClaudeRead

    /**
     * The cursor, column name to text. [link] is the optional `link` extra of the cursor
     * (`online`, `unreachable`, `unconfigured`; anything unknown counts as no link).
     */
    data class Rows(val rows: List<Map<String, String?>>, val link: String? = null) : ClaudeRead
}

/** Columns of the provider. claudewatch sends title, status, pending_seconds and idle_seconds; project, activity and last_message are read if a provider ever sends them. */
object ClaudeColumns {
    const val TITLE = "title"
    const val STATUS = "status"
    const val PROJECT = "project"
    const val ACTIVITY = "activity"
    const val LAST_MESSAGE = "last_message"
    /** Whole seconds left to answer the pending permission request. */
    const val PENDING_SECONDS = "pending_seconds"
    /** On an idle row: whole seconds since that session finished its last turn, when known. */
    const val IDLE_SECONDS = "idle_seconds"
    /** Key of the cursor extra that names the link. */
    const val EXTRA_LINK = "link"
}

private val WHITESPACE = Regex("\\s+")

private fun Map<String, String?>.text(key: String): String? =
    this[key]?.replace(WHITESPACE, " ")?.trim()?.take(CLAUDE_MAX_TEXT)?.trim()?.ifEmpty { null }

/**
 * Sessions out of provider rows read at [at], most urgent first: open permission requests, then
 * waiting, working, idle, unknown (the provider's own order is kept inside each group). A row
 * without a title, or of an ended session, is dropped; anything else odd in a row is left out of it.
 */
fun claudeSessions(rows: List<Map<String, String?>>, at: Instant): List<ClaudeSession> =
    rows.asSequence()
        .mapNotNull { row ->
            val title = row.text(ClaudeColumns.TITLE) ?: return@mapNotNull null
            if (row[ClaudeColumns.STATUS]?.trim()?.lowercase() == "ended") return@mapNotNull null
            val state = ClaudeStatus.fromWire(row[ClaudeColumns.STATUS])
            val seconds = row[ClaudeColumns.PENDING_SECONDS]?.trim()?.toLongOrNull()?.takeIf { it in 1..86_400 }
            val pending = if (state == ClaudeStatus.WAITING && seconds != null) at.plusSeconds(seconds) else null
            val idle = row[ClaudeColumns.IDLE_SECONDS]?.trim()?.toLongOrNull()?.takeIf { it in 0..86_400 }
            val finished = if (state == ClaudeStatus.IDLE && idle != null) at.minusSeconds(idle) else null
            ClaudeSession(
                title = title,
                status = Es.claudeStatus(state, asking = pending != null),
                project = row.text(ClaudeColumns.PROJECT),
                state = state,
                activity = row.text(ClaudeColumns.ACTIVITY),
                lastMessage = row.text(ClaudeColumns.LAST_MESSAGE),
                pendingUntil = pending,
                finishedAt = finished,
            )
        }
        .take(CLAUDE_MAX_SESSIONS)
        .toList()
        .sortedBy { // stable: the provider's order survives inside a group
            when (it.state) {
                ClaudeStatus.WAITING -> if (it.pendingUntil != null) 0 else 1
                ClaudeStatus.WORKING -> 2
                ClaudeStatus.IDLE -> 3
                ClaudeStatus.UNKNOWN -> 4
            }
        }

/** Night for the mascot: from 23:00 to 07:00, local time. */
fun isNight(time: LocalTime): Boolean = time.hour >= 23 || time.hour < 7

/** True from 23:00 to 07:00: a mascot sleeps unless someone needs the user. */
val LauncherState.night: Boolean get() = isNight(now.toLocalTime())

/** The one mood of [LauncherState.claudeState] at [LauncherState.now]. */
val LauncherState.mascotMood: MascotMood get() = claudeState.mood(now.toInstant())

/** This state after one read of the provider: fills [LauncherState.claudeState] and the legacy [LauncherState.claude]. */
fun LauncherState.withClaude(read: ClaudeRead, at: Instant): LauncherState {
    val next = claudeState.after(read, at)
    return copy(claudeState = next, claude = next.urgent)
}
