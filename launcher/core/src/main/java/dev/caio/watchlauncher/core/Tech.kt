package dev.caio.watchlauncher.core

import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface

/** One IPv4 address of one network interface, e.g. ("wlan0", "192.168.1.42"). */
data class NetAddress(val iface: String, val ipv4: String)

/** The rule that locks the root telnet to the watch itself; `-C` only checks that it exists. */
const val ROOT_LOCK_CHECK: String = "iptables -w -C INPUT ! -i lo -p tcp --dport 23 -j DROP"

/** True for Tailscale's address space, 100.64.0.0/10 (100.64.x.x to 100.127.x.x). */
fun isTailscaleAddress(ipv4: String): Boolean {
    val parts = ipv4.split('.').mapNotNull { it.toIntOrNull() }
    return parts.size == 4 && parts[0] == 100 && parts[1] in 64..127
}

/** Picks the Wi-Fi address (wlan0) and the Tailscale address (a tun interface in 100.64.0.0/10). */
fun pickAddresses(addresses: List<NetAddress>): TechState = TechState(
    wlanIp = addresses.firstOrNull { it.iface == "wlan0" }?.ipv4,
    tailscaleIp = addresses.firstOrNull { it.iface.startsWith("tun") && isTailscaleAddress(it.ipv4) }?.ipv4,
)

/** `iptables -C` exits 0 when the rule exists and 1 when it does not; anything else is not an answer. */
fun rootLockFromExit(exitCode: Int): RootLock? = when (exitCode) {
    0 -> RootLock.LOCKED
    1 -> RootLock.OPEN
    else -> null
}

/** Reads interfaces and asks the local root shell. Blocks: call it off the main thread. */
internal class TechSource(private val shell: RootShell = RootShell(connectTimeoutMs = 1_500, overallTimeoutMs = 4_000)) {

    fun read(): TechState = pickAddresses(interfaces()).copy(rootLock = rootLock())

    private fun interfaces(): List<NetAddress> = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp }
            .flatMap { nif ->
                nif.inetAddresses.toList().filterIsInstance<Inet4Address>()
                    .mapNotNull { a -> a.hostAddress?.let { NetAddress(nif.name, it) } }
            }
    } catch (e: IOException) {
        emptyList()
    }

    private fun rootLock(): RootLock? = try {
        rootLockFromExit(shell.run(ROOT_LOCK_CHECK).exitCode)
    } catch (e: IOException) {
        null
    } catch (e: SecurityException) {
        null
    }
}
