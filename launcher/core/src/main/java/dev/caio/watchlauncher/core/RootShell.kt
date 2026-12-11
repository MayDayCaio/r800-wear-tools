package dev.caio.watchlauncher.core

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

data class ShellResult(val exitCode: Int, val stdout: String)

class FilterResult(val data: ByteArray, val replies: ByteArray)

/**
 * Streaming telnet IAC filter. Removes negotiation bytes from the data stream and
 * produces refusals: WONT for every DO, DONT for every WILL, subnegotiations skipped.
 * State is kept between feed() calls because a sequence may be split across reads.
 */
class TelnetFilter {
    private enum class State { DATA, IAC, OPTION_DO, OPTION_WILL, OPTION_OTHER, SB, SB_IAC }

    private var state = State.DATA

    fun feed(input: ByteArray, length: Int = input.size): FilterResult {
        val data = java.io.ByteArrayOutputStream()
        val replies = java.io.ByteArrayOutputStream()
        for (i in 0 until length) {
            val b = input[i].toInt() and 0xFF
            when (state) {
                State.DATA -> if (b == IAC) state = State.IAC else data.write(b)
                State.IAC -> when (b) {
                    IAC -> { data.write(IAC); state = State.DATA }
                    DO -> state = State.OPTION_DO
                    WILL -> state = State.OPTION_WILL
                    DONT, WONT -> state = State.OPTION_OTHER
                    SB -> state = State.SB
                    else -> state = State.DATA
                }
                State.OPTION_DO -> { replies.write(byteArrayOf(IAC.toByte(), WONT.toByte(), b.toByte())); state = State.DATA }
                State.OPTION_WILL -> { replies.write(byteArrayOf(IAC.toByte(), DONT.toByte(), b.toByte())); state = State.DATA }
                State.OPTION_OTHER -> state = State.DATA
                State.SB -> if (b == IAC) state = State.SB_IAC
                State.SB_IAC -> state = if (b == SE) State.DATA else State.SB
            }
        }
        return FilterResult(data.toByteArray(), replies.toByteArray())
    }

    private companion object {
        const val IAC = 255
        const val DONT = 254
        const val DO = 253
        const val WONT = 252
        const val WILL = 251
        const val SB = 250
        const val SE = 240
    }
}

// Markers are written with an empty quote pair inside so the shell's echo of our input
// ("__B""EGIN__") never equals the real output ("__BEGIN__").
fun buildMarkedCommand(cmd: String): String = "echo __B\"\"EGIN__; $cmd; echo __E\"\"ND__\$?\n"

private val BEGIN_RE = Regex("__BEGIN__\r?\n")
private val END_RE = Regex("__END__(\\d+)")

/** Returns null until both the BEGIN line and the END marker with exit code have arrived. */
fun parseMarkedOutput(text: String): ShellResult? {
    val begin = BEGIN_RE.find(text) ?: return null
    val end = END_RE.find(text, begin.range.last + 1) ?: return null
    // The code must be complete: require something after the digits (the shell prints a newline).
    if (end.range.last + 1 >= text.length) return null
    val body = text.substring(begin.range.last + 1, end.range.first)
        .replace("\r\n", "\n")
        .removeSuffix("\n")
    return ShellResult(end.groupValues[1].toInt(), body)
}

/**
 * Runs commands through the local root telnet shell (busybox telnetd, no login).
 * Host and port are injectable so the class can be tested against a fake server.
 */
class RootShell(
    private val host: String = "127.0.0.1",
    private val port: Int = 23,
    private val connectTimeoutMs: Int = 3_000,
    private val overallTimeoutMs: Long = 15_000,
) {
    /** Throws IOException on connect failure or timeout. */
    fun run(cmd: String): ShellResult {
        val deadline = System.currentTimeMillis() + overallTimeoutMs
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
            socket.soTimeout = 500
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            val filter = TelnetFilter()
            val text = StringBuilder()
            val buf = ByteArray(2048)
            var sent = false
            while (System.currentTimeMillis() < deadline) {
                val n = try {
                    input.read(buf)
                } catch (e: SocketTimeoutException) {
                    -2
                }
                if (n == -1) throw IOException("shell closed the connection")
                if (n > 0) {
                    val r = filter.feed(buf, n)
                    if (r.replies.isNotEmpty()) { output.write(r.replies); output.flush() }
                    text.append(String(r.data, Charsets.UTF_8))
                }
                // Send once the banner/negotiation had a moment (first read or first idle tick).
                if (!sent) {
                    output.write(buildMarkedCommand(cmd).toByteArray()); output.flush()
                    sent = true
                }
                parseMarkedOutput(text.toString())?.let { return it }
            }
            throw IOException("timeout waiting for shell")
        }
    }

    fun isAvailable(): Boolean = try {
        run("true").exitCode == 0
    } catch (e: IOException) {
        false
    }
}
