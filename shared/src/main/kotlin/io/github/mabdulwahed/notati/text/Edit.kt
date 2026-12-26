package io.github.mabdulwahed.notati.text

/** A text after an edit, with the selection it leaves. */
data class Edited(val doc: Doc, val start: Int, val end: Int = start)

private fun Line.plain() = copy(kind = Kind.PARAGRAPH, level = 0, align = null, language = null, attachment = null, joined = false, hidden = emptyList(), linkAsText = false, table = null)

/** Path without the boxes from `at` on, and what the line keeps when it leaves its innermost list. */
private fun List<Box>.outOfItem(): List<Box> {
    val at = indexOfLast { it is Item }
    return if (at < 1) this else take(at - 1) + drop(at + 1)
}

/** The line that follows when Enter is pressed in this one. `next` is the line after it. */
private fun Line.following(next: Line?): Line = when (kind) {
    Kind.CODE -> copy(joined = true, hidden = emptyList())
    Kind.SUMMARY -> {
        val section = path.last()
        val body = next?.path?.takeIf { it.getOrNull(path.lastIndex)?.id == section.id }?.getOrNull(path.size) ?: SectionBody(newId())
        Line(path = path + body)
    }
    else -> {
        val item = path.lastOrNull()
        Line(path = if (item is Item) path.dropLast(1) + Item(newId(), item.checked?.let { false }) else path, align = align)
    }
}

/**
 * Puts `insert` in place of the letters from `start` to `end`. The styles of the new letters are `styles`, or those of the letter before.
 * A picture, a table or a rule always keeps a line of its own.
 */
fun Doc.replace(start: Int, end: Int, insert: String, styles: Set<Style>? = null): Edited {
    val a = lineAt(start)
    val b = lineAt(end)
    val before = text.substring(startOf(a), start)
    val after = text.substring(end, endOf(b))
    var added = insert.replace("\r\n", "\n").replace(ATOM.toString(), "")
    var ownRest = false // the rest of the line stays a paragraph of its own instead of continuing the first
    if (before.endsWith(ATOM) && !added.startsWith('\n') && (added + after).isNotEmpty()) {
        ownRest = added.isEmpty() && b > a
        added = "\n" + added
    }
    if (after.startsWith(ATOM) && (before + added).substringAfterLast('\n').isNotEmpty()) added += "\n"

    val count = added.count { it == '\n' } + 1
    val first = if ((before + added + after).isEmpty()) lines[a].copy(linkAsText = false) else lines[a]
    val next = lines.getOrNull(b + 1)
    val made = mutableListOf<Line>()
    if (count == 1) {
        made += when {
            after.startsWith(ATOM) -> lines[b]
            first.isAtom && !before.endsWith(ATOM) -> if (b > a) lines[b] else first.plain()
            else -> first
        }
    } else {
        // Enter at the start of a line puts an empty one above it.
        val above = before.isEmpty() && added.startsWith('\n') && after.isNotEmpty() && a == b && first.kind != Kind.SUMMARY && first.kind != Kind.CODE
        val base = if (first.isAtom) first.plain() else first
        var at = if (above) base.following(null).copy(hidden = first.hidden) else if (before.endsWith(ATOM)) first else base
        made += at
        repeat(count - 1) { at = (if (at.isAtom) at.plain() else at).following(next); made += at }
        if (after.startsWith(ATOM)) made[made.lastIndex] = lines[b]
        else if (ownRest) made[made.lastIndex] = lines[b]
        else if (above) made[made.lastIndex] = first.copy(hidden = emptyList())
    }

    val shift = added.length - (end - start)
    val changed = marks.map { m ->
        when {
            // The letters that take the place of others look like the first of them.
            end > start && m.start <= start && m.end > start -> m.copy(end = if (m.end >= end) m.end + shift else start + added.length)
            m.start >= start -> m.copy(start = maxOf(m.start, end) + shift, end = maxOf(m.end, end) + shift)
            m.end > start -> m.copy(end = m.end + shift)
            // Letters typed right after a style go on with it, but not after a link.
            m.end == start && m.style != Style.LINK && m.start >= startOf(a) && '\n' !in added -> m.copy(end = m.end + shift)
            else -> m
        }
    }
    val text = text.replaceRange(start, end, added)
    var out = Doc(text, lines.subList(0, a) + made + lines.subList(b + 1, lines.size), joinMarks(changed), tail)
    if (styles != null && added.isNotEmpty()) {
        for (s in Style.entries) if (s != Style.LINK) out = out.setStyle(s, start, start + added.length, s in styles)
    }
    val cursor = start + added.length - if (after.startsWith(ATOM) && added.endsWith('\n') && insert.isNotEmpty() && !insert.endsWith('\n')) 1 else 0
    return Edited(out.tidy(), cursor)
}

/**
 * Puts right what an edit can leave behind, by the rules of the web editor: a list item starts with a paragraph, a section has a title
 * and something under it, and the lines of a paragraph are alike.
 */
fun Doc.tidy(): Doc {
    var doc = this
    while (true) {
        val next = doc.tidyBoxes().tidySections()
        if (next == doc) return doc
        doc = next
    }
}

/** A section keeps its box only with a title and something under it. */
private fun Doc.tidySections(): Doc {
    if (lines.none { l -> l.kind == Kind.SUMMARY || l.path.any { it is Section || it is SectionBody } }) return this
    val out = lines.toMutableList()
    var i = 0
    val checked = HashSet<Int>()
    while (i < out.size) {
        for (section in out[i].path.filterIsInstance<Section>()) {
            if (!checked.add(section.id)) continue
            var last = i
            while (last < out.lastIndex && out[last + 1].path.any { it.id == section.id }) last++
            var title = i // the last line of the title
            while (title < last && out[title + 1].joined) title++
            fun bodyOf(l: Line) = l.path.getOrNull(l.path.indexOfFirst { it.id == section.id } + 1) as? SectionBody
            val body = if (title < last) bodyOf(out[title + 1]) else null
            if (out[i].kind == Kind.SUMMARY && out[i].path.last().id == section.id && body != null && (title + 1..last).all { bodyOf(out[it])?.id == body.id }) continue
            for (n in i..last) {
                val l = out[n]
                val at = l.path.indexOfFirst { it.id == section.id }
                val under = l.path.getOrNull(at + 1) is SectionBody
                out[n] = l.copy(path = l.path.filterIndexed { p, _ -> p != at && !(under && p == at + 1) },
                    kind = if (l.kind == Kind.SUMMARY && at == l.path.lastIndex) Kind.PARAGRAPH else l.kind)
            }
        }
        val l = out[i]
        val path = l.path.filterIndexed { n, box -> box !is SectionBody || l.path.getOrNull(n - 1) is Section }
        val kind = if (l.kind == Kind.SUMMARY && path.lastOrNull() !is Section) Kind.PARAGRAPH else l.kind
        if (path != l.path || kind != l.kind) out[i] = l.copy(path = path, kind = kind)
        i++
    }
    return if (out == lines) this else copy(lines = out)
}

private fun Doc.tidyBoxes(): Doc {
    val out = ArrayList<Line>(lines.size)
    val seen = HashSet<Int>()
    val renamed = HashMap<Int, Int>()
    var open: List<Box> = emptyList()
    for ((i, line) in lines.withIndex()) {
        val prev = out.lastOrNull()
        var now = line
        if (now.isAtom && !(startOf(i) < endOf(i) && text[startOf(i)] == ATOM)) now = now.plain()
        if (now.joined) {
            if (prev != null && !prev.isAtom && !now.isAtom) { out += prev.copy(joined = true, hidden = now.hidden); continue }
            now = now.copy(joined = false)
        }
        var path = now.path.map { box -> renamed[box.id]?.let { box.withId(it) } ?: box }
        var same = 0
        while (same < open.size && same < path.size && open[same].id == path[same].id) same++

        val item = (same..<path.size).firstOrNull { path[it] is Item }
        if (item != null) {
            if (now.kind == Kind.PARAGRAPH) path = path.take(item + 1)
            else {
                val whole = path
                fun leaves(n: Int) = n >= same && whole.getOrNull(n) is Item
                path = whole.filterIndexed { n, _ -> !leaves(n) && !leaves(n + 1) }
                same = 0
                while (same < open.size && same < path.size && open[same].id == path[same].id) same++
            }
        }
        path = path.mapIndexed { n, box ->
            if (n < same || seen.add(box.id)) box else newId().let { id -> renamed[now.path.first { b -> b.id == box.id || renamed[b.id] == box.id }.id] = id; seen += id; box.withId(id) }
        }
        open = path
        out += if (path == now.path) now else now.copy(path = path)
    }
    return if (out == lines) this else copy(lines = out)
}

private fun Box.withId(id: Int): Box = when (this) {
    is Quote -> copy(id = id); is Bullets -> copy(id = id); is Numbers -> copy(id = id); is Tasks -> copy(id = id)
    is Item -> copy(id = id); is Section -> copy(id = id); is SectionBody -> copy(id = id)
}

private fun Doc.withLines(range: IntRange, change: (Line) -> Line) =
    copy(lines = lines.mapIndexed { i, line -> if (i in range) change(line) else line }).tidy()

/** Enter with nothing selected. In an empty line it leaves the list, quote, section or code instead of adding a line. */
fun Doc.enter(at: Int, styles: Set<Style>? = null): Edited {
    val i = lineAt(at)
    val line = lines[i]
    if (startOf(i) == endOf(i)) {
        val box = line.path.lastOrNull()
        val last = box != null && linesOf(box.id, i).last == i
        when {
            box is Item && startsItem(i) -> return Edited(lift(i), at)
            line.kind == Kind.CODE && line.joined && blockOf(i).last == i -> return Edited(withLines(i..i) { it.plain() }, at)
            line.kind == Kind.PARAGRAPH && (box is Quote || box is SectionBody) && last && i > 0 && lines[i - 1].path.any { it.id == box.id } && lines[i - 1].kind != Kind.SUMMARY ->
                return Edited(withLines(i..i) { it.copy(path = it.path.dropLast(if (box is SectionBody) 2 else 1)) }, at)
        }
    }
    if (line.kind == Kind.SUMMARY) {
        // Goes to the first line of the section when that is still empty.
        val open = setSectionOpen(i, true)
        if (at == endOf(i) && i < lines.lastIndex && lines[i + 1].let { it.kind == Kind.PARAGRAPH && it.path.getOrNull(line.path.size) is SectionBody } && startOf(i + 1) == endOf(i + 1)) {
            return Edited(open, startOf(i + 1))
        }
        return open.replace(at, at, "\n", styles)
    }
    return replace(at, at, "\n", styles)
}

/** Backspace at the start of a line. Null when it should just join the line to the one before. */
fun Doc.backspace(at: Int): Edited? {
    val i = lineAt(at)
    if (at != startOf(i)) return null
    val line = lines[i]
    if (line.joined) return null
    val box = line.path.lastOrNull()
    val opens = box != null && linesOf(box.id, i).first == i
    return when {
        line.kind == Kind.SUMMARY -> Edited(unsetSection(i), at)
        line.kind == Kind.HEADING || line.kind == Kind.CODE -> Edited(withLines(blockOf(i)) { it.plain().copy(path = it.path, joined = it.joined) }, at)
        box is Item && startsItem(i) -> Edited(lift(i), at)
        box is Quote && opens -> Edited(withLines(i..i) { it.copy(path = it.path.dropLast(1)) }, at)
        // What is before is a closed section: open it instead of joining a line that can't be seen.
        i > 0 && isFolded(i - 1) && !isFolded(i) -> Edited(setSectionOpen(linesOf(lines[i - 1].path.first { it is Section && !it.open }.id, i - 1).first, true), at)
        else -> null
    }
}

/** Takes the item that starts in this line out of its list: to the list around it, or out of lists. */
private fun Doc.lift(i: Int): Doc {
    val item = lines[i].item ?: return this
    val path = lines[i].path
    val at = path.indexOfLast { it is Item }
    val outer = path.subList(0, at - 1).lastOrNull() as? Item
    val lifted = outer?.copy(id = newId(), checked = outer.checked?.let { item.checked ?: false })
    return withLines(linesOf(item.id, i)) { line ->
        val inner = line.path.drop(at + 1)
        line.copy(path = line.path.take(at - 1).let { if (lifted != null) it.dropLast(1) + lifted else it } + inner)
    }
}

/** Puts the item that `line` is in under the item before it, in a list of its own there. Null when there is none before it. */
fun Doc.indentItem(line: Int): Doc? {
    val item = lines[line].item ?: return null
    val at = lines[line].path.indexOf(item)
    val own = linesOf(item.id, line)
    val above = lines.getOrNull(own.first - 1)?.path ?: return null
    val before = above.getOrNull(at)
    if (before !is Item || above[at - 1].id != lines[line].path[at - 1].id) return null
    val kind = lines[line].path[at - 1].listKind()!!
    val list = above.getOrNull(at + 1)?.takeIf { it.listKind() == kind } ?: newList(kind)
    return withLines(own) { it.copy(path = it.path.take(at) + before + list + it.path.drop(at)) }
}

/** Takes the item that `line` is in out of its list, to the one around it. Null when `line` is in none. */
fun Doc.outdentItem(line: Int): Doc? = lines[line].item?.let { lift(linesOf(it.id, line).first) }

/** Widens a range of lines to whole paragraphs. */
private fun Doc.blocks(start: Int, end: Int) = blockOf(lineAt(start)).first..blockOf(lineAt(end)).last

private fun Line.isTextBlock() = kind == Kind.PARAGRAPH || kind == Kind.HEADING

enum class ListKind { BULLETS, NUMBERS, TASKS }

fun Box.listKind() = when (this) { is Bullets -> ListKind.BULLETS; is Numbers -> ListKind.NUMBERS; is Tasks -> ListKind.TASKS; else -> null }
fun Line.listKind(): ListKind? { val at = path.indexOfLast { it is Item }; return if (at < 1) null else path[at - 1].listKind() }

private fun newList(kind: ListKind): Box = when (kind) {
    ListKind.BULLETS -> Bullets(newId()); ListKind.NUMBERS -> Numbers(newId()); ListKind.TASKS -> Tasks(newId())
}

fun Doc.toggleList(kind: ListKind, start: Int, end: Int): Doc {
    val range = blocks(start, end)
    val able = range.filter { lines[it].isTextBlock() }
    if (able.isEmpty()) return this
    if (able.all { lines[it].listKind() == kind }) {
        var out = this
        for (i in able) if (out.startsItem(i)) out = out.leaveList(i)
        return out
    }
    var out = this
    // Lists of another kind change as a whole.
    for (i in able) {
        val path = out.lines[i].path
        val at = path.indexOfLast { it is Item }
        if (at < 1 || path[at - 1].listKind() == kind) continue
        val old = path[at - 1]
        val new = newList(kind)
        out = out.withLines(out.linesOf(old.id, i)) { line ->
            line.copy(path = line.path.mapIndexed { n, box ->
                if (n == at - 1) new else if (n == at && box is Item) box.copy(checked = if (kind == ListKind.TASKS) box.checked ?: false else null) else box
            })
        }
    }
    // Lines outside lists join the list just before, or start one.
    for (i in able) {
        val line = out.lines[i]
        if (line.listKind() != null) continue
        val above = out.lines.getOrNull(i - 1)?.path?.takeIf { it.size > line.path.size && it.take(line.path.size).map(Box::id) == line.path.map(Box::id) }?.get(line.path.size)
        val list = above?.takeIf { it.listKind() == kind } ?: newList(kind)
        val item = if (line.joined) out.lines[i - 1].path.last() else Item(newId(), if (kind == ListKind.TASKS) false else null)
        out = out.copy(lines = out.lines.mapIndexed { n, l -> if (n == i) l.copy(kind = Kind.PARAGRAPH, level = 0, path = l.path + list + item) else l })
    }
    out = out.joinListBelow(range.last)
    return out.tidy()
}

/** One list instead of two of the same kind that touch below this line. */
private fun Doc.joinListBelow(i: Int): Doc {
    val path = lines[i].path
    val at = path.indexOfLast { it is Item }
    val below = lines.getOrNull(i + 1)?.path ?: return this
    if (at < 1 || below.size <= at || below.take(at - 1).map(Box::id) != path.take(at - 1).map(Box::id)) return this
    val (mine, other) = path[at - 1] to below[at - 1]
    if (mine.id == other.id || mine.listKind() == null || mine.listKind() != other.listKind()) return this
    return copy(lines = lines.mapIndexed { n, l -> if (n > i && l.path.any { it.id == other.id }) l.copy(path = l.path.map { if (it.id == other.id) mine else it }) else l })
}

/** Takes the item out of the list, whatever list is around it. */
private fun Doc.leaveList(i: Int) = withLines(linesOf(lines[i].item!!.id, i)) { it.copy(path = it.path.outOfItem()) }

fun Doc.setHeading(level: Int, start: Int, end: Int): Doc {
    val range = blocks(start, end)
    val able = range.filter { lines[it].isTextBlock() || lines[it].kind == Kind.CODE }
    val off = level == 0 || able.all { lines[it].kind == Kind.HEADING && lines[it].level == level }
    var out = this
    // A list item starts with a paragraph in the web editor, so a heading leaves the list.
    if (!off) for (i in able) while (out.lines[i].item != null) {
        val from = out.linesOf(out.lines[i].item!!.id, i).first
        out = out.leaveList(from)
    }
    return out.withLines(range) { line ->
        when {
            line.isTextBlock() -> if (off) line.copy(kind = Kind.PARAGRAPH, level = 0) else line.copy(kind = Kind.HEADING, level = level)
            line.kind == Kind.CODE -> line.copy(kind = if (off) Kind.PARAGRAPH else Kind.HEADING, level = if (off) 0 else level, language = null, joined = false)
            else -> line
        }
    }
}

fun Doc.toggleQuote(start: Int, end: Int): Doc {
    val range = blocks(start, end)
    if (range.all { lines[it].path.any { box -> box is Quote } }) {
        return withLines(range) { line -> val at = line.path.indexOfLast { it is Quote }; line.copy(path = line.path.filterIndexed { n, _ -> n != at }) }
    }
    if (range.any { lines[it].kind == Kind.SUMMARY }) return this
    // Goes around whole lists: the quote is put where the paths of the lines start to differ, before any list.
    val shared = lines[range.first].path.withIndex().takeWhile { (n, box) -> !box.isList && range.all { lines[it].path.getOrNull(n)?.id == box.id } }.size
    var all = range
    for (i in range) lines[i].path.getOrNull(shared)?.let { box -> val r = linesOf(box.id, i); all = minOf(all.first, r.first)..maxOf(all.last, r.last) }
    val quote = Quote(newId())
    return withLines(all) { it.copy(path = it.path.take(shared) + quote + it.path.drop(shared)) }
}

fun Doc.toggleCode(start: Int, end: Int): Doc {
    val range = blocks(start, end)
    if (range.all { lines[it].kind == Kind.CODE }) return withLines(range) { it.plain().copy(path = it.path) }
    if (range.any { lines[it].isAtom || lines[it].kind == Kind.SUMMARY }) return this
    var out = this
    for (i in range) while (out.lines[i].item != null) out = out.leaveList(out.linesOf(out.lines[i].item!!.id, i).first)
    val path = out.lines[range.first].path
    return out.copy(
        lines = out.lines.mapIndexed { i, l -> if (i in range) Line(Kind.CODE, path, joined = i > range.first, hidden = l.hidden) else l },
        marks = cutMarks(startOf(range.first), endOf(range.last)) { true },
    ).tidy()
}

fun Doc.setAlign(align: String, start: Int, end: Int): Doc {
    val range = blocks(start, end)
    val off = range.all { !lines[it].isTextBlock() || lines[it].align == align }
    return withLines(range) { if (it.isTextBlock()) it.copy(align = if (off) null else align) else it }
}

fun Doc.sectionOf(line: Int) = lines[line].path.lastOrNull { it is Section } as Section?

fun Doc.setSectionOpen(line: Int, open: Boolean): Doc {
    val section = sectionOf(line) ?: return this
    if (section.open == open) return this
    return copy(lines = lines.map { l -> if (l.path.any { it.id == section.id }) l.copy(path = l.path.map { if (it.id == section.id) section.copy(open = open) else it }) else l })
}

/** Puts the lines in a new open section, with the cursor in its empty title. */
fun Doc.addSection(start: Int, end: Int): Edited {
    var range = blocks(start, end)
    val shared = lines[range.first].path.withIndex().takeWhile { (n, box) -> !box.isList && range.all { lines[it].path.getOrNull(n)?.id == box.id } }.size
    for (i in range) lines[i].path.getOrNull(shared)?.let { box -> val r = linesOf(box.id, i); range = minOf(range.first, r.first)..maxOf(range.last, r.last) }
    val outer = lines[range.first].path.take(shared)
    val section = Section(newId(), true)
    val body = SectionBody(newId())
    val at = startOf(range.first)
    val inside = lines.subList(range.first, range.last + 1).map { it.copy(path = outer + section + body + it.path.drop(shared)) }
    return Edited(Doc(
        text.replaceRange(at, at, "\n"),
        lines.subList(0, range.first) + Line(Kind.SUMMARY, outer + section) + inside + lines.subList(range.last + 1, lines.size),
        marks.map { if (it.start >= at) it.copy(start = it.start + 1, end = it.end + 1) else if (it.end > at) it.copy(end = it.end + 1) else it }, tail,
    ).tidy(), at)
}

/** Takes the section around the line away and leaves its text. */
fun Doc.unsetSection(line: Int): Doc {
    val section = sectionOf(line) ?: return this
    return withLines(linesOf(section.id, line)) { l ->
        val at = l.path.indexOfFirst { it.id == section.id }
        val path = l.path.filterIndexed { n, _ -> n != at && !(n == at + 1 && l.path[n] is SectionBody) }
        l.copy(path = path, kind = if (l.kind == Kind.SUMMARY && l.path.size == at + 1) Kind.PARAGRAPH else l.kind)
    }
}

/** Ticks or clears the task and moves it: a done one goes last in its list, and one that is cleared goes above the done ones. */
fun Doc.toggleTask(line: Int): Doc {
    val item = lines[line].item ?: return this
    val now = !(item.checked ?: return this)
    val own = linesOf(item.id, line)
    val at = lines[line].path.indexOfLast { it.id == item.id }
    val list = lines[line].path[at - 1]
    val set = copy(lines = lines.mapIndexed { i, l -> if (i in own) l.copy(path = l.path.map { if (it.id == item.id) item.copy(checked = now) else it }) else l })
    val whole = linesOf(list.id, line)
    val to = if (now) whole.last + 1
        else whole.firstOrNull { i -> i !in own && (lines[i].path[at] as Item).checked == true } ?: (whole.last + 1)
    return set.moveLines(own, to)
}

/** Moves lines to just before the line `to`. */
internal fun Doc.moveLines(own: IntRange, to: Int): Doc {
    if (to in own.first..own.last + 1) return this
    val order = lines.indices.filter { it !in own }.toMutableList()
    order.addAll(if (to > own.last) to - own.count() else to, own.toList())
    val out = StringBuilder()
    val moved = mutableListOf<Mark>()
    val byLine = marks.flatMap { m -> (lineAt(m.start)..lineAt(m.end)).map { i -> i to m } }.groupBy({ it.first }, { it.second })
    for ((n, i) in order.withIndex()) {
        if (n > 0) out.append('\n')
        val shift = out.length - startOf(i)
        out.append(textOf(i))
        // The end of the line counts as part of it, so a mark that goes over a line break stays whole.
        val until = endOf(i) + if (lines.getOrNull(i + 1)?.joined == true) 1 else 0
        for (m in byLine[i].orEmpty()) moved += m.copy(start = maxOf(m.start, startOf(i)) + shift, end = minOf(m.end, until) + shift)
    }
    return Doc(out.toString(), order.map { lines[it] }, joinMarks(moved), tail).tidy()
}

/** The marks without those `which` picks between two places. */
private fun Doc.cutMarks(start: Int, end: Int, which: (Mark) -> Boolean) = marks.flatMap { m ->
    if (!which(m) || m.end <= start || m.start >= end) listOf(m)
    else listOf(m.copy(end = minOf(m.end, start)), m.copy(start = maxOf(m.start, end))).filter { it.start < it.end }
}

/** The parts of the lines between two places that can carry marks. */
private fun Doc.markable(start: Int, end: Int) = (lineAt(start)..lineAt(end)).filter { !lines[it].isAtom && lines[it].kind != Kind.CODE }
    .map { maxOf(start, startOf(it)) to minOf(end, endOf(it) + if (lines.getOrNull(it + 1)?.joined == true) 1 else 0) }.filter { it.first < it.second }

fun Doc.setStyle(style: Style, start: Int, end: Int, on: Boolean, href: String? = null): Doc {
    // Code has no other style, as in the web editor.
    val rest = cutMarks(start, end) { it.style == style || (on && style == Style.CODE) }
    if (!on) return copy(marks = rest)
    var added = markable(start, end).map { (a, b) -> Mark(style, a, b, href) }
    if (style != Style.CODE) for (code in marks.filter { it.style == Style.CODE }) added = added.flatMap { m ->
        listOf(m.copy(end = minOf(m.end, code.start)), m.copy(start = maxOf(m.start, code.end))).filter { it.start < it.end }
    }
    return copy(marks = joinMarks(rest + added))
}

/** Whether every letter between the two places has the style. */
fun Doc.hasStyle(style: Style, start: Int, end: Int): Boolean {
    val parts = markable(start, end).map { (a, b) -> a to minOf(b, endOf(lineAt(a))) }.filter { it.first < it.second }
    return parts.isNotEmpty() && parts.all { (a, b) -> marks.filter { it.style == style && it.end > a && it.start < b }.let { own ->
        var at = a
        for (m in own.sortedBy { it.start }) if (m.start <= at) at = maxOf(at, m.end)
        at >= b
    } }
}

/** The styles that a letter typed here would take. */
fun Doc.stylesAt(at: Int): Set<Style> {
    val from = startOf(lineAt(at))
    if (at == from) return emptySet()
    return marks.filter { it.style != Style.LINK && it.start < at && it.end >= at }.map { it.style }.toSet()
}

fun Doc.linkAt(at: Int) = marks.firstOrNull { it.style == Style.LINK && it.start <= at && it.end >= at }

fun Doc.clearFormat(start: Int, end: Int): Doc {
    val range = blocks(start, end)
    var out = copy(marks = cutMarks(start, end) { it.style != Style.LINK })
    for (i in range) while (out.lines[i].item != null) out = out.leaveList(out.linesOf(out.lines[i].item!!.id, i).first)
    return out.withLines(range) { l ->
        if (l.isAtom || l.kind == Kind.SUMMARY) l else l.plain().copy(path = l.path.filter { it !is Quote }, joined = l.joined && l.kind != Kind.CODE, hidden = l.hidden)
    }
}

fun Doc.withoutPicture(id: String): Doc {
    val i = lines.indexOfFirst { it.attachment == id }
    return if (i < 0) this else withoutLine(i)
}

fun Doc.withoutTable(id: Int): Doc {
    val i = lines.indexOfFirst { it.table?.id == id }
    return if (i < 0) this else withoutLine(i)
}

/** Takes out what is on a line. The empty line that is left goes too, unless it is the only one or starts a list item. */
private fun Doc.withoutLine(i: Int): Doc {
    val empty = replace(startOf(i), endOf(i), "").doc
    if (lines.size == 1 || empty.startsItem(i) || empty.lines.size != lines.size || empty.startOf(i) != empty.endOf(i)) return empty
    // The line break before it goes, or for the first line the one after it.
    val at = maxOf(0, empty.startOf(i) - 1)
    fun moved(p: Int) = if (p > at) p - 1 else p
    val rest = empty.lines.mapIndexedNotNull { n, l -> when {
        n == i -> null
        n == i + 1 && l.joined && !empty.lines[i].joined -> l.copy(joined = false, linkAsText = empty.lines[i].linkAsText)
        else -> l
    } }
    return Doc(empty.text.removeRange(at, at + 1), rest, empty.marks.map { it.copy(start = moved(it.start), end = moved(it.end)) }.filter { it.start < it.end }, empty.tail).tidy()
}

fun Doc.insertPictures(ids: List<String>, at: Int) = insertAtoms(ids.map { Line(Kind.ATTACHMENT, attachment = it) }, at)

/** Puts pictures or tables after the paragraph that holds the cursor, or in its place when it is empty, with a line to go on writing. */
internal fun Doc.insertAtoms(atoms: List<Line>, at: Int): Edited {
    val block = blockOf(lineAt(at))
    val line = lines[block.first]
    val inSummary = line.kind == Kind.SUMMARY
    // A list item has to start with a paragraph, so its empty line stays.
    val instead = line.kind == Kind.PARAGRAPH && block.first == block.last && startOf(block.first) == endOf(block.first) && !startsItem(block.first)
    val path = if (inSummary) line.path + (lines.getOrNull(block.last + 1)?.path?.getOrNull(line.path.size) ?: SectionBody(newId())) else line.path
    val after = lines.getOrNull(block.last + 1)
    val more = after == null || after.kind != Kind.PARAGRAPH || after.path.map(Box::id) != path.map(Box::id)
    val new = atoms.map { it.copy(path = path) } + if (more) listOf(Line(path = path)) else emptyList()
    val words = atoms.map { ATOM.toString() } + if (more) listOf("") else emptyList()
    val from = if (instead) startOf(block.first) else endOf(block.last)
    val added = (if (instead) "" else "\n") + words.joinToString("\n")
    val out = Doc(
        text.replaceRange(from, from, added),
        lines.subList(0, if (instead) block.first else block.last + 1) + new.mapIndexed { i, l -> if (i == 0 && instead) l.copy(hidden = line.hidden) else l } + lines.subList(block.last + 1, lines.size),
        marks.map { m -> if (m.start >= from) m.copy(start = m.start + added.length, end = m.end + added.length) else m }, tail,
    ).tidy()
    val lineAfter = (if (instead) block.first else block.last + 1) + atoms.size
    return Edited(out, out.startOf(minOf(lineAfter, out.lines.lastIndex)))
}

private val ADDRESS = Regex("""(?:https?://|\bwww\.)[^\s<>"]+""", RegexOption.IGNORE_CASE)
private val TRAILING = Regex("""[.,;:!?،؛؟)\]}»'”]+$""")

/** The web addresses in the text that are not links yet. They are shown as links all the same. */
internal fun Doc.findAddresses(): List<Mark> {
    val links = marks.filter { it.style == Style.LINK }
    return ADDRESS.findAll(text).mapNotNull { match ->
        val shown = TRAILING.replace(match.value) { if (it.value.startsWith(")") && "(" in match.value) ")" else "" }
        val start = match.range.first
        val end = start + shown.length
        val url = if (shown.startsWith("www.", true)) "https://$shown" else shown
        val host = url.substringAfter("//").takeWhile { it !in "/?#" }
        if ('.' !in host.trim('.') || lines[lineAt(start)].kind == Kind.CODE || links.any { it.start < end && it.end > start }) null
        else Mark(Style.LINK, start, end, url)
    }.toList()
}

/** Shows the link that is alone on a line as a card, or as a word. */
fun Doc.showLinkAsText(line: Int, asText: Boolean): Doc {
    val first = blockOf(line).first
    return copy(lines = lines.mapIndexed { i, l -> if (i == first) l.copy(linkAsText = asText) else l })
}

/** Takes a web address out, and the line that had nothing else. A link on other words leaves the words. `a` and `b` are the selection. */
fun Doc.withoutLink(link: Mark, a: Int, b: Int): Edited {
    if (link !in bareLinks) return Edited(setStyle(Style.LINK, link.start, link.end, false), a, b)
    val i = lineAt(link.start)
    if (loneLink(i) == link) return withoutLine(i).let { doc ->
        fun moved(p: Int) = (if (p > endOf(i)) p - (text.length - doc.text.length) else minOf(p, startOf(i))).coerceIn(0, doc.text.length)
        Edited(doc, moved(a), moved(b))
    }
    // Of the spaces on its two sides one is enough.
    val end = if (text.getOrNull(link.end) == ' ' && (link.start == startOf(i) || text[link.start - 1] == ' ')) link.end + 1 else link.end
    fun moved(p: Int) = if (p >= end) p - (end - link.start) else minOf(p, link.start)
    return Edited(replace(link.start, end, "").doc, moved(a), moved(b))
}

fun isAddress(s: String) = ADDRESS.matchesAt(s, 0) && s.none { it.isWhitespace() }

/** The site an address is on: "example.com". */
fun siteOf(url: String) = url.substringAfter("//").takeWhile { it !in "/?#:" }.removePrefix("www.")

/** The text without its web addresses, for a place that shows them in another way. */
fun withoutAddresses(line: String) = if (ADDRESS.containsMatchIn(line)) ADDRESS.replace(line, " ").replace(Regex(" {2,}"), " ").trim() else line

/** Makes a link of the web address that ends just before `at`, once something that is not part of it is typed after it. */
fun Doc.linkBefore(at: Int): Doc {
    val from = startOf(lineAt(at))
    val word = text.substring(from, at).takeLastWhile { !it.isWhitespace() }
    val link = addresses.find { it.start >= at - word.length && it.end <= at } ?: return this
    return setStyle(Style.LINK, link.start, link.end, true, link.href)
}

/** An address as someone types it: "example.com" and "me@example.com" work too. */
fun toUrl(typed: String): String {
    val s = typed.trim()
    return when {
        Regex("^(https?://|mailto:|tel:)", RegexOption.IGNORE_CASE).containsMatchIn(s) -> s
        Regex("""^[^\s/@]+@[^\s/@]+$""").matches(s) -> "mailto:$s"
        else -> "https://$s"
    }
}
