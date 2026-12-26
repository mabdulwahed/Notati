package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mabdulwahed.notati.data.Folder
import io.github.mabdulwahed.notati.data.Store
import io.github.mabdulwahed.notati.data.isLocked
import io.github.mabdulwahed.notati.data.takeLocks
import io.github.mabdulwahed.notati.data.flatten
import io.github.mabdulwahed.notati.data.within
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Whether the app and the locked folders are open now. A folder's lock goes with it to the other devices, that of
 * the app is of this computer alone. It keeps eyes out, no more: the notes are stored and synced as all others are.
 */
@Stable
class Lock(private val prefs: Prefs, private val hello: Hello = if (onWindows) WindowsHello else NoHello, private val clock: () -> Long = System::currentTimeMillis) {
    var appOpen by mutableStateOf(!prefs.lockApp)
        private set
    /** All of them open together. */
    var foldersOpen by mutableStateOf(false)
        private set
    /** Goes up each time it closes by itself, so that what lies over the page goes too. */
    var closings by mutableIntStateOf(0)
        private set

    /** Whether one of Notati's windows is the one in use. */
    var active by mutableStateOf(true)
        private set
    private var busy by mutableIntStateOf(0) // windows of Windows itself that were opened from here
    private var leftAt by mutableStateOf<Long?>(null)

    fun use(on: Boolean) { active = on; look() }
    private fun look() {
        if (active) { leftAt?.let { if (clock() - it >= prefs.lockAfter * 60_000L) close() }; leftAt = null }
        else if (busy == 0 && leftAt == null) { leftAt = clock(); if (prefs.lockAfter == 0) close() }
    }
    /** Closes it when the time is over, also while nobody comes back. */
    suspend fun watch() = snapshotFlow { Triple(leftAt != null, active, busy) }.collectLatest { (left, active, busy) ->
        if (left) { delay(prefs.lockAfter * 60_000L); close() }
        // After a window of Windows itself ours comes back a moment later, unless the person has gone elsewhere from there.
        else if (!active && busy == 0) { delay(1500); look() }
    }

    fun close() { if (appOpen == prefs.lockApp || foldersOpen) { appOpen = !prefs.lockApp; foldersOpen = false; closings++ } }
    fun openApp() { appOpen = true }
    fun openFolders() { foldersOpen = true }
    fun closeFolders() { foldersOpen = false }

    /** Choosing a file is not leaving the app. */
    inline fun <T> during(work: () -> T): T { begin(); return try { work() } finally { end() } }
    @PublishedApi internal fun begin() { busy++ }
    @PublishedApi internal fun end() { busy-- }

    private var asking = false
    /** Null when it is being asked already. */
    suspend fun ask(io: CoroutineDispatcher, window: Long, why: String): Answer? {
        if (asking) return null
        asking = true
        return try { during { withContext(io) { hello.ask(window, why) } } } finally { asking = false }
    }
    suspend fun isSetUp(io: CoroutineDispatcher) = withContext(io) { hello.isSetUp() }

    /** Whether it has a lock of its own. */
    fun isLocked(folder: Folder) = folder.isLocked || folder.id in prefs.lockedFolders
    /** The locked folders and all that is in them, whether they are open now or not. */
    fun locked(folders: List<Folder>) = within(folders.filter(::isLocked).map { it.id }, folders)
    fun choose(store: Store, folder: Folder, on: Boolean) {
        if (isLocked(folder) != on) { store.lock(folder.id, on); if (!on) prefs.lockedFolders -= folder.id }
        if (on) closeFolders()
    }
    /** Gives the folders the locks that this computer kept to itself before. */
    suspend fun handOver(store: Store) {
        if (prefs.lockedFolders.isEmpty()) return
        try { prefs.lockedFolders -= store.takeLocks(prefs.lockedFolders.toSet()) } catch (e: CancellationException) { throw e } catch (e: Exception) { Logger.getLogger("Lock").log(Level.WARNING, "locks wait", e) }
    }

    companion object { val AFTER = listOf(0, 1, 5, 15) }
}

/** Opens what is locked, if it was the person of this computer who asked. Without a face, a finger or a PIN there is nothing to ask for, and whoever took them away knew the PIN. */
private fun Desk.unlock(why: String, work: () -> Unit) = work { when (lock.ask(io, window(), words.say(why))) { Answer.YES, Answer.NOTHING -> work(); Answer.FAILED -> say(words.say("hello_failed")); Answer.NO, null -> Unit } }

fun Desk.openApp() = unlock("app_locked") { lock.openApp(); refocus() }
/** Does `work` once the locked folders are open, if any is concerned. */
fun Desk.whenOpen(concerned: Boolean, work: () -> Unit) { if (concerned) unlock("unlock_folders") { lock.openFolders(); work() } else work() }
/** What is locked is changed only by the person themselves. */
fun Desk.guarded(why: String, work: () -> Unit) = work {
    if (!lock.isSetUp(io)) return@work say(words.say("no_screen_lock"))
    when (lock.ask(io, window(), why)) { Answer.YES -> work(); Answer.FAILED, Answer.NOTHING -> say(words.say("hello_failed")); Answer.NO, null -> Unit }
}

fun Desk.lockChoice(folder: Folder): Choice? {
    val locked = lock.isLocked(folder)
    if (!locked && folder.id in lock.locked(store.folders)) return null // with the one it is in
    return Choice(if (locked) "lock_open" else "lock", words.say(if (locked) "unlock_folder" else "lock_folder")) { guarded(folder.name) { lock.choose(store, folder, !locked); say(words.say(if (locked) "folder_unlocked" else "folder_now_locked"), if (locked) "lock_open" else "lock") } }
}

/** In the place of what is locked. */
@Composable
fun LockPage(desk: Desk, title: String?, what: String, modifier: Modifier, asks: Boolean = true, onOpen: () -> Unit) = Column(modifier.fillMaxHeight().background(LocalColors.current.page)) {
    val c = LocalColors.current
    if (title != null) Words(title, Modifier.padding(24.dp, 14.dp), size = 23, weight = FontWeight.Bold)
    Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Box(Modifier.size(96.dp).background(c.soft, CircleShape), Alignment.Center) { Glyph("lock", c.accent, 40.dp) }
        Words(what, size = 19, weight = FontWeight.SemiBold)
        Button(t("unlock"), icon = "scan_face", onClick = onOpen)
        Words(t("lock_app_what"), color = c.muted, size = 14, lines = 2, align = TextAlign.Center)
    }
    // Asked for at once. After it was turned down, only by the button.
    val open by rememberUpdatedState(onOpen)
    if (asks) LaunchedEffect(Unit) { snapshotFlow { desk.lock.active }.first { it }; withFrameNanos { }; open() }
}

@Composable
fun SwitchRow(icon: String, text: String, hint: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().hovered(RoundedCornerShape(8.dp)).mouse(text, on = on) { _, _ -> onChange(!on) }.heightIn(min = 48.dp).padding(10.dp, 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val c = LocalColors.current
    Glyph(icon, c.accent)
    Column(Modifier.weight(1f)) { Words(text); if (hint != null) Words(hint, color = c.muted, size = 13, lines = 2) }
    Box(Modifier.size(40.dp, 24.dp).background(if (on) c.fill else c.muted.copy(alpha = .35f), CircleShape).padding(3.dp), if (on) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.size(18.dp).background(if (on && c.dark) c.onFill else androidx.compose.ui.graphics.Color.White, CircleShape)) }
}

@Composable
fun LockPart(desk: Desk) {
    val prefs = desk.prefs
    val words = LocalTongue.current
    val names = desk.store.folders.filter(desk.lock::isLocked).joinToString(if (words.english) ", " else "، ") { it.name }
    Group(t("lock")) {
        SwitchRow("scan_face", t("lock_app"), t("lock_app_what"), prefs.lockApp) { on -> desk.guarded(words.say("lock_app")) { prefs.lockApp = on } }; Between()
        PickRow("lock", t("locked_folders"), false, hint = names.ifEmpty { t("locked_none") }) {
            if (desk.store.folders.isEmpty()) desk.say(words.say("no_folders")) else desk.guarded(words.say("locked_folders")) { desk.ask(Sheet(words.say("locked_folders"), desk::closeSheet) { LockedFolders(desk) }) }
        }
    }
    if (prefs.lockApp || names.isNotEmpty()) Group(t("lock_after")) { for (m in Lock.AFTER) { if (m != Lock.AFTER.first()) Between(); PickRow(null, if (m == 0) t("lock_at_once") else words.count("lock_minutes", m), m == prefs.lockAfter) { prefs.lockAfter = m } } }
    Words(t("lock_what"), Modifier.padding(10.dp, 8.dp), LocalColors.current.muted, 14, lines = 20)
}

@Composable
private fun LockedFolders(desk: Desk) = Rows {
    val folders = desk.store.folders
    for ((folder, depth) in flatten(folders)) {
        val own = desk.lock.isLocked(folder)
        val above = !own && folder.id in desk.lock.locked(folders)
        PickRow(folderIcon(folder.icon), folder.name, own, depth, hint = if (above) t("locked_with") else null, enabled = !above) { desk.lock.choose(desk.store, folder, !own) }
    }
}
