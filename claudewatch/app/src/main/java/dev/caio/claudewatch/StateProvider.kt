package dev.caio.claudewatch

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle

/**
 * Read-only window for other apps on the watch (the launcher), so its mascot can tell a session
 * that asks for permission, a Mac that cannot be reached and a turn that just finished.
 *
 * - Rows: every live session (ended ones left out), most urgent first in the app's own order,
 *   at most [PUBLIC_MAX_ROWS]. No rows unless the bridge answered.
 * - Columns ([PublicColumns]): `title` (one line; "Sesión sin título" when empty, never the
 *   project), `status` (bridge wire value: `waiting`, `working`, `idle`, `unknown`),
 *   `pending_seconds` (integer, whole seconds left on an open permission request, 1..86400,
 *   else null) and `idle_seconds` (integer, on an idle row, seconds since the app saw its turn
 *   end, null when it did not see it or may have missed a turn, else null; the launcher does
 *   not read it yet). A projection is honoured: requested known columns in the requested order,
 *   unknown ones ignored, the default set when none is known. Selection and sort are ignored.
 * - Cursor extra `link`: `online`, `unreachable` (a bridge is configured but the Mac did not
 *   answer) or `unconfigured` (never provisioned, or its key was refused); absent while the
 *   app has not tried yet.
 * - The URI is notified when any of that changes while the app polls (app on screen or alerts
 *   on), never on a timer: a countdown is worked out at query time, readers count it down.
 *   Changes to fields not exposed do not notify; watching starts with one notification
 *   ([publicChanges]).
 *
 * Privacy: readers need only the normal-level permission `dev.caio.claudewatch.permission.READ_STATE`,
 * which any app on the watch may request, so nothing else leaves the app: no ids, projects,
 * activity, messages, commands, paths or tokens. Contract in claudewatch/README.md.
 *
 * A query may take a few seconds (it can ask the bridge), so readers must call it off their main
 * thread.
 */
class StateProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val context = context ?: return cursorOf(PublicState(null, emptyList()), projection, 0L)
        val ui = source(context)
        val now = ui.now()
        val cursor = cursorOf(publicState(ui.link, ui.state, now, ui.idleSince), projection, now)
        cursor.setNotificationUri(context.contentResolver, URI)
        return cursor
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.dir/vnd.dev.caio.claudewatch.state"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val AUTHORITY = "dev.caio.claudewatch.state"
        val URI: Uri = Uri.parse("content://$AUTHORITY/urgent")

        /** Where the state comes from; tests swap it for a fixed one. */
        @Volatile
        internal var source: (Context) -> BridgeUi = Bridge::snapshot

        /** The cursor for [state] at [now] (the Mac's clock), with only the [projection]'s known columns. */
        fun cursorOf(state: PublicState, projection: Array<out String>?, now: Long): MatrixCursor {
            val columns = publicColumns(projection)
            val cursor = MatrixCursor(columns.toTypedArray(), state.sessions.size)
            state.sessions.forEach { cursor.addRow(publicValues(it, columns, now).toTypedArray()) }
            state.link?.let { cursor.extras = Bundle().apply { putString(PublicColumns.EXTRA_LINK, it.wire) } }
            return cursor
        }
    }
}
