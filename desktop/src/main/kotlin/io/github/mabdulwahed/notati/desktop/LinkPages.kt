package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.text.*
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.net.URI

/** What this app says it is to the sites whose links are in the notes. Some answer an unknown one with an empty page. */
const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"

// ---- Pages on the web ----

/** What a post is called when its words are not known: "A post by @name on X". Null for other links. */
private fun Tongue.nameOfPost(link: Link, page: Preview?): String? = link.post?.let { post -> (page?.by ?: post.user?.let { "\u200e@$it\u200e" })?.let { say("post_by", it) } ?: say("a_post") }
/** What a card says of a page, or nothing while it is not known. */
fun Tongue.nameOfPage(link: Link, page: Preview?) = page?.title.orEmpty().ifEmpty { nameOfPost(link, page).orEmpty() }
/** Under it: the site, or who wrote a post. */
private fun siteOfPage(link: Link, page: Preview?) = page?.by?.takeIf { page.title.isNotEmpty() }?.let { "$it · X" } ?: link.host
/** The title for the note of a link. A site that says nothing leaves its own name and the day. */
fun Tongue.titleOf(link: Link, page: Preview?): String = page?.title?.takeIf { it.isNotEmpty() }?.let(::shortTitle) ?: nameOfPost(link, page) ?: "${link.host} · ${day()}"

private fun Desk.pictureOf(link: Link, page: Preview?): ImageBitmap? = page?.picture?.let { thumbs.of("link ${it.name}", it) }

/** A page in the list of notes: its picture, title and site. `titled` is off where the title is shown already, and `more` counts the links after it. */
@Composable
fun LinkCard(desk: Desk, link: Link, preview: Preview?, titled: Boolean, more: Int, narrow: Boolean) {
    val c = LocalColors.current
    val picture by produceState<ImageBitmap?>(null, preview?.picture) { value = withContext(desk.io) { desk.pictureOf(link, preview) } }
    val title = if (titled) desk.words.nameOfPage(link, preview) else ""
    val image: @Composable (Modifier) -> Unit = { m -> Box(m.background(c.code), Alignment.Center) { picture?.let { Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) } ?: Glyph("globe", c.muted) } }
    val text: @Composable (Modifier) -> Unit = { m -> Column(m.padding(10.dp, 7.dp), Arrangement.spacedBy(1.dp, Alignment.CenterVertically)) {
        if (title.isNotEmpty()) Words(title, size = 14, weight = FontWeight.Medium, lines = 2, own = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Words(siteOfPage(link, preview), Modifier.weight(1f, fill = false), c.muted, 13); if (more > 0) Words("\u2066+$more\u2069", color = c.muted, size = 13) }
    } }
    val frame = Modifier.padding(top = 4.dp).fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(c.code)
    if (narrow) Column(frame) { if (preview?.picture != null) image(Modifier.fillMaxWidth().height(84.dp)); text(Modifier) }
    else Row(frame.height(IntrinsicSize.Min).heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) { image(Modifier.width(62.dp).fillMaxHeight()); text(Modifier.weight(1f)) }
}

// ---- Other notes ----

/** Where a note is: "ملاحظة · العمل". */
private fun Desk.folderName(note: Note) = store.folders.find { it.id == note.folderId }?.name ?: inboxName

/** What the cards of a note's links show, and which of them lead nowhere. */
@Composable
fun linksIn(desk: Desk, doc: Doc): Links {
    val cards = remember(doc) { doc.lines.indices.mapNotNull(doc::cardOf) }
    val pages = remember(cards) { cards.filter { it.noteId == null }.mapNotNull { m -> linkOf(m.href.orEmpty())?.let { m to it } } }
    LaunchedEffect(pages) { desk.previews.want(pages.map { it.second }) }
    val words = desk.words
    val shown = HashMap<Mark, Carded>()
    for ((mark, link) in pages) { val page = desk.previews[link]; shown[mark] = Carded(words.nameOfPage(link, page), siteOfPage(link, page), desk.pictureOf(link, page), "globe") }
    val gone = doc.noteLinks.filterTo(HashSet()) { desk.current(it.noteId!!) == null }
    for (mark in cards) {
        val note = mark.noteId?.let(desk::current) ?: continue
        val name = doc.text.substring(mark.start, mark.end)
        shown[mark] = if (note.folderId in desk.hidden) Carded(name, words.say("locked_note_open"), null, "lock", note = true) else if (note.trashed) Carded(name, words.say("in_trash"), null, "trash_2", note = true, faint = true)
        else Carded(name, words.say("note_in", desk.folderName(note)), null, "notebook_text", note = true)
    }
    return Links(shown, gone)
}

/** Follows a link, to a page in the browser or to another note. */
fun Desk.goTo(href: String) {
    val id = noteIdOf(href) ?: return Unit.also { runCatching { Desktop.getDesktop().browse(URI(href)) } }
    val note = store.note(id) ?: return
    fun go() { if (alone) pop(id) else { if (id !in listed.map { it.id }) { search = null; go(if (note.archived) Place.Archive else Place.All) }; show(id) } }
    if (note.folderId in hidden) return whenOpen(true) { goTo(href) }
    if (!note.trashed) return go()
    val reader = { ask(Sheet(names.of(note), width = 720.dp) { Reader(this@goTo, note, null, Modifier.weight(1f, fill = false)) }) }
    ask(Sheet(names.of(note)) {
        Words(t("linked_in_trash"), color = LocalColors.current.muted, lines = 4)
        Rows { PickRow("rotate_ccw", t("restore"), false) { closeSheet(); restore(listOf(note)); goTo(href) }; PickRow("notebook_text", t("open_to_read"), false) { reader() } }
    })
}

/** What can be done to a link, on its card or in the text. */
fun Desk.linkChoices(open: Open, link: Mark, onEdit: () -> Unit): List<Choice?> {
    val (editing, doc) = open.editing to open.editing.doc
    val href = link.href!!
    val line = doc.lineAt(link.start)
    val card = doc.cardOf(line) == link
    val writes = !editing.readOnly
    fun change(how: (Doc, Int, Int) -> Edited) { if (link.end <= editing.doc.text.length) editing.edit(how) }
    val asText = if (writes && doc.loneLink(line) == link) Choice(if (card) "type" else "image", words.say(if (card) "link_as_text" else "link_as_card")) { change { d, a, b -> Edited(d.showLinkAsText(line, card), a, b) } } else null
    return if (link.noteId != null) listOfNotNull(
        Choice("notebook_text", words.say("note_open"), if (card) "" else words.say("ctrl_click")) { goTo(href) },
        if (writes) Choice("repeat", words.say("link_other")) { askNote(open.id) { open.editing.linkTo(it.id, names.of(it), link) } } else null,
        asText, if (writes) Choice("unlink", words.say("note_unlink")) { change { d, a, b -> d.withoutLink(link, a, b) } } else null,
    ) else listOfNotNull(
        Choice("globe", words.say("link_open"), if (card) "" else words.say("ctrl_click")) { goTo(href) },
        Choice("copy", words.say("link_copy")) { clip.put(href, "<a href=\"${escapeHtml(href).replace("\"", "&quot;")}\">${escapeHtml(href)}</a>") },
        if (writes) Choice("link", words.say("link_edit"), "Ctrl+K") { editing.select(link.start, link.end); keysTo(Zone.TEXT); onEdit() } else null,
        asText, if (writes) Choice("trash_2", words.say(if (link in doc.bareLinks) "link_delete" else "link_remove")) { change { d, a, b -> d.withoutLink(link, a, b) } } else null,
    )
}

/** The notes to link to, but not `except`: those edited last, or those with the words that are typed, first in their names. */
fun Desk.askNote(except: String, onChoose: (Note) -> Unit) {
    saveOpen()
    ask(Sheet(words.say("link_note"), writes = true, width = 480.dp) {
        val c = LocalColors.current
        val focus = remember { FocusRequester() }
        var query by remember { mutableStateOf("") }
        val asked = remember(query) { searchWords(query) }
        val all = remember(visible) { visible.filter { !it.trashed && it.id != except && !it.isEmpty }.sortedByDescending { it.updatedAt }.map { it to normalize(names.of(it)) } }
        val list = remember(all, asked) { linkable(all, asked, ::named) }
        fun choose(note: Note) { closeSheet(); keysTo(Zone.TEXT); onChoose(note) }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Field(query, { query = it }, t("search"), Modifier.fillMaxWidth(), focus, onKey = { if (it == Key.Enter || it == Key.NumPadEnter) { list.firstOrNull()?.let(::choose); true } else false }, start = { Glyph("search", c.muted, 18.dp) })
        if (asked.isEmpty()) Words(t("last_notes"), color = c.muted, size = 14)
        if (list.isEmpty()) Words(t("link_note_none"), color = c.muted)
        else Rows { for (note in list) PickRow("notebook_text", names.of(note), false, hint = "${words.date(note.updatedAt, true)} · ${folderName(note)}") { choose(note) } }
    })
}

/** The notes that link to this one, under it. */
@Composable
fun Mentions(desk: Desk, list: List<Mention>, modifier: Modifier) {
    if (list.isEmpty()) return
    val c = LocalColors.current
    Column(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 40.dp), Arrangement.spacedBy(8.dp)) {
        GroupTitle(t("mentioned_in"), "corner_up_right")
        Column(Modifier.clip(RoundedCornerShape(14.dp)).border(1.dp, c.line, RoundedCornerShape(14.dp)).padding(6.dp)) {
            for ((i, one) in list.withIndex()) key(one.note.id) {
                if (i > 0) Divider(Modifier.padding(start = 42.dp))
                val name = desk.names.of(one.note)
                Row(Modifier.fillMaxWidth().hovered(RoundedCornerShape(9.dp)).mouse(name) { _, _ -> desk.goTo(noteHref(one.note.id)) }.heightIn(min = 52.dp).padding(10.dp, 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Glyph("notebook_text", c.accent)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                        Words(name, weight = FontWeight.Medium, own = true)
                        val around = one.around
                        Words(around?.first ?: desk.folderName(one.note), color = c.muted, size = 14, own = true, marks = listOfNotNull(around?.second))
                    }
                }
            }
        }
    }
}
