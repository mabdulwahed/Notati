package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mabdulwahed.notati.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.LocalDate
import java.util.logging.Level
import java.util.logging.Logger

@Composable
fun BackupPart(desk: Desk) {
    Group(t("backup")) {
        // It has the notes of locked folders in it too, and anyone can read them there.
        PickRow("save", t("backup_save"), false) { desk.whenOpen(desk.hidden.isNotEmpty()) { desk.saveBackup() } }; Between()
        PickRow("folder_open", t("backup_open"), false) { desk.openBackup() }
    }
    Words(t("backup_what"), Modifier.padding(10.dp, 8.dp), LocalColors.current.muted, 14, lines = 20)
}

private fun Desk.tell(title: String?, text: String) = ask(Sheet(title ?: words.say("backup"), ::closeSheet) {
    if (text.isNotEmpty()) Words(text, color = LocalColors.current.muted, lines = 12)
    Button(t("ok"), Modifier.fillMaxWidth()) { closeSheet() }
})
private fun Desk.lines(vararg counts: Pair<String, Int>) = counts.filter { it.second > 0 }.joinToString("\n") { (text, n) -> words.say(text, "$n") }

private fun Desk.backup(what: String, work: suspend () -> Pair<String, String>) = work {
    say(words.say(what), "save")
    val (title, text) = try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) {
        Logger.getLogger("Backup").log(Level.WARNING, "no backup", e)
        null to if (e is NotABackup) words.say("not_a_backup") else words.say(if (what == "backup_saving") "backup_not_saved" else "backup_failed", "\u2068${e.message ?: e.javaClass.simpleName}\u2069")
    }
    unsay(); tell(title, text)
}

fun Desk.saveBackup() {
    saveOpen()
    val chosen = picker.saveAs("notati-${LocalDate.now()}.zip") ?: return
    val to = if (chosen.name.endsWith(".zip", true)) chosen else File(chosen.path + ".zip")
    val (notes, folders, labels) = Triple(store.notes, store.folders, store.labels)
    backup("backup_saving") {
        val missing = withContext(io) {
            // Half a file would look like a backup.
            val part = File(to.path + ".part")
            try { part.outputStream().use { store.saveBackup(it, notes, folders, labels) }.also { Files.move(part.toPath(), to.toPath(), REPLACE_EXISTING) } } finally { part.delete() }
        }
        words.say("backup_saved") to listOf(words.count("note_count", notes.size), "\u2066${to.path}\u2069", lines("backup_missing" to missing)).filter { it.isNotEmpty() }.joinToString("\n")
    }
}

fun Desk.openBackup() {
    val from = picker.zip() ?: return
    saveOpen()
    backup("backup_opening") {
        val r = withContext(io) { store.restoreBackup(from).await() }
        words.say("backup_opened") to (words.say("backup_added", "${r.added}") + "\n" + lines("backup_same" to r.same, "backup_in_history" to r.inHistory, "backup_missing" to r.missing)).trim()
    }
}
