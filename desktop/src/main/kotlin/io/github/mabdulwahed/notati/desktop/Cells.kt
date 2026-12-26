package io.github.mabdulwahed.notati.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.github.mabdulwahed.notati.text.*

/** Writing in the cells of a note's tables. The cell that is open has a field over it, which has its text and a cursor of its own. */
class Cells(private val editing: Editing) {
    private var at by mutableStateOf<Cell?>(null)
    /** For the page, which gives the keys back to the text when it closes. */
    internal var wasOpen = false
    private var typed by mutableStateOf(TextFieldValue())

    private fun has(c: Cell) = editing.doc.table(c.table)?.let { c.row < it.rows.size && c.column < it.columns } == true
    /** Null too for one that is gone, as after undoing. */
    val open: Cell? get() = at?.takeIf(::has)
    val table: Table? get() = open?.let { editing.doc.table(it.table) }

    /** What the field shows. The text is always that of the note. */
    val field: TextFieldValue get() {
        val c = open ?: return typed
        val text = table!!.rows[c.row][c.column]
        return if (text == typed.text) typed else TextFieldValue(text, TextRange(text.length))
    }
    fun write(value: TextFieldValue) {
        val c = open ?: return
        val text = value.text.replace("\r", "").replace(ATOM.toString(), "")
        typed = if (text == value.text) value else TextFieldValue(text, TextRange(text.length))
        editing.writeCell(c, text)
    }
    /** Puts letters in the place of what is selected in the cell. */
    fun put(text: String) = field.let { f ->
        val (a, b) = f.selection.min to f.selection.max
        write(TextFieldValue(f.text.replaceRange(a, b, text), TextRange(a + text.length)))
    }
    val selected get() = field.let { it.text.substring(it.selection.min, it.selection.max) }

    fun open(cell: Cell, place: Int? = null) {
        if (editing.readOnly || !has(cell)) return
        val text = editing.doc.table(cell.table)!!.rows[cell.row][cell.column]
        typed = TextFieldValue(text, TextRange((place ?: text.length).coerceIn(0, text.length)))
        at = cell
    }
    fun close() { at = null }

    /** Goes on in the text, before the table or after it. */
    fun leave(after: Boolean) {
        val line = open?.let { c -> editing.doc.lines.indexOfFirst { it.table?.id == c.table } } ?: return close()
        editing.leaveTable(line, after)
    }

    /** The next cell or the one before. After the last one comes a new row with `grow`, and the text without. */
    fun step(by: Int, grow: Boolean = false) {
        val (c, t) = (open ?: return) to table!!
        val to = c.row * t.columns + c.column + by
        when {
            to in 0 until t.rows.size * t.columns -> open(Cell(c.table, to / t.columns, to % t.columns), if (grow || by < 0) null else 0)
            !grow -> leave(by > 0)
            by > 0 -> addRow(c.row + 1, 0)
        }
    }
    /** The cell above or below. After the last one comes a new row with `grow`, and the text without. */
    fun stepRow(by: Int, grow: Boolean = false) {
        val (c, t) = (open ?: return) to table!!
        if (c.row + by in t.rows.indices) open(c.copy(row = c.row + by)) else if (grow) addRow(c.row + 1) else leave(by > 0)
    }

    private fun change(to: Cell, how: (Table) -> Table) {
        val c = open ?: return
        editing.changeInPlace { it.changeTable(c.table, how) }
        open(to)
    }
    fun addRow(row: Int, column: Int = open?.column ?: 0) { open?.let { c -> change(Cell(c.table, row, column)) { it.addRow(row) } } }
    fun addColumn(column: Int) { open?.let { c -> change(c.copy(column = column)) { it.addColumn(column) } } }
    fun setHeader(on: Boolean) { open?.let { c -> change(c) { it.copy(header = on) } } }
    /** The last row or column goes with the table. */
    fun removeRow() { open?.let { c -> if (table!!.rows.size > 1) change(c.copy(row = c.row.coerceAtMost(table!!.rows.size - 2))) { it.withoutRow(c.row) } } }
    fun removeColumn() { open?.let { c -> if (table!!.columns > 1) change(c.copy(column = c.column.coerceAtMost(table!!.columns - 2))) { it.withoutColumn(c.column) } } }
    fun removeTable() {
        val c = open ?: return
        val start = editing.doc.lines.indexOfFirst { it.table?.id == c.table }.let(editing.doc::startOf)
        close()
        editing.edit { d, _, _ -> Edited(d.withoutTable(c.table), start) }
    }

    /** Puts an empty table in the text, and starts to write in it. */
    fun insertTable() {
        if (editing.readOnly) return
        val table = Table(newId(), List(3) { List(3) { "" } })
        editing.edit { d, _, b -> d.insertTable(table, b) }
        open(Cell(table.id, 0, 0))
    }
}
