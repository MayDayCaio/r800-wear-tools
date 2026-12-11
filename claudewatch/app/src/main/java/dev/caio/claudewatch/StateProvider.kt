package dev.caio.claudewatch

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/**
 * Read-only window for other apps on the watch (the launcher): one row with the title and the
 * wire status of the most urgent session, or no row when there is none or the Mac cannot be
 * reached. Nothing else leaves the app: no ids, messages, projects or tokens.
 *
 * Contract in claudewatch/README.md. Readers need the normal-level permission
 * `dev.caio.claudewatch.permission.READ_STATE`. A query may take a few seconds (it can ask the
 * bridge), so readers must call it off their main thread.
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
        // The projection is ignored on purpose: the two columns are all there is.
        val cursor = MatrixCursor(COLUMNS)
        val context = context ?: return cursor
        val ui = Bridge.snapshot(context)
        publicRow(ui.link, ui.state, ui.now())?.let { cursor.addRow(arrayOf(it.title, it.status)) }
        cursor.setNotificationUri(context.contentResolver, URI)
        return cursor
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.item/vnd.dev.caio.claudewatch.state"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val AUTHORITY = "dev.caio.claudewatch.state"
        const val COLUMN_TITLE = "title"
        const val COLUMN_STATUS = "status"
        val COLUMNS = arrayOf(COLUMN_TITLE, COLUMN_STATUS)
        val URI: Uri = Uri.parse("content://$AUTHORITY/urgent")
    }
}
