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
        for (s in listOf(LockScript.LOCK, LockScript.UNLOCK, LockScript.CHECK, LockScript.APPLY_WANTED)) {
            assertFalse(s.contains('\n'))
            assertFalse(s.contains('\''))
        }
    }

    // Both apps and the boot worker type these into the same watch, so every script that
    // changes the rules runs under one lock file. The exact text is pinned here and in the
    // Mac tests (RootShellTests.lockScriptsMatchTheWatchApp): the two must stay identical.
    @Test
    fun lockAndUnlockAreSerialisedAndMatchTheMacApp() {
        assertEquals(
            "mkdir -p /data/misc/reloj; chmod 700 /data/misc/reloj; ( flock -x 9 2>/dev/null; " +
                "echo 1 > /data/misc/reloj/locked; " +
                "for t in iptables ip6tables; do $CLEAR; " +
                "\$t -w -C $DROP_TAIL 2>/dev/null || \$t -w -I $DROP_TAIL; done; " +
                "for ip in \$(cat /data/misc/reloj/trusted 2>/dev/null); do " +
                "iptables -w -I INPUT -s \$ip -p tcp --dport 23 -j ACCEPT; done; " +
                "iptables -w -C $DROP_TAIL 2>/dev/null && ip6tables -w -C $DROP_TAIL 2>/dev/null" +
                " ) 9>/data/misc/reloj/.lk",
            LockScript.LOCK,
        )
        assertEquals(
            "mkdir -p /data/misc/reloj; chmod 700 /data/misc/reloj; ( flock -x 9 2>/dev/null; " +
                "echo 0 > /data/misc/reloj/locked; " +
                "for t in iptables ip6tables; do $CLEAR; " +
                "while \$t -w -D $DROP_TAIL 2>/dev/null; do :; done; " +
                "while \$t -w -D INPUT -i wlan0 -p tcp --dport 23 -j DROP 2>/dev/null; do :; done; done; true" +
                " ) 9>/data/misc/reloj/.lk",
            LockScript.UNLOCK,
        )
    }

    // A missing flock must not stop the script: its failure is ignored and the body still runs.
    @Test
    fun aMissingFlockDoesNotSkipTheBody() {
        for (s in listOf(LockScript.LOCK, LockScript.UNLOCK, LockScript.APPLY_WANTED)) {
            assertTrue(s.contains("( flock -x 9 2>/dev/null; "))
            assertFalse(s.contains("flock -x 9 2>/dev/null &&"))
        }
    }

    // "Apply the stored choice" reads the choice under the same lock that UNLOCK takes, so a
    // concurrent unlock from the Mac cannot be reverted. It never writes the choice itself.
    @Test
    fun applyWantedReadsTheChoiceUnderTheLockAndNeverWritesIt() {
        val s = LockScript.APPLY_WANTED
        val guard = s.indexOf("flock -x 9")
        val read = s.indexOf("if [ \"\$(cat /data/misc/reloj/locked 2>/dev/null)\" = 1 ]; then")
        val insert = s.indexOf("-I $DROP_TAIL")
        assertTrue(guard in 0 until read)
        assertTrue(read in 0 until insert)
        assertTrue(s.endsWith(" ) 9>/data/misc/reloj/.lk"))
        assertFalse(s.contains("> /data/misc/reloj/locked"))
    }

    private companion object {
        const val DROP_TAIL = "INPUT ! -i lo -p tcp --dport 23 -j DROP"
        const val CLEAR =
            "\$t -w -S INPUT | grep -e \"--dport 23 -j ACCEPT\" | sed \"s/^-A /-D /\" | while read -r r; do \$t -w \$r; done"
    }
}
