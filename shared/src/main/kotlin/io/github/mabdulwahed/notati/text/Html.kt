package io.github.mabdulwahed.notati.text

/*
 * The body of a note is the HTML of the web version's editor (TipTap). Reading and writing it here gives the same HTML again,
 * so a note can be edited in both. test/resources/tiptap.json holds samples made by that editor.
 */

private val STYLE_TAGS = mapOf(
    "a" to Style.LINK, "strong" to Style.BOLD, "b" to Style.BOLD, "code" to Style.CODE, "em" to Style.ITALIC, "i" to Style.ITALIC,
    "s" to Style.STRIKE, "del" to Style.STRIKE, "strike" to Style.STRIKE, "u" to Style.UNDERLINE, "mark" to Style.HIGHLIGHT,
)
private val VOID = setOf("br", "hr", "input", "img", "wbr", "meta", "link")
private val SKIPPED = setOf("script", "style", "template", "head")
private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00a0")
private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")
private val ATTRIBUTE = Regex("""([^\s=/>"']+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+)))?""")
private val ALIGN = Regex("""text-align:\s*(left|center|right)""")

fun unescapeHtml(s: String) = if ('&' !in s) s else ENTITY.replace(s) { m ->
    val name = m.groupValues[1]
    val code = when {
        name.startsWith("#x") -> name.drop(2).toIntOrNull(16)
        name.startsWith("#") -> name.drop(1).toIntOrNull()
        else -> return@replace NAMED[name] ?: m.value
    }
    if (code != null && code in 1..0x10ffff) String(Character.toChars(code)) else m.value
}

fun escapeHtml(s: String) = s.replace("&", "&amp;").replace("\u00a0", "&nbsp;").replace("<", "&lt;").replace(">", "&gt;")
private fun escapeAttribute(s: String) = s.replace("&", "&amp;").replace("\u00a0", "&nbsp;").replace("\"", "&quot;")

/** The attributes in a tag, by their names. */
fun attributesOf(inside: String) = ATTRIBUTE.findAll(inside).associate { m -> m.groupValues[1].lowercase() to unescapeHtml(m.groupValues[2] + m.groupValues[3] + m.groupValues[4]) }

sealed interface Token {
    data class Text(val text: String) : Token
    data class Open(val name: String, val attributes: Map<String, String>) : Token
    data class Close(val name: String) : Token
}

fun tokens(html: String): List<Token> {
    val out = mutableListOf<Token>()
    var at = 0
    while (at < html.length) {
        val tag = html.indexOf('<', at)
        if (tag != at) out += Token.Text(unescapeHtml(html.substring(at, if (tag < 0) html.length else tag)))
        if (tag < 0) break
        if (html.startsWith("<!--", tag)) { at = html.indexOf("-->", tag).let { if (it < 0) html.length else it + 3 }; continue }
        var end = tag + 1
        var quote: Char? = null
        while (end < html.length && (quote != null || html[end] != '>')) {
            val c = html[end]
            if (quote != null) { if (c == quote) quote = null } else if (c == '"' || c == '\'') quote = c
            end++
        }
        val inside = html.substring(tag + 1, end).removeSuffix("/")
        val name = inside.trimStart('/').takeWhile { !it.isWhitespace() }.lowercase()
        when {
            name.isEmpty() || name.startsWith("!") -> Unit
            inside.startsWith("/") -> out += Token.Close(name)
            else -> out += Token.Open(name, attributesOf(inside.drop(name.length)))
        }
        at = end + 1
    }
    return out
}

/** `inText` tells which attachments have their place in the text. The others are kept as hidden places. */
fun parseHtml(html: String, inText: (String) -> Boolean = { true }): Doc = Reader(inText).read(html)

private class Reader(val inText: (String) -> Boolean) {
    val text = StringBuilder()
    val lines = mutableListOf<Line>()
    val marks = mutableListOf<Mark>()
    var hidden = mutableListOf<Hidden>()
    val path = mutableListOf<Box>()
    val styles = mutableListOf<Triple<String, Style, String?>>()
    /** What each open tag does when it closes. */
    val open = ArrayDeque<Pair<String, () -> Unit>>()
    var block: Line? = null // the paragraph, heading, code or summary that is being read

    fun start(line: Line) {
        if (lines.isNotEmpty()) text.append('\n')
        lines += line.copy(path = path.toList(), hidden = hidden)
        hidden = mutableListOf()
    }

    fun begin(line: Line) { block = line; start(line) }
    fun end() { block = null }

    fun lineBreak() {
        val now = block ?: Line().also { begin(it) }
        text.append('\n')
        if (now.kind != Kind.CODE) mark(text.length - 1)
        lines += now.copy(path = path.toList(), joined = true)
    }

    fun addText(s: String) {
        if (block?.kind == Kind.CODE) {
            s.split('\n').forEachIndexed { i, part -> if (i > 0) lineBreak(); text.append(part) }
            return
        }
        val clean = s.replace(ATOM.toString(), "").replace(Regex("[ \t\r\n\u000c]+"), " ")
        if (block == null) { if (clean.isBlank()) return; begin(Line()) }
        val from = text.length
        text.append(clean)
        mark(from)
    }

    fun mark(from: Int) { for ((_, style, href) in styles) if (style != Style.LINK || href != null) marks += Mark(style, from, text.length, href) }

    fun inBox(name: String, box: Box) { end(); path += box; open.addLast(name to { end(); path.removeAt(path.lastIndex) }) }

    fun openTag(t: Token.Open) {
        val a = t.attributes
        val align = a["style"]?.let { ALIGN.find(it)?.groupValues?.get(1) }
        val style = STYLE_TAGS[t.name]
        when {
            t.name == "br" -> lineBreak()
            t.name == "hr" -> { end(); start(Line(Kind.RULE)); text.append(ATOM) }
            t.name in VOID -> Unit
            t.name == "code" && block?.kind == Kind.CODE -> {
                val language = a["class"]?.split(' ')?.firstOrNull { it.startsWith("language-") }?.removePrefix("language-")
                if (language != null) { block = block!!.copy(language = language); lines[lines.lastIndex] = lines.last().copy(language = language) }
                open.addLast(t.name to {})
            }
            style != null -> {
                val entry = Triple(t.name, style, a["href"])
                styles += entry
                open.addLast(t.name to { styles.removeAt(styles.lastIndexOf(entry)) })
            }
            t.name == "p" -> { end(); begin(Line(align = align, linkAsText = a["data-link"] == "text")); open.addLast(t.name to ::end) }
            t.name.length == 2 && t.name[0] == 'h' && t.name[1] in '1'..'6' -> {
                end(); begin(Line(Kind.HEADING, level = t.name[1] - '0', align = align)); open.addLast(t.name to ::end)
            }
            t.name == "pre" -> { end(); begin(Line(Kind.CODE)); open.addLast(t.name to ::end) }
            t.name == "summary" -> { end(); begin(Line(Kind.SUMMARY)); open.addLast(t.name to ::end) }
            t.name == "blockquote" -> inBox(t.name, Quote(newId()))
            t.name == "ul" -> inBox(t.name, if (a["data-type"] == "taskList") Tasks(newId()) else Bullets(newId()))
            t.name == "ol" -> inBox(t.name, Numbers(newId(), a["start"]?.toIntOrNull() ?: 1))
            t.name == "li" -> inBox(t.name, Item(newId(), if (path.lastOrNull() is Tasks) a["data-checked"].let { it == "" || it == "true" } else null))
            t.name == "details" -> inBox(t.name, Section(newId(), "open" in a))
            a["data-type"] == "detailsContent" -> inBox(t.name, SectionBody(newId()))
            a["data-attachment"] != null -> {
                end()
                val id = a.getValue("data-attachment")
                if (inText(id)) { start(Line(Kind.ATTACHMENT, attachment = id)); text.append(ATOM) } else hidden += Hidden(id, path.toList())
                open.addLast(t.name to {})
            }
            t.name == "div" -> { end(); open.addLast(t.name to ::end) }
            else -> open.addLast(t.name to {})
        }
    }

    fun closeTag(name: String) {
        if (open.none { it.first == name }) return
        while (true) { val (own, close) = open.removeLast(); close(); if (own == name) return }
    }

    fun read(html: String): Doc {
        var skipping: String? = null
        var table: TableReader? = null
        fun endTable() { table?.table()?.let { start(Line(Kind.TABLE, table = it)); text.append(ATOM) }; table = null }
        for (t in tokens(html)) when {
            skipping != null -> if (t is Token.Close && t.name == skipping) skipping = null
            table != null -> if (!table!!.read(t)) endTable()
            t is Token.Open && t.name == "table" -> { end(); table = TableReader() }
            t is Token.Text -> addText(t.text)
            t is Token.Open -> if (t.name in SKIPPED) skipping = t.name else openTag(t)
            t is Token.Close -> closeTag(t.name)
        }
        endTable()
        if (lines.isEmpty()) return Doc(tail = hidden)
        return Doc(text.toString(), lines, joinMarks(marks), hidden)
    }
}

/** The same marks in order, with those that touch or overlap made one. */
fun joinMarks(marks: List<Mark>): List<Mark> {
    val out = mutableListOf<Mark>()
    for (own in marks.filter { it.start < it.end }.groupBy { it.style }.toSortedMap().values) {
        val from = out.size
        for (m in own.sortedBy { it.start }) {
            val last = out.lastOrNull().takeIf { out.size > from }
            if (last != null && m.start <= last.end && m.href == last.href) out[out.lastIndex] = last.copy(end = maxOf(last.end, m.end))
            else if (last == null || m.start >= last.end) out += m
            else if (m.end > last.end) out += m.copy(start = last.end)
        }
    }
    return out
}

data class Written(val html: String, val text: String)

/** The HTML of the text, and its plain text as the web version stores it beside it. */
fun Doc.write(): Written {
    val html = StringBuilder()
    val plain = StringBuilder()
    val open = mutableListOf<Box>()
    var first = true
    fun block() { if (first) first = false else plain.append('\n') }

    fun close(box: Box) { html.append(when (box) {
        is Quote -> "</blockquote>"
        is Bullets, is Tasks -> "</ul>"
        is Numbers -> "</ol>"
        is Item -> if (box.checked != null) "</div></li>" else "</li>"
        is Section -> "</details>"
        is SectionBody -> "</div>"
    }) }
    fun open(box: Box) { block(); html.append(when (box) {
        is Quote -> "<blockquote dir=\"auto\">"
        is Bullets -> "<ul dir=\"auto\">"
        is Tasks -> "<ul dir=\"auto\" data-type=\"taskList\">"
        is Numbers -> if (box.start == 1) "<ol dir=\"auto\">" else "<ol dir=\"auto\" start=\"${box.start}\">"
        is Item -> when (box.checked) {
            null -> "<li dir=\"auto\">"
            else -> "<li dir=\"auto\" data-checked=\"${box.checked}\" data-type=\"taskItem\"><label><input type=\"checkbox\"${if (box.checked) " checked=\"checked\"" else ""}><span></span></label><div>"
        }
        is Section -> if (box.open) "<details dir=\"auto\" open=\"\">" else "<details dir=\"auto\">"
        is SectionBody -> "<div dir=\"auto\" data-type=\"detailsContent\">"
    }) }
    fun enter(path: List<Box>) {
        var same = 0
        while (same < open.size && same < path.size && open[same].id == path[same].id) same++
        while (open.size > same) close(open.removeAt(open.lastIndex))
        for (box in path.drop(same)) { open(box); open += box }
    }
    fun attachment(id: String) { block(); html.append("<div dir=\"auto\" data-attachment=\"${escapeAttribute(id)}\"></div>") }

    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        for (h in line.hidden) { enter(h.path); attachment(h.attachment) }
        enter(line.path)
        val last = blockOf(i).last
        val (from, to) = startOf(i) to endOf(last)
        when (line.kind) {
            Kind.ATTACHMENT -> attachment(line.attachment!!)
            Kind.TABLE -> { block(); line.table!!.write(html); plain.append(line.table.text) }
            Kind.RULE -> { block(); html.append("<hr dir=\"auto\">") }
            else -> {
                block()
                val tag = when (line.kind) { Kind.HEADING -> "h${line.level}"; Kind.CODE -> "pre"; Kind.SUMMARY -> "summary"; else -> "p" }
                html.append("<$tag dir=\"auto\"")
                if (line.align != null) html.append(" style=\"text-align: ${line.align};\"")
                if (line.linkAsText && (i..last).any { loneLink(it) != null }) html.append(" data-link=\"text\"")
                html.append('>')
                if (line.kind == Kind.CODE) {
                    html.append(if (line.language != null) "<code class=\"language-${escapeAttribute(line.language)}\">" else "<code>")
                    html.append(escapeHtml(text.substring(from, to))).append("</code>")
                } else writeInline(html, from, to)
                html.append("</$tag>")
                plain.append(text, from, to)
            }
        }
        i = last + 1
    }
    for (h in tail) { enter(h.path); attachment(h.attachment) }
    enter(emptyList())
    return Written(html.toString(), plain.toString())
}

private fun Doc.writeInline(html: StringBuilder, from: Int, to: Int) {
    val here = marks.filter { it.start < to && it.end > from }
    val cuts = (here.flatMap { listOf(it.start, it.end) } + from + to).filter { it in from..to }.distinct().sorted()
    val open = mutableListOf<Mark>()
    fun closing(m: Mark) { html.append(when (m.style) {
        Style.LINK -> "</a>"; Style.BOLD -> "</strong>"; Style.CODE -> "</code>"; Style.ITALIC -> "</em>"
        Style.STRIKE -> "</s>"; Style.UNDERLINE -> "</u>"; Style.HIGHLIGHT -> "</mark>"
    }) }
    for ((a, b) in cuts.zipWithNext()) {
        val now = here.filter { it.start <= a && it.end >= b }.sortedBy { it.style }
        var same = 0
        while (same < open.size && same < now.size && open[same].style == now[same].style && open[same].href == now[same].href) same++
        while (open.size > same) closing(open.removeAt(open.lastIndex))
        for (m in now.drop(same)) {
            html.append(when (m.style) {
                Style.LINK -> "<a target=\"_blank\" rel=\"noopener noreferrer nofollow\" href=\"${escapeAttribute(m.href!!)}\">"
                Style.BOLD -> "<strong>"; Style.CODE -> "<code>"; Style.ITALIC -> "<em>"
                Style.STRIKE -> "<s>"; Style.UNDERLINE -> "<u>"; Style.HIGHLIGHT -> "<mark>"
            })
            open += m
        }
        html.append(escapeHtml(text.substring(a, b)).replace("\n", "<br dir=\"auto\">"))
    }
    while (open.isNotEmpty()) closing(open.removeAt(open.lastIndex))
}

/** Whether two bodies say the same, leaving out what older versions of the web editor did not write. */
fun sameHtml(a: String, b: String): Boolean = essence(a) == essence(b)

private val EXTRA = setOf("dir", "target", "rel", "class", "checked", "data-type")
private fun essence(html: String): List<Any> {
    val out = mutableListOf<Any>()
    for (t in tokens(html)) when (t) {
        is Token.Open -> if (t.name !in setOf("label", "input", "span")) {
            out += t.name to (t.attributes - EXTRA).mapValues { it.value.replace(" ", "").removeSuffix(";") } +
                (if (t.name == "code") mapOf("class" to (t.attributes["class"] ?: "")) else mapOf("type" to (t.attributes["data-type"] ?: "")))
        }
        is Token.Close -> if (t.name !in setOf("label", "input", "span")) out += "/" + t.name
        is Token.Text -> if (out.lastOrNull() is Token.Text) out[out.lastIndex] = Token.Text((out.last() as Token.Text).text + t.text) else out += t
    }
    return out
}
