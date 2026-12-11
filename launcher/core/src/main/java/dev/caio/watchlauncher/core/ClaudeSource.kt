package dev.caio.watchlauncher.core

import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper

/**
 * Reads the companion app's provider (claudewatch, `StateProvider`): authority
 * `dev.caio.claudewatch.state`, guarded by the normal permission
 * `dev.caio.claudewatch.permission.READ_STATE`. Both that permission and the `<queries>` entry
 * that makes the provider visible on Android 11 are declared in `:core`'s manifest.
 *
 * [read] blocks, for seconds when the companion has to ask the Mac: call it off the main thread.
 */
class ClaudeSource(private val context: Context) {
    private var observer: ContentObserver? = null

    /** True while a change of the provider calls back. */
    val observing: Boolean get() = observer != null

    /** One query. Never throws: every way it can go wrong is a [ClaudeRead]. */
    fun read(): ClaudeRead {
        val installed = runCatching { context.packageManager.resolveContentProvider(AUTHORITY, 0) != null }.getOrDefault(false)
        if (!installed) return ClaudeRead.NotInstalled
        return try {
            // query() uses an unstable provider connection: if the companion dies, the launcher does not.
            val cursor = context.contentResolver.query(URI, null, null, null, null) ?: return ClaudeRead.Failed
            cursor.use { ClaudeRead.Rows(rowsOf(it), linkOf(it)) }
        } catch (e: SecurityException) {
            ClaudeRead.Denied
        } catch (e: Exception) {
            ClaudeRead.Failed
        }
    }

    private fun rowsOf(cursor: Cursor): List<Map<String, String?>> {
        val names = cursor.columnNames
        val rows = ArrayList<Map<String, String?>>()
        // Twice what is kept, so dropped rows (untitled, ended) do not cost a session.
        while (rows.size < CLAUDE_MAX_SESSIONS * 2 && cursor.moveToNext()) {
            rows += names.indices.associate { i -> names[i] to runCatching { cursor.getString(i) }.getOrNull() }
        }
        return rows
    }

    private fun linkOf(cursor: Cursor): String? = runCatching { cursor.extras?.getString(ClaudeColumns.EXTRA_LINK) }.getOrNull()

    /**
     * Calls [onChange] on the main thread whenever the provider says its summary changed (it does
     * so only while the companion's alerts are on). Returns false when the provider is missing or
     * closed to the launcher; try again later, the app may be installed afterwards.
     */
    fun observe(onChange: () -> Unit): Boolean {
        if (observer != null) return true
        val created = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = onChange()
        }
        // Android 11 throws SecurityException for an authority nobody owns, or one we may not read.
        val registered = runCatching { context.contentResolver.registerContentObserver(URI, false, created) }.isSuccess
        if (registered) observer = created
        return registered
    }

    fun stopObserving() {
        observer?.let { runCatching { context.contentResolver.unregisterContentObserver(it) } }
        observer = null
    }

    companion object {
        const val AUTHORITY = "dev.caio.claudewatch.state"
        const val PERMISSION = "dev.caio.claudewatch.permission.READ_STATE"
        val URI: Uri by lazy { Uri.parse("content://$AUTHORITY/urgent") }
    }
}
