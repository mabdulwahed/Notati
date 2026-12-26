package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.mabdulwahed.notati.data.*

/** The folders and labels, and the button for a new note over them. */
@Composable
fun Sidebar(desk: Desk, width: Dp) {
    val c = LocalColors.current
    val store = desk.store
    Column(Modifier.width(width).fillMaxHeight().background(c.side).padding(12.dp, 12.dp, 12.dp, 10.dp)) {
        Button(t("new_note"), Modifier.fillMaxWidth(), "square_pen") { desk.newNote() }
        Spacer(Modifier.height(10.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            PlaceRow(desk, Place.All, "notebook_text"); PlaceRow(desk, Place.Quick, "zap"); PlaceRow(desk, Place.Todo, "list_checks")
            GroupTitle(t("my_folders"), modifier = Modifier.padding(start = 10.dp, top = 10.dp)) { Tool("folder_plus", t("new_folder"), tint = c.accent) { desk.askNewFolder(null) } }
            PlaceRow(desk, Place.Inbox, desk.inboxIcon) { desk.menu = Menu(it, desk.inboxChoices()) }
            val counts = desk.counts
            for ((folder, depth, hasChildren) in remember(store.folders, desk.prefs.folded) { flatten(store.folders, desk.prefs.folded.toSet()) }) {
                PlaceRow(desk, Place.InFolder(folder.id), folderIcon(folder.icon), folder.name, counts[folder.id] ?: 0, depth, fold = if (hasChildren) folder.id in desk.prefs.folded else null, onFold = { desk.prefs.folded = desk.prefs.folded.toggled(folder.id) }, locked = folder.id in desk.hidden) {
                    desk.whenOpen(folder.id in desk.hidden) { desk.menu = Menu(it, desk.folderChoices(folder, c.red)) }
                }
            }
            GroupTitle(t("labels"), modifier = Modifier.padding(start = 10.dp, top = 10.dp)) { Tool("plus", t("new_label"), tint = c.accent) { desk.askNewLabel() } }
            for (label in store.labels.sortedWith(compareBy(byName) { it.name })) PlaceRow(desk, Place.WithLabel(label.id), "tag", label.name, tint = c.labelText(label.color)) { desk.menu = Menu(it, desk.labelChoices(label, c.red)) }
        }
        Divider(Modifier.padding(vertical = 6.dp))
        desk.updates.told?.let { new -> SideRow("download", t("version_new", new.version), false) { desk.askUpdate(new) } }
        PlaceRow(desk, Place.Archive, "archive"); PlaceRow(desk, Place.Trash, "trash_2")
        SideRow("settings", t("settings"), desk.section != null, end = { desk.sync?.let { Box(Modifier.offset(x = 9.dp)) { CloudButton(desk, it) } } }) { desk.section = desk.section ?: Part.ACCOUNT; desk.menu = null; desk.keysTo(Zone.LIST) }
    }
}

@Composable
private fun PlaceRow(desk: Desk, place: Place, icon: String, name: String = desk.nameOf(place), count: Int = desk.count(place), depth: Int = 0, tint: Color = LocalColors.current.accent, fold: Boolean? = null, onFold: () -> Unit = {}, locked: Boolean = false, onMenu: ((IntOffset) -> Unit)? = null) =
    SideRow(icon, name, desk.section == null && desk.search == null && desk.place == place, count.takeIf { !locked }, depth, tint, fold, onFold, onMenu, end = { if (locked) Glyph("lock", LocalColors.current.muted, 16.dp) }, onClick = { desk.go(place) })

@Composable
private fun SideRow(icon: String, name: String, on: Boolean, count: Int? = null, depth: Int = 0, tint: Color = LocalColors.current.accent, fold: Boolean? = null, onFold: () -> Unit = {}, onMenu: ((IntOffset) -> Unit)? = null, end: @Composable () -> Unit = {}, onClick: () -> Unit) {
    val c = LocalColors.current
    Row(
        Modifier.fillMaxWidth().hovered(RoundedCornerShape(10.dp), if (on) c.soft else Color.Transparent).mouse(name, onMenu, on) { _, _ -> onClick() }.heightIn(min = 38.dp).padding(start = (10 + 22 * minOf(depth, 5)).dp, end = 10.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Glyph(icon, tint)
        Row(Modifier.weight(1f), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Words(name, Modifier.weight(1f, fill = false), weight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            if (fold != null) Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).press(t(if (fold) "unfold" else "fold") + " " + name, onClick = onFold), Alignment.Center) {
                Glyph(if (!fold) "chevron_down" else if (LocalTongue.current.rtl) "chevron_left" else "chevron_right", c.muted, 16.dp)
            }
        }
        if (count != null) Words("$count", color = c.muted, size = 14)
        end()
    }
}
