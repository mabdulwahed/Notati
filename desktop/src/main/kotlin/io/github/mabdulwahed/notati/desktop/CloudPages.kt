package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.mabdulwahed.notati.data.Attachment
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.Place
import io.github.mabdulwahed.notati.sync.Account
import io.github.mabdulwahed.notati.sync.SyncState
import io.github.mabdulwahed.notati.sync.Syncer
import io.github.mabdulwahed.notati.sync.Trouble
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.util.logging.Level
import java.util.logging.Logger
import kotlinx.coroutines.withContext

/** How syncing stands. A press syncs now, or shows what is wrong. */
@Composable
fun CloudButton(desk: Desk, sync: Syncer) {
    val c = LocalColors.current
    val fine = sync.broken.isEmpty() && sync.refused.isEmpty()
    val (icon, name) = when (sync.state) {
        SyncState.SIGNED_OUT -> if (sync.expired) "cloud_alert" to "sign_in_again" else "cloud" to "sync_is_off"
        SyncState.SYNCED -> if (fine) "cloud_check" to "synced" else "cloud_alert" to "synced_but"
        SyncState.SYNCING -> "cloud_sync" to "syncing"
        SyncState.OFFLINE -> "cloud_off" to "sync_offline"
        SyncState.FAILED -> "cloud_alert" to "sync_failed"
    }
    Tool(icon, t(name), tint = if (icon == "cloud_alert") c.red else if (icon == "cloud_sync") c.accent else c.muted) {
        if (sync.state != SyncState.SYNCING) sync.sync()
        if (sync.state == SyncState.SIGNED_OUT || icon == "cloud_alert") { desk.menu = null; desk.section = Part.ACCOUNT }
    }
}

private fun troubleText(words: Tongue, sync: Syncer) = when (sync.trouble) {
    Trouble.OFFLINE -> words.say("trouble_offline")
    Trouble.FULL -> words.say("trouble_full")
    Trouble.BUSY -> words.say("trouble_busy")
    Trouble.NOT_ALLOWED -> words.say("trouble_not_allowed")
    Trouble.PHONE_FULL -> words.say("trouble_phone_full")
    Trouble.OTHER, null -> words.say("trouble_other", "\u2068${sync.reason}\u2069")
}

fun syncText(words: Tongue, sync: Syncer): String = when (sync.state) {
    SyncState.SIGNED_OUT -> if (sync.trouble == Trouble.OTHER) words.say("sign_in_refused", "\u2068${sync.reason}\u2069") else if (sync.trouble != null) words.say("sign_in_failed") + "\n" + troubleText(words, sync) else words.say(if (sync.expired) "sync_expired" else "sync_what")
    SyncState.SYNCING -> sync.sending?.let { words.say("sync_sending", it) } ?: words.say("syncing")
    SyncState.OFFLINE -> words.say("sync_offline")
    SyncState.FAILED -> words.say("sync_failed") + "\n" + troubleText(words, sync)
    SyncState.SYNCED -> sync.last?.let { words.say("sync_last", words.date(it, false)) }.orEmpty()
}.let { now -> if (sync.state == SyncState.SIGNED_OUT) now else listOfNotNull(now, sync.broken.size.takeIf { it > 0 }?.let { words.count("broken_notes", it) }, sync.refused.size.takeIf { it > 0 }?.let { words.say("refused_files", "$it") }).filter { it.isNotEmpty() }.joinToString("\n") }

/** Microsoft's page opens in the browser, which then asks to open Notati with the answer. */
private fun Desk.signIn(sync: Syncer) = try {
    openLinks(Account.RETURN.substringBefore(':'))
    Desktop.getDesktop().browse(URI(sync.signInPage()))
} catch (e: Exception) { Logger.getLogger("Cloud").log(Level.WARNING, "no browser", e); say(words.say("no_browser")) }

@Composable
private fun Said(text: String, color: Color = LocalColors.current.muted) { if (text.isNotEmpty()) Words(text, Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), color, 14, lines = 20) }

@Composable
fun AccountPart(desk: Desk, sync: Syncer) {
    val c = LocalColors.current
    val words = LocalTongue.current
    var asked by remember(sync.state) { mutableStateOf(false) }
    if (sync.leftBehind > 0) return Group(t("other_account")) {
        Said(t("other_account_what", "${sync.leftBehind}"), c.text)
        Row(Modifier.fillMaxWidth().padding(10.dp), Arrangement.spacedBy(10.dp)) {
            Button(t("other_account_go_on"), Modifier.weight(1f)) { sync.goOn() }
            Button(t("cancel"), Modifier.weight(1f), back = c.field, front = c.text) { sync.signOut() }
        }
    }
    Group(t("account")) {
        if (sync.state == SyncState.SIGNED_OUT) PickRow("log_in", t(if (sync.expired) "sign_in_again" else "sign_in"), false) { asked = true; desk.signIn(sync) }
        else {
            InfoRow("circle_user", "\u2066${sync.email}\u2069", ""); Between()
            PickRow("cloud_sync", t("sync_now"), false, enabled = sync.state != SyncState.SYNCING) { sync.sync() }; Between()
            PickRow("log_out", t("sign_out"), false, tint = c.red) { desk.confirm(words.say("sign_out_confirm"), words.say("sign_out_what"), words.say("sign_out")) { sync.signOut() } }
        }
    }
    Said(syncText(words, sync), if (sync.trouble != null || sync.expired) c.red else c.muted)
    if (sync.state == SyncState.SIGNED_OUT) Said(t("sign_in_how"), if (asked) c.text else c.muted)
    if (sync.broken.isNotEmpty()) Said(t("broken_what") + "\n" + sync.broken.take(5).joinToString("\n") { "\u2066$it\u2069" })
    if (sync.refused.isNotEmpty()) Said(t("refused_what") + "\n" + sync.refused.take(5).joinToString("\n") { "\u2068$it\u2069" })
}

private class Room(val whole: Long, val notes: Long, val files: Long, val links: Long)
private class Placed(val note: Note, val att: Attachment)

@Composable
fun StoragePart(desk: Desk, folder: File?) {
    val c = LocalColors.current
    val store = desk.store
    val words = LocalTongue.current
    var cleared by remember { mutableIntStateOf(0) }
    val room by produceState<Room?>(null, store.notes, store.fetched, cleared) {
        if (folder != null) value = withContext(desk.io) {
            val all = folder.walk().filter { it.isFile }.map { it to it.length() }.toList()
            Room(all.sumOf { it.second }, all.filter { it.first.name.startsWith("notes.db") }.sumOf { it.second }, all.filter { it.first.startsWith(File(folder, "files")) }.sumOf { it.second }, desk.previews.size())
        }
    }
    fun size(of: (Room) -> Long) = room?.let { r -> of(r).let { if (it == 0L) words.say("size_none") else sizeText(words, it) } }.orEmpty()
    Group(t("storage")) {
        InfoRow("hard_drive", t("whole_size"), size { it.whole }); Between()
        InfoRow("database", t("database_size"), size { it.notes }); Between()
        InfoRow("paperclip", t("attachments_size"), size { it.files }); Between()
        PickRow("brush_cleaning", t("clear_previews"), false, end = { Words(size { it.links }, color = c.muted) }) { desk.previews.clear(); cleared++ }
    }
    if (desk.sync != null) Said(t("large_files"))
    var most by remember { mutableIntStateOf(60) }
    val all = remember(desk.visible) { desk.visible.sortedByDescending { it.updatedAt }.flatMap { n -> n.attachments.map { Placed(n, it) } } }
    if (all.isEmpty()) return
    GroupTitle(t("attachment"), modifier = Modifier.padding(start = 10.dp, top = 14.dp, bottom = 4.dp))
    Column(Modifier.padding(bottom = 20.dp), Arrangement.spacedBy(8.dp)) {
        for (one in all.take(most)) key(one.note.id, one.att.id) {
            fun toNote() { desk.section = null; if (one.note.id !in desk.listed.map { it.id }) desk.go(if (one.note.trashed) Place.Trash else if (one.note.archived) Place.Archive else Place.All); desk.show(one.note.id) }
            val title = one.note.title.ifBlank { one.note.text.lineSequence().firstOrNull { it.isNotBlank() } ?: t("untitled") }
            FileCard(one.att, sizeText(words, one.att.size) + " · \u2068$title\u2069", Modifier.fillMaxWidth().background(c.card, RoundedCornerShape(14.dp)), { at -> desk.menu = Menu(at, desk.fileChoices(one.note, one.att, c.red, Choice("notebook_text", words.say("note_open")) { toNote() }) { desk.removeFile(one.note, one.att) }) }) { desk.openFile(one.note.id, one.att) }
        }
        if (all.size > most) Button(t("show_more"), Modifier.align(Alignment.CenterHorizontally), back = c.field, front = c.text) { most += 100 }
    }
}
