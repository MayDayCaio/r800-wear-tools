package dev.caio.rootctl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkLockRuleTest {

    // The lock must cover every interface but loopback: Wi-Fi and the Tailscale tun.
    @Test
    fun dropRuleCoversEveryInterfaceButLoopback() {
        assertEquals("INPUT ! -i lo -p tcp --dport 23 -j DROP", LockScript.DROP)
    }

    // The choice is stored on the watch, so the Mac app and the boot worker see it.
    @Test
    fun lockAndUnlockStoreTheChoiceOnTheWatch() {
        assertTrue(LockScript.LOCK.contains("echo 1 > /data/misc/reloj/locked"))
        assertTrue(LockScript.UNLOCK.contains("echo 0 > /data/misc/reloj/locked"))
    }

    // Trusted IPs are inserted after the DROP rule, so they end above it and win.
    @Test
    fun trustedExceptionsComeAfterDropInTheScript() {
        val drop = LockScript.LOCK.indexOf("-I $DROP_TAIL")
        val accept = LockScript.LOCK.indexOf("-s \$ip -p tcp --dport 23 -j ACCEPT")
        assertTrue(drop in 0 until accept)
    }

    // Unlock removes the old wlan0-only rule and the exceptions too.
    @Test
    fun unlockRemovesLegacyRuleAndExceptions() {
        assertTrue(LockScript.UNLOCK.contains("-D INPUT -i wlan0 -p tcp --dport 23 -j DROP"))
        assertTrue(LockScript.UNLOCK.contains("--dport 23 -j ACCEPT"))
    }

    // Scripts are typed into telnet: one line, and no single quotes (the Mac wraps them in '…').
    @Test
    fun scriptsAreSingleLineWithoutSingleQuotes() {
        for (s in listOf(LockScript.LOCK, LockScript.UNLOCK, LockScript.CHECK)) {
            assertFalse(s.contains('\n'))
            assertFalse(s.contains('\''))
        }
    }

    private companion object {
        const val DROP_TAIL = "INPUT ! -i lo -p tcp --dport 23 -j DROP"
    }
}
