package io.github.mabdulwahed.notati.sync

import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.mabdulwahed.notati.data.*
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.time.Duration

/** When it syncs, and what it says when that fails. */
@RunWith(RobolectricTestRunner::class)
class SyncerTest {
    @get:Rule val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val looper = shadowOf(Looper.getMainLooper())
    private val scope = MainScope()
    private val cloud = FakeDrive()
    private var time = 1_000_000_000L
    private val store by lazy { Store(Room.inMemoryDatabaseBuilder(context, NotesDatabase::class.java).build(), folder.root, "phone") { android.os.Handler(Looper.getMainLooper()).post(it) } }
    private val sync by lazy {
        val auth = context.getSharedPreferences("auth", Context.MODE_PRIVATE)
        auth.edit().putString("refresh", "r").putString("access", "a").putLong("until", Long.MAX_VALUE).putString("id", "me").commit()
        val network = object : Network { override val online = true; override val metered = false }
        val engine = Engine(store, Room.inMemoryDatabaseBuilder(context, MarksDatabase::class.java).build(), cloud) { "$it (copy)" }
        Syncer(Account(auth), store, context.getSharedPreferences("sync", Context.MODE_PRIVATE), network, scope, { false }, { null }, { time }) { engine }
    }
    @Before fun open() { store.load { emptyList() }; until("loading") { store.loaded }; sync.sync(); until("the first round") { sync.last != null && sync.state == SyncState.SYNCED } }
    @After fun close() = scope.cancel()

    private fun until(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!done()) { check(System.currentTimeMillis() < end) { "$what: too long" }; looper.idle(); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); Thread.sleep(2) }
    }
    private fun later(seconds: Long) { until("idle") { true }; repeat(3) { looper.idle(); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); Thread.sleep(5) }; time += seconds * 1000; looper.idleFor(Duration.ofSeconds(seconds)); repeat(40) { looper.idle(); Thread.sleep(5) } }
    private fun write(id: String, text: String) = store.save(Note(id, text, "<p>$text</p>", text))
    private fun there(text: String) = cloud.files.values.any { text in it.bytes.decodeToString() }

    @Test fun `an edit made during a round goes soon after it`() {
        val a = newKey(); val b = newKey()
        var hold = true; var held = false
        cloud.beforeWrite = { while (hold && a in it) { held = true; Thread.sleep(2) } }
        write(a, "first"); sync.sync(); until("sending") { held }
        write(b, "second"); later(3)
        assertEquals(SyncState.SYNCING, sync.state)
        hold = false
        until("the second note") { there("second") }
        until("the end") { sync.state == SyncState.SYNCED }
        // What syncing changes itself starts nothing.
        cloud.calls.clear(); later(30); assertEquals(emptyList<String>(), cloud.calls)
    }

    @Test fun `it leaves OneDrive alone for as long as that asks`() {
        var asked = 0
        cloud.beforeWrite = { asked++; throw DriveError(429, "too many", 300) }
        write(newKey(), "note"); later(3)
        until("the failure") { sync.state == SyncState.FAILED }
        assertEquals(Trouble.BUSY, sync.trouble)
        sync.sync(); later(200); sync.sync(); later(1)
        assertEquals(1, asked)
        cloud.beforeWrite = {}
        later(120)
        until("the next round") { there("note") && sync.state == SyncState.SYNCED }
        assertNull(sync.trouble)
    }

    @Test fun `it says what can be done about a failure`() {
        fun after(e: Exception): Trouble? { cloud.beforeWrite = { throw e }; write(newKey(), "x"); sync.sync(); looper.idle(); until("the round") { sync.state != SyncState.SYNCING }; return sync.trouble }
        assertEquals(Trouble.FULL, after(DriveError(507, "Insufficient Storage")))
        assertEquals(Trouble.BUSY, after(DriveError(503, "")))
        assertEquals(Trouble.NOT_ALLOWED, after(DriveError(403, "")))
        assertEquals(Trouble.PHONE_FULL, after(android.database.sqlite.SQLiteFullException()))
        assertEquals(Trouble.PHONE_FULL, after(IOException("write failed", android.system.ErrnoException("write", android.system.OsConstants.ENOSPC))))
        assertEquals(Trouble.OTHER, after(IOException("odd"))); assertEquals("odd", sync.reason)
        val full = io.github.mabdulwahed.notati.ui.syncText(context, sync, false)
        assertTrue(full, context.getString(io.github.mabdulwahed.notati.R.string.trouble_other, "\u2068odd\u2069") in full)
        assertNull(after(java.net.SocketTimeoutException())); assertEquals(SyncState.OFFLINE, sync.state)
    }
}
