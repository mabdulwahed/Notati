package io.github.mabdulwahed.notati.editor

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.ReplacementSpan
import io.github.mabdulwahed.notati.text.Table

/**
 * A table laid out in the width of a page. Columns share that width, a column with longer text takes more, and rows are as high as their text.
 * A table that needs more is wider than the page and can be moved sideways, except on paper, where its columns become narrower.
 */
class TableGrid(val table: Table, val width: Int, val rtl: Boolean, private val colors: EditorColors, private val dp: Float, onPaper: Boolean, private val paintOf: (String, Boolean) -> TextPaint) {
    private val columns: FloatArray
    private val starts: FloatArray
    private val cells: List<List<StaticLayout>>
    private val tops: IntArray
    private val pad = PAD * dp
    private val lowest = (if (onPaper) 34 else 48) * dp

    init {
        val wanted = FloatArray(table.columns) { c ->
            table.rows.withIndex().maxOf { (r, row) -> Layout.getDesiredWidth(row[c].ifEmpty { " " }, paintOf(row[c], isHead(r))) }.plus(2 * pad + 2 * dp).coerceIn(64 * dp, 240 * dp)
        }
        val even = width.toFloat() / wanted.size
        val sum = wanted.sum()
        columns = when {
            wanted.all { it <= even } -> FloatArray(wanted.size) { even }
            sum <= width -> FloatArray(wanted.size) { wanted[it] + (width - sum) / wanted.size }
            onPaper -> FloatArray(wanted.size) { wanted[it] * width / sum }
            else -> wanted
        }
        starts = FloatArray(columns.size + 1).also { for (c in columns.indices) it[c + 1] = it[c] + columns[c] }
        cells = table.rows.mapIndexed { r, row -> row.mapIndexed { c, text ->
            StaticLayout.Builder.obtain(text, 0, text.length, paintOf(text, isHead(r)), maxOf(1, (columns[c] - 2 * pad).toInt()))
                .setTextDirection(if (rtl) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR).setIncludePad(false).setUseLineSpacingFromFallbacks(true).build()
        } }
        tops = IntArray(table.rows.size + 1)
        for ((r, row) in cells.withIndex()) tops[r + 1] = tops[r] + maxOf(lowest, row.withIndex().maxOf { (i, cell) -> insetOf(r, i) + cell.height } + space(row)).toInt()
    }

    private fun isHead(row: Int) = table.header && row == 0
    /** One row of letters is in the middle of the lowest cell. */
    private fun space(row: List<StaticLayout>) = maxOf(pad * .7f, (lowest - row.maxOf { it.getLineBottom(0) }) / 2)
    /** How far below the top of its cell a text starts. The first letters of a row stand on one line, in whatever script they are. */
    fun insetOf(row: Int, column: Int) = cells[row].let { all -> space(all) + all.maxOf { it.getLineBaseline(0) } - all[column].getLineBaseline(0) }

    val height get() = tops.last()
    private val total get() = starts.last()
    /** How far it can be moved sideways. */
    val reach get() = maxOf(0f, total - width)
    /** Where its rows end. */
    val ends get() = tops.drop(1)

    private fun origin(moved: Float) = if (rtl) width - total + moved else -moved

    /** The place of a cell when the table has been moved by so much. */
    fun cell(row: Int, column: Int, moved: Float): RectF {
        val left = origin(moved) + if (rtl) total - starts[column + 1] else starts[column]
        return RectF(left, tops[row].toFloat(), left + columns[column], tops[row + 1].toFloat())
    }

    fun cellAt(x: Float, y: Float, moved: Float): Pair<Int, Int>? {
        val along = (x - origin(moved)).let { if (rtl) total - it else it }
        if (y < 0 || y >= height || along < 0 || along >= total) return null
        return (tops.indexOfLast { it <= y }) to starts.indexOfLast { it <= along }.coerceAtMost(columns.lastIndex)
    }

    /** How far it has to be moved for all of a cell to be seen. */
    fun toShow(column: Int, moved: Float): Float {
        val (from, to) = starts[column] to starts[column + 1]
        return (if (from < moved) from else if (to > moved + width) to - width else moved).coerceIn(0f, reach)
    }

    /** `open` is the cell that is being written in, whose text is shown by a field over it. A wide table goes on by `beyond` over the edges of the text. */
    fun draw(c: Canvas, moved: Float, open: Pair<Int, Int>?, beyond: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val half = dp / 2
        val from = origin(moved)
        val box = RectF(from + half, half, from + total - half, height - half)
        val corner = 12 * dp
        val edge = if (reach > 0) beyond else 0f
        c.save()
        c.clipRect(-edge, 0f, width + edge, height.toFloat())
        c.save()
        c.clipPath(Path().apply { addRoundRect(box, corner, corner, Path.Direction.CW) })
        if (table.header) { paint.color = colors.code; c.drawRect(box.left, 0f, box.right, tops[1].toFloat(), paint) }
        // Seen on the colour of any note
        paint.color = (colors.faint and 0xffffff) or 0x60000000; paint.strokeWidth = dp
        for (r in 1 until tops.lastIndex) c.drawLine(box.left, tops[r].toFloat(), box.right, tops[r].toFloat(), paint)
        for (i in 1 until starts.lastIndex) { val x = from + if (rtl) total - starts[i] else starts[i]; c.drawLine(x, 0f, x, height.toFloat(), paint) }
        for ((r, row) in cells.withIndex()) for ((i, cell) in row.withIndex()) {
            if (open == r to i || cell.text.isEmpty()) continue
            val at = cell(r, i, moved)
            if (at.right < -edge || at.left > width + edge) continue
            c.save(); c.translate(at.left + pad, at.top + insetOf(r, i)); cell.draw(c); c.restore()
        }
        c.restore()
        paint.style = Paint.Style.STROKE
        c.drawRoundRect(box, corner, corner, paint)
        if (open != null) {
            val at = cell(open.first, open.second, moved)
            paint.style = Paint.Style.FILL; paint.color = (colors.fill and 0xffffff) or 0x22000000
            c.drawRect(at, paint)
            paint.style = Paint.Style.STROKE; paint.color = colors.fill; paint.strokeWidth = 2 * dp
            at.inset(dp, dp)
            c.drawRoundRect(at, 3 * dp, 3 * dp, paint)
        }
        c.restore()
    }

    companion object { const val PAD = 12 }
}

/** Keeps room in the text for a table. The page draws it, as Android would not draw this line again when the table is moved. */
class TableSpan(val grid: TableGrid, dp: Float) : ReplacementSpan() {
    private val gap = (6 * dp).toInt()
    override fun getSize(p: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        fm?.apply { ascent = -grid.height - gap; top = ascent; descent = gap; bottom = gap }
        return grid.width
    }
    override fun draw(c: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, p: Paint) = Unit
}
