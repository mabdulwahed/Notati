package io.github.mabdulwahed.notati.desktop

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.text.*
import java.text.BreakIterator
import kotlin.math.abs
import kotlin.math.roundToInt

private const val SIZE = 17f
/** In dp, as in the Android app. */
private const val MARKER_WIDTH = 32

sealed interface Marker {
    data object Bullet : Marker
    data class Number(val text: String) : Marker
    data class Check(val done: Boolean) : Marker
    data class Fold(val open: Boolean) : Marker
}

/** How a line looks beside its letters. `indent` and `bars` are in dp, from the side where the line starts. */
data class Look(val indent: Int, val marker: Marker?, val bars: List<Int>, val folded: Boolean, val done: Boolean, val rtl: Boolean)

/** What a line shows. One with the same words and look as before is not measured again. */
private data class Key(val text: String, val kind: Kind, val level: Int, val done: Boolean, val rtl: Boolean, val align: String?, val marks: List<Mark>, val width: Int)

class Cell(val text: TextLayoutResult, val at: Rect)

class Row(val look: Look, val top: Float, val height: Float, val left: Float, val width: Float, val text: TextLayoutResult?, val picture: ImageBitmap?, val cells: List<Cell>) {
    val bottom get() = top + height
}

/** What is under the mouse. */
sealed interface Spot {
    data class Check(val line: Int) : Spot
    data class Fold(val line: Int) : Spot
    data class Atom(val line: Int) : Spot
    data class Letters(val at: Int, val link: Mark?) : Spot
}

/**
 * A note laid out for a width: every line of it is measured by itself, one under the other. It knows where each letter is, and draws them.
 */
class Page private constructor(
    val doc: Doc, private val rows: List<Row>, val height: Float, private val width: Int, private val colors: Colors, private val letters: Letters, private val density: Density,
    private val measurer: TextMeasurer, private val measured: Map<Key, TextLayoutResult>,
) {
    private val dp = density.density

    companion object {
        fun of(doc: Doc, width: Int, colors: Colors, letters: Letters, density: Density, measurer: TextMeasurer, pictureOf: (String) -> ImageBitmap?, before: Page? = null): Page {
            val old = before?.takeIf { it.colors == colors && it.letters == letters && it.density == density && it.measurer === measurer }?.measured.orEmpty()
            val measured = HashMap<Key, TextLayoutResult>()
            val dp = density.density
            val marks = arrayOfNulls<MutableList<Mark>>(doc.lines.size)
            for (m in doc.marks + doc.addresses) for (i in doc.lineAt(m.start)..doc.lineAt(m.end)) {
                val from = doc.startOf(i)
                val (a, b) = maxOf(m.start, from) to minOf(m.end, doc.endOf(i))
                if (a < b) (marks[i] ?: mutableListOf<Mark>().also { marks[i] = it }) += m.copy(start = a - from, end = b - from)
            }
            var rtl = letters.rtl
            var y = 0f
            val rows = doc.lines.mapIndexed { i, line ->
                val words = doc.textOf(i)
                words.firstNotNullOfOrNull(::isRtl)?.let { rtl = it }
                val look = lookOf(doc, i, rtl)
                if (look.folded) return@mapIndexed Row(look, y, 0f, 0f, 0f, null, null, emptyList())
                val gap = when { line.joined || i == 0 -> 0f; line.kind == Kind.HEADING -> 10f; line.kind == Kind.CODE -> 6f; line.item != null || line.kind == Kind.SUMMARY -> 1f; else -> 3f } * dp
                y += gap
                val room = maxOf(1, (width - look.indent * dp).toInt())
                val left = if (rtl) 0f else look.indent * dp
                val row = when (line.kind) {
                    Kind.RULE -> Row(look, y, 24 * dp, left, room.toFloat(), null, null, emptyList())
                    Kind.ATTACHMENT -> {
                        val picture = pictureOf(line.attachment!!)
                        val full = picture?.let { minOf(room.toFloat(), it.width * dp, 520 * dp * it.width / it.height) } ?: room.toFloat()
                        val high = picture?.let { full * it.height / it.width } ?: (120 * dp)
                        Row(look, y, high + 12 * dp, if (rtl) left + room - full else left, full, null, picture, emptyList())
                    }
                    Kind.TABLE -> table(line.table!!, look, y, left, room, colors, letters, density, measurer)
                    else -> {
                        val key = Key(words, line.kind, line.level, look.done, rtl, line.align, marks[i].orEmpty(), room)
                        val text = measured[key] ?: old[key] ?: measurer.measure(lettersOf(key, colors, letters), styleOf(key, colors, letters), constraints = Constraints.fixedWidth(room), density = density)
                        measured[key] = text
                        Row(look, y, text.size.height.toFloat(), left, room.toFloat(), text, null, emptyList())
                    }
                }
                y += row.height
                row
            }
            return Page(doc, rows, y, width, colors, letters, density, measurer, measured)
        }

        private fun lookOf(doc: Doc, i: Int, rtl: Boolean): Look {
            val line = doc.lines[i]
            var indent = 0
            val bars = mutableListOf<Int>()
            for (box in line.path) when (box) {
                is Quote -> { bars += indent; indent += 18 }
                is Item -> indent += MARKER_WIDTH
                is SectionBody -> indent += 10
                else -> Unit
            }
            val marker = when {
                line.kind == Kind.SUMMARY && !line.joined -> Marker.Fold((line.path.last() as Section).open)
                line.joined || !doc.startsItem(i) -> null
                else -> when (line.listKind()) {
                    ListKind.BULLETS -> Marker.Bullet
                    ListKind.NUMBERS -> Marker.Number("${doc.number(i)}.")
                    ListKind.TASKS -> Marker.Check(line.item!!.checked == true)
                    null -> null
                }
            }
            if (line.kind == Kind.SUMMARY) indent += MARKER_WIDTH - 6
            if (line.kind == Kind.CODE) indent += 12
            return Look(indent, marker, bars, doc.isFolded(i), line.item?.checked == true, rtl)
        }

        private fun sizeOf(key: Key, letters: Letters) = SIZE * letters.scale(key.rtl) * when (key.kind) { Kind.HEADING -> when (key.level) { 1 -> 1.45f; 2 -> 1.2f; else -> 1.08f }; Kind.CODE -> .88f; else -> 1f }

        private fun styleOf(key: Key, colors: Colors, letters: Letters) = TextStyle(
            color = if (key.done) colors.muted else colors.text, fontSize = sizeOf(key, letters).sp, lineHeight = (sizeOf(key, letters) * 1.65f).sp,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            fontFamily = if (key.kind == Kind.CODE) FontFamily.Monospace else letters.latin, fontWeight = if (key.kind == Kind.HEADING || key.kind == Kind.SUMMARY) FontWeight.Bold else FontWeight.Normal,
            textDirection = if (key.rtl) TextDirection.Rtl else TextDirection.Ltr,
            textAlign = when (key.align) { "center" -> TextAlign.Center; "left" -> TextAlign.Left; "right" -> TextAlign.Right; else -> if (key.rtl) TextAlign.Right else TextAlign.Left },
        )

        /** Each run of letters with the same marks gets one style that has all of them, as a second underline would replace a line through. */
        private fun lettersOf(key: Key, colors: Colors, letters: Letters): AnnotatedString {
            val spans = mutableListOf<AnnotatedString.Range<SpanStyle>>()
            val cuts = (key.marks.flatMap { listOf(it.start, it.end) } + 0 + key.text.length).distinct().sorted()
            for ((a, b) in cuts.zipWithNext()) {
                val here = key.marks.filter { it.start <= a && it.end >= b }
                val styles = here.map { it.style }.toSet()
                if (styles.isEmpty() && !key.done) continue
                val lines = buildList {
                    if (Style.UNDERLINE in styles || here.any { it.style == Style.LINK && it.noteId == null }) add(TextDecoration.Underline)
                    if (Style.STRIKE in styles || key.done) add(TextDecoration.LineThrough)
                }
                spans += AnnotatedString.Range(SpanStyle(
                    color = if (Style.LINK in styles && !key.done) colors.accent else Color.Unspecified,
                    fontWeight = if (Style.BOLD in styles) FontWeight.Bold else null,
                    // Arabic fonts have no italic letters of their own.
                    fontStyle = if (Style.ITALIC in styles) FontStyle.Italic else null, fontSynthesis = FontSynthesis.All,
                    background = if (Style.HIGHLIGHT in styles) colors.highlight else if (Style.CODE in styles) colors.code else Color.Unspecified,
                    textDecoration = if (lines.isEmpty()) null else TextDecoration.combine(lines),
                ), a, b)
            }
            if (key.kind != Kind.CODE && letters.look.paired) for (part in arabicParts(key.text)) spans += AnnotatedString.Range(SpanStyle(fontFamily = letters.arabic), part.first, part.last + 1)
            for (m in key.marks) if (m.style == Style.CODE) spans += AnnotatedString.Range(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = (sizeOf(key, letters) * .9f).sp), m.start, m.end)
            return AnnotatedString(key.text, spans)
        }

        /** Shown, and not yet written in. */
        private fun table(table: Table, look: Look, y: Float, left: Float, room: Int, colors: Colors, letters: Letters, density: Density, measurer: TextMeasurer): Row {
            val dp = density.density
            val across = look.rtl
            val wide = room.toFloat() / table.columns
            val cells = mutableListOf<Cell>()
            var top = 6 * dp
            for ((r, texts) in table.rows.withIndex()) {
                val layouts = texts.map { t ->
                    val key = Key(t, Kind.PARAGRAPH, 0, false, t.firstNotNullOfOrNull(::isRtl) ?: across, null, emptyList(), 0)
                    measurer.measure(lettersOf(key, colors, letters), styleOf(key, colors, letters).copy(fontSize = (16 * letters.scale(key.rtl)).sp, fontWeight = if (table.header && r == 0) FontWeight.SemiBold else FontWeight.Normal), constraints = Constraints.fixedWidth(maxOf(1, (wide - 20 * dp).toInt())), density = density)
                }
                val high = layouts.maxOf { it.size.height } + 12 * dp
                layouts.forEachIndexed { c, text -> cells += Cell(text, Rect(Offset(if (across) room - (c + 1) * wide else c * wide, top), Size(wide, high))) }
                top += high
            }
            return Row(look, y, top + 6 * dp, left, room.toFloat(), null, null, cells)
        }
    }

    // ---- Where things are ----

    /** Where the cursor is drawn before the letter at `p`. */
    fun cursorAt(p: Int): Rect {
        val i = doc.lineAt(p)
        val row = rows[i]
        val text = row.text
        if (text == null) {
            val atStart = p == doc.startOf(i)
            val x = if (atStart == row.look.rtl) row.left + row.width + 2 * dp else row.left - 2 * dp
            return Rect(x, row.top + 6 * dp, x, maxOf(row.top + 7 * dp, row.bottom - 6 * dp))
        }
        val at = text.getCursorRect(p - doc.startOf(i)).translate(row.left, row.top)
        val high = text.layoutInput.style.fontSize.value * density.fontScale * dp * 1.3f
        return Rect(at.left, at.center.y - high / 2, at.left, at.center.y + high / 2)
    }

    fun isRtl(p: Int) = rows[doc.lineAt(p)].look.rtl

    private fun rowAt(y: Float) = rows.indices.lastOrNull { !rows[it].look.folded && rows[it].top <= y } ?: rows.indices.first { !rows[it].look.folded }

    /**
     * The place nearest to a point. `seen` is for a click: it takes the place whose cursor is drawn there, as where Arabic and English meet one
     * place has two sides. A drag takes the side of the letter under the mouse, so that the selection has the letters it passed over.
     */
    fun offsetAt(x: Float, y: Float, seen: Boolean = true): Int {
        val i = rowAt(y)
        val row = rows[i]
        val from = doc.startOf(i)
        val text = row.text ?: return from + if ((x < row.left + row.width / 2) == row.look.rtl) 1 else 0
        return from + placeIn(text, doc.textOf(i), x - row.left, text.getLineForVerticalPosition((y - row.top).coerceIn(0f, row.height - 1)), row.look.rtl, seen)
    }

    /** Compose's own answer is a letter off inside English words in an Arabic line, and the other way round. */
    private fun placeIn(text: TextLayoutResult, words: String, x: Float, row: Int, rtl: Boolean, seen: Boolean): Int {
        val start = text.getLineStart(row)
        val end = if (row == text.lineCount - 1) words.length else text.getLineEnd(row, visibleEnd = true)
        if (start >= end) return start
        val letters = BreakIterator.getCharacterInstance().apply { setText(words) }
        val places = generateSequence(start) { at -> letters.following(at).takeIf { it != BreakIterator.DONE && it <= end } }.takeWhile { it <= end }.toList()
        val boxes = places.dropLast(1).map { text.getBoundingBox(it) }
        if (boxes.isEmpty()) return start
        if (x < boxes.minOf { it.left }) return if (rtl) end else start
        if (x > boxes.maxOf { it.right }) return if (rtl) start else end
        val under = boxes.indices.firstOrNull { x >= boxes[it].left && x < boxes[it].right } ?: boxes.indices.minBy { minOf(abs(x - boxes[it].left), abs(x - boxes[it].right)) }
        val box = boxes[under]
        val before = (x < box.center.x) == (text.getBidiRunDirection(places[under]) == ResolvedTextDirection.Ltr)
        val side = places[if (before) under else under + 1]
        if (!seen || abs(text.getCursorRect(side).left - x) <= box.width / 2 + 1) return side
        return places.minBy { abs(text.getCursorRect(it).left - x) }
    }

    /** The place a row above (-1) or below (1), or null past the first and the last. */
    fun step(p: Int, way: Int, x: Float): Int? {
        val i = doc.lineAt(p)
        val row = rows[i]
        row.text?.let { text ->
            val at = text.getLineForOffset(p - doc.startOf(i)) + way
            if (at in 0 until text.lineCount) return offsetAt(x, row.top + (text.getLineTop(at) + text.getLineBottom(at)) / 2)
        }
        val next = (if (way < 0) i - 1 downTo 0 else i + 1..rows.lastIndex).firstOrNull { !rows[it].look.folded } ?: return null
        val text = rows[next].text ?: return offsetAt(x, rows[next].top + 1)
        val at = if (way < 0) text.lineCount - 1 else 0
        return offsetAt(x, rows[next].top + (text.getLineTop(at) + text.getLineBottom(at)) / 2)
    }

    /** The start or end of the row that `p` is in. */
    fun rowEnd(p: Int, end: Boolean): Int {
        val i = doc.lineAt(p)
        val text = rows[i].text ?: return if (end) doc.endOf(i) else doc.startOf(i)
        val row = text.getLineForOffset(p - doc.startOf(i))
        return doc.startOf(i) + if (end) text.getLineEnd(row, visibleEnd = row < text.lineCount - 1) else text.getLineStart(row)
    }

    fun spotAt(x: Float, y: Float): Spot {
        val i = rowAt(y)
        val row = rows[i]
        val fromSide = (if (row.look.rtl) width - x else x) / dp
        if (row.look.marker != null && fromSide.toInt() in row.look.indent - MARKER_WIDTH - 4..row.look.indent - 2 && y <= row.top + 32 * dp && y >= row.top) when (row.look.marker) {
            is Marker.Check -> return Spot.Check(i)
            is Marker.Fold -> return Spot.Fold(i)
            else -> Unit
        }
        if (row.text == null) { if (y < row.bottom && x in row.left..row.left + row.width) return Spot.Atom(i) else return Spot.Letters(offsetAt(x, y), null) }
        val at = offsetAt(x, y)
        val link = (doc.marks + doc.addresses).find { it.style == Style.LINK && it.start <= at && it.end >= at }?.takeIf { m ->
            val from = doc.startOf(i)
            val (a, b) = maxOf(m.start, from) - from to minOf(m.end, doc.endOf(i)) - from
            a < b && Offset(x - row.left, y - row.top).let { place -> (a until b).any { row.text.getBoundingBox(it).inflate(1f).contains(place) } }
        }
        return Spot.Letters(at, link)
    }

    // ---- Drawing ----

    fun DrawScope.draw(from: Float, to: Float, start: Int, end: Int, composing: IntRange?) {
        for ((i, row) in rows.withIndex()) {
            if (row.look.folded || row.bottom < from) continue
            if (row.top > to) break
            val (a, b) = doc.startOf(i) to doc.endOf(i)
            val line = doc.lines[i]
            val side = if (row.look.rtl) size.width else 0f
            val way = if (row.look.rtl) -1 else 1
            for (bar in row.look.bars) drawRect(colors.fill, Offset(side + way * (bar + 5) * dp - 1.5f * dp, row.top), Size(3 * dp, row.height + if (rows.getOrNull(i + 1)?.look?.bars?.contains(bar) == true) 4 * dp else 0f))
            if (line.kind == Kind.CODE) {
                val inset = (row.look.indent - 12) * dp
                drawRect(colors.code, Offset(if (row.look.rtl) 0f else inset, row.top), Size(size.width - inset, row.height))
            }
            row.look.marker?.let { marker(it, row, side + way * (row.look.indent - MARKER_WIDTH / 2f - 1) * dp, way) }
            val selected = start < end && start <= b && end >= a
            val text = row.text
            if (text != null) translate(row.left, row.top) {
                if (selected) {
                    val (x, y) = maxOf(start, a) - a to minOf(end, b) - a
                    if (x < y) drawPath(text.getPathForRange(x, y), colors.selection)
                    // The line break is selected too.
                    if (end > b) text.getCursorRect(b - a).let { r -> drawRect(colors.selection, Offset(if (row.look.rtl) r.left - 6 * dp else r.left, r.top), Size(6 * dp, r.height)) }
                }
                drawText(text)
                if (composing != null && composing.first >= a && composing.last <= b && composing.first < composing.last) drawPath(text.getPathForRange(composing.first - a, composing.last - a).let { p ->
                    val r = p.getBounds(); Path().apply { addRect(Rect(r.left, r.bottom - 5 * dp, r.right, r.bottom - 4 * dp)) }
                }, colors.accent)
            } else atom(line, row, selected && start <= a && end > a)
        }
    }

    private fun DrawScope.atom(line: Line, row: Row, selected: Boolean) {
        val box = Rect(row.left, row.top + 6 * dp, row.left + row.width, row.bottom - 6 * dp)
        val round = CornerRadius(14 * dp)
        when (line.kind) {
            Kind.RULE -> {
                if (selected) drawRect(colors.selection, box.topLeft, box.size)
                drawRect(colors.line, Offset(box.left, box.center.y - .75f * dp), Size(box.width, 1.5f * dp))
            }
            Kind.TABLE -> {
                for (cell in row.cells) {
                    val at = cell.at.translate(row.left, row.top)
                    if (selected) drawRect(colors.selection, at.topLeft, at.size)
                    drawRect(colors.line, at.topLeft, at.size, style = Stroke(dp))
                    drawText(cell.text, topLeft = at.topLeft + Offset(10 * dp, 6 * dp))
                }
            }
            else -> {
                val picture = row.picture
                if (picture == null) drawRoundRect(colors.code, box.topLeft, box.size, round)
                else clipPath(Path().apply { addRoundRect(RoundRect(box, round)) }) {
                    drawImage(picture, dstOffset = IntOffset(box.left.roundToInt(), box.top.roundToInt()), dstSize = IntSize(box.width.roundToInt(), box.height.roundToInt()), filterQuality = FilterQuality.High)
                }
                if (selected) drawRoundRect(colors.fill, box.topLeft, box.size, round, style = Stroke(3 * dp))
            }
        }
    }

    private fun DrawScope.marker(marker: Marker, row: Row, x: Float, way: Int) {
        val text = row.text ?: return
        val y = (text.getLineTop(0) + text.getLineBottom(0)) / 2 + row.top + dp
        when (marker) {
            Marker.Bullet -> drawCircle(colors.text, 2.8f * dp, Offset(x, y))
            is Marker.Number -> {
                val number = measurer.measure(marker.text, TextStyle(colors.muted, text.layoutInput.style.fontSize, fontFamily = letters.latin, textDirection = TextDirection.Ltr), density = this@Page.density)
                drawText(number, topLeft = Offset(x - number.size.width / 2f, row.top + text.getLineBaseline(0) - number.firstBaseline))
            }
            is Marker.Check -> {
                val r = 10.5f * dp
                if (marker.done) {
                    drawCircle(colors.fill, r, Offset(x, y))
                    drawPath(Path().apply { moveTo(x - 4.5f * dp, y + .5f * dp); lineTo(x - 1.2f * dp, y + 3.8f * dp); lineTo(x + 4.8f * dp, y - 3.6f * dp) }, colors.onFill, style = Stroke(2 * dp, cap = StrokeCap.Round, join = StrokeJoin.Round))
                } else drawCircle(colors.muted, r - .8f * dp, Offset(x, y), style = Stroke(1.6f * dp))
            }
            is Marker.Fold -> {
                val s = 4.5f * dp
                drawPath(Path().apply {
                    if (marker.open) { moveTo(x - s, y - s / 2); lineTo(x, y + s / 2); lineTo(x + s, y - s / 2) }
                    else { moveTo(x - way * s / 2, y - s); lineTo(x + way * s / 2, y); lineTo(x - way * s / 2, y + s) }
                }, colors.accent, style = Stroke(2.2f * dp, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
