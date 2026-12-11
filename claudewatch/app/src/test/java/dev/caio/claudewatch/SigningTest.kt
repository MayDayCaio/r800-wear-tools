package dev.caio.claudewatch

import java.security.SecureRandom
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SigningTest {

    private val vectorToken = "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f"

    /**
     * The test vector pinned by docs/claude-bridge-protocol.md ("Version 2"). The bridge has a
     * test that computes the same value; if this one changes, the two halves no longer talk.
     */
    @Test
    fun `the protocol's test vector`() {
        val key = Signing.key(vectorToken)!!
        assertArrayEquals(ByteArray(32) { it.toByte() }, key)
        val signature = Signing.sign(
            key = key,
            method = "GET",
            target = "/api/state",
            time = 1_797_000_000L,
            nonce = "00112233445566778899aabbccddeeff",
            body = ByteArray(0),
        )
        println("X-Reloj-Sig test vector: $signature")
        assertEquals("76f5a3bbb0b0691a6d99cb829ceeaae87b60d31be0ef438c0ae2c1adcd410e3b", signature)
    }

    @Test
    fun `the message is five lines with no trailing newline`() {
        assertEquals(
            "POST\n/api/events?since=4&wait=25\n1797000000\n00112233445566778899aabbccddeeff\n" +
                "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            Signing.message("post", "/api/events?since=4&wait=25", 1_797_000_000L, "00112233445566778899aabbccddeeff", "hello".toByteArray()),
        )
        // No body is the hash of the empty string.
        assertTrue(
            Signing.message("GET", "/api/state", 1, "00", ByteArray(0))
                .endsWith("\ne3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"),
        )
    }

    @Test
    fun `every signed part changes the signature`() {
        val key = Signing.key(vectorToken)!!
        val nonce = "00112233445566778899aabbccddeeff"
        val base = Signing.sign(key, "GET", "/api/state", 1_797_000_000L, nonce, ByteArray(0))
        assertNotEquals(base, Signing.sign(key, "POST", "/api/state", 1_797_000_000L, nonce, ByteArray(0)))
        assertNotEquals(base, Signing.sign(key, "GET", "/api/state?x=1", 1_797_000_000L, nonce, ByteArray(0)))
        assertNotEquals(base, Signing.sign(key, "GET", "/api/state", 1_797_000_001L, nonce, ByteArray(0)))
        assertNotEquals(base, Signing.sign(key, "GET", "/api/state", 1_797_000_000L, nonce.reversed(), ByteArray(0)))
        assertNotEquals(base, Signing.sign(key, "GET", "/api/state", 1_797_000_000L, nonce, "x".toByteArray()))
        assertNotEquals(base, Signing.sign(ByteArray(32), "GET", "/api/state", 1_797_000_000L, nonce, ByteArray(0)))
    }

    @Test
    fun `the key is the 32 bytes of the hex token, in either case`() {
        assertArrayEquals(Signing.key(vectorToken), Signing.key(vectorToken.uppercase()))
        assertArrayEquals(ByteArray(32) { 0xff.toByte() }, Signing.key("ff".repeat(32)))
    }

    @Test
    fun `a token that is not 32 hex bytes gives no key`() {
        assertNull(Signing.key(""))
        assertNull(Signing.key("s3cret"))
        assertNull(Signing.key(vectorToken.dropLast(2)))
        assertNull(Signing.key(vectorToken + "00"))
        assertNull(Signing.key(vectorToken.dropLast(1) + "g"))
        assertNull(Signing.key("+".repeat(64)))
    }

    @Test
    fun `a nonce is 16 random bytes in lowercase hex`() {
        val random = SecureRandom()
        val nonces = List(50) { Signing.nonce(random) }
        nonces.forEach { assertTrue(it, Regex("^[0-9a-f]{32}$").matches(it)) }
        assertEquals(50, nonces.toSet().size)
    }
}
