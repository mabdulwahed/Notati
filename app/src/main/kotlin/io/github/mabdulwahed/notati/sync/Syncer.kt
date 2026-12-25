package io.github.mabdulwahed.notati.sync

import android.content.SharedPreferences
import android.database.sqlite.SQLiteFullException
import android.net.Uri
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.edit
import io.github.mabdulwahed.notati.data.Attachment
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.Store
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import java.io.IOException
import java.time.Instant

/** The phone's way to the internet. */
interface Network {
    val online: Boolean
    /** Whether what is sent may cost money, as mobile data does. */
    val metered: Boolean
}

enum class SyncState { SIGNED_OUT, SYNCED, SYNCING, OFFLINE, FAILED }

/** What went wrong, as far as the user can do something about it. */
enum class Trouble { OFFLINE, FULL, BUSY, NOT_ALLOWED, PHONE_FULL, OTHER }

/** Decides when to sync, and says how it stands. Used on the main thread. */
class Syncer(
    private val account: Account, private val store: Store, private val prefs: SharedPreferences, private val network: Network, private val scope: CoroutineScope,
    private val wifiOnly: () -> Boolean, private val keepUnder: () -> Long?, private val clock: () -> Long = System::currentTimeMillis, private val engine: () -> Engine,
) {
    var state by mutableStateOf(if (!account.signedIn) SyncState.SIGNED_OUT else if (network.online) SyncState.SYNCED else SyncState.OFFLINE)
        private set
    /** Why it failed, or null if it did not. */
    var trouble by mutableStateOf<Trouble?>(null)
        private set
    /** The words of what failed, for a trouble that has none of its own. */
    var reason by mutableStateOf("")
        private set
    /** Microsoft wants the user to sign in again. */
    var expired by mutableStateOf(prefs.getBoolean("expired", false))
        private set
    var email by mutableStateOf(account.email)
        private set
    /** When it last went through. */
    var last by mutableStateOf(prefs.getString("last", null))
        private set
    /** The file that is on its way. */
    var sending by mutableStateOf<String?>(null)
        private set
    /** How many large files wait for Wi-Fi. */
    var waiting by mutableStateOf(0)
        private set
    /** The files of notes in OneDrive that can't be read, and are left as they are. */
    var broken by mutableStateOf<List<String>>(emptyList())
        private set
    /** The names of files that OneDrive does not take. */
    var refused by mutableStateOf<List<String>>(emptyList())
        private set
    /** How many files are only in the account that was used before. Nothing is sent to this one until the user has agreed. */
    var leftBehind by mutableStateOf(0)
        private set
    private var agreed: String? = null
    fun goOn() { agreed = account.id; leftBehind = 0; sync() }

    val signedIn get() = account.signedIn
    /** Whether a note is being written, which can wait a little longer. */
    var writing = false

    private val worker by lazy(engine)
    private var job: Job? = null
    private var more = false
    /** Until when OneDrive asked to be left alone. */
    private var busyUntil = 0L

    init {
        // After each round of edits. What syncing itself changes starts no other round, as it leaves nothing to send.
        scope.launch {
            snapshotFlow { Triple(store.notes, store.folders, store.labels) }.drop(1).collectLatest {
                if (!account.signedIn || !store.loaded) return@collectLatest
                delay(if (writing) 15_000 else 2_000)
                // A round that is under way may be past this note.
                while (job?.isActive == true) job?.join()
                if (hasNews()) sync()
            }
        }
    }

    fun signInPage() = account.signInPage()

    /** The browser came back. False if this link is not about that. */
    fun returned(link: Uri): Boolean {
        if (!link.toString().startsWith(Account.RETURN)) return false
        scope.launch {
            try {
                if (!withContext(Dispatchers.IO) { account.finish(link) }) return@launch
                job?.cancelAndJoin()
                expired = false; prefs.edit { remove("expired") }
                email = account.email
                sync()
            } catch (e: CancellationException) { throw e } catch (e: Exception) { failed(e) }
        }
        return true
    }

    fun signOut() {
        job?.cancel()
        account.signOut()
        expired = false; prefs.edit { remove("expired") }
        state = SyncState.SIGNED_OUT; email = ""; reason = ""; trouble = null; busyUntil = 0; leftBehind = 0; agreed = null; waiting = 0; broken = emptyList(); refused = emptyList(); sending = null
    }

    fun sync() {
        if (!account.signedIn) return
        if (job?.isActive == true) { more = true; return }
        if (clock() < busyUntil) return
        job = scope.launch {
            store.awaitLoaded()
            val before = prefs.getString("account", null)
            if (before != null && before != account.id && agreed != account.id) {
                leftBehind = worker.away()
                if (leftBehind > 0) { state = SyncState.SIGNED_OUT; return@launch }
            }
            state = SyncState.SYNCING; email = account.email
            try {
                // What was sent to another account says nothing about this one.
                if (prefs.getString("account", null) != account.id) { worker.forget(); prefs.edit { putString("account", account.id); remove("last") }; last = null }
                var rounds = 0
                do {
                    more = false
                    val result = worker.run({ !wifiOnly() || !network.metered }) { sending = it }
                    waiting = result.waiting; broken = result.broken; refused = result.refused
                } while ((result.again || more) && ++rounds < 4)
                last = Instant.now().toString(); prefs.edit { putString("last", last) }
                keepUnder()?.let { worker.freeOld(it, System.currentTimeMillis() - UNUSED) }
                state = SyncState.SYNCED; reason = ""; trouble = null
            } catch (e: CancellationException) { throw e } catch (e: Exception) { failed(e) } finally { sending = null }
        }
    }

    /** If it can't be told, syncing will say what is wrong. */
    private suspend fun hasNews() = try { worker.hasNews() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("Syncer", "news", e); true }

    /**
     * Brings what is under way to its end, or starts if something here was not sent yet. For when the app is out of view.
     * With `largeToo` also for files that waited for Wi-Fi. Returns whether there is nothing left to try again.
     */
    suspend fun finish(largeToo: Boolean = false): Boolean {
        if (!account.signedIn) return true
        store.awaitLoaded()
        if (job?.isActive != true && (largeToo || state != SyncState.SYNCED || hasNews())) sync()
        job?.join()
        return state == SyncState.SYNCED || state == SyncState.SIGNED_OUT
    }

    /** Not only the network can fail, and nothing that does may close the app. */
    private fun failed(e: Exception) {
        Log.w("Syncer", "not synced", e)
        if (e is SignedOut) {
            if (state == SyncState.SIGNED_OUT) return
            expired = true; prefs.edit { putBoolean("expired", true) }
            state = SyncState.SIGNED_OUT; trouble = null
        } else if (!account.signedIn) say(e) // signing in did not work
        else if (unconnected(e)) { state = SyncState.OFFLINE; trouble = null }
        else { state = SyncState.FAILED; say(e) }
        if (e is DriveError && e.wait > 0) {
            busyUntil = clock() + e.wait * 1000
            scope.launch { delay(e.wait * 1000); if (clock() >= busyUntil) sync() }
        }
    }
    private fun unconnected(e: Exception) = !network.online || e is java.net.UnknownHostException || e is java.net.SocketException || e is java.net.SocketTimeoutException || e is javax.net.ssl.SSLException
    private fun say(e: Exception) {
        trouble = when {
            unconnected(e) -> Trouble.OFFLINE
            e is DriveError && e.status == 507 -> Trouble.FULL
            e is DriveError && (e.status == 429 || e.status >= 500) -> Trouble.BUSY
            e is DriveError && (e.status == 401 || e.status == 403) -> Trouble.NOT_ALLOWED
            e is SQLiteFullException || generateSequence<Throwable>(e) { it.cause }.any { it is ErrnoException && it.errno == OsConstants.ENOSPC } -> Trouble.PHONE_FULL
            else -> Trouble.OTHER
        }
        reason = e.message ?: e.javaClass.simpleName
    }

    /** The network is there again. */
    fun connected() { if (state == SyncState.OFFLINE || waiting > 0) sync() }

    /** Whether files are being removed from the phone. */
    var freeing by mutableStateOf(false)
        private set

    fun removable(notes: List<Note>) = if (account.signedIn) worker.removable(notes) else emptyList()

    /** Removes from the phone every file that OneDrive has. `done` hears how many bytes that made free, or null if it could not be asked. */
    fun free(done: (Long?) -> Unit) {
        if (freeing) return
        freeing = true
        scope.launch {
            val bytes = try {
                job?.join()
                val notes = store.notes
                worker.free(withContext(Dispatchers.IO) { worker.removable(notes) })
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("Syncer", "not freed", e); null } finally { freeing = false }
            done(bytes)
        }
    }

    /** Whether a file that is not on the phone can be brought from OneDrive. */
    fun has(att: Attachment) = account.signedIn && att.driveItemId != null

    /** Brings a file that is wanted now. `done` hears whether it is here. */
    fun bring(att: Attachment, done: (Boolean) -> Unit) {
        scope.launch {
            val here = try { worker.fetch(att); true } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("Syncer", "not brought", e); false }
            done(here)
        }
    }

    private companion object { const val UNUSED = 30L * 24 * 60 * 60 * 1000 }
}
