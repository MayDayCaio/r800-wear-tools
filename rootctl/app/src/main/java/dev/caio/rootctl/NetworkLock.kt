package dev.caio.rootctl

/**
 * Root-over-the-network lock. Drops inbound telnet (port 23) on every interface but
 * loopback (Wi-Fi and the Tailscale tun), except from the IPv4 addresses listed in
 * [DIR]/trusted. Loopback is untouched, so this app and `adb shell` keep root access.
 *
 * The state lives on the watch, in a root-only folder, so this app and the Mac app
 * share it: [DIR]/locked holds 1 or 0 and the boot worker re-applies it.
 * Every script is one line because it is typed into the telnet shell.
 */
object LockScript {
    const val DIR = "/data/misc/reloj"
    const val DROP = "INPUT ! -i lo -p tcp --dport 23 -j DROP"

    /** Rule of older versions, which only covered Wi-Fi. Removed on unlock. */
    const val LEGACY = "INPUT -i wlan0 -p tcp --dport 23 -j DROP"

    /** Deletes every port-23 ACCEPT rule for tool `$t` (the trusted-IP exceptions). */
    private const val CLEAR_ACCEPT =
        "\$t -w -S INPUT | grep -e \"--dport 23 -j ACCEPT\" | sed \"s/^-A /-D /\" | while read -r r; do \$t -w \$r; done"

    /** Exit code 0 only when the DROP rule is in place for IPv4 and IPv6. */
    const val CHECK = "iptables -w -C $DROP 2>/dev/null && ip6tables -w -C $DROP 2>/dev/null"

    /** Exceptions are inserted last so they sit above the DROP rule. */
    const val LOCK =
        "mkdir -p $DIR; chmod 700 $DIR; echo 1 > $DIR/locked; " +
            "for t in iptables ip6tables; do $CLEAR_ACCEPT; \$t -w -C $DROP 2>/dev/null || \$t -w -I $DROP; done; " +
            "for ip in \$(cat $DIR/trusted 2>/dev/null); do iptables -w -I INPUT -s \$ip -p tcp --dport 23 -j ACCEPT; done; " +
            CHECK

    const val UNLOCK =
        "mkdir -p $DIR; chmod 700 $DIR; echo 0 > $DIR/locked; " +
            "for t in iptables ip6tables; do $CLEAR_ACCEPT; " +
            "while \$t -w -D $DROP 2>/dev/null; do :; done; while \$t -w -D $LEGACY 2>/dev/null; do :; done; done; true"

    /** Prints 1 when the user chose to lock. */
    const val WANTED = "cat $DIR/locked 2>/dev/null"

    /** Prints the trusted IPv4 addresses, one per line. */
    const val TRUSTED = "cat $DIR/trusted 2>/dev/null"
}

class NetworkLock(private val shell: RootShell = RootShell()) {

    fun isLocked(): Boolean = shell.run(LockScript.CHECK).exitCode == 0

    /** The stored choice; false when never set. */
    fun isWanted(): Boolean = shell.run(LockScript.WANTED).stdout.trim() == "1"

    fun trusted(): List<String> =
        shell.run(LockScript.TRUSTED).stdout.split(Regex("\\s+")).filter { it.isNotBlank() }

    /** Idempotent. Throws when the rules are not in place afterwards. */
    fun lock() {
        val r = shell.run(LockScript.LOCK)
        if (r.exitCode != 0) throw java.io.IOException("lock failed: ${r.stdout}")
    }

    fun unlock() {
        shell.run(LockScript.UNLOCK)
    }
}
