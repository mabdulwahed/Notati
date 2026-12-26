package io.github.mabdulwahed.notati.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.Place
import io.github.mabdulwahed.notati.data.Folder
import io.github.mabdulwahed.notati.data.Label
import io.github.mabdulwahed.notati.data.byName
import io.github.mabdulwahed.notati.data.flatten
import io.github.mabdulwahed.notati.sync.SyncState

/** The folders, the labels, and the places that gather notes from all of them. */
@Composable
fun HomeScreen(app: AppState) {
    val c = LocalColors.current
    val store = app.store
    var folderSheet by remember { mutableStateOf<Folder?>(null) }
    var labelSheet by remember { mutableStateOf<Label?>(null) }
    var inboxSheet by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    var newLabel by remember { mutableStateOf(false) }
    val scroll = rememberLazyListState()
    val scrolled by remember { derivedStateOf { scroll.firstVisibleItemIndex > 0 } }

    val counts = remember(store.notes, store.folders, app.hidden) {
        listOf(Place.All, Place.Quick, Place.Todo, Place.Inbox, Place.Archive, Place.Trash).associateWith { app.notesIn(it).size } +
            app.folderCounts().mapKeys { Place.InFolder(it.key) } +
            app.notes.filter { !it.trashed }.flatMap { it.labels }.groupingBy { Place.WithLabel(it) as Place }.eachCount()
    }
    val reminders = remember(store.notes, app.hidden) { app.reminded().size }
    val tree = remember(store.folders, app.prefs.folded) { flatten(store.folders, app.prefs.folded) }
    val labels = remember(store.labels) { store.labels.sortedWith(compareBy(byName) { it.name }) }
    fun open(place: Place) = app.open(Screen.Notes(place))

    Box(Modifier.fillMaxSize().background(c.page).statusBarsPadding()) {
        Column {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlyphButton(R.drawable.ic_ellipsis, stringResource(R.string.settings)) { app.open(Screen.Settings) }
                CloudButton(app)
                Text(if (scrolled) stringResource(R.string.app_title) else "", Modifier.weight(1f), c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Row(
                    Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable { newFolder = true }.padding(horizontal = 10.dp),
                    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                ) {
                    Glyph(R.drawable.ic_folder_plus, if (scrolled) stringResource(R.string.new_folder) else null, c.accent)
                    if (!scrolled) Text(stringResource(R.string.new_folder), color = c.accent, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                }
            }
            LazyColumn(Modifier.weight(1f), scroll, PaddingValues(18.dp, 0.dp, 18.dp, 112.dp)) {
                item(key = "title") { Text(stringResource(R.string.app_title), Modifier.padding(vertical = 4.dp).semantics { heading() }, c.text, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
                item(key = "search") { SearchButton { app.open(Screen.Search) } }
                places(listOf(Triple(Place.All, R.drawable.ic_notebook_text, R.string.all_notes), Triple(Place.Quick, R.drawable.ic_zap, R.string.quick), Triple(Place.Todo, R.drawable.ic_list_checks, R.string.todo)), counts, ::open, more = true)
                item(key = "reminders") { PlaceRow(R.drawable.ic_bell, stringResource(R.string.reminders), reminders, false, true) { app.open(Screen.Reminders) } }

                item(key = "folders") { GroupTitle(stringResource(R.string.my_folders)) }
                item(key = "inbox") { PlaceRow(app.inboxIcon, app.inboxName, counts[Place.Inbox] ?: 0, true, tree.isEmpty(), Modifier.padding(start = 26.dp), onLong = { inboxSheet = true }) { open(Place.Inbox) } }
                items(tree, { "folder:" + it.folder.id }) { (folder, depth, hasChildren) ->
                    val folded = folder.id in app.prefs.folded
                    PlaceRow(
                        folderIcon(folder.icon), folder.name, counts[Place.InFolder(folder.id)] ?: 0, false, folder.id == tree.last().folder.id,
                        Modifier.padding(start = (26 * minOf(depth, 6)).dp).animateItem(), onLong = { app.whenOpen(folder.id in app.hidden) { folderSheet = folder } }, locked = folder.id in app.hidden,
                        before = {
                            // The arrow is narrow, to keep names in line, but takes the touch of the whole edge.
                            if (hasChildren) Box(Modifier.size(26.dp, 48.dp).clip(RoundedCornerShape(8.dp)).clickable { app.prefs.toggleFolded(folder.id) }, Alignment.Center) {
                                Glyph(if (folded) onwards() else R.drawable.ic_chevron_down, stringResource(if (folded) R.string.unfold else R.string.fold), c.muted, 18.dp)
                            } else Spacer(Modifier.width(26.dp))
                        },
                    ) { open(Place.InFolder(folder.id)) }
                }

                item(key = "labels") { GroupTitle(stringResource(R.string.labels)) }
                items(labels, { "label:" + it.id }) { label ->
                    PlaceRow(
                        R.drawable.ic_tag, label.name, counts[Place.WithLabel(label.id)] ?: 0, label.id == labels.first().id, false, Modifier.animateItem(),
                        tint = c.labelText(label.color), back = labelColor(label.color).copy(alpha = .16f), onLong = { labelSheet = label },
                    ) { open(Place.WithLabel(label.id)) }
                }
                item(key = "new label") {
                    Row(Modifier.fillMaxWidth().clip(cardShape(labels.isEmpty(), true)).background(c.card).clickable { newLabel = true }.heightIn(min = 52.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        IconTile(R.drawable.ic_plus)
                        Text(stringResource(R.string.new_label), color = c.accent, fontSize = 17.sp)
                    }
                }

                item(key = "gap") { Spacer(Modifier.height(18.dp)) }
                places(listOf(Triple(Place.Archive, R.drawable.ic_archive, R.string.archive), Triple(Place.Trash, R.drawable.ic_trash_2, R.string.trash)), counts, ::open)
                if (app.sync.state == SyncState.SIGNED_OUT) item(key = "local") { Text(stringResource(R.string.local_only), Modifier.padding(8.dp, 18.dp), c.muted, fontSize = 14.sp, lineHeight = 21.sp) }
            }
        }
        NewNoteButton(Modifier.align(Alignment.BottomEnd)) { app.newNote(null) }
    }

    if (newFolder) NewFolderSheet(app, null) { newFolder = false }
    if (newLabel) NewLabelSheet(app, { newLabel = false })
    if (inboxSheet) InboxSheet(app) { inboxSheet = false }
    folderSheet?.let { FolderSheet(app, it) { folderSheet = null } }
    labelSheet?.let { LabelSheet(app, it) { labelSheet = null } }
}

/** Shows how syncing stands, and syncs. */
@Composable
private fun CloudButton(app: AppState) {
    val c = LocalColors.current
    val context = LocalContext.current
    val sync = app.sync
    // What went wrong is said only to who asked.
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(sync.state) {
        if (!asked || sync.state == SyncState.SYNCING) return@LaunchedEffect
        asked = false
        app.say(syncText(context, sync, app.prefs.wifiOnly))
    }
    val (icon, name) = when (sync.state) {
        SyncState.SIGNED_OUT -> if (sync.expired) R.drawable.ic_cloud_alert to R.string.sign_in_again else R.drawable.ic_cloud to R.string.sync_is_off
        SyncState.SYNCED -> if (sync.broken.isEmpty() && sync.refused.isEmpty()) R.drawable.ic_cloud_check to R.string.synced else R.drawable.ic_cloud_alert to R.string.synced_but
        SyncState.SYNCING -> R.drawable.ic_cloud_sync to R.string.syncing
        SyncState.OFFLINE -> R.drawable.ic_cloud_off to R.string.sync_offline
        SyncState.FAILED -> R.drawable.ic_cloud_alert to R.string.sync_failed
    }
    GlyphButton(icon, stringResource(name), tint = if (icon == R.drawable.ic_cloud_alert) c.red else if (icon == R.drawable.ic_cloud_off) c.muted else c.accent) {
        if (sync.state == SyncState.SIGNED_OUT) app.open(Screen.Settings) else if (sync.state != SyncState.SYNCING) { asked = true; sync.sync() }
    }
}

@Composable
fun SearchButton(onClick: () -> Unit) {
    val c = LocalColors.current
    Row(
        Modifier.padding(top = 6.dp, bottom = 14.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp)).background(c.field).clickable(onClick = onClick).padding(horizontal = 14.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Glyph(R.drawable.ic_search, null, c.muted, 20.dp)
        Text(stringResource(R.string.search), color = c.muted, fontSize = 17.sp)
    }
}

private fun LazyListScope.places(list: List<Triple<Place, Int, Int>>, counts: Map<Place, Int>, onOpen: (Place) -> Unit, more: Boolean = false) =
    items(list, { it.first.key }) { (place, icon, name) ->
        val c = LocalColors.current
        val red = place == Place.Trash
        PlaceRow(icon, stringResource(name), counts[place] ?: 0, place == list.first().first, !more && place == list.last().first, tint = if (red) c.red else c.accent, back = if (red) c.redSoft else c.soft) { onOpen(place) }
    }

@Composable
fun PlaceRow(
    icon: Int, name: String, count: Int, first: Boolean, last: Boolean, inside: Modifier = Modifier, tint: Color = LocalColors.current.accent, back: Color = LocalColors.current.soft,
    onLong: (() -> Unit)? = null, before: (@Composable () -> Unit)? = null, locked: Boolean = false, onClick: () -> Unit,
) {
    val c = LocalColors.current
    val haptic = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth().clip(cardShape(first, last)).background(c.card).combinedClickable(onClick = onClick, onLongClick = onLong?.let { { haptic.performHapticFeedback(HapticFeedbackType.LongPress); it() } })) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp).then(inside), verticalAlignment = Alignment.CenterVertically) {
            before?.invoke()
            IconTile(icon, tint, back)
            Text(name, Modifier.weight(1f).padding(horizontal = 12.dp), c.text, fontSize = sizeOf(name, 17), maxLines = 1, overflow = TextOverflow.Ellipsis, style = fromSide())
            if (locked) Glyph(R.drawable.ic_lock, stringResource(R.string.folder_locked), c.muted, 18.dp) else Text("$count", color = c.muted, fontSize = 16.sp)
            Spacer(Modifier.width(8.dp))
            Glyph(onwards(), null, c.muted.copy(alpha = .7f), 18.dp)
        }
        if (!last) HorizontalDivider(Modifier.padding(start = 58.dp), color = c.line)
    }
}
