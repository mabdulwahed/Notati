package io.github.mabdulwahed.notati.text

/** A table that has a line of its own. Its cells hold plain text, and every row has as many as the first. */
data class Table(val id: Int, val rows: List<List<String>>, val header: Boolean = true) {
    val columns get() = rows[0].size

    fun with(row: Int, column: Int, text: String) = copy(rows = rows.mapIndexed { r, cells -> if (r == row) cells.mapIndexed { c, old -> if (c == column) text else old } else cells })
    fun addRow(at: Int) = copy(rows = rows.take(at) + listOf(List(columns) { "" }) + rows.drop(at))
    fun addColumn(at: Int) = copy(rows = rows.map { it.take(at) + "" + it.drop(at) })
    fun withoutRow(at: Int) = copy(rows = rows.filterIndexed { r, _ -> r != at })
    fun withoutColumn(at: Int) = copy(rows = rows.map { it.filterIndexed { c, _ -> c != at } })

    /** What it says: a line for each row, with a tab between its cells. Empty ones are left out. */
    val text get() = rows.map { cells -> cells.map { it.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }.joinToString("\t") }.filter { it.isNotEmpty() }.joinToString("\n")

    /** The HTML that the web version's editor makes of a table. */
    internal fun write(html: StringBuilder) {
        html.append("<table dir=\"auto\"><tbody>")
        for ((r, cells) in rows.withIndex()) {
            val tag = if (header && r == 0) "th" else "td"
            html.append("<tr dir=\"auto\">")
            for (cell in cells) html.append("<$tag dir=\"auto\"><p dir=\"auto\">").append(escapeHtml(cell).replace("\n", "<br dir=\"auto\">")).append("</p></$tag>")
            html.append("</tr>")
        }
        html.append("</tbody></table>")
    }
}

/** Reads the tags inside a table. What a cell holds beside letters is left out. */
internal class TableReader {
    private val rows = mutableListOf<MutableList<String>>()
    private var cell: StringBuilder? = null
    private var heads = 0
    private var depth = 0 // of tables inside a cell, whose text goes on in it

    private fun endCell() { cell?.let { rows.last() += it.lines().joinToString("\n") { line -> line.trim() }.trim() }; cell = null }

    /** Returns whether the table goes on. */
    fun read(t: Token): Boolean {
        when (t) {
            is Token.Text -> cell?.append(t.text.replace(ATOM.toString(), "").replace(Regex("[ \t\r\n\u000c]+"), " "))
            is Token.Open -> when {
                t.name == "table" -> depth++
                depth > 0 -> Unit
                t.name == "tr" -> { endCell(); rows += mutableListOf<String>() }
                t.name == "th" || t.name == "td" -> { endCell(); if (rows.isEmpty()) rows += mutableListOf<String>(); cell = StringBuilder(); if (t.name == "th" && rows.size == 1) heads++ }
                t.name == "br" -> cell?.append('\n')
                t.name == "p" || t.name == "li" || t.name == "div" -> cell?.let { if (it.isNotBlank()) it.append('\n') }
            }
            is Token.Close -> when {
                t.name == "table" -> { if (depth == 0) { endCell(); return false }; depth-- }
                depth > 0 -> Unit
                t.name == "th" || t.name == "td" || t.name == "tr" -> endCell()
            }
        }
        return true
    }

    fun table(): Table? {
        endCell()
        val full = rows.filter { it.isNotEmpty() }
        val columns = full.maxOfOrNull { it.size } ?: return null
        return Table(newId(), full.map { it + List(columns - it.size) { "" } }, heads > 0 && heads == full[0].size)
    }
}

val Doc.tables: List<Table> get() = lines.mapNotNull { it.table }
fun Doc.table(id: Int) = lines.firstNotNullOfOrNull { l -> l.table?.takeIf { it.id == id } }

/** What is written on a line, also when that is a table. */
fun Doc.wordsOf(line: Int) = lines[line].table?.text ?: textOf(line)

/** The text with that of its tables. */
val Doc.words: String get() = if (tables.isEmpty()) text else lines.indices.joinToString("\n", transform = ::wordsOf)

fun Doc.insertTable(table: Table, at: Int) = insertAtoms(listOf(Line(Kind.TABLE, table = table)), at)

fun Doc.changeTable(id: Int, change: (Table) -> Table) = copy(lines = lines.map { l -> if (l.table?.id == id) l.copy(table = change(l.table)) else l })
