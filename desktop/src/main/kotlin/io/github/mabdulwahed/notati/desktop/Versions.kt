package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.text.*

/** A note to be read only: as it is in the trash, or as it was in `version`. */
@Composable
fun Reader(desk: Desk, note: Note, version: Version?, modifier: Modifier) {
    val c = LocalColors.current
    val title = version?.title ?: note.title
    val files = remember(version, note) { (note.attachments + version?.let(desk.store::keptIn).orEmpty()).associateBy { it.id } }
    val editing = remember(version, note, desk.hidden) {
        Editing(parseHtml(version?.body ?: note.body) { files[it]?.isPicture == true }.nameLinks { desk.names.ofLinked(desk.store, it, desk.hidden) }).apply { readOnly = true }
    }
    BoxWithConstraints(modifier.clip(RoundedCornerShape(14.dp)).background(c.card)) {
        val scroll = remember(editing) { ScrollState(0) }
        val viewport = constraints.maxHeight
        Column(Modifier.verticalScroll(scroll).padding(vertical = 18.dp)) {
            if (title.isNotBlank()) Words(title, Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 6.dp), size = 21, weight = FontWeight.Bold, lines = 5, own = true)
            val pictureOf = remember(files) { { id: String -> desk.pictures.of(id, files[id]?.let(desk.store::shownFile)) } }
            NoteBody(editing, remember { FocusRequester() }, scroll, viewport, false, BodyActions(pictureOf, {}, {}, {}, {}, { _, _ -> }, {}, {}, linksIn(desk, editing.doc)), Modifier.fillMaxWidth())
        }
        CompositionLocalProvider(LocalScrollbarStyle provides bars()) { VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).matchParentSize().wrapContentWidth(Alignment.End).padding(3.dp)) }
    }
}

/** What was written in a note before. One can be read whole, and brought back. */
fun Desk.askVersions(of: Note) {
    saveOpen()
    ask(Sheet(words.say("versions"), width = 900.dp) {
        val c = LocalColors.current
        val note = store.note(of.id) ?: return@Sheet
        val list by produceState<List<Version>?>(null) { value = store.versions(note.id).await().filter { it.title != note.title || it.body != note.body } }
        var chosen by remember { mutableStateOf<Version?>(null) }
        val all = list ?: return@Sheet
        if (all.isEmpty()) return@Sheet Words(t("versions_none"), Modifier.padding(bottom = 10.dp), c.muted, lines = 4)
        val now = chosen ?: all.first()
        Row(Modifier.weight(1f, fill = false).height(460.dp), Arrangement.spacedBy(14.dp)) {
            Rows(Modifier.width(270.dp).heightIn(max = 460.dp)) {
                for (v in all) {
                    val on = v === now
                    val at = words.date(v.at, false)
                    Column(Modifier.fillMaxWidth().hovered(RoundedCornerShape(9.dp), if (on) c.soft else Color.Transparent).mouse(at, on = on) { _, _ -> chosen = v }.padding(10.dp, 8.dp), Arrangement.spacedBy(2.dp)) {
                        Words(at, weight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                        val text = remember(v) { (if (NOTE_LINK in v.body) parseHtml(v.body).nameLinks { names.ofLinked(store, it, hidden) }.text else v.text).replace(ATOM, ' ').replace('\n', ' ').trim().take(200).ifEmpty { v.title } }
                        Words(text, color = c.muted, size = 14, lines = 2, own = true)
                    }
                }
            }
            Reader(this@askVersions, note, now, Modifier.weight(1f).fillMaxHeight().border(1.dp, c.line, RoundedCornerShape(14.dp)))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Words(t("versions_what"), Modifier.weight(1f), c.muted, 13, lines = 4)
            Button(t("version_restore"), icon = "history") { closeSheet(); saveOpen(); store.restore(now); say(words.say("version_restored"), "history") }
        }
    })
}
