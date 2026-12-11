package dev.caio.watchlauncher.style.companero

import androidx.annotation.StringRes
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.ClaudeLink
import dev.caio.watchlauncher.core.ClaudeSession
import dev.caio.watchlauncher.core.ClaudeState
import dev.caio.watchlauncher.core.ClaudeStatus
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.MascotCell
import dev.caio.watchlauncher.core.MascotMood
import dev.caio.watchlauncher.core.MascotPose
import dev.caio.watchlauncher.core.RoundScreen
import dev.caio.watchlauncher.core.WeatherCondition
import dev.caio.watchlauncher.core.mascotFrame
import dev.caio.watchlauncher.core.mascotMood
import dev.caio.watchlauncher.core.mascotPose
import dev.caio.watchlauncher.core.mostUsed
import dev.caio.watchlauncher.core.nextTimed
import dev.caio.watchlauncher.core.night
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/*
 * Everything "Compañero" decides, as pure functions of LauncherState: what matters now, the words
 * for it, where the bezel goes. The composables in CompaneroStyle.kt only draw these answers.
 */

/** Words for the screen: a string resource with its arguments, or [raw] text that is data (a title). */
data class Words(@param:StringRes val res: Int = 0, val args: List<String> = emptyList(), val raw: String? = null)

private fun words(@StringRes res: Int, vararg args: String) = Words(res, args.toList())
private fun text(raw: String) = Words(raw = raw)

// ---------------------------------------------------------------------------------------------
// The one thing that matters now
// ---------------------------------------------------------------------------------------------

/** What the home view is about, most urgent first. */
enum class NowKind { PERMISSION, WAITING, EVENT, FREE, NO_CALENDAR }

/** What a tap on the home view does. */
enum class NowAction { OPEN_CLAUDE, OPEN_AGENDA, GRANT, NONE }

data class NowCard(val kind: NowKind, val headline: Words, val detail: Words, val action: NowAction)

/** Package of the companion app that shows the sessions on the watch. */
const val CLAUDEWATCH_PACKAGE = "dev.caio.claudewatch"

/** The companion app among the launchable [apps]; null when it is not installed (or not listed yet). */
fun claudeApp(apps: List<AppInfo>): AppInfo? = apps.firstOrNull { it.packageName == CLAUDEWATCH_PACKAGE }

private fun ClaudeSession.asks(state: LauncherState): Boolean =
    this.state == ClaudeStatus.WAITING && pendingSecondsLeft(state.now.toInstant()) != null

/** The session that went from working to idle, when there is no doubt which one it was. */
private fun finishedSession(state: LauncherState): ClaudeSession? {
    if (state.mascotMood != MascotMood.DONE) return null
    return state.claudeState.sessions.singleOrNull { it.state == ClaudeStatus.IDLE }
}

/** A session's name; one without a letter or a digit in it ("???") is said to have none. */
fun sessionTitle(session: ClaudeSession): Words =
    if (session.title.any { it.isLetterOrDigit() }) text(session.title.trim()) else words(R.string.style_companero_unnamed)

/**
 * A tool's name short enough for a watch: an MCP tool loses its "mcp__server__" prefix, which says
 * nothing at a glance and used to push the tool itself off the line. "mcp__postgres__execute_sql" -> "execute sql".
 */
fun toolLabel(activity: String): String {
    val clean = activity.trim()
    if (!clean.startsWith(MCP_PREFIX)) return clean
    val tool = clean.split("__").drop(1).lastOrNull { it.isNotBlank() }
    return tool?.replace('_', ' ')?.trim()?.ifEmpty { null } ?: "MCP"
}

private const val MCP_PREFIX = "mcp__"

/** "pide permiso · Bash": the same words on the home view and in the lists. */
private fun permissionWords(session: ClaudeSession): Words =
    session.activity?.takeIf { it.isNotBlank() }?.let { words(R.string.style_companero_status_asking_for, toolLabel(it)) }
        ?: words(R.string.style_companero_asks_permission)

/**
 * A session asking for permission beats a session waiting, which beats the next calendar event,
 * which beats "nada pendiente". Never a made-up line: an unknown calendar says so.
 */
fun nowCard(state: LauncherState): NowCard {
    val sessions = state.claudeState.sessions
    sessions.firstOrNull { it.asks(state) }?.let {
        return NowCard(NowKind.PERMISSION, sessionTitle(it), permissionWords(it), NowAction.OPEN_CLAUDE)
    }
    sessions.firstOrNull { it.state == ClaudeStatus.WAITING }?.let {
        // The state stays in words: its last message alone could be read as an event's title.
        val detail = it.lastMessage?.takeIf { m -> m.isNotBlank() }?.let { m -> words(R.string.style_companero_waits_with, m.trim()) }
            ?: words(R.string.style_companero_waits)
        return NowCard(NowKind.WAITING, sessionTitle(it), detail, NowAction.OPEN_CLAUDE)
    }
    val events = state.events
    if (events == null) {
        val canGrant = !state.permissions.calendar
        return NowCard(
            NowKind.NO_CALENDAR,
            words(if (canGrant) R.string.style_companero_no_access else R.string.style_companero_no_calendar),
            words(if (canGrant) R.string.style_companero_grant else R.string.style_companero_calendar_silent),
            if (canGrant) NowAction.GRANT else NowAction.NONE,
        )
    }
    // A timed event first; a day with only an all-day event is not "nada pendiente" either.
    val next = events.nextTimed(state.now) ?: events.filter { it.allDay && it.end.isAfter(state.now) }.minByOrNull { it.start.toInstant() }
    next?.let { return NowCard(NowKind.EVENT, text(it.title), eventWhen(it, state), NowAction.OPEN_AGENDA) }
    return NowCard(NowKind.FREE, words(R.string.style_companero_free), sessionLine(state) ?: words(R.string.style_companero_free_scope), NowAction.NONE)
}

private fun eventWhen(event: CalendarEvent, state: LauncherState): Words {
    val now = state.now
    val start = Es.time(event.start.toLocalTime())
    val today = event.start.toLocalDate() <= now.toLocalDate()
    return when {
        event.allDay -> words(if (today) R.string.style_companero_all_day else R.string.style_companero_all_day_tomorrow)
        event.isOngoing(now) -> words(R.string.style_companero_event_ongoing, Es.time(event.end.toLocalTime()))
        !today -> words(R.string.style_companero_event_tomorrow, start)
        else -> words(R.string.style_companero_event_at, start, Es.until(now, event.start))
    }
}

/**
 * What the sessions are up to, when it is worth a line of its own: the mascot's pose never
 * carries it alone. Null when there is nothing to add (idle, nothing running).
 */
private fun sessionLine(state: LauncherState): Words? = when (state.mascotMood) {
    MascotMood.WORKING -> state.claudeState.sessions.firstOrNull { it.state == ClaudeStatus.WORKING }
        ?.let { words(R.string.style_companero_free_working, it.title) }
    // Two idle sessions and one of them just finished: the launcher cannot tell which.
    MascotMood.DONE -> finishedSession(state)?.let { words(R.string.style_companero_free_done, it.title) }
        ?: words(R.string.style_companero_free_done_some)
    MascotMood.UNREACHABLE -> words(R.string.style_companero_free_unreachable)
    else -> if (state.claudeState.link == ClaudeLink.DENIED) words(R.string.style_companero_free_denied) else null
}

/**
 * The same thing without the session's name, for when the name is too long for the line: the
 * state is the news, and a name cut short would push it off the screen.
 */
fun sessionLineShort(state: LauncherState): Words? = when (state.mascotMood) {
    MascotMood.WORKING -> words(R.string.style_companero_free_working_some)
    MascotMood.DONE -> words(R.string.style_companero_free_done_some)
    else -> null
}

/**
 * The third line of the home view: the session state in words while the card above talks about
 * the calendar. Under "nada pendiente" the same words are the card's own second line.
 */
fun homeStatus(state: LauncherState): Words? = when (nowCard(state).kind) {
    NowKind.EVENT, NowKind.NO_CALENDAR -> sessionLine(state)
    else -> null
}

/**
 * The always-on screen has room for one line: the same thing, shorter. A session that needs the
 * user says its state first; a Mac out of reach is never hidden behind "nada pendiente".
 */
fun ambientLine(state: LauncherState): Words {
    val card = nowCard(state)
    val now = state.now
    return when (card.kind) {
        NowKind.PERMISSION, NowKind.WAITING -> {
            val session = state.claudeState.sessions.first { it.state == ClaudeStatus.WAITING && (card.kind == NowKind.WAITING || it.asks(state)) }
            val name = if (session.title.any { it.isLetterOrDigit() }) session.title.trim() else null
            val status = Es.claudeStatus(ClaudeStatus.WAITING, asking = card.kind == NowKind.PERMISSION)
            if (name == null) text(status) else words(R.string.style_companero_ambient_session, name, status)
        }
        NowKind.EVENT -> {
            val event = state.events?.nextTimed(now)
            val start = event?.let { Es.time(it.start.toLocalTime()) }
            when {
                event == null || start == null -> card.headline
                event.isOngoing(now) -> words(R.string.style_companero_ambient_event_now, event.title)
                event.start.toLocalDate() != now.toLocalDate() -> words(R.string.style_companero_ambient_event_tomorrow, start, event.title)
                else -> words(R.string.style_companero_ambient_event, start, event.title)
            }
        }
        NowKind.FREE, NowKind.NO_CALENDAR -> when (state.mascotMood) {
            MascotMood.UNREACHABLE -> words(R.string.style_companero_free_unreachable)
            MascotMood.DONE -> finishedSession(state)?.takeIf { card.kind == NowKind.FREE }
                ?.let { words(R.string.style_companero_free_done, it.title) } ?: card.headline
            else -> card.headline
        }
    }
}

/** Whether the end of the always-on line is worth keeping when it is too long: a session's name is cut in the middle. */
fun ambientKeepsEnd(state: LauncherState): Boolean = nowCard(state).kind.let { it == NowKind.PERMISSION || it == NowKind.WAITING }

/** "vie 11": the date of the always-on screen, without the month. */
fun ambientDate(state: LauncherState): String = Es.shortDate(state.now.toLocalDate()).split(' ').take(2).joinToString(" ")

/** Pixels to move the always-on block at [minute], against burn-in: never the same two minutes running. */
fun ambientShift(minute: Int): Pair<Int, Int> = AMBIENT_SHIFTS[Math.floorMod(minute, AMBIENT_SHIFTS.size)]

private val AMBIENT_SHIFTS = listOf(0 to 0, 3 to 1, -2 to 3, 1 to -3, -3 to -1, 2 to -2, -1 to 2, 3 to -3, -3 to 2, 0 to -4)

// ---------------------------------------------------------------------------------------------
// The scene around the mascot
// ---------------------------------------------------------------------------------------------

/** [bubble]: a speech bubble with three dots next to the head, for a session that waits for an answer. */
data class Scene(val pose: MascotPose, val lampOn: Boolean, val moon: Boolean, val bubble: Boolean = false)

/**
 * What the mascot does on the home view. A session's mood comes first. With the sessions quiet it
 * says what the view itself needs: a missing permission is asked for, a source that does not
 * answer leaves it puzzled. It sleeps only at night: by day, with nothing to do, it keeps busy.
 */
fun homePose(state: LauncherState): MascotPose = when (val mood = state.mascotMood) {
    MascotMood.IDLE, MascotMood.NONE -> {
        val card = nowCard(state)
        when {
            card.action == NowAction.GRANT -> MascotPose.ASKING
            card.kind == NowKind.NO_CALENDAR || state.claudeState.link == ClaudeLink.DENIED -> MascotPose.UNPLUGGED
            state.night -> MascotPose.SLEEPING
            else -> MascotPose.IDLE
        }
    }
    else -> mascotPose(mood, state.night)
}

/** The desk lamp is on while a session works; the moon is out from 23:00 to 07:00. */
fun scene(state: LauncherState): Scene {
    val pose = homePose(state)
    return Scene(pose, lampOn = pose == MascotPose.TYPING, moon = state.night, bubble = pose == MascotPose.WAVING)
}

/** What a screen reader says the mascot is doing. */
@StringRes
fun poseLabel(pose: MascotPose): Int = when (pose) {
    MascotPose.SLEEPING -> R.string.style_companero_pose_sleeping
    MascotPose.IDLE -> R.string.style_companero_pose_idle
    MascotPose.TYPING -> R.string.style_companero_pose_typing
    MascotPose.WAVING -> R.string.style_companero_pose_waving
    MascotPose.ASKING -> R.string.style_companero_pose_asking
    MascotPose.CELEBRATING -> R.string.style_companero_pose_celebrating
    MascotPose.UNPLUGGED -> R.string.style_companero_pose_unplugged
}

// ---------------------------------------------------------------------------------------------
// The mascot on the always-on screen
// ---------------------------------------------------------------------------------------------

/** Cells of [ambientSprite]. */
object AmbientCell {
    const val EMPTY = '.'
    /** Contour of head and body. */
    const val LINE = 'o'
    /** Arms, ears and feet: short strokes of their own. */
    const val LIMB = 's'
    /** The visor, filled, so the eyes sit in a face. */
    const val VISOR = 'k'
    const val EYE = 'e'
    /** The antenna tip, the chest light and what it holds or says: "!", "?", "z", the keys. */
    const val MARK = 'a'
}

private val AMBIENT_FRAME = mapOf(MascotPose.SLEEPING to 12, MascotPose.ASKING to 2, MascotPose.CELEBRATING to 2)

private val AMBIENT_SPRITES: Map<MascotPose, List<String>> by lazy { MascotPose.entries.associateWith(::drawAmbient) }

/**
 * The mascot for the always-on screen, drawn from its most telling frame: the contour of head and
 * body, and inside it what makes the character itself, the filled visor with its two eyes, the
 * antenna tip, the chest light and the arms as strokes of their own. Furniture wider than the
 * character (the keyboard) keeps only its keys, a dashed line. Rows of [AmbientCell] characters.
 */
fun ambientSprite(pose: MascotPose): List<String> = AMBIENT_SPRITES.getValue(pose)

private fun drawAmbient(pose: MascotPose): List<String> {
    val frame = mascotFrame(pose, AMBIENT_FRAME[pose] ?: 0)
    val side = frame.rows.size
    fun at(x: Int, y: Int): Char = if (x in 0 until side && y in 0 until side) frame[x, y] else MascotCell.EMPTY
    fun mark(c: Char) = c == MascotCell.ACCENT || c == MascotCell.LIGHT
    fun shell(c: Char) = c == MascotCell.BODY || c == MascotCell.INK || c == MascotCell.EYE
    /** A light set into the body (the chest button) counts as body. */
    fun embedded(x: Int, y: Int) = mark(at(x, y)) &&
        listOf(at(x - 1, y), at(x + 1, y), at(x, y - 1), at(x, y + 1)).count { it == MascotCell.BODY } >= 2
    fun solid(x: Int, y: Int) = shell(at(x, y)) || embedded(x, y)
    /** Part of a long run with no body in it: a piece of furniture, not of the character. */
    fun furniture(x: Int, y: Int): Boolean {
        fun prop(c: Char) = c != MascotCell.EMPTY && c != MascotCell.BODY && c != MascotCell.EYE
        if (!prop(at(x, y))) return false
        var left = x
        while (prop(at(left - 1, y))) left--
        var right = x
        while (prop(at(right + 1, y))) right++
        return right - left + 1 >= FURNITURE_RUN
    }
    return List(side) { y ->
        String(
            CharArray(side) { x ->
                val c = at(x, y)
                when {
                    c == MascotCell.EMPTY -> AmbientCell.EMPTY
                    furniture(x, y) -> if (mark(c)) AmbientCell.MARK else AmbientCell.EMPTY
                    c == MascotCell.EYE -> AmbientCell.EYE
                    c == MascotCell.INK -> AmbientCell.VISOR
                    mark(c) -> AmbientCell.MARK
                    c == MascotCell.BODY ->
                        if (solid(x - 1, y) && solid(x + 1, y) && solid(x, y - 1) && solid(x, y + 1)) AmbientCell.EMPTY else AmbientCell.LINE
                    else -> AmbientCell.LIMB
                }
            },
        )
    }
}

private const val FURNITURE_RUN = 10
private val VISOR_RUN = 4..9

/** Columns and rows of [frame] that hold the head: the visor and what surrounds it. */
data class HeadCrop(val left: Int, val top: Int, val columns: Int, val rows: Int)

/**
 * Where the head of [pose] is in its grid, found from the visor so a redrawn mascot keeps working:
 * three cells either side for the shell and the ears, seven above for the antenna.
 */
fun headCrop(pose: MascotPose): HeadCrop {
    val frame = mascotFrame(pose, 0)
    val xs = ArrayList<Int>()
    val ys = ArrayList<Int>()
    frame.rows.forEachIndexed { y, row ->
        // The visor is one run of ink and eyes, 8 cells wide; the keyboard's dark row is a longer, broken one.
        var x = 0
        while (x < row.length) {
            var end = x
            while (end < row.length && (row[end] == MascotCell.INK || row[end] == MascotCell.EYE)) end++
            if (end - x in VISOR_RUN) { xs += x; xs += end - 1; ys += y }
            x = end + 1
        }
    }
    if (xs.isEmpty()) return HeadCrop(0, 0, frame.rows.size, frame.rows.size)
    val left = (xs.min() - 3).coerceAtLeast(0)
    val right = (xs.max() + 3).coerceAtMost(frame.rows.size - 1)
    val top = (ys.min() - 7).coerceAtLeast(0)
    val bottom = (ys.max() + 2).coerceAtMost(frame.rows.size - 1)
    return HeadCrop(left, top, right - left + 1, bottom - top + 1)
}

// ---------------------------------------------------------------------------------------------
// Paging with the bezel
// ---------------------------------------------------------------------------------------------

/** The views, in bezel order. The position indicator has one pip for each. */
enum class Section { HOME, SESSIONS, AGENDA, DAY, APPS }

/** Where the bezel is: a section, and inside it a page of sessions or of the agenda, or an entry of the app list. */
data class Nav(val section: Section = Section.HOME, val index: Int = 0)

/** How many stops the sections with more than one have right now. */
data class NavShape(val sessionPages: Int, val appEntries: Int, val agendaPages: Int = 1)

const val SESSIONS_PER_PAGE = 3

private fun pages(items: Int, perPage: Int): Int = max(1, (items + perPage - 1) / perPage)

fun navShape(state: LauncherState): NavShape = NavShape(
    sessionPages = pages(state.claudeState.sessions.size, SESSIONS_PER_PAGE),
    appEntries = state.apps.size + 1,
    agendaPages = pages(comingEvents(state).size, AGENDA_ROWS),
)

/** How many bezel stops [section] has: every announced thing can be reached. */
fun NavShape.stops(section: Section): Int = when (section) {
    Section.SESSIONS -> max(1, sessionPages)
    Section.AGENDA -> max(1, agendaPages)
    Section.APPS -> max(1, appEntries)
    else -> 1
}

/** This position pulled back inside [shape], after a list got shorter. */
fun Nav.clamped(shape: NavShape): Nav = copy(index = index.coerceIn(0, shape.stops(section) - 1))

/**
 * This position after [steps] bezel clicks (+ is clockwise). One click is one stop: a view, a
 * page of sessions, or one app. The line has two ends and does not wrap around.
 */
fun Nav.moved(steps: Int, shape: NavShape): Nav {
    val here = clamped(shape)
    val before = Section.entries.take(here.section.ordinal).sumOf { shape.stops(it) }
    val total = Section.entries.sumOf { shape.stops(it) }
    var flat = (before + here.index + steps.toLong()).coerceIn(0L, total - 1L).toInt()
    for (section in Section.entries) {
        val stops = shape.stops(section)
        if (flat < stops) return Nav(section, flat)
        flat -= stops
    }
    return here
}

// ---------------------------------------------------------------------------------------------
// Sessions
// ---------------------------------------------------------------------------------------------

/** How loud a row is. */
enum class Tone { URGENT, BUSY, QUIET }

/** [short] is [status] without the tool's name, for a row too narrow for both. */
data class SessionRow(val title: Words, val status: Words, val tone: Tone, val short: Words? = null)

/** The sessions of [page], three to a page, most urgent first, each with its state in plain words. */
fun sessionRows(state: LauncherState, page: Int = 0): List<SessionRow> {
    val finished = finishedSession(state)
    return state.claudeState.sessions.drop(page.coerceAtLeast(0) * SESSIONS_PER_PAGE).take(SESSIONS_PER_PAGE).map { session ->
        when (session.state) {
            ClaudeStatus.WAITING -> SessionRow(
                sessionTitle(session),
                if (session.asks(state)) permissionWords(session) else words(R.string.style_companero_waits),
                Tone.URGENT,
                words(R.string.style_companero_asks_permission).takeIf { session.asks(state) },
            )
            ClaudeStatus.WORKING -> SessionRow(
                sessionTitle(session),
                session.activity?.takeIf { it.isNotBlank() }?.let { words(R.string.style_companero_status_working_on, toolLabel(it)) }
                    ?: words(R.string.style_companero_status_working),
                Tone.BUSY,
                words(R.string.style_companero_status_working),
            )
            ClaudeStatus.IDLE -> SessionRow(
                sessionTitle(session),
                words(if (session === finished) R.string.style_companero_status_done else R.string.style_companero_status_idle),
                Tone.QUIET,
            )
            ClaudeStatus.UNKNOWN -> SessionRow(sessionTitle(session), words(R.string.style_companero_status_unknown), Tone.QUIET)
        }
    }
}

/** A view with nothing to list: what to say, and what the mascot does meanwhile. */
data class EmptyCopy(val headline: Words, val detail: Words, val pose: MascotPose = MascotPose.UNPLUGGED)

/**
 * Why there is no session to list; null when there is one. Each reason has its own words, and a
 * pose that agrees with them: puzzled when something is wrong or unknown, busy with its own
 * things when there is simply nothing running, asleep only at [night].
 */
fun sessionsEmpty(claude: ClaudeState, night: Boolean = false): EmptyCopy? {
    if (claude.sessions.isNotEmpty()) return null
    val calm = if (night) MascotPose.SLEEPING else MascotPose.IDLE
    return when (claude.link) {
        ClaudeLink.NOT_INSTALLED -> EmptyCopy(words(R.string.style_companero_not_installed), words(R.string.style_companero_not_installed_sub))
        ClaudeLink.DENIED -> EmptyCopy(words(R.string.style_companero_denied), words(R.string.style_companero_denied_sub))
        ClaudeLink.UNREACHABLE -> EmptyCopy(words(R.string.style_companero_unreachable), words(R.string.style_companero_unreachable_sub))
        ClaudeLink.SILENT -> EmptyCopy(words(R.string.style_companero_none), words(R.string.style_companero_none_silent), calm)
        ClaudeLink.ONLINE -> EmptyCopy(words(R.string.style_companero_none), words(R.string.style_companero_none_online), calm)
        ClaudeLink.UNKNOWN -> EmptyCopy(words(R.string.style_companero_unknown), words(R.string.style_companero_unknown_sub))
    }
}

// ---------------------------------------------------------------------------------------------
// Agenda
// ---------------------------------------------------------------------------------------------

data class AgendaRow(val time: Words, val title: String, val now: Boolean = false)

/**
 * One page of the agenda. [single]: the only event there is, which gets the whole view.
 * [pages]: how many pages the bezel walks through; nothing is announced that cannot be reached.
 */
data class Agenda(val rows: List<AgendaRow>, val pages: Int, val empty: EmptyCopy?, val canGrant: Boolean, val single: AgendaRow? = null)

const val AGENDA_ROWS = 3

/** The events that are not over yet, in order. */
private fun comingEvents(state: LauncherState): List<CalendarEvent> = state.events.orEmpty().filter { it.end.isAfter(state.now) }

/** The events of [page], three to a page; or why there is nothing to list. */
fun agenda(state: LauncherState, page: Int = 0): Agenda {
    if (state.events == null) {
        val canGrant = !state.permissions.calendar
        val empty = if (canGrant) {
            EmptyCopy(words(R.string.style_companero_no_access), words(R.string.style_companero_grant), MascotPose.ASKING)
        } else {
            EmptyCopy(words(R.string.style_companero_no_calendar), words(R.string.style_companero_calendar_silent))
        }
        return Agenda(emptyList(), 1, empty, canGrant)
    }
    val now = state.now
    val coming = comingEvents(state)
    if (coming.isEmpty()) {
        val calm = if (state.night) MascotPose.SLEEPING else MascotPose.IDLE
        val empty = EmptyCopy(words(R.string.style_companero_free), words(R.string.style_companero_free_scope), calm)
        return Agenda(emptyList(), 1, empty, canGrant = false)
    }
    val pages = pages(coming.size, AGENDA_ROWS)
    val rows = coming.drop(page.coerceIn(0, pages - 1) * AGENDA_ROWS).take(AGENDA_ROWS).map { event ->
        val start = Es.time(event.start.toLocalTime())
        val today = event.start.toLocalDate() <= now.toLocalDate()
        val time = when {
            // The date first: an all-day event of tomorrow is inside the 24 h too.
            event.allDay -> words(if (today) R.string.style_companero_all_day else R.string.style_companero_all_day_tomorrow)
            event.isOngoing(now) -> words(R.string.style_companero_agenda_now)
            !today -> words(R.string.style_companero_agenda_tomorrow, start)
            else -> text(start)
        }
        AgendaRow(time, event.title, now = !event.allDay && event.isOngoing(now))
    }
    val single = coming.singleOrNull()?.let { AgendaRow(eventWhen(it, state), it.title, now = !it.allDay && it.isOngoing(now)) }
    return Agenda(rows, pages, null, canGrant = false, single = single)
}

// ---------------------------------------------------------------------------------------------
// The day: weather, battery, steps
// ---------------------------------------------------------------------------------------------

enum class DayIcon { SUN, MOON, CLOUD, RAIN, SNOW, STORM, FOG, BATTERY, BOLT, STEPS }

/**
 * One row: a figure when it is known ([value]), and the word next to it. [grants]: a tap asks for
 * the permission. [low]: the figure needs attention (a battery about to run out).
 */
data class DayRow(val icon: DayIcon, val value: String?, val label: Words, val grants: Boolean = false, val low: Boolean = false)

/** Below this charge, and not charging, the battery row is drawn as a warning. */
const val LOW_BATTERY = 15

private fun weatherIcon(condition: WeatherCondition?, isDay: Boolean?): DayIcon = when (condition) {
    WeatherCondition.CLEAR, WeatherCondition.MOSTLY_CLEAR -> if (isDay == false) DayIcon.MOON else DayIcon.SUN
    WeatherCondition.PARTLY_CLOUDY, WeatherCondition.OVERCAST, null -> DayIcon.CLOUD
    WeatherCondition.FOG -> DayIcon.FOG
    WeatherCondition.DRIZZLE, WeatherCondition.RAIN, WeatherCondition.SHOWERS -> DayIcon.RAIN
    WeatherCondition.SNOW -> DayIcon.SNOW
    WeatherCondition.THUNDERSTORM -> DayIcon.STORM
}

/**
 * Weather, battery and steps, always in that order. A datum the watch does not know has no
 * figure, only words that say so. [conditionLabel] is the weather condition already in Spanish.
 */
fun dayRows(state: LauncherState, conditionLabel: String?): List<DayRow> {
    val weather = state.weather
    val battery = state.battery
    val steps = state.steps
    return listOf(
        if (weather == null) DayRow(DayIcon.CLOUD, null, words(R.string.style_companero_weather_unknown))
        else DayRow(
            weatherIcon(weather.condition, weather.isDay), Es.temperature(weather.temperatureC),
            conditionLabel?.let(::text) ?: words(R.string.style_companero_weather_plain),
        ),
        when {
            battery == null -> DayRow(DayIcon.BATTERY, null, words(R.string.style_companero_battery_unknown))
            battery.charging -> DayRow(DayIcon.BOLT, Es.percent(battery.level), words(R.string.style_companero_battery_charging))
            else -> DayRow(DayIcon.BATTERY, Es.percent(battery.level), words(R.string.style_companero_battery), low = battery.level < LOW_BATTERY)
        },
        when {
            steps != null -> DayRow(DayIcon.STEPS, Es.thousands(steps), words(if (steps == 1) R.string.style_companero_step else R.string.style_companero_steps))
            !state.permissions.activity -> DayRow(DayIcon.STEPS, null, words(R.string.style_companero_steps_grant), grants = true)
            else -> DayRow(DayIcon.STEPS, null, words(R.string.style_companero_steps_unknown))
        },
    )
}

/** What the weather puts around the mascot on the day view. */
enum class DayProp { NONE, UMBRELLA, STORM, SNOW, SUN, MOON, CLOUD }

data class DayScene(val pose: MascotPose, val prop: DayProp)

/**
 * The mascot of the day view lives in today's weather: under an umbrella when it rains, in the
 * snow, under the sun, the moon or a cloud. A session that needs the user still comes first, and
 * so does sleeping at night; then it has no prop.
 */
fun dayScene(state: LauncherState): DayScene {
    // The sessions' own mood; what the home view misses from the calendar does not belong here.
    val pose = when (val mood = state.mascotMood) {
        MascotMood.IDLE, MascotMood.NONE -> if (state.night) MascotPose.SLEEPING else MascotPose.IDLE
        else -> mascotPose(mood, state.night)
    }
    val weather = state.weather
    if (pose != MascotPose.IDLE || weather == null) return DayScene(pose, DayProp.NONE)
    val prop = when (weather.condition) {
        WeatherCondition.DRIZZLE, WeatherCondition.RAIN, WeatherCondition.SHOWERS -> DayProp.UMBRELLA
        WeatherCondition.THUNDERSTORM -> DayProp.STORM
        WeatherCondition.SNOW -> DayProp.SNOW
        WeatherCondition.CLEAR, WeatherCondition.MOSTLY_CLEAR -> if (weather.isDay != false) DayProp.SUN else DayProp.MOON
        WeatherCondition.PARTLY_CLOUDY, WeatherCondition.OVERCAST, WeatherCondition.FOG -> DayProp.CLOUD
        null -> DayProp.NONE
    }
    return DayScene(pose, prop)
}

// ---------------------------------------------------------------------------------------------
// Apps
// ---------------------------------------------------------------------------------------------

sealed interface AppEntry {
    data class App(val app: AppInfo) : AppEntry

    /** The entry every style must offer: opens the style switcher. Always last. */
    data object Switcher : AppEntry
}

/** Most used first, then alphabetical, and the style switcher at the end. */
fun appEntries(state: LauncherState): List<AppEntry> = state.apps.mostUsed().map { AppEntry.App(it) } + AppEntry.Switcher

// ---------------------------------------------------------------------------------------------
// Cutting a line that does not fit
// ---------------------------------------------------------------------------------------------

const val ELLIPSIS = "…"

/** What may not be left hanging before the ellipsis. */
private val DANGLING = charArrayOf(' ', '·', ',', ':', ';', '.', '-', '(', '¿', '¡', '/')

/**
 * [text] if it [fits]; else its longest beginning that does, ending in one "…" glyph: cut at the
 * end of a word when one is near, never after a space or a separator ("con …", "permiso · …").
 * [fits] must be monotonic: a shorter text fits whenever a longer one does.
 */
fun ellipsized(text: String, fits: (String) -> Boolean): String = cutToFit(text.trim(), fits, atWord = true)

private fun cutToFit(clean: String, fits: (String) -> Boolean, atWord: Boolean): String {
    if (fits(clean)) return clean
    fun cut(n: Int) = clean.take(n).trimEnd(*DANGLING) + ELLIPSIS
    var low = 0
    var high = clean.length - 1
    while (low < high) {
        val mid = (low + high + 1) / 2
        if (fits(cut(mid))) low = mid else high = mid - 1
    }
    if (low == 0) return ELLIPSIS
    // In the middle of a word: go back to the end of the previous one, unless that throws away too much.
    val midWord = clean[low] != ' ' && clean[low - 1] != ' '
    val space = clean.lastIndexOf(' ', low - 1)
    return cut(if (atWord && midWord && space >= low * WORD_CUT_KEEPS) space else low)
}

/**
 * Like [ellipsized], but keeps the last word too: "pide permiso · migraci…facturación". For a
 * line whose beginning says the state and whose end tells one name from another. The cut may fall
 * inside a word here: every letter of the name that fits helps to recognise it.
 */
fun ellipsizedMiddle(text: String, fits: (String) -> Boolean): String {
    val clean = text.trim()
    if (fits(clean)) return clean
    val tail = clean.substringAfterLast(' ').takeLast(MIDDLE_TAIL)
    if (tail.length >= clean.length - 2) return ellipsized(clean, fits)
    val head = clean.dropLast(tail.length)
    val cut = cutToFit(head, { it != head && fits(it + tail) }, atWord = false)
    return if (cut.length < MIDDLE_HEAD_MIN) ellipsized(clean, fits) else cut + tail
}

private const val WORD_CUT_KEEPS = 0.6
private const val MIDDLE_TAIL = 12
private const val MIDDLE_HEAD_MIN = 8

// ---------------------------------------------------------------------------------------------
// Look that can be checked without a screen
// ---------------------------------------------------------------------------------------------

/** WCAG contrast ratio of an opaque ARGB colour against true black. */
fun contrastOnBlack(argb: Long): Double {
    fun channel(shift: Int): Double {
        val c = ((argb shr shift) and 0xFF) / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    val luminance = 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    return (luminance + 0.05) / 0.05
}

/** A warm palette on true black. [text] lists every colour that draws words: all 4.5:1 or better. */
object CompaneroColors {
    /** Primary text and the mascot's body. */
    const val CREAM = 0xFFF6EBDC
    /** Secondary text. */
    const val CLAY = 0xFFC9A48C
    /** Accent: what is live or selected. */
    const val TERRACOTTA = 0xFFEB7D4F
    /** The loudest: someone needs you. */
    const val EMBER = 0xFFFFA05E
    /** Fills and hairlines, never text. */
    const val EARTH = 0xFF5C3626
    /** Furniture and icons that are switched off: seen, not read. */
    const val UMBER = 0xFF8C5A3C
    /** The mascot's shell: amber, so it is nobody's white robot. */
    const val AMBER = 0xFFF2B155
    /** Always-on text: dim on purpose, still 4.5:1. */
    const val AMBIENT = 0xFF9C8676

    val text: Map<String, Long> = mapOf(
        "cream" to CREAM, "clay" to CLAY, "terracotta" to TERRACOTTA, "ember" to EMBER, "ambient" to AMBIENT,
    )
}

/** One text role: its size in real pixels at font scale 1 (1 sp = 1.875 px), weight and whether it is reading text. */
data class TypeSize(val px: Float, val weight: Int, val reading: Boolean = true)

object CompaneroType {
    val sizes: Map<String, TypeSize> = mapOf(
        "time" to TypeSize(84f, 600),
        "date" to TypeSize(27f, 600),
        "headline" to TypeSize(34f, 600),
        "detail" to TypeSize(27f, 500),
        "ambient" to TypeSize(27f, 500),
        "header" to TypeSize(27f, 600),
        "rowTitle" to TypeSize(30f, 600),
        "rowSub" to TypeSize(27f, 500),
        "rowSmall" to TypeSize(26.25f, 500),
        "selectedSmall" to TypeSize(30f, 600),
        "selectedTwoLines" to TypeSize(27f, 600),
        "figure" to TypeSize(40f, 600),
        "selected" to TypeSize(34f, 600),
    )

    fun size(name: String): TypeSize = sizes.getValue(name)
}

/** Geometry on the 360-unit design screen (1 unit = 1 px on the SM-R800). */
object CompaneroLayout {
    const val DESIGN = 360f
    /** The touch floor of this watch. */
    const val TOUCH_MIN = 64f
    /** Height of a list row: a touch target on its own. */
    const val ROW_HEIGHT = 72f

    /**
     * Distance between list rows at [textScale]: it grows with the text (72 at 1.0, 80 at 1.15),
     * so two rows of two lines never run into each other and a time stays with its title.
     */
    fun rowPitch(textScale: Float): Float = ROW_HEIGHT + 8f * (textScale.coerceIn(1f, 1.15f) - 1f) / 0.15f
    /** Kept clear between a text row and the round edge, each side. */
    const val EDGE_MARGIN = 18f

    /** System font scale this style honours: it never shrinks text and grows it up to 15 %. */
    fun textScale(fontScale: Float): Float = if (fontScale.isNaN()) 1f else fontScale.coerceIn(1f, 1.15f)

    /** Width a centred row may use between [top] and [bottom] (design units) without touching the edge. */
    fun safeWidth(top: Float, bottom: Float, margin: Float = EDGE_MARGIN): Float =
        max(0f, min(RoundScreen.chordWidth(DESIGN, top), RoundScreen.chordWidth(DESIGN, bottom)) - 2 * margin)
}
