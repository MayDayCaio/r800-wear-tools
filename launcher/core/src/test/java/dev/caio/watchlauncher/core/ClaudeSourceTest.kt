package dev.caio.watchlauncher.core

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** [ClaudeSource] against a stand-in for the companion's provider: every way a query can end. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClaudeSourceTest {

    /** What claudewatch's StateProvider does, with the answer set by the test. */
    class FakeProvider : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? = answer()
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

        companion object {
            var answer: () -> Cursor? = { null }
        }
    }

    private val context: Context = RuntimeEnvironment.getApplication()
    private val source = ClaudeSource(context)

    private fun install() {
        val info = ProviderInfo().apply {
            authority = ClaudeSource.AUTHORITY
            name = FakeProvider::class.java.name
            packageName = "dev.caio.claudewatch"
        }
        shadowOf(context.packageManager).installPackage(
            android.content.pm.PackageInfo().apply { packageName = "dev.caio.claudewatch"; providers = arrayOf(info) },
        )
        Robolectric.buildContentProvider(FakeProvider::class.java).create(info)
    }

    private fun cursor(vararg columns: String, rows: List<Array<Any?>> = emptyList()) =
        MatrixCursor(columns).apply { rows.forEach(::addRow) }

    @Before fun reset() {
        FakeProvider.answer = { null }
    }

    @Test fun withoutTheCompanionAppItIsNotInstalled() {
        assertEquals(ClaudeRead.NotInstalled, source.read())
    }

    @Test fun theRowOfTodaysProviderIsReadByColumnName() {
        install()
        FakeProvider.answer = { cursor("title", "status", rows = listOf(arrayOf("launcher del reloj", "working"))) }
        assertEquals(ClaudeRead.Rows(listOf(mapOf("title" to "launcher del reloj", "status" to "working"))), source.read())
    }

    @Test fun noRowIsAnEmptyAnswerNotAFailure() {
        install()
        FakeProvider.answer = { cursor("title", "status") }
        assertEquals(ClaudeRead.Rows(emptyList()), source.read())
    }

    @Test fun aRefusalIsDenied() {
        install()
        FakeProvider.answer = { throw SecurityException("Permission Denial: reading StateProvider requires READ_STATE") }
        assertEquals(ClaudeRead.Denied, source.read())
    }

    @Test fun aCrashOrANullCursorIsAFailure() {
        install()
        FakeProvider.answer = { throw IllegalStateException("boom") }
        assertEquals(ClaudeRead.Failed, source.read())
        FakeProvider.answer = { null }
        assertEquals(ClaudeRead.Failed, source.read())
    }

    @Test fun oddCellsAndExtraColumnsSurvive() {
        install()
        FakeProvider.answer = {
            cursor(
                "title", "status", "pending_seconds", "blob",
                rows = listOf(arrayOf(null, 7, 42, byteArrayOf(1, 2)), arrayOf("b", "waiting", "x", null)),
            ).apply { extras = Bundle().apply { putString("link", "online") } }
        }
        val read = source.read() as ClaudeRead.Rows
        assertEquals("online", read.link)
        assertEquals(2, read.rows.size)
        assertEquals(null, read.rows[0]["title"])
        assertEquals("7", read.rows[0]["status"])
        assertEquals("42", read.rows[0]["pending_seconds"])
        assertEquals("b", read.rows[1]["title"])
        // And the pure half makes sessions of it: the first row has no title, the second no valid countdown.
        val state = ClaudeState().after(read, java.time.Instant.EPOCH)
        assertEquals(listOf("b"), state.sessions.map { it.title })
        assertEquals(MascotMood.WAITING, state.mood(java.time.Instant.EPOCH))
    }

    @Test fun aFloodOfRowsStopsBeingRead() {
        install()
        FakeProvider.answer = { cursor("title", "status", rows = List(500) { arrayOf("s$it", "idle") }) }
        assertEquals(CLAUDE_MAX_SESSIONS * 2, (source.read() as ClaudeRead.Rows).rows.size)
    }

    @Test fun changesOfTheProviderCallBack() {
        install()
        var calls = 0
        assertTrue(source.observe { calls++ })
        assertTrue(source.observing)
        context.contentResolver.notifyChange(ClaudeSource.URI, null)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1, calls)
        source.stopObserving()
        assertFalse(source.observing)
        context.contentResolver.notifyChange(ClaudeSource.URI, null)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1, calls)
    }
}
