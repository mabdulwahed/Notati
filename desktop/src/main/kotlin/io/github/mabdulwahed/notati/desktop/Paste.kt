package io.github.mabdulwahed.notati.desktop

import io.github.mabdulwahed.notati.text.*

/** The part of the text between two places, as a text of its own. */
fun Doc.piece(start: Int, end: Int): Doc {
    val (a, b) = lineAt(start) to lineAt(end)
    val within = marks.filter { it.start < end && it.end > start }.map { it.copy(start = maxOf(it.start, start) - start, end = minOf(it.end, end) - start) }
    // Some words of a line are only words. Whole lines are what they were.
    val lines = if (a == b && !lines[a].isAtom && (start > startOf(a) || end < endOf(a))) listOf(Line()) else lines.subList(a, b + 1).mapIndexed { i, l -> l.copy(hidden = emptyList(), joined = l.joined && i > 0) }
    return Doc(text.substring(start, end), lines, within).tidy()
}

/** Whether there is nothing in it that plain text does not have. */
val Doc.isPlain get() = marks.isEmpty() && lines.all { it.kind == Kind.PARAGRAPH && it.path.isEmpty() && it.align == null }

/** Puts a text with its styles, lists and tables in place of the letters between two places. */
fun Doc.insertDoc(start: Int, end: Int, piece: Doc): Edited {
    val cleared = if (start < end) replace(start, end, "") else Edited(this, start)
    val at = cleared.start
    val doc = cleared.doc
    val i = doc.lineAt(at)
    val here = doc.lines[i]
    if (here.kind == Kind.CODE || here.kind == Kind.SUMMARY) {
        val words = piece.lines.indices.joinToString("\n") { piece.wordsOf(it) }.let { if (here.kind == Kind.SUMMARY) it.replace('\n', ' ') else it }
        return doc.replace(at, at, words)
    }
    val before = if (here.isAtom) "" else doc.text.substring(doc.startOf(i), at)
    val after = if (here.isAtom) "" else doc.text.substring(at, doc.endOf(i))
    fun plain(l: Line) = l.kind == Kind.PARAGRAPH && l.path.isEmpty()
    // The first and the last line join what is around them where they are only words.
    val first = !here.isAtom && !piece.lines.first().isAtom && (before.isNotEmpty() || plain(piece.lines.first()) && (here.item != null || piece.lines.size == 1))
    val last = !piece.lines.last().isAtom && !here.isAtom && (after.isNotEmpty() || piece.lines.size == 1)
    val around = here.path.takeWhile { !it.isList }

    val text = StringBuilder(doc.text.substring(0, if (here.isAtom) doc.endOf(i) else at))
    val lines = doc.lines.subList(0, i).toMutableList()
    if (here.isAtom || first || before.isNotEmpty()) lines += here
    val rest = piece.lines.mapIndexed { n, l -> l.copy(path = around + l.path, joined = l.joined && n > 0) }
    if (first) lines += rest.drop(1) else {
        if (lines.size > i) text.append('\n')
        lines += rest
    }
    val from = text.length
    text.append(piece.text)
    val cursor = text.length
    val own = here.copy(joined = false, hidden = emptyList(), linkAsText = false)
    if (!here.isAtom && !last && (after.isNotEmpty() || piece.lines.last().isAtom)) { text.append('\n'); lines += own }
    val moved = text.length
    text.append(after)
    val tail = doc.endOf(i)
    text.append(doc.text, tail, doc.text.length)
    lines += doc.lines.subList(i + 1, doc.lines.size)
    if (!first && lines.size > i && before.isEmpty() && here.hidden.isNotEmpty()) lines[i] = lines[i].copy(hidden = here.hidden)

    val cut = if (here.isAtom) tail else at
    val marks = doc.marks.flatMap { m -> when {
        m.end <= cut -> listOf(m)
        m.start >= cut -> listOf(m.copy(start = m.start - cut + moved, end = m.end - cut + moved))
        else -> listOf(m.copy(end = cut), m.copy(start = moved, end = m.end - cut + moved))
    } } + piece.marks.map { it.copy(start = it.start + from, end = it.end + from) }
    return Edited(Doc(text.toString(), lines, joinMarks(marks), doc.tail).tidy(), if (piece.lines.last().isAtom && !here.isAtom) moved else cursor)
}

private val FRAGMENT = Regex("<!--\\s*StartFragment\\s*-->(.*?)<!--\\s*EndFragment\\s*-->", RegexOption.DOT_MATCHES_ALL)
private val WORD_ITEM = Regex("""<p\b[^>]*mso-list:[^>]*?level(\d+)[^>]*>(.*?)</p>\s*""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val WORD_MARKER = Regex("""<!(?:--)?\[if !supportLists]>?(?:-->)?(.*?)<!(?:--)?\[endif](?:--)?>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val COUNTED = Regex("""^\(?[\p{L}\p{Nd}]{1,4}[.)\-]""")

/** Word writes the items of a list as paragraphs with a bullet typed before them. This makes a list of them. */
private fun wordLists(html: String): String {
    val out = StringBuilder()
    val open = ArrayDeque<String>()
    var at = 0
    fun closeTo(level: Int) { while (open.size > level) out.append("</li></").append(open.removeLast()).append('>') }
    for (m in WORD_ITEM.findAll(html)) {
        if (m.range.first > at) { closeTo(0); out.append(html, at, m.range.first) }
        at = m.range.last + 1
        val level = m.groupValues[1].toInt().coerceIn(1, open.size + 1)
        val marker = WORD_MARKER.find(m.groupValues[2])?.let { found -> tokens(found.groupValues[1]).filterIsInstance<Token.Text>().joinToString("") { it.text }.trim() }.orEmpty()
        val tag = if (COUNTED.containsMatchIn(marker) && !marker.startsWith("o")) "ol" else "ul"
        closeTo(level)
        if (open.size == level && open.last() != tag) closeTo(level - 1)
        if (open.size == level) out.append("</li>") else { out.append('<').append(tag).append('>'); open.addLast(tag) }
        out.append("<li><p>").append(WORD_MARKER.replace(m.groupValues[2], "")).append("</p>")
    }
    closeTo(0)
    return out.append(html, at, html.length).toString()
}

/**
 * What another program put on the clipboard, with the tags that a note knows. Word and Google Docs say in a style what is bold.
 * `known` tells which pictures are here, for text that was copied from a note.
 */
fun readPasted(html: String, known: (String) -> Boolean = { false }): Doc {
    val source = wordLists(FRAGMENT.find(html)?.groupValues?.get(1) ?: html)
    val out = StringBuilder()
    val open = ArrayDeque<Pair<String, String>>() // a tag, and what to write where it closes
    for (t in tokens(source)) when (t) {
        is Token.Text -> out.append(escapeHtml(t.text))
        is Token.Close -> if (open.any { it.first == t.name }) while (true) { val (name, end) = open.removeLast(); out.append(end); if (name == t.name) break }
        is Token.Open -> {
            val style = t.attributes["style"].orEmpty().lowercase().replace(" ", "")
            val weight = Regex("font-weight:(\\w+)").find(style)?.groupValues?.get(1)
            val kept = t.attributes.filterKeys { it in setOf("data-type", "data-checked", "data-attachment", "data-link", "open", "start", "class") }.toMutableMap()
            if ("text-align:center" in style) kept["style"] = "text-align:center"
            when {
                t.name in setOf("br", "hr", "img", "input", "meta", "link", "wbr", "col") -> if (t.name == "br" || t.name == "hr") out.append("<${t.name}>")
                t.name == "span" || t.name == "font" || (t.name == "b" || t.name == "strong") && weight in setOf("normal", "400") -> {
                    val tags = buildList {
                        if (weight == "bold" || (weight?.toIntOrNull() ?: 0) >= 600) add("strong")
                        if ("font-style:italic" in style) add("em")
                        val line = Regex("text-decoration[a-z-]*:([^;]*)").findAll(style).joinToString(" ") { it.groupValues[1] }
                        if ("underline" in line && open.none { it.first == "a" }) add("u")
                        if ("line-through" in line) add("s")
                        if ("mso-highlight" in style) add("mark")
                    }
                    tags.forEach { out.append("<$it>") }
                    open.addLast(t.name to tags.reversed().joinToString("") { "</$it>" })
                }
                t.name == "a" -> {
                    val href = t.attributes["href"]?.takeIf { Regex("^(https?://|mailto:|tel:|notati:)", RegexOption.IGNORE_CASE).containsMatchIn(it) }
                    if (href != null) out.append("<a href=\"${escapeHtml(href).replace("\"", "&quot;")}\">")
                    open.addLast("a" to if (href != null) "</a>" else "")
                }
                else -> {
                    out.append('<').append(t.name)
                    for ((k, v) in kept) out.append(" $k=\"${escapeHtml(v).replace("\"", "&quot;")}\"")
                    out.append('>')
                    open.addLast(t.name to "</${t.name}>")
                }
            }
        }
    }
    while (open.isNotEmpty()) out.append(open.removeLast().second)
    val doc = parseHtml(out.toString(), known)
    return doc.copy(lines = doc.lines.map { it.copy(hidden = emptyList()) }, tail = emptyList())
}
