package dev.caio.claudewatch

import java.io.File
import java.io.IOException

/** Result of asking the root shell for the provisioned file. */
sealed interface RootRead {
    data class Content(val text: String) : RootRead

    /** The shell works and the file is not there: Reloj never connected, or disconnected. */
    data object Missing : RootRead

    /** The shell could not be reached; nothing is known about the file. */
    data object Unavailable : RootRead
}

const val BRIDGE_FILE = "/data/misc/reloj/bridge.json"

/** Reads the provisioned file through the local root telnet. */
fun readBridgeFileAsRoot(shell: RootShell = RootShell(overallTimeoutMs = 5_000)): RootRead = try {
    val result = shell.run("cat $BRIDGE_FILE")
    if (result.exitCode == 0) RootRead.Content(result.stdout) else RootRead.Missing
} catch (e: IOException) {
    RootRead.Unavailable
}

/**
 * The bridge address and token. The provisioned file belongs to root, so it is read once through
 * the root shell and kept in app-private storage; [reload] reads it again when the bridge stops
 * accepting the cached copy.
 */
class ConfigStore(
    private val cacheFile: File,
    private val readRoot: () -> RootRead = { readBridgeFileAsRoot() },
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val minReloadGapMs: Long = 10_000,
) {
    private var loaded = false
    private var config: BridgeConfig? = null
    private var lastReloadMs: Long? = null

    /** The cached configuration; the root shell is asked only when there is none. */
    @Synchronized
    fun current(): BridgeConfig? {
        if (!loaded) {
            loaded = true
            val text = try { cacheFile.takeIf { it.isFile }?.readText() } catch (e: IOException) { null }
            config = text?.let(::parseConfig)
        }
        if (config == null) reload()
        return config
    }

    /**
     * Reads the provisioned file again. Returns true when the configuration changed, which is
     * the caller's cue to retry at once. Asks the shell at most once per [minReloadGapMs].
     */
    @Synchronized
    fun reload(): Boolean {
        val now = clockMs()
        lastReloadMs?.let { if (now - it < minReloadGapMs) return false }
        lastReloadMs = now
        return when (val read = readRoot()) {
            is RootRead.Content -> {
                val parsed = parseConfig(read.text)
                when {
                    // A file that cannot be used is no better than none; keep what works.
                    parsed == null -> false
                    parsed == config -> false
                    else -> {
                        config = parsed
                        save(read.text)
                        true
                    }
                }
            }
            RootRead.Missing -> {
                val had = config != null
                config = null
                try { cacheFile.delete() } catch (e: SecurityException) { /* nothing to clean */ }
                had
            }
            RootRead.Unavailable -> false
        }
    }

    private fun save(text: String) {
        try {
            cacheFile.parentFile?.mkdirs()
            val tmp = File(cacheFile.parentFile, cacheFile.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(cacheFile)) {
                cacheFile.writeText(text)
                tmp.delete()
            }
        } catch (e: IOException) {
            // The copy in memory still serves this run.
        }
    }
}
