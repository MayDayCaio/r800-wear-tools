package dev.caio.claudewatch

import android.content.ContentResolver
import android.database.Cursor
import android.os.SystemClock
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The provider as another app sees it: through a ContentResolver. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StateProviderTest {
    private lateinit var resolver: ContentResolver

    @Before
    fun setUp() {
        Robolectric.setupContentProvider(StateProvider::class.java, StateProvider.AUTHORITY)
        resolver = RuntimeEnvironment.getApplication().contentResolver
    }

    @After
    fun tearDown() {
        StateProvider.source = Bridge::snapshot
    }

    /** The state the provider will read; the Mac's clock is [NOW] at the time of the query. */
    private fun serve(link: Link, state: BridgeState?, idleSince: Map<String, Long> = emptyMap()) {
        StateProvider.source = { BridgeUi(link, state, SystemClock.elapsedRealtime(), idleSince) }
    }

    private fun query(projection: Array<String>? = null): Cursor =
        requireNotNull(resolver.query(StateProvider.URI, projection, null, null, null))

    private fun Cursor.rows(): List<List<String?>> = buildList {
        while (moveToNext()) add((0 until columnCount).map { getString(it) })
    }

    @Test
    fun `all sessions in urgency order with the four public columns and the link extra`() {
        serve(
            Link.ONLINE,
            state(
                session("i", Status.IDLE, title = "Idle"),
                session("e", Status.ENDED, title = "Ended"),
                session("a", Status.WAITING, title = "Ask", pending = pending(expiresAt = NOW + 45)),
                session("k", Status.WORKING, title = "Work"),
            ),
            idleSince = mapOf("i" to NOW - 30),
        )
        query().use { cursor ->
            assertArrayEquals(arrayOf("title", "status", "pending_seconds", "idle_seconds"), cursor.columnNames)
            assertEquals("online", cursor.extras.getString("link"))
            val rows = cursor.rows()
            assertEquals(listOf("Ask", "waiting"), rows[0].take(2))
            // The Mac's clock may move by a second while the test runs.
            assertTrue(rows[0][2]!!.toInt() in 44..45)
            assertNull(rows[0][3])
            assertEquals(listOf("Work", "working", null, null), rows[1])
            assertEquals(listOf("Idle", "idle", null), rows[2].take(3))
            assertTrue(rows[2][3]!!.toInt() in 30..31)
            assertEquals(3, rows.size)
        }
    }

    @Test
    fun `an old reader asking for title and status gets just those`() {
        serve(Link.ONLINE, state(session("w", Status.WAITING, title = "Login")))
        query(arrayOf("title", "status")).use { cursor ->
            assertArrayEquals(arrayOf("title", "status"), cursor.columnNames)
            assertEquals(listOf(listOf<String?>("Login", "waiting")), cursor.rows())
        }
    }

    @Test
    fun `unknown and private columns in the projection are ignored`() {
        serve(Link.ONLINE, state(session("w", Status.WORKING, title = "Login", project = "proj-secret")))
        query(arrayOf("project", "status", "last_message", "_id")).use { cursor ->
            assertArrayEquals(arrayOf("status"), cursor.columnNames)
            assertEquals(listOf(listOf<String?>("working")), cursor.rows())
        }
    }

    @Test
    fun `unreachable Mac is said in the extra, with no rows`() {
        serve(Link.UNREACHABLE, state(session("w", Status.WAITING)))
        query().use { cursor ->
            assertEquals("unreachable", cursor.extras.getString("link"))
            assertEquals(0, cursor.count)
        }
    }

    @Test
    fun `no bridge configured is unconfigured, which readers take as no session`() {
        serve(Link.NOT_CONFIGURED, null)
        query().use { cursor ->
            assertEquals("unconfigured", cursor.extras.getString("link"))
            assertEquals(0, cursor.count)
        }
    }

    @Test
    fun `nothing but the public columns ever comes out`() {
        serve(
            Link.ONLINE,
            state(session("id-1", Status.WAITING, title = "T", project = "proj-secret", lastMessage = "secret", activity = "Bash")),
        )
        query().use { cursor ->
            assertFalse(cursor.columnNames.any { it !in PublicColumns.ALL })
            val text = cursor.rows().flatten().joinToString("|")
            assertFalse(text, listOf("id-1", "proj-secret", "secret", "Bash").any { it in text })
            assertEquals(setOf("link"), cursor.extras.keySet())
        }
    }
}
