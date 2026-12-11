package dev.caio.claudewatch

import org.json.JSONException
import org.json.JSONObject

/** Session status as the bridge reports it. [UNKNOWN] is any value this version does not know. */
enum class Status(val wire: String) {
    WAITING("waiting"),
    WORKING("working"),
    IDLE("idle"),
    ENDED("ended"),
    UNKNOWN("unknown");

    companion object {
        fun fromWire(value: String): Status = entries.firstOrNull { it.wire == value } ?: UNKNOWN
    }
}

/**
 * A permission request the bridge is holding. Times are Unix seconds on the Mac's clock.
 * [complete] is the bridge's word that [summary] is the whole command or path, with nothing
 * cut; when the field does not come, it is not.
 */
data class Pending(
    val id: String,
    val tool: String,
    val summary: String,
    val createdAt: Long,
    val expiresAt: Long,
    val complete: Boolean = false,
)

data class Session(
    val id: String,
    val title: String,
    val project: String,
    val status: Status,
    val activity: String?,
    val lastMessage: String,
    val updatedAt: Long,
    val pending: Pending?,
)

data class BridgeState(val seq: Long, val serverTime: Long, val sessions: List<Session>)

/** Where the bridge is and the hex key that signs requests to it; provisioned by Reloj on the Mac. */
data class BridgeConfig(val hosts: List<String>, val port: Int, val token: String)

class BridgeParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

const val DEFAULT_PORT = 47800

/** `optString` turns JSON null into the text "null"; this keeps null as the fallback. */
private fun JSONObject.text(key: String, fallback: String = ""): String =
    if (isNull(key)) fallback else optString(key, fallback)

/**
 * Parses the body of `/api/state` and `/api/events`. Unknown fields are ignored and optional
 * ones fall back to empty values; a body that is not the expected shape throws.
 */
fun parseState(body: String): BridgeState = try {
    val root = JSONObject(body)
    val array = root.getJSONArray("sessions")
    val sessions = (0 until array.length()).map { parseSession(array.getJSONObject(it)) }
    BridgeState(seq = root.getLong("seq"), serverTime = root.optLong("serverTime", 0L), sessions = sessions)
} catch (e: JSONException) {
    throw BridgeParseException("malformed state", e)
}

private fun parseSession(o: JSONObject): Session {
    val id = o.text("id")
    if (id.isEmpty()) throw BridgeParseException("session without id")
    return Session(
        id = id,
        title = o.text("title"),
        project = o.text("project"),
        status = Status.fromWire(o.text("status")),
        activity = o.text("activity").ifBlank { null },
        lastMessage = o.text("lastMessage"),
        updatedAt = o.optLong("updatedAt", 0L),
        pending = o.optJSONObject("pending")?.let(::parsePending),
    )
}

/** A pending request without an id cannot be answered, so it counts as none. */
private fun parsePending(o: JSONObject): Pending? {
    val id = o.text("id")
    if (id.isEmpty()) return null
    return Pending(
        id = id,
        tool = o.text("tool"),
        summary = o.text("summary"),
        createdAt = o.optLong("createdAt", 0L),
        expiresAt = o.optLong("expiresAt", 0L),
        // Only a JSON true counts: allowing depends on it.
        complete = o.opt("complete") == true,
    )
}

private val HOST_RE = Regex("^[A-Za-z0-9.-]{1,253}$")

/** Parses `/data/misc/reloj/bridge.json`. Returns null when it cannot be used to reach a bridge. */
fun parseConfig(body: String): BridgeConfig? = try {
    val root = JSONObject(body)
    val array = root.getJSONArray("hosts")
    val hosts = (0 until array.length())
        .map { array.optString(it, "").trim() }
        .filter { HOST_RE.matches(it) }
        .distinct()
    val port = root.optInt("port", DEFAULT_PORT)
    val token = root.text("token").trim()
    if (hosts.isEmpty() || token.isEmpty() || port !in 1..65535) null else BridgeConfig(hosts, port, token)
} catch (e: JSONException) {
    null
}

fun permissionBody(id: String, allow: Boolean): String =
    JSONObject().put("id", id).put("behavior", if (allow) "allow" else "deny").toString()

fun promptBody(sessionId: String, text: String): String =
    JSONObject().put("sessionId", sessionId).put("text", text).toString()
