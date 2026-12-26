package io.github.mabdulwahed.notati

import android.app.Activity
import android.graphics.Bitmap
import android.app.Application
import android.content.Intent
import io.github.mabdulwahed.notati.data.Microphone
import io.github.mabdulwahed.notati.data.Player
import io.github.mabdulwahed.notati.data.Recorder
import io.github.mabdulwahed.notati.data.SAMPLE_ID
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import androidx.room.Room
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.NotesDatabase
import io.github.mabdulwahed.notati.data.Incoming
import io.github.mabdulwahed.notati.data.LinkTitles
import io.github.mabdulwahed.notati.data.Loaded
import io.github.mabdulwahed.notati.data.Untitled
import io.github.mabdulwahed.notati.data.PdfTexts
import io.github.mabdulwahed.notati.data.Previews
import io.github.mabdulwahed.notati.data.textOf
import io.github.mabdulwahed.notati.data.download
import io.github.mabdulwahed.notati.data.Store
import io.github.mabdulwahed.notati.data.newKey
import io.github.mabdulwahed.notati.data.shrinkPicture
import io.github.mabdulwahed.notati.text.parseHtml
import io.github.mabdulwahed.notati.text.write
import io.github.mabdulwahed.notati.sync.*
import io.github.mabdulwahed.notati.ui.Lock
import io.github.mabdulwahed.notati.ui.readPicture
import io.github.mabdulwahed.notati.ui.Prefs
import io.github.mabdulwahed.notati.ui.askPhone
import io.github.mabdulwahed.notati.ui.inAppLanguage
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import java.io.File

class App : Application() {
    val crashes by lazy { Crashes(this) }
    override fun onCreate() { super.onCreate(); crashes.watch() }

    /** Syncs now, and goes on when the app is out of view. */
    fun syncAway() {
        if (sync.state == SyncState.SIGNED_OUT) return
        sync.sync()
        SyncJob.schedule(this)
        if (sync.waiting > 0) SyncJob.schedule(this, large = true)
    }

    private val settings by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    val prefs by lazy { Prefs(settings) }
    /** Reads a page on the web. Tests put another in its place. */
    internal var loadPage: (String, Int) -> Loaded = { url, limit -> download(url, limit, "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36") }
    val previews by lazy { Previews(File(cacheDir, "links"), MainScope(), { from, to -> readPicture(from, 480)?.let { small -> to.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 82, it) } } }) { url, limit -> loadPage(url, limit) } }
    private val untitled = object : Untitled {
        override var waiting: Set<String>
            get() = settings.getStringSet("untitled", null).orEmpty().toSet()
            set(ids) = settings.edit { putStringSet("untitled", ids) }
        override var old: Boolean
            get() = settings.getBoolean("titledLinks", false)
            set(on) = settings.edit { putBoolean("titledLinks", on) }
    }
    val titles by lazy { LinkTitles(store, previews, untitled, MainScope(), { beforeNoteChanges(it) }) { link, page -> inAppLanguage(prefs.english).titleOf(link, page) } }
    /** In the files folder, as the phone may empty the cache at any time. */
    val recorder by lazy {
        Recorder(File(filesDir, "recording"), store, Microphone(this)) { on ->
            if (on) startForegroundService(Intent(this, RecordingService::class.java)) else RecordingService.end()
        }
    }
    val incoming by lazy { Incoming(store, MainScope()) }
    val player by lazy { Player(this) }
    /** Reads the pages of a PDF. Tests put another in its place. */
    internal var readPdf: (File) -> List<String> = ::textOf
    val pdfs by lazy { PdfTexts(store, MainScope()) { readPdf(it) } }
    internal var askPhone: (Activity, String, (Boolean) -> Unit) -> Unit = ::askPhone
    val lock by lazy { Lock(prefs) { activity, title, done -> askPhone(activity, title, done) } }
    val reminders by lazy { Reminders(this) }
    private val network by lazy { PhoneNetwork(this) }
    /** Lets the page of an open note store what was just written in it. */
    var beforeNoteChanges: (String) -> Unit = {}
    /** The app's folder in the cloud. Tests put another in its place. */
    internal var drive: (Account) -> Drive = { OneDrive(it) }
    val sync by lazy {
        val account = Account(PhoneKept(getSharedPreferences("auth", MODE_PRIVATE)))
        Syncer(account, store, PhoneKept(getSharedPreferences("sync", MODE_PRIVATE)), network, MainScope(), { prefs.wifiOnly }, { prefs.keepUnder.takeIf { it > 0 }?.let { it * 1024L * 1024 } }, isFull = ::isPhoneFull) {
            Engine(store, Room.databaseBuilder(this, MarksDatabase::class.java, "sync.db").build(), drive(account), { beforeNoteChanges(it) }, ::shrinkPicture) { title ->
                inAppLanguage(prefs.english).getString(R.string.conflict_copy, title).trim()
            }
        }
    }
    /** While the app is in view: now, every few minutes, and when the network is back. */
    suspend fun syncInView() = network.watch(sync::connected) { while (true) { sync.sync(); delay(5 * 60_000) } }

    val store by lazy {
        val deviceId = settings.getString("deviceId", null) ?: newKey().also { settings.edit { putString("deviceId", it) } }
        val main = Handler(Looper.getMainLooper())
        Store(Room.databaseBuilder(this, NotesDatabase::class.java, "notati.db").build(), filesDir, deviceId) { main.post(it) }
            .also { it.load { listOf(parseHtml(SAMPLE).write().let { (html, text) -> Note(SAMPLE_ID, title = SAMPLE_TITLE, body = html, text = text, deviceId = deviceId) }) } }
    }
}

private fun task(done: Boolean, text: String) =
    """<li dir="auto" data-checked="$done" data-type="taskItem"><label><input type="checkbox"${if (done) " checked=\"checked\"" else ""}><span></span></label><div><p dir="auto">$text</p></div></li>"""

internal const val SAMPLE_TITLE = "جرّب المحرر من هنا"
internal val SAMPLE = """<p dir="auto">هذه ملاحظة للتجربة، <strong>غيّر فيها ما تشاء</strong>. اضغط <strong>T</strong> في الشريط لبقية أدوات التنسيق.</p>""" +
    """<h2 dir="auto">ما يستحق التجربة</h2><ul dir="auto" data-type="taskList">""" +
    task(false, "اضغط الدائرة لإنهاء المهمة") + task(false, "اضغط زر السطر الجديد في لوحة المفاتيح لمهمة أخرى") + task(true, "مهمة منتهية تنزل إلى الأسفل") + "</ul>" +
    """<ul dir="auto"><li dir="auto"><p dir="auto">نقطة بالعربية</p></li><li dir="auto"><p dir="auto">An English point starts from the left</p></li></ul>""" +
    """<details dir="auto" open=""><summary dir="auto">قسم يُطوى بالضغط على السهم</summary><div dir="auto" data-type="detailsContent"><p dir="auto">نص داخل القسم فيه <mark>تظليل</mark> و<u>تسطير</u>.</p></div></details>""" +
    """<blockquote dir="auto"><p dir="auto">اقتباس قصير</p></blockquote><p dir="auto"></p>"""
