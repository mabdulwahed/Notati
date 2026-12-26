package io.github.mabdulwahed.notati.desktop

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import io.github.mabdulwahed.notati.text.Table

/** A cell of a table in a note. */
data class Cell(val table: Int, val row: Int, val column: Int)

/** How far tables that are wider than the page are moved sideways. */
class Slides {
    private val moved = mutableStateMapOf<Int, Float>()
    fun of(grid: Grid) = (moved[grid.table.id] ?: 0f).coerceIn(0f, grid.reach)
    fun to(grid: Grid, by: Float) { moved[grid.table.id] = by.coerceIn(0f, grid.reach) }
}

/**
 * A table laid out in the width of a page, as in the Android app: columns share that width, a column with longer text takes more, and rows are
 * as high as their text. A table that needs more is wider than the page and can be moved sideways.
 */
class Grid(val table: Table, private val width: Int, private val rtl: Boolean, private val dp: Float, measure: (text: String, head: Boolean, width: Int?) -> TextLayoutResult) {
    private val pad = PAD * dp
    private val lowest = 40 * dp
    private val columns: List<Float>
    private val starts: List<Float>
    private val tops: List<Float>
    private val cells: List<List<TextLayoutResult>>

    init {
        val wanted = List(table.columns) { c -> table.rows.withIndex().maxOf { (r, row) -> measure(row[c], isHead(r), null).size.width }.plus(2 * pad + 2 * dp).coerceIn(64 * dp, 240 * dp) }
        val even = width.toFloat() / wanted.size
        val sum = wanted.sum()
        columns = if (wanted.all { it <= even }) wanted.map { even } else if (sum <= width) wanted.map { it + (width - sum) / wanted.size } else wanted
        starts = columns.runningFold(0f, Float::plus)
        cells = table.rows.mapIndexed { r, row -> row.mapIndexed { c, text -> measure(text, isHead(r), roomIn(c)) } }
        tops = cells.indices.runningFold(0f) { top, r -> top + maxOf(lowest, cells[r].indices.maxOf { insetOf(r, it) + cells[r][it].size.height } + space(cells[r])) }
    }

    private fun isHead(row: Int) = table.header && row == 0
    private fun roomIn(column: Int) = maxOf(1, (columns[column] - 2 * pad).toInt())
    /** One row of letters is in the middle of the lowest cell. */
    private fun space(row: List<TextLayoutResult>) = maxOf(6 * dp, (lowest - row.maxOf { it.getLineBottom(0) }) / 2)
    /** How far below the top of its cell a text starts. The first letters of a row stand on one line, in whatever script they are. */
    private fun insetOf(row: Int, column: Int) = cells[row].let { all -> space(all) + all.maxOf { it.firstBaseline } - all[column].firstBaseline }

    val height get() = tops.last()
    private val total get() = starts.last()
    /** How far it can be moved sideways. */
    val reach get() = maxOf(0f, total - width)

    private fun origin(moved: Float) = if (rtl) width - total + moved else -moved

    /** The place of a cell when the table has been moved by so much. */
    fun box(row: Int, column: Int, moved: Float): Rect {
        val left = origin(moved) + if (rtl) total - starts[column + 1] else starts[column]
        return Rect(left, tops[row], left + columns[column], tops[row + 1])
    }
    /** Where its letters are. */
    fun words(row: Int, column: Int, moved: Float) = box(row, column, moved).let { Rect(it.left + pad, it.top + insetOf(row, column), it.left + pad + roomIn(column), it.bottom) }
    fun textOf(row: Int, column: Int) = cells[row][column]

    fun cellAt(x: Float, y: Float, moved: Float): Pair<Int, Int>? {
        val along = (x - origin(moved)).let { if (rtl) total - it else it }
        if (y < 0 || y >= height || along < 0 || along >= total || x < 0 || x > width) return null
        return tops.indexOfLast { it <= y } to starts.indexOfLast { it <= along }.coerceAtMost(columns.lastIndex)
    }

    /** How far it has to be moved for all of a cell to be seen. */
    fun toShow(column: Int, moved: Float): Float {
        val (from, to) = starts[column] to starts[column + 1]
        return (if (from < moved) from else if (to > moved + width) to - width else moved).coerceIn(0f, reach)
    }

    /** The bar under a wide table, to move it by. */
    fun bar(moved: Float): Rect? {
        if (reach == 0f) return null
        val long = width * width / total
        val at = (width - long) * moved / reach
        val left = if (rtl) width - long - at else at
        return Rect(left, height + 5 * dp, left + long, height + 11 * dp)
    }
    /** How far the table goes when the bar goes by `x`. */
    fun slid(x: Float) = (if (rtl) -x else x) * reach / (width - width * width / total)

    /** `open` is the cell that is being written in, whose text is shown by a field over it. */
    fun DrawScope.draw(moved: Float, open: Cell?, selected: Boolean, colors: Colors) {
        val from = origin(moved)
        val half = dp / 2
        val frame = Path().apply { addRoundRect(RoundRect(Rect(from + half, half, from + total - half, height - half), CornerRadius(12 * dp))) }
        val lines = colors.muted.copy(alpha = .38f) // seen on the colour of any note
        clipRect(0f, 0f, width.toFloat(), height) {
            clipPath(frame) {
                if (table.header) drawRect(colors.code, Offset(from, 0f), Size(total, tops[1]))
                if (selected) drawRect(colors.selection, Offset(from, 0f), Size(total, height))
                for (top in tops.drop(1).dropLast(1)) drawLine(lines, Offset(from, top), Offset(from + total, top), dp)
                for (start in starts.drop(1).dropLast(1)) { val x = from + if (rtl) total - start else start; drawLine(lines, Offset(x, 0f), Offset(x, height), dp) }
                for ((r, row) in cells.withIndex()) for ((c, text) in row.withIndex()) {
                    if (open?.row == r && open.column == c) continue
                    val at = words(r, c, moved)
                    if (at.right >= 0 && at.left <= width) drawText(text, topLeft = at.topLeft)
                }
            }
            drawPath(frame, lines, style = Stroke(dp))
            if (open != null) {
                val at = box(open.row, open.column, moved)
                drawRect(colors.fill.copy(alpha = .13f), at.topLeft, at.size)
                val inner = at.deflate(dp)
                drawRoundRect(colors.fill, inner.topLeft, inner.size, CornerRadius(3 * dp), Stroke(2 * dp))
            }
        }
        bar(moved)?.let { drawRoundRect(colors.muted.copy(alpha = .4f), it.topLeft, it.size, CornerRadius(3 * dp)) }
    }

    companion object { const val PAD = 12 }
}
