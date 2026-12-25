package io.github.mabdulwahed.notati.editor

import android.annotation.SuppressLint
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import io.github.mabdulwahed.notati.text.Edited
import io.github.mabdulwahed.notati.text.Table
import io.github.mabdulwahed.notati.text.changeTable
import io.github.mabdulwahed.notati.text.table
import io.github.mabdulwahed.notati.text.withoutTable

/** A cell of a table in a note. */
data class Cell(val table: Int, val row: Int, val column: Int)

/** Holds the text of a note, and a field that lies over the cell of a table that is being written in. */
@SuppressLint("ViewConstructor")
class CellEditor(context: Context, private val body: NoteEditText, private val rtl: Boolean) : FrameLayout(context) {
    var cell: Cell? = null
        private set
    var onCell: (Cell?) -> Unit = {}
    var onFocus: () -> Unit = {}
    private var own = false

    val field = @SuppressLint("AppCompatCustomView") object : EditText(context) {
        override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
            if (code == KeyEvent.KEYCODE_TAB) { step(if (event.isShiftPressed) -1 else 1); return true }
            if (code == KeyEvent.KEYCODE_Z && event.isCtrlPressed) { if (event.isShiftPressed) body.redo() else body.undo(); return true }
            return super.onKeyDown(code, event)
        }
        /** Undoing goes over the whole note, not only over the letters of this field. */
        override fun onTextContextMenuItem(id: Int) = when (id) {
            android.R.id.undo -> { body.undo(); true }
            android.R.id.redo -> { body.redo(); true }
            android.R.id.paste -> super.onTextContextMenuItem(android.R.id.pasteAsPlainText)
            else -> super.onTextContextMenuItem(id)
        }
    }

    init {
        clipChildren = false
        addView(body, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        field.apply {
            background = null
            includeFontPadding = false
            gravity = Gravity.START or Gravity.TOP
            textDirection = if (rtl) View.TEXT_DIRECTION_FIRST_STRONG_RTL else View.TEXT_DIRECTION_FIRST_STRONG_LTR
            highlightColor = body.highlightColor
            // The keyboard has a key for the next cell where a text of more lines has one for a new line.
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            setHorizontallyScrolling(false); maxLines = Int.MAX_VALUE
            imeOptions = EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOnEditorActionListener { _, _, _ -> next(); true }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable) {
                    val at = cell ?: return
                    if (own) return
                    own = true
                    dress(at)
                    body.writeCell(at, s.toString().replace(io.github.mabdulwahed.notati.text.ATOM.toString(), ""))
                    own = false
                    requestLayout()
                }
            })
            setOnFocusChangeListener { _, focused -> if (!focused) close(); onFocus() }
            visibility = GONE
        }
        addView(field, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        body.onOpenCell = ::open
        body.onShown = ::follow
    }

    /** The table that is being written in. */
    val table get() = cell?.let(::table)
    private fun table(of: Cell): Table? = body.doc.table(of.table)?.takeIf { of.row < it.rows.size && of.column < it.columns }

    fun open(at: Cell) = open(at, true)
    private fun open(at: Cell, keyboard: Boolean) {
        val table = table(at) ?: return
        cell = at
        own = true
        field.setText(table.rows[at.row][at.column])
        field.setSelection(field.text.length)
        own = false
        dress(at)
        field.visibility = VISIBLE
        body.openCell = at
        requestLayout()
        field.requestFocus()
        if (keyboard) post { context.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0) }
        post { field.requestRectangleOnScreen(android.graphics.Rect(0, 0, field.width, field.height + (60 * resources.displayMetrics.density).toInt())) }
        onCell(at)
    }

    fun close() {
        if (cell == null) return
        cell = null
        body.openCell = null
        // Focus rests on the page. Hiding the field would give it to the title.
        if (field.isFocused) (parent as? View)?.requestFocus()
        field.visibility = GONE
        onCell(null)
    }

    /** The letters look as they do in the table. */
    private fun dress(at: Cell) {
        val paint = body.cellPaint(field.text.toString(), at.row == 0 && table(at)?.header == true)
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX, paint.textSize)
        field.setTextColor(paint.color)
        if (field.typeface != paint.typeface) field.typeface = paint.typeface
    }

    /** The text has changed: by this field, or by undoing, when the cell can be gone. */
    private fun follow() {
        val at = cell ?: return
        if (own) return
        val table = table(at) ?: return close()
        val text = table.rows[at.row][at.column]
        if (text != field.text.toString()) { own = true; field.setText(text); field.setSelection(text.length); own = false }
        dress(at)
        requestLayout()
    }

    // ---- What the bar over the keyboard does ----

    fun canStep(by: Int): Boolean { val at = cell ?: return false; val t = table(at) ?: return false; return at.row * t.columns + at.column + by in 0 until t.rows.size * t.columns }
    fun step(by: Int) {
        val at = cell ?: return
        if (!canStep(by)) return
        val to = table(at)!!.columns.let { n -> (at.row * n + at.column + by).let { Cell(at.table, it / n, it % n) } }
        open(to, false)
    }
    /** The next cell, in a new row after the last one. */
    private fun next() { if (canStep(1)) step(1) else cell?.let { addRow(it.row + 1, 0) } }

    private fun change(to: Cell, how: (Table) -> Table) {
        val at = cell ?: return
        own = true
        body.editDoc { it.changeTable(at.table, how) }
        own = false
        open(to, false)
    }
    fun addRow(at: Int, column: Int = cell?.column ?: 0) = cell?.let { c -> change(Cell(c.table, at, column)) { it.addRow(at) } }
    fun addColumn(at: Int) = cell?.let { c -> change(Cell(c.table, c.row, at)) { it.addColumn(at) } }
    fun setHeader(on: Boolean) = cell?.let { c -> change(c) { it.copy(header = on) } }
    fun removeRow() = cell?.let { c -> change(c.copy(row = maxOf(0, c.row.coerceAtMost(body.doc.table(c.table)!!.rows.size - 2)))) { it.withoutRow(c.row) } }
    fun removeColumn() = cell?.let { c -> change(c.copy(column = maxOf(0, c.column.coerceAtMost(body.doc.table(c.table)!!.columns - 2)))) { it.withoutColumn(c.column) } }
    fun removeTable() { val id = cell?.table ?: return; close(); body.edit { d, a, _ -> Edited(d.withoutTable(id), a) } }

    override fun onMeasure(width: Int, height: Int) {
        super.onMeasure(width, height)
        val place = cell?.let(body::placeOf) ?: return
        val (box, inset) = place
        val side = (TableGrid.PAD * resources.displayMetrics.density).toInt()
        field.setPadding(side, inset.toInt(), side, 0)
        field.measure(MeasureSpec.makeMeasureSpec(box.width().toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(box.height().toInt(), MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        body.layout(0, 0, body.measuredWidth, body.measuredHeight)
        val (box, _) = cell?.let(body::placeOf) ?: return
        field.layout(box.left.toInt(), box.top.toInt(), box.left.toInt() + field.measuredWidth, box.top.toInt() + field.measuredHeight)
        // A wide table can be moved until the cell is out of the page.
        field.clipBounds = android.graphics.Rect((-body.beyond - box.left).toInt(), 0, (measuredWidth + body.beyond - box.left).toInt(), field.measuredHeight)
    }
}
