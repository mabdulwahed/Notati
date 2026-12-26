package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.text.NOTE_LINK
import io.github.mabdulwahed.notati.text.isRtl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The notes of a place or of a search, in a column or as a grid, which has the whole page until a note is opened beside it. */
@Composable
fun NoteList(desk: Desk, modifier: Modifier, grid: Boolean) {
    val c = LocalColors.current
    val side = if (grid) 24.dp else 16.dp
    Column(modifier.fillMaxHeight().background(c.page).onKeyEvent(desk::onListKey).focusRequester(desk.listKeys).onFocusChanged { if (it.isFocused) desk.zone = Zone.LIST }.focusTarget()) {
        val search = desk.search
        when {
            desk.chosen.size > 1 -> ChosenBar(desk, Modifier.padding(horizontal = side - 6.dp))
            search == null -> Header(desk, grid, side)
        }
        if (search != null) SearchBar(desk, search, Modifier.padding(start = side, end = side, top = 12.dp))
        val notes = desk.listed
        val pinned = if (desk.gathered || search != null) emptyList() else notes.filter { it.pinned }
        val others = if (pinned.isEmpty()) notes else notes.drop(pinned.size)
        val inside = remember(desk.store.folders, desk.place, search == null) { (desk.place as? Place.InFolder)?.takeIf { search == null }?.let { childrenOf(desk.store.folders)[it.id] }.orEmpty() }
        val words = remember(search?.query) { searchWords(search?.query.orEmpty()) }
        val top: @Composable () -> Unit = {
            Column {
                if (desk.place == Place.Trash && search == null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Words(t("trash_hint"), Modifier.weight(1f).padding(vertical = 6.dp), c.muted, 13, lines = 3)
                    if (notes.isNotEmpty()) Words(t("trash_clear"), Modifier.hovered(RoundedCornerShape(9.dp)).press(t("trash_clear")) { desk.askForever(notes) }.padding(12.dp, 8.dp), c.red)
                }
                if (inside.isNotEmpty()) FlowRow(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    for (f in inside) Row(
                        Modifier.hovered(RoundedCornerShape(12.dp)).border(1.dp, c.accent.copy(alpha = .45f), RoundedCornerShape(12.dp)).mouse(f.name, { desk.whenOpen(f.id in desk.hidden) { desk.menu = Menu(it, desk.folderChoices(f, c.red)) } }) { _, _ -> desk.go(Place.InFolder(f.id)) }.heightIn(min = 36.dp).padding(horizontal = 12.dp),
                        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                    ) { Glyph(folderIcon(f.icon), c.accent, 18.dp); Words(f.name, Modifier.weight(1f, fill = false)); if (f.id in desk.hidden) Glyph("lock", c.muted, 14.dp) else Words("${desk.counts[f.id] ?: 0}", color = c.muted, size = 14) }
                }
                if (search != null) when { search.isEmpty -> EmptyText(t("search_hint")); notes.isEmpty() -> EmptyText(t("search_none")); else -> GroupTitle(t("search_results") + ": " + notes.size) }
                else if (notes.isEmpty()) EmptyText(t(emptyOf(desk.place)))
            }
        }
        val card: @Composable (Note) -> Unit = { NoteCard(desk, it, grid, words) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val room = PaddingValues(side, 4.dp, side, 24.dp)
            if (grid) BoxWithConstraints {
                val state = rememberLazyStaggeredGridState()
                val shown = desk.shown
                val last = remember { arrayOfNulls<String>(1) }
                if (shown != null) last[0] = shown
                val columns = maxOf(1, ((maxWidth - side * 2 + 14.dp) / 244.dp).toInt())
                LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(columns), Modifier.fillMaxSize(), state, room, verticalItemSpacing = 14.dp, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    item(key = "top", span = StaggeredGridItemSpan.FullLine) { top() }
                    if (pinned.isNotEmpty()) item(key = "pinned", span = StaggeredGridItemSpan.FullLine) { GroupTitle(t("pinned"), "pin") }
                    items(pinned, { it.id }) { card(it) }
                    if (pinned.isNotEmpty() && others.isNotEmpty()) item(key = "others", span = StaggeredGridItemSpan.FullLine) { GroupTitle(t("notes")) }
                    items(others, { it.id }) { card(it) }
                }
                // Its cards take other places as a note opens beside it or closes, and the one that was pressed stays in view.
                LaunchedEffect(shown, columns) {
                    withFrameNanos { }
                    val view = state.layoutInfo.visibleItemsInfo
                    if (last[0] == null || view.any { it.key == last[0] && it.offset.y >= 0 && it.offset.y + minOf(it.size.height, 160) <= state.layoutInfo.viewportEndOffset }) return@LaunchedEffect
                    val at = rowOf(notes, last[0]!!, pinned.size)
                    if (at >= 0) state.scrollToItem(at, -80)
                }
            } else {
                val state = rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize(), state, room, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item(key = "top") { top() }
                    if (pinned.isNotEmpty()) item(key = "pinned") { GroupTitle(t("pinned"), "pin") }
                    items(pinned, { it.id }) { card(it) }
                    if (pinned.isNotEmpty() && others.isNotEmpty()) item(key = "others") { GroupTitle(t("notes")) }
                    items(others, { it.id }) { card(it) }
                }
                // The open note comes into view when the arrows go to it.
                val open = desk.shown
                LaunchedEffect(open) {
                    val shown = state.layoutInfo.visibleItemsInfo
                    if (open == null || shown.isEmpty() || shown.any { it.key == open && it.offset >= 0 && it.offset + it.size <= state.layoutInfo.viewportEndOffset }) return@LaunchedEffect
                    val at = rowOf(notes, open, pinned.size)
                    if (at >= 0) state.animateScrollToItem(at, -80)
                }
                CompositionLocalProvider(LocalScrollbarStyle provides bars()) { VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(2.dp)) }
            }
        }
    }
}

/** Which item of the list a note is, after what is over the notes and the titles of the two groups. */
private fun rowOf(notes: List<Note>, id: String, pinned: Int) = notes.indexOfFirst { it.id == id }.let { if (it < 0) it else 1 + it + if (pinned == 0) 0 else if (it < pinned) 1 else 2 }

private fun emptyOf(place: Place) = when (place) {
    Place.All -> "empty_all"; Place.Inbox -> "empty_inbox"; Place.Quick -> "empty_quick"; Place.Todo -> "empty_todo"
    Place.Archive -> "empty_archive"; Place.Trash -> "empty_trash"; is Place.InFolder -> "empty_folder"; is Place.WithLabel -> "empty_label"
}

@Composable
private fun Header(desk: Desk, grid: Boolean, side: Dp) {
    val c = LocalColors.current
    val place = desk.place
    Column(Modifier.padding(start = side, end = side - 6.dp, top = 12.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
        val path = remember(desk.store.folders, place) { if (place is Place.InFolder) ancestors(place.id, desk.store.folders) else emptyList() }
        if (path.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            for (f in path) {
                Words(f.name, Modifier.weight(1f, fill = false).hovered(RoundedCornerShape(7.dp)).press(f.name) { desk.go(Place.InFolder(f.id)) }.padding(4.dp, 2.dp), c.muted, 13)
                Glyph(if (LocalTongue.current.rtl) "chevron_left" else "chevron_right", c.muted, 13.dp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Words(desk.nameOf(place), Modifier.weight(1f), size = 23, weight = FontWeight.Bold)
            if (grid && desk.open == null) { SearchButton(Modifier.width(300.dp)) { desk.startSearch() }; Spacer(Modifier.width(8.dp)) }
            if (place is Place.InFolder) Tool("folder_plus", t("new_subfolder"), tint = c.accent) { desk.askNewFolder(place.id) }
            Tool(if (grid) "list" else "layout_grid", t(if (grid) "list_view" else "grid_view"), tint = c.accent) { desk.prefs.grids = desk.prefs.grids.toggled(place.key); desk.go(place) }
            Under { at -> Tool("arrow_up_down", t("sort"), tint = c.accent) { desk.menuUnder(at(), desk.sortChoices()) } }
        }
        if (!grid || desk.open != null) SearchButton(Modifier.fillMaxWidth().padding(end = 6.dp)) { desk.startSearch() }
    }
}

/** Tells a button where a menu goes that opens under it. */
@Composable
fun Under(content: @Composable (at: () -> IntOffset) -> Unit) {
    var at by remember { mutableStateOf(IntOffset.Zero) }
    Box(Modifier.onGloballyPositioned { val p = it.positionInRoot(); at = IntOffset((p.x + it.size.width / 2).toInt(), (p.y + it.size.height).toInt()) }) { content { at } }
}

/** It looks like the field that it opens. */
@Composable
private fun SearchButton(modifier: Modifier, onClick: () -> Unit) {
    val c = LocalColors.current
    val now by rememberUpdatedState(onClick)
    Row(modifier.hovered(RoundedCornerShape(12.dp), c.field).press(t("search"), onClick = remember { { now() } }).heightIn(min = 40.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Glyph("search", c.muted, 18.dp)
        Words(t("search"), color = c.muted)
    }
}

@Composable
private fun SearchBar(desk: Desk, search: Search, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(10.dp)) {
    val c = LocalColors.current
    fun change(to: Search) { desk.search = to }
    Field(search.query, { change(search.copy(query = it)) }, t("search"), Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) desk.zone = Zone.SEARCH }, desk.searchKeys, onKey = {
        when (it) {
            Key.Escape -> { desk.endSearch(); true }
            Key.DirectionDown, Key.Enter, Key.NumPadEnter -> { desk.found.firstOrNull()?.let { first -> if (desk.found.none { n -> n.id == desk.shown }) desk.show(first.id); desk.keysTo(Zone.LIST) }; true }
            else -> false
        }
    }, start = { Glyph("search", c.muted, 18.dp) }) { Box(Modifier.size(24.dp).hovered(CircleShape).press(t("search_clear")) { desk.endSearch() }, Alignment.Center) { Glyph("x", c.muted, 16.dp) } }
    Row(Modifier.fillMaxWidth().widthIn(max = 420.dp), Arrangement.spacedBy(8.dp)) {
        val folder = if (search.folder == "") desk.inboxName else desk.store.folders.find { it.id == search.folder }?.name
        Filter("folder", folder, t("folder")) { desk.askFilter("folder", {
            FolderRows(desk, search.folder?.let { setOf(it.ifEmpty { null }) }.orEmpty(), { PickRow("notebook_text", t("any"), search.folder == null) { change(search.copy(folder = null)); desk.closeSheet() } }) { change(search.copy(folder = it ?: "")); desk.closeSheet() }
        }) }
        Filter("tag", desk.store.labels.find { it.id == search.label }?.name, t("label")) { desk.askFilter("label", {
            Rows {
                PickRow(null, t("any"), search.label == null) { change(search.copy(label = null)); desk.closeSheet() }
                for (l in desk.store.labels.sortedWith(compareBy(byName) { it.name })) PickRow("tag", l.name, l.id == search.label, tint = c.labelText(l.color)) { change(search.copy(label = l.id)); desk.closeSheet() }
            }
        }) }
        Filter("image", if (search.pictures) t("images") else null, t("images")) { change(search.copy(pictures = !search.pictures)) }
    }
}
private fun Desk.askFilter(title: String, content: @Composable ColumnScope.() -> Unit) = ask(Sheet(words.say(title), content = content))

@Composable
private fun RowScope.Filter(icon: String, chosen: String?, name: String, onClick: () -> Unit) {
    val c = LocalColors.current
    val now by rememberUpdatedState(onClick)
    Row(
        Modifier.weight(1f).hovered(RoundedCornerShape(10.dp), if (chosen != null) c.soft else c.card).press("$name…", onClick = remember { { now() } }).heightIn(min = 36.dp).padding(horizontal = 8.dp),
        Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) { Glyph(icon, c.accent, 16.dp); Words(chosen ?: name, Modifier.weight(1f, fill = false), if (chosen != null) c.accent else c.text, 14) }
}

/** What is done to all the chosen notes. */
@Composable
private fun ChosenBar(desk: Desk, modifier: Modifier) = Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
    val c = LocalColors.current
    val notes = desk.many
    Tool("x", t("selection_cancel")) { desk.choose(emptySet()) }
    Words(t("chosen", notes.size), Modifier.weight(1f).padding(horizontal = 6.dp), weight = FontWeight.SemiBold)
    if (notes.isNotEmpty()) Under { at -> Tool("circle_ellipsis", t("note_menu"), tint = c.accent) { desk.menuUnder(at(), desk.noteChoices(notes, c.red)) } }
    if (notes.isNotEmpty() && notes.none { it.trashed }) Tool("trash_2", t("delete"), tint = c.red) { desk.trash(notes) }
}

private const val TASKS_SHOWN = 3
private val reading = Dispatchers.IO.limitedParallelism(2)

/** What a list shows of a note. `words` are those searched for. */
@Composable
private fun NoteCard(desk: Desk, note: Note, small: Boolean, words: List<String>) {
    val c = LocalColors.current
    val store = desk.store
    val said = remember(note, if (NOTE_LINK in note.body) store.notes else null, desk.hidden) { desk.named(note) }
    val contents = remember(said, words) { contentsOf(said, words) }
    val links = remember(note.title, note.body) { linksOf(note) }
    val page = links.firstOrNull()
    LaunchedEffect(page) { desk.previews.want(listOfNotNull(page)) }
    val preview = page?.let { desk.previews[it] }
    // A note with nothing but a link is named after its page.
    val name = contents.title.ifEmpty { page?.let { desk.words.nameOfPage(it, preview).ifEmpty { it.host } } ?: note.attachments.firstOrNull()?.name ?: t("untitled") }
    val on = if (desk.chosen.isEmpty()) note.id == desk.shown else note.id in desk.chosen
    val pictures = note.attachments.filter { it.isPicture }
    val filesName = t("files")
    val shape = RoundedCornerShape(16.dp)
    fun marks(text: String) = findRanges(text, words)
    val text: @Composable (Modifier) -> Unit = { m ->
        Column(m.padding(15.dp, 12.dp), Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Words(name, Modifier.weight(1f), size = 16, weight = FontWeight.SemiBold, lines = if (small) 2 else 1, own = true, marks = marks(name))
                val files = note.attachments.size - pictures.size
                if (files > 0) Row(Modifier.padding(start = 8.dp).semantics { contentDescription = "$filesName: $files" }, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) { Words("$files", color = c.muted, size = 13); Glyph("paperclip", c.muted, 14.dp) }
                if (note.pinned) Glyph("pin_filled", c.accent, 14.dp)
            }
            val date = LocalTongue.current.date(note.updatedAt, true)
            val done = if (contents.tasks.isEmpty()) "" else t("tasks_done", contents.tasks.count { it.done }, contents.tasks.size)
            // A text far into a long note is not laid out for one line.
            val about = contents.text.take(300).ifEmpty { done }
            if (small) { if (about.isNotEmpty()) Words(about, Modifier.fillMaxWidth(), c.muted, 14, lines = 5, own = true, marks = marks(about)) }
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Words(date, color = c.muted, size = 14)
                Words(about, Modifier.weight(1f, fill = false), c.muted, 14, own = true, marks = marks(about))
            }
            for (task in contents.tasks.take(TASKS_SHOWN)) Row(verticalAlignment = Alignment.CenterVertically) {
                val press = if (note.trashed) Modifier else Modifier.press(task.text) { desk.tick(note, task) }
                Box(press.size(26.dp), Alignment.CenterStart) {
                    Box(Modifier.size(17.dp).then(if (task.done) Modifier.background(c.fill, CircleShape) else Modifier.border(1.5.dp, c.muted, CircleShape)), Alignment.Center) { if (task.done) Glyph("check", c.onFill, 11.dp) }
                }
                Words(task.text, Modifier.weight(1f, fill = false), if (task.done) c.muted else c.text, 14, own = true, marks = marks(task.text), through = task.done)
            }
            if (contents.tasks.size > TASKS_SHOWN) Words(t("more_tasks", contents.tasks.size - TASKS_SHOWN), color = c.muted, size = 13)
            if (page != null) LinkCard(desk, page, preview, titled = contents.title.isNotEmpty(), more = links.size - 1, narrow = small)
            val labels = store.labels.filter { it.id in note.labels }
            val folder = if (desk.search != null) store.folders.find { it.id == note.folderId } else null
            val archived = desk.search != null && note.archived
            if (labels.isNotEmpty() || folder != null || archived) FlowRow(Modifier.padding(top = 3.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
                if (folder != null) Chip(folderIcon(folder.icon), folder.name, c.accent, c.soft)
                if (archived) Chip("archive", t("archive"), c.muted, c.field)
                for (l in labels) Chip("tag", l.name, c.labelText(l.color), labelColor(l.color).copy(alpha = .16f))
            }
            if (small) Words(date, Modifier.fillMaxWidth(), c.muted, 13, align = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left)
        }
    }
    val menu = { at: IntOffset ->
        val these = if (note.id in desk.chosen) desk.many else listOf(note).also { if (!small || desk.open != null) desk.show(note.id) else desk.choose(setOf(note.id)) }
        desk.keysTo(Zone.LIST)
        desk.menu = Menu(at, desk.noteChoices(these, c.red))
    }
    val frame = Modifier.fillMaxWidth().clip(shape).background(c.note(note.color)).then(if (on) Modifier.border(2.dp, c.fill, shape) else Modifier).mouse(name, menu, on) { ctrl, shift -> desk.click(note.id, ctrl, shift) }
    // A card starts from the side of its title's language, as in the design.
    val rtl = name.firstNotNullOfOrNull(::isRtl) ?: LocalLetters.current.rtl
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) { when {
        pictures.isEmpty() -> text(frame)
        small -> Column(frame) { Thumb(desk, pictures, Modifier.fillMaxWidth().height(128.dp)); text(Modifier) }
        else -> Row(frame) { text(Modifier.weight(1f)); Thumb(desk, pictures, Modifier.padding(top = 12.dp, end = 12.dp, bottom = 12.dp).size(66.dp).clip(RoundedCornerShape(10.dp))) }
    } }
}

/** The first picture of a note, and how many more it has. */
@Composable
private fun Thumb(desk: Desk, pictures: List<Attachment>, modifier: Modifier) {
    val c = LocalColors.current
    val first = pictures.first()
    val picture by produceState<ImageBitmap?>(desk.thumbs.ready(first.id), first.id, desk.store.fetched) { if (value == null) value = withContext(reading) { desk.thumbs.of(first.id, desk.store.shownFile(first)) } }
    Box(modifier.background(c.field), Alignment.Center) {
        val shown = picture
        if (shown != null) Image(shown, t("picture_in_note"), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Glyph("image", c.muted)
        if (pictures.size > 1) Box(Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color.Black.copy(alpha = .6f), RoundedCornerShape(7.dp)).padding(6.dp, 1.dp)) { Words("+${pictures.size - 1}", color = Color.White, size = 12, weight = FontWeight.Medium) }
    }
}
