package io.github.mabdulwahed.notati.desktop

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteException
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import io.github.mabdulwahed.notati.data.Store
import io.github.mabdulwahed.notati.sync.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import java.util.logging.Level
import java.util.logging.Logger

private val log = Logger.getLogger("Cloud")

/** Words in a file of their own. `seal` makes what is written readable only to this person on this computer. */
class KeptFile(private val file: File, private val seal: (ByteArray) -> ByteArray = { it }, open: (ByteArray) -> ByteArray = { it }) : Kept {
    private val kept = LinkedHashMap<String, String>()
    init {
        if (file.exists()) try {
            val bytes = file.readBytes()
            val text = if (bytes.firstOrNull() == '{'.code.toByte()) bytes else open(bytes)
            for ((key, value) in Json.parseToJsonElement(text.decodeToString()).jsonObject) kept[key] = value.jsonPrimitive.content
        } catch (e: Exception) { log.log(Level.WARNING, "${file.name} can't be read", e) } // of another computer: one signs in again
    }
    @Synchronized override fun get(key: String) = kept[key]
    @Synchronized override fun put(vararg changes: Pair<String, String?>) {
        for ((key, value) in changes) if (value == null) kept -= key else kept[key] = value
        try { writeWhole(file, seal(JsonObject(kept.mapValues { JsonPrimitive(it.value) }).toString().toByteArray())) } catch (e: IOException) { log.log(Level.WARNING, "${file.name} was not saved", e) }
    }
}

/** What is known of OneDrive, in a file apart from the notes. */
class MarksFile(private val file: File) : MarksShelf, Marks {
    private val opened = lazy {
        BundledSQLiteDriver().open(file.path).apply {
            for (one in listOf("PRAGMA journal_mode=WAL", "PRAGMA synchronous=NORMAL")) prepare(one).use { it.step() }
            execSQL("CREATE TABLE IF NOT EXISTS notes (id TEXT PRIMARY KEY NOT NULL, itemId TEXT NOT NULL, eTag TEXT NOT NULL, hash TEXT NOT NULL)")
            execSQL("CREATE TABLE IF NOT EXISTS files (id TEXT PRIMARY KEY NOT NULL, itemId TEXT NOT NULL)")
            execSQL("CREATE TABLE IF NOT EXISTS meta (name TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
        }
    }
    private val db: SQLiteConnection get() = opened.value

    @Synchronized private fun <T> read(sql: String, vararg with: String, each: (SQLiteStatement) -> T): List<T> = db.prepare(sql).use { s ->
        with.forEachIndexed { i, value -> s.bindText(i + 1, value) }
        buildList { while (s.step()) add(each(s)) }
    }
    private fun run(sql: String, vararg with: String) { read(sql, *with) {} }
    @Synchronized private fun together(work: () -> Unit) { db.execSQL("BEGIN IMMEDIATE"); try { work(); db.execSQL("COMMIT") } catch (e: Throwable) { runCatching { db.execSQL("ROLLBACK") }; throw e } }

    override fun marks(): Marks = this
    override fun forget() = together { for (table in listOf("notes", "files", "meta")) db.execSQL("DELETE FROM $table") }
    @Synchronized fun close() { if (opened.isInitialized()) db.close() }

    private fun mark(s: SQLiteStatement) = NoteMark(s.getText(0), s.getText(1), s.getText(2), s.getText(3))
    override fun notes() = read("SELECT id, itemId, eTag, hash FROM notes", each = ::mark)
    override fun note(id: String) = read("SELECT id, itemId, eTag, hash FROM notes WHERE id = ?", id, each = ::mark).firstOrNull()
    override fun put(mark: NoteMark) = run("INSERT OR REPLACE INTO notes VALUES (?, ?, ?, ?)", mark.id, mark.itemId, mark.eTag, mark.hash)
    override fun dropNote(id: String) = run("DELETE FROM notes WHERE id = ?", id)
    override fun files() = read("SELECT id, itemId FROM files") { FileMark(it.getText(0), it.getText(1)) }
    override fun put(marks: List<FileMark>) { if (marks.isNotEmpty()) together { for (m in marks) run("INSERT OR REPLACE INTO files VALUES (?, ?)", m.id, m.itemId) } }
    override fun dropFile(id: String) = run("DELETE FROM files WHERE id = ?", id)
    override fun meta(name: String) = read("SELECT value FROM meta WHERE name = ?", name) { it.getText(0) }.firstOrNull()
    override fun bases() = read("SELECT name FROM meta WHERE name LIKE 'base.%'") { it.getText(0) }
    override fun put(meta: Meta) = run("INSERT OR REPLACE INTO meta VALUES (?, ?)", meta.name, meta.value)
    override fun putAll(metas: List<Meta>) = together { metas.forEach(::put) }
    override fun dropMeta(name: String) = run("DELETE FROM meta WHERE name = ?", name)
}

/** A computer's way out costs nothing by the megabyte. Whether it is there shows when something is asked for. */
private object Wire : Network { override val online = true; override val metered = false }

/** Windows says that a disk is full in its own language, so the disk is asked. */
fun isFull(folder: File, e: Throwable) = (e is IOException || e is SQLiteException) && folder.usableSpace < 50L * 1024 * 1024

fun syncerOf(folder: File, store: Store, marks: MarksShelf, scope: CoroutineScope, beforeChange: (String) -> Unit, conflictName: (String) -> String): Syncer {
    val account = Account(KeptFile(File(folder, "account"), ::sealed, ::unsealed))
    return Syncer(account, store, KeptFile(File(folder, "sync.json")), Wire, scope, { false }, { null }, isFull = { isFull(folder, it) }) {
        Engine(store, marks, OneDrive(account), beforeChange, conflictName = conflictName)
    }
}

/** Every five minutes, and twice a minute while there is no connection. */
suspend fun keepSyncing(sync: Syncer) {
    while (true) {
        sync.sync()
        var waited = 0
        while (waited < 300) { delay(30_000); waited += 30; if (sync.state == SyncState.OFFLINE) sync.connected() }
    }
}

/**
 * Some computers have a guard that reads what comes from the internet and signs it anew, with a certificate that only Windows knows.
 * Those that Windows trusts are therefore trusted here as well, and its proxy is used.
 */
fun trustAsWindows() {
    System.setProperty("java.net.useSystemProxies", "true")
    if (!onWindows) return
    try {
        fun managers(from: KeyStore?) = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).run { init(from); trustManagers }
        val all = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        managers(null).filterIsInstance<X509TrustManager>().flatMap { it.acceptedIssuers.toList() }.forEachIndexed { i, one -> all.setCertificateEntry("java$i", one) }
        val windows = KeyStore.getInstance("Windows-ROOT").apply { load(null, null) }
        windows.aliases().toList().forEachIndexed { i, name -> windows.getCertificate(name)?.let { all.setCertificateEntry("windows$i", it) } }
        HttpsURLConnection.setDefaultSSLSocketFactory(SSLContext.getInstance("TLS").apply { init(null, managers(all), null) }.socketFactory)
    } catch (e: Exception) { log.log(Level.WARNING, "only Java's certificates are trusted", e) }
}
