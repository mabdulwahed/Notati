package io.github.mabdulwahed.notati.ui

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.widget.Toast
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.style.TextOverflow
import io.github.mabdulwahed.notati.sync.SyncState
import io.github.mabdulwahed.notati.sync.Syncer
import io.github.mabdulwahed.notati.sync.Trouble
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import io.github.mabdulwahed.notati.data.Place
import io.github.mabdulwahed.notati.data.flatten
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.App
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.shareCrash
import kotlin.math.roundToInt
import java.io.File

@Composable
fun SettingsScreen(app: AppState, onSaveBackup: () -> Unit, onOpenBackup: () -> Unit) {
    val c = LocalColors.current
    val context = LocalContext.current
    val prefs = app.prefs
    val look = prefs.text
    var licences by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().background(c.page).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(stringResource(R.string.app_title)) { app.back(Screen.Settings) }
        }
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 18.dp).navigationBarsPadding().padding(bottom = 24.dp)) {
            Text(stringResource(R.string.settings), Modifier.padding(vertical = 4.dp).semantics { heading() }, c.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)

            AccountCard(app)

            var picking by remember { mutableStateOf<Int?>(null) }
            fun folderName(id: String?) = app.nameOf(app.folderFor(id)?.let(Place::InFolder) ?: Place.Inbox).orEmpty()
            var choice by remember { mutableStateOf<Int?>(null) }
            GroupTitle(stringResource(R.string.general))
            CardColumn {
                MenuRow(R.drawable.ic_languages, stringResource(R.string.language), value = stringResource(if (prefs.english) R.string.in_english else R.string.in_arabic), leads = true) { choice = R.string.language }
                Line()
                MenuRow(prefs.start.icon, stringResource(R.string.start_with), value = stringResource(prefs.start.label), leads = true) { picking = R.string.start_with }
                Line()
                MenuRow(R.drawable.ic_square_pen, stringResource(R.string.new_notes_in), value = folderName(prefs.newFolder), leads = true) { picking = R.string.new_notes_in }
                Line()
                MenuRow(R.drawable.ic_share, stringResource(R.string.shared_in), value = folderName(prefs.shareFolder), leads = true) { picking = R.string.shared_in }
                // Only Samsung's phones tell when their pen is pulled out.
                if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) { Line(); SwitchRow(R.drawable.ic_pen_line, stringResource(R.string.pen_opens), stringResource(R.string.pen_opens_what), prefs.penOpens, prefs::choosePenOpens) }
            }
            when (val what = picking) {
                null -> Unit
                R.string.start_with -> Sheet(stringResource(what), { picking = null }) {
                    CardColumn { for (start in Start.entries) { if (start != Start.FOLDERS) Line(); PickRow(start.icon, stringResource(start.label), prefs.start == start) { prefs.chooseStart(start); picking = null } } }
                }
                R.string.new_notes_in -> FolderPicker(app, stringResource(what), setOf(app.folderFor(prefs.newFolder)), { picking = null }, onChoose = prefs::chooseNewFolder)
                else -> FolderPicker(app, stringResource(what), setOf(app.folderFor(prefs.shareFolder)), { picking = null }, onChoose = prefs::chooseShareFolder)
            }

            GroupTitle(stringResource(R.string.appearance))
            var icon by remember { mutableStateOf(AppIcon.chosen(context)) }
            val shades = listOf(Triple(null, R.drawable.ic_smartphone, R.string.as_phone), Triple(false, R.drawable.ic_sun, R.string.light), Triple(true, R.drawable.ic_moon, R.string.dark))
            CardColumn {
                MenuRow(R.drawable.ic_sun_moon, stringResource(R.string.light_or_dark), value = stringResource(shades.first { it.first == prefs.dark }.third), leads = true) { choice = R.string.light_or_dark }
                Line()
                MenuRow(R.drawable.ic_palette, stringResource(R.string.app_icon), value = "${icon.number}", leads = true) { choice = R.string.app_icon }
            }

            GroupTitle(stringResource(R.string.font_and_size))
            CardColumn {
                LeadRow(R.drawable.ic_type, stringResource(R.string.font), stringResource(if (look.paired) R.string.paired_font else R.string.phone_font)) { choice = R.string.font }
                Line()
                SizeRow(stringResource(R.string.arabic_size), stringResource(R.string.arabic_sample), look.arabic, TextDirection.Rtl) { prefs.chooseText(prefs.text.copy(arabic = it)) }
                Line(16)
                SizeRow(stringResource(R.string.english_size), stringResource(R.string.english_sample), look.english, TextDirection.Ltr) { prefs.chooseText(prefs.text.copy(english = it)) }
            }
            fun done() { choice = null }
            when (val what = choice) {
                null -> Unit
                R.string.app_icon -> AppIconSheet(icon, ::done) { if (it != icon) { it.choose(context); icon = it }; done() }
                else -> Sheet(stringResource(what), ::done) {
                    CardColumn {
                        when (what) {
                            R.string.light_or_dark -> for ((dark, glyph, name) in shades) { if (dark != null) Line(); PickRow(glyph, stringResource(name), prefs.dark == dark) { prefs.chooseDark(dark); done() } }
                            R.string.font -> for (paired in listOf(false, true)) {
                                if (paired) Line(16)
                                FontRow(stringResource(if (paired) R.string.paired_font else R.string.phone_font), if (paired) PairedFonts else FontFamily.Default, look.paired == paired) { prefs.chooseText(look.copy(paired = paired)); done() }
                            }
                            // The page is made again in the other language, with everything where it was.
                            else -> for (english in listOf(false, true)) {
                                if (english) Line(16)
                                PickRow(null, stringResource(if (english) R.string.in_english else R.string.in_arabic), prefs.english == english) { done(); if (prefs.english != english) { prefs.chooseEnglish(english); (context as Activity).recreate() } }
                            }
                        }
                    }
                }
            }

            LockCard(app)

            GroupTitle(stringResource(R.string.backup))
            CardColumn {
                MenuRow(R.drawable.ic_save, stringResource(R.string.backup_save), onClick = onSaveBackup)
                Line()
                MenuRow(R.drawable.ic_folder_open, stringResource(R.string.backup_open), onClick = onOpenBackup)
            }

            GroupTitle(stringResource(R.string.storage))
            val files = remember(app.store.notes) { app.store.notes.flatMap { it.attachments }.distinctBy { it.id } }
            // What they take on the phone, and how much of that OneDrive has too.
            val room by produceState<Pair<Long, Long>?>(null, app.store.notes, app.store.fetched, app.sync.freeing, app.sync.state) {
                val notes = app.store.notes
                value = withContext(Dispatchers.IO) { files.sumOf { app.store.fileOf(it).length() } to app.sync.removable(notes).sumOf { app.store.fileOf(it).length() } }
            }
            var freeing by remember { mutableStateOf(false) }
            var choosing by remember { mutableStateOf(false) }
            var previews by remember { mutableLongStateOf(app.previews.size()) }
            // The database is the text of the notes and of their earlier versions. The whole has the files and the phone's cache as well.
            val taken by produceState<Pair<Long, Long>?>(null, room, previews) {
                value = withContext(Dispatchers.IO) { sizeOf(context.dataDir) to sizeOf(context.getDatabasePath("notati.db").parentFile!!) }
            }
            CardColumn {
                InfoRow(R.drawable.ic_hard_drive, stringResource(R.string.whole_size), taken?.let { sizeText(context, it.first) }.orEmpty())
                Line()
                InfoRow(R.drawable.ic_database, stringResource(R.string.database_size), taken?.let { sizeText(context, it.second) }.orEmpty())
                Line()
                if (files.isEmpty()) InfoRow(R.drawable.ic_paperclip, stringResource(R.string.attachments_size), stringResource(R.string.no_attachments))
                else MenuRow(R.drawable.ic_paperclip, stringResource(R.string.attachments_size), value = room?.let { roomText(context, it.first) }, leads = true) { app.open(Screen.Files) }
                if (app.sync.state != SyncState.SIGNED_OUT) {
                    val under = prefs.keepUnder
                    Line()
                    MenuRow(R.drawable.ic_calendar_clock, stringResource(R.string.free_old), value = if (under == 0) stringResource(R.string.free_never) else stringResource(R.string.free_over, "$under"), leads = true) { choosing = true }
                    val free = room?.second ?: 0
                    if (app.sync.freeing) { Line(); InfoRow(R.drawable.ic_brush_cleaning, stringResource(R.string.freeing), "") }
                    else if (free > 0) { Line(); MenuRow(R.drawable.ic_brush_cleaning, stringResource(R.string.free_now), value = sizeText(context, free)) { freeing = true } }
                }
                if (previews > 0) {
                    Line()
                    // They are read again from the pages when they are needed.
                    MenuRow(R.drawable.ic_globe, stringResource(R.string.clear_previews), value = sizeText(context, previews)) { app.previews.clear(); previews = 0 }
                }
            }

            if (app.sync.state != SyncState.SIGNED_OUT) Text(stringResource(R.string.free_what), Modifier.padding(8.dp, 8.dp, 8.dp, 0.dp), c.muted, fontSize = 14.sp, lineHeight = 21.sp)
            if (freeing) Confirm(stringResource(R.string.free_confirm), stringResource(R.string.free_confirm_what), stringResource(R.string.free_do), { freeing = false }) {
                app.sync.free { bytes -> Toast.makeText(context, freedText(context, bytes), Toast.LENGTH_LONG).show() }
            }
            if (choosing) Sheet(stringResource(R.string.free_old), { choosing = false }) {
                CardColumn {
                    for (size in listOf(5, 10, 25, 50, 100, 0)) {
                        if (size != 5) Line(16)
                        PickRow(null, if (size == 0) stringResource(R.string.free_never) else stringResource(R.string.free_over, "$size"), prefs.keepUnder == size) { prefs.chooseKeepUnder(size); choosing = false }
                    }
                }
            }

            GroupTitle(stringResource(R.string.about))
            CardColumn {
                InfoRow(R.drawable.ic_notebook_text, stringResource(R.string.version), remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() })
                Line()
                MenuRow(R.drawable.ic_type, stringResource(R.string.font_licences)) { licences = true }
                val crashes = (context.applicationContext as App).crashes
                if (remember { crashes.report } != null) { Line(); MenuRow(R.drawable.ic_share, stringResource(R.string.crash_last)) { context.shareCrash(crashes) } }
            }
        }
    }
    if (licences) Sheet(stringResource(R.string.font_licences), { licences = false }) {
        val text = remember { context.resources.openRawResource(R.raw.font_licences).bufferedReader().use { it.readText() } }
        Text(text, Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), c.muted, fontSize = 13.sp, style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left))
    }
}

@Composable
private fun AccountCard(app: AppState) {
    val c = LocalColors.current
    val context = LocalContext.current
    val sync = app.sync
    var leaving by remember { mutableStateOf(false) }
    GroupTitle(stringResource(R.string.account))
    CardColumn {
        if (sync.state == SyncState.SIGNED_OUT) {
            MenuRow(R.drawable.ic_log_in, stringResource(if (sync.expired) R.string.sign_in_again else R.string.sign_in)) {
                // With this, the browser opens its page over the app and not as another app.
                val page = Intent(Intent.ACTION_VIEW, Uri.parse(sync.signInPage())).putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })
                context.start(page)
            }
        } else {
            InfoRow(R.drawable.ic_circle_user, sync.email, "", left = true)
            Line()
            MenuRow(R.drawable.ic_cloud_sync, stringResource(R.string.sync_now), onClick = sync::sync)
            Line()
            SwitchRow(R.drawable.ic_wifi, stringResource(R.string.wifi_only), stringResource(R.string.wifi_only_what), app.prefs.wifiOnly) { app.prefs.chooseWifiOnly(it); if (!it) sync.sync() }
            Line()
            MenuRow(R.drawable.ic_log_out, stringResource(R.string.sign_out), c.red) { leaving = true }
        }
    }
    Text(syncText(context, sync, app.prefs.wifiOnly), Modifier.padding(8.dp, 8.dp, 8.dp, 0.dp), if (sync.trouble != null || sync.expired) c.red else c.muted, fontSize = 14.sp, lineHeight = 21.sp)
    // What can be done about them is done at OneDrive, where they are found by their names.
    if (sync.broken.isNotEmpty()) Text(stringResource(R.string.broken_what) + "\n" + sync.broken.take(5).joinToString("\n") { "\u2066$it\u2069" }, Modifier.padding(8.dp, 8.dp, 8.dp, 0.dp), c.muted, fontSize = 14.sp, lineHeight = 21.sp)
    if (sync.refused.isNotEmpty()) Text(stringResource(R.string.refused_what) + "\n" + sync.refused.take(5).joinToString("\n") { "\u2068$it\u2069" }, Modifier.padding(8.dp, 8.dp, 8.dp, 0.dp), c.muted, fontSize = 14.sp, lineHeight = 21.sp)
    if (leaving) Confirm(stringResource(R.string.sign_out_confirm), stringResource(R.string.sign_out_what), stringResource(R.string.sign_out), { leaving = false }, sync::signOut)
}

@Composable
private fun LockCard(app: AppState) {
    val c = LocalColors.current
    val activity = LocalActivity.current ?: return
    val prefs = app.prefs
    val lock = app.lock
    var after by remember { mutableStateOf(false) }
    var folders by remember { mutableStateOf(false) }
    fun guarded(title: Int, work: () -> Unit) = if (activity.hasScreenLock()) lock.ask(activity, activity.getString(title), work) else activity.toast(R.string.no_screen_lock)
    GroupTitle(stringResource(R.string.lock))
    CardColumn {
        SwitchRow(R.drawable.ic_fingerprint, stringResource(R.string.lock_app), stringResource(R.string.lock_app_what), prefs.lockApp) { on -> guarded(R.string.lock_app) { prefs.chooseLockApp(on) } }
        Line()
        val names = app.store.folders.filter(lock::isLocked).joinToString(if (prefs.english) ", " else "، ") { it.name }
        LeadRow(R.drawable.ic_lock, stringResource(R.string.locked_folders), names.ifEmpty { stringResource(R.string.locked_none) }) { if (app.store.folders.isEmpty()) activity.toast(R.string.no_folders) else guarded(R.string.locked_folders) { folders = true } }
        if (prefs.lockApp || names.isNotEmpty()) { Line(); LeadRow(R.drawable.ic_history, stringResource(R.string.lock_after), afterText(prefs.lockAfter)) { after = true } }
    }
    Text(stringResource(R.string.lock_what), Modifier.padding(8.dp, 8.dp, 8.dp, 0.dp), c.muted, fontSize = 14.sp, lineHeight = 21.sp)
    if (after) Sheet(stringResource(R.string.lock_after), { after = false }) {
        CardColumn { for (m in Lock.AFTER) { if (m != Lock.AFTER.first()) Line(16); PickRow(null, afterText(m), m == prefs.lockAfter) { prefs.chooseLockAfter(m); after = false } } }
    }
    if (folders) Sheet(stringResource(R.string.locked_folders), { folders = false; lock.close() }) {
        Column(Modifier.clip(RoundedCornerShape(18.dp)).background(c.card).verticalScroll(rememberScrollState())) {
            for ((folder, depth) in flatten(app.store.folders)) {
                val own = lock.isLocked(folder)
                val within = !own && folder.id in lock.locked(app.store.folders)
                PickRow(folderIcon(folder.icon), folder.name, own || within, depth, hint = if (within) stringResource(R.string.locked_with) else null, enabled = !within, role = Role.Checkbox) { lock.lock(app.store, folder, !own) }
            }
        }
    }
}

@Composable
private fun afterText(minutes: Int) = if (minutes == 0) stringResource(R.string.lock_at_once) else pluralStringResource(R.plurals.lock_minutes, minutes, "$minutes")

/** A row that opens a choice, with what is chosen under its name. */
@Composable
private fun LeadRow(icon: Int, text: String, value: String, onClick: () -> Unit) {
    val c = LocalColors.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(16.dp, 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(icon, null, c.accent, 22.dp)
        Column(Modifier.weight(1f)) {
            Text(text, color = c.text, fontSize = 17.sp)
            Text(value, color = c.muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Glyph(onwards(), null, c.muted.copy(alpha = .7f), 18.dp)
    }
}

private fun sizeOf(folder: File) = folder.walk().filter { it.isFile }.sumOf { it.length() }

private fun roomText(context: Context, bytes: Long) = if (bytes == 0L) context.getString(R.string.size_none) else sizeText(context, bytes)

private fun freedText(context: Context, bytes: Long?) = when (bytes) {
    null -> context.getString(R.string.free_failed)
    0L -> context.getString(R.string.free_nothing)
    else -> context.getString(R.string.freed, sizeText(context, bytes))
}

/** What went wrong and what can be done about it. */
private fun troubleText(context: Context, sync: Syncer) = when (sync.trouble) {
    Trouble.OFFLINE -> context.getString(R.string.trouble_offline)
    Trouble.FULL -> context.getString(R.string.trouble_full)
    Trouble.BUSY -> context.getString(R.string.trouble_busy)
    Trouble.NOT_ALLOWED -> context.getString(R.string.trouble_not_allowed)
    Trouble.PHONE_FULL -> context.getString(R.string.trouble_phone_full)
    Trouble.OTHER, null -> context.getString(R.string.trouble_other, "\u2068${sync.reason}\u2069")
}

/** How syncing stands, in full. */
fun syncText(context: Context, sync: Syncer, wifiOnly: Boolean): String {
    val now = when (sync.state) {
        SyncState.SIGNED_OUT -> if (sync.trouble != null) context.getString(R.string.sign_in_failed) + "\n" + troubleText(context, sync) else context.getString(if (sync.expired) R.string.sync_expired else R.string.sync_what)
        SyncState.SYNCING -> sync.sending?.let { context.getString(R.string.sync_sending, it) } ?: context.getString(R.string.syncing)
        SyncState.OFFLINE -> context.getString(R.string.sync_offline)
        SyncState.FAILED -> context.getString(R.string.sync_failed) + "\n" + troubleText(context, sync)
        SyncState.SYNCED -> if (sync.last == null) "" else context.getString(R.string.sync_last, dateText(context, sync.last!!, false))
    }
    if (sync.state == SyncState.SIGNED_OUT) return now
    return listOfNotNull(
        now, if (sync.waiting > 0 && wifiOnly) context.resources.getQuantityString(R.plurals.wait_for_wifi, sync.waiting, "${sync.waiting}") else null,
        if (sync.broken.isEmpty()) null else context.resources.getQuantityString(R.plurals.broken_notes, sync.broken.size, "${sync.broken.size}"),
        if (sync.refused.isEmpty()) null else context.getString(R.string.refused_files, "${sync.refused.size}"),
    ).filter { it.isNotEmpty() }.joinToString("\n")
}

@Composable
private fun Line(start: Int = 52) = HorizontalDivider(Modifier.padding(start = start.dp), color = LocalColors.current.line)

/** Something to know, not to press. */
@Composable
private fun InfoRow(icon: Int, text: String, value: String, left: Boolean = false) {
    val c = LocalColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(icon, null, c.accent, 22.dp)
        Text(text, Modifier.weight(1f), c.text, fontSize = 17.sp, maxLines = if (left) 1 else Int.MAX_VALUE, overflow = TextOverflow.MiddleEllipsis, style = if (left) fromSide() else LocalTextStyle.current)
        if (value.isNotEmpty()) Text(value, color = c.muted, fontSize = 16.sp)
    }
}

@Composable
private fun SwitchRow(icon: Int, text: String, what: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val c = LocalColors.current
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp).padding(16.dp, 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(icon, null, c.accent, 22.dp)
        Column(Modifier.weight(1f)) {
            Text(text, color = c.text, fontSize = 17.sp)
            Text(what, color = c.muted, fontSize = 14.sp)
        }
        AppSwitch(on)
    }
}

/** A font, shown in itself. */
@Composable
private fun FontRow(name: String, family: FontFamily, on: Boolean, onClick: () -> Unit) {
    val c = LocalColors.current
    Row(Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 64.dp).padding(16.dp, 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(name, color = c.text, fontSize = 17.sp, fontWeight = if (on) FontWeight.SemiBold else null, fontFamily = family)
            Text(stringResource(R.string.font_sample), color = c.muted, fontSize = 15.sp, fontFamily = family)
        }
        if (on) Glyph(R.drawable.ic_check, null, c.accent, 22.dp)
    }
}

/** The sample follows the finger. The page changes when it is let go, as a page that grows would move the slider away from under it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SizeRow(name: String, sample: String, size: Int, direction: TextDirection, onChange: (Int) -> Unit) {
    val c = LocalColors.current
    var now by remember(size) { mutableFloatStateOf(size.toFloat()) }
    val percent = "${now.roundToInt()}%"
    val usual = LocalTextLook.current.size(LocalLayoutDirection.current == LayoutDirection.Rtl)
    Column(Modifier.fillMaxWidth().padding(16.dp, 4.dp, 16.dp, 14.dp)) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), c.text, fontSize = 17.sp)
            if (size != 100) TextButton({ onChange(100) }) { Text(stringResource(R.string.usual_size), color = c.accent, fontSize = 15.sp) }
            Text(percent, color = c.muted, fontSize = 16.sp, style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr))
        }
        Slider(
            now, { now = it }, Modifier.fillMaxWidth().semantics { contentDescription = name; stateDescription = percent }, onValueChangeFinished = { onChange(now.roundToInt()) },
            valueRange = TextLook.SIZES.first.toFloat()..TextLook.SIZES.last.toFloat(), steps = (TextLook.SIZES.last - TextLook.SIZES.first) / 5 - 1,
            colors = SliderDefaults.colors(thumbColor = c.fill, activeTrackColor = c.fill, inactiveTrackColor = c.line, activeTickColor = c.fill, inactiveTickColor = c.line),
        )
        // As large as in a note, whatever size this page has now.
        Text(sample, Modifier.fillMaxWidth(), c.text, fontSize = (17 * now / usual).sp, lineHeight = (26 * now / usual).sp, style = LocalTextStyle.current.copy(textDirection = direction, textAlign = if (direction == TextDirection.Ltr) TextAlign.Left else TextAlign.Right))
    }
}
