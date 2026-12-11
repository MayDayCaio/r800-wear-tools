package dev.caio.claudewatch

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Request signing of the bridge protocol, version 2 (docs/claude-bridge-protocol.md). The token
 * is a key that never travels: each request carries its time, a nonce used once, and an
 * HMAC-SHA256 over the method, the target, both of those and the hash of the body.
 */
object Signing {
    const val HEADER_TIME = "X-Reloj-Time"
    const val HEADER_NONCE = "X-Reloj-Nonce"
    const val HEADER_SIGNATURE = "X-Reloj-Sig"

    /** Sent by the bridge with a 401, so a watch with a wrong clock can correct itself. */
    const val HEADER_SERVER_TIME = "X-Reloj-Server-Time"

    private const val KEY_BYTES = 32
    private const val NONCE_BYTES = 16
    private const val HMAC = "HmacSHA256"

    /** The 32 raw bytes of the hex [token]; null when it is not exactly that. */
    fun key(token: String): ByteArray? {
        if (token.length != KEY_BYTES * 2) return null
        val bytes = ByteArray(KEY_BYTES)
        for (i in bytes.indices) {
            val high = Character.digit(token[2 * i], 16)
            val low = Character.digit(token[2 * i + 1], 16)
            if (high < 0 || low < 0 || token[2 * i].code > 0x7f || token[2 * i + 1].code > 0x7f) return null
            bytes[i] = ((high shl 4) or low).toByte()
        }
        return bytes
    }

    /** 16 random bytes, lowercase hex. */
    fun nonce(random: SecureRandom): String = hex(ByteArray(NONCE_BYTES).also(random::nextBytes))

    /**
     * What gets signed: five lines joined with `\n`, no trailing newline. [target] is the path
     * plus query exactly as it goes on the request line.
     */
    fun message(method: String, target: String, time: Long, nonce: String, body: ByteArray): String =
        listOf(method.uppercase(), target, time.toString(), nonce, hex(MessageDigest.getInstance("SHA-256").digest(body)))
            .joinToString("\n")

    /** Lowercase hex of HMAC-SHA256([key], [message]). */
    fun sign(key: ByteArray, method: String, target: String, time: Long, nonce: String, body: ByteArray): String {
        val mac = Mac.getInstance(HMAC)
        mac.init(SecretKeySpec(key, HMAC))
        return hex(mac.doFinal(message(method, target, time, nonce, body).toByteArray(Charsets.UTF_8)))
    }

    private fun hex(bytes: ByteArray): String {
        val digits = "0123456789abcdef"
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            out.append(digits[(b.toInt() shr 4) and 0x0f]).append(digits[b.toInt() and 0x0f])
        }
        return out.toString()
    }
}
