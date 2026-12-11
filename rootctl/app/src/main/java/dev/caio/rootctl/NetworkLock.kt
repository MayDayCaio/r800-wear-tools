package dev.caio.rootctl

/**
 * Root-over-the-network lock. Drops inbound telnet (port 23) on every interface but
 * loopback (Wi-Fi and the Tailscale tun), except from the IPv4 addresses listed in
 * [DIR]/trusted. Loopback is untouched, so this app and `adb shell` keep root access.
 *
 * The state lives on the watch, in a root-only folder, so this app and the Mac app
 * share it: [DIR]/locked holds 1 or 0 and the boot worker re-applies it.
 * Every script is one line because it is typed into the telnet shell, and has no single
 * quotes because the Mac app wraps it in them. LOCK and UNLOCK must stay the same text as
 * the Mac app's (relojbar RootShell.swift); the tests of both apps pin it.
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

    /**
     * Runs [body] alone: both apps, the tile and the boot worker type scripts into the same
     * watch, and each script is several steps. The lock is held on fd 9 until the subshell
     * ends, and the subshell keeps the exit code of the last command of [body].
     * Without `flock` the body still runs, unserialised as before. Never nest two guards:
     * the inner one would wait for the outer one forever.
     */
    private const val GUARD_OPEN = "mkdir -p $DIR; chmod 700 $DIR; ( flock -x 9 2>/dev/null; "
    private const val GUARD_CLOSE = " ) 9>$DIR/.lk"

    /** Puts the rules in place. Exceptions are inserted last so they sit above the DROP rule. */
    private const val APPLY_RULES =
        "for t in iptables ip6tables; do $CLEAR_ACCEPT; \$t -w -C $DROP 2>/dev/null || \$t -w -I $DROP; done; " +
            "for ip in \$(cat $DIR/trusted 2>/dev/null); do iptables -w -I INPUT -s \$ip -p tcp --dport 23 -j ACCEPT; done; " +
            CHECK

    const val LOCK = GUARD_OPEN + "echo 1 > $DIR/locked; " + APPLY_RULES + GUARD_CLOSE

    const val UNLOCK =
        GUARD_OPEN + "echo 0 > $DIR/locked; " +
            "for t in iptables ip6tables; do $CLEAR_ACCEPT; " +
            "while \$t -w -D $DROP 2>/dev/null; do :; done; while \$t -w -D $LEGACY 2>/dev/null; do :; done; done; true" +
            GUARD_CLOSE

    /**
     * Applies the stored choice: puts the rules back when the user chose to lock and they
     * are missing (after a reboot). The choice is read under the same lock as UNLOCK, so an
     * unlock that runs at the same time is never reverted. Exit code 0 unless it had to
     * apply the rules and they are not in place afterwards.
     */
    const val APPLY_WANTED =
        GUARD_OPEN + "if [ \"\$(cat $DIR/locked 2>/dev/null)\" = 1 ]; then $CHECK || { $APPLY_RULES; }; fi" + GUARD_CLOSE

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

    /** Re-applies the lock when the stored choice says so. Throws when that fails. */
    fun applyIfWanted() {
        val r = shell.run(LockScript.APPLY_WANTED)
        if (r.exitCode != 0) throw java.io.IOException("apply failed: ${r.stdout}")
    }

    fun unlock() {
        shell.run(LockScript.UNLOCK)
    }
}
