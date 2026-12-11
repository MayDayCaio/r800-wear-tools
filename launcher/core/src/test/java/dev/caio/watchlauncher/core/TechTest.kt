package dev.caio.watchlauncher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TechTest {
    @Test fun picksWifiAndTailscaleAddresses() {
        val t = pickAddresses(listOf(NetAddress("lo", "127.0.0.1"), NetAddress("wlan0", "192.168.1.42"), NetAddress("tun0", "100.84.12.7")))
        assertEquals("192.168.1.42", t.wlanIp)
        assertEquals("100.84.12.7", t.tailscaleIp)
        assertNull(t.rootLock)
    }

    @Test fun nothingUpMeansNullsNotPlaceholders() {
        assertEquals(TechState(null, null, null), pickAddresses(listOf(NetAddress("lo", "127.0.0.1"))))
    }

    @Test fun anotherVpnOnTunIsNotTailscale() {
        assertNull(pickAddresses(listOf(NetAddress("tun0", "10.8.0.2"))).tailscaleIp)
    }

    @Test fun carrierNatOnMobileDataIsNotTailscale() {
        assertNull(pickAddresses(listOf(NetAddress("rmnet0", "100.70.1.1"))).tailscaleIp)
    }

    @Test fun tailscaleRangeIs100Dot64SlashTen() {
        assertTrue(isTailscaleAddress("100.64.0.1"))
        assertTrue(isTailscaleAddress("100.127.255.254"))
        assertFalse(isTailscaleAddress("100.63.0.1"))
        assertFalse(isTailscaleAddress("100.128.0.1"))
        assertFalse(isTailscaleAddress("not.an.ip"))
    }

    @Test fun iptablesCheckExitCodeTellsTheLockState() {
        assertEquals(RootLock.LOCKED, rootLockFromExit(0))
        assertEquals(RootLock.OPEN, rootLockFromExit(1))
        assertNull(rootLockFromExit(2))
        assertNull(rootLockFromExit(127))
    }

    @Test fun checksTheExactRuleThatLocksTelnet() {
        assertEquals("iptables -w -C INPUT ! -i lo -p tcp --dport 23 -j DROP", ROOT_LOCK_CHECK)
    }
}
