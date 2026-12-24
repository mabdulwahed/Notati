package io.github.mabdulwahed.notati.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.LeadingMarginSpan
import android.text.style.LineBackgroundSpan
import android.text.style.LineHeightSpan
import android.text.style.MetricAffectingSpan
import android.text.style.ReplacementSpan
import io.github.mabdulwahed.notati.text.Kind
import io.github.mabdulwahed.notati.text.Style
import kotlin.math.ceil

data class EditorColors(
    val text: Int, val faint: Int, val accent: Int, val fill: Int, val onFill: Int,
    val line: Int, val code: Int, val highlight: Int,
)

sealed interface Marker {
    data object Bullet : Marker
    data class Number(val text: String) : Marker
    data class Check(val done: Boolean) : Marker
    data class Fold(val open: Boolean) : Marker
}

/** How a line looks. Two lines that look alike are equal, so a line is drawn again only when something about it changed. */
data class Look(
    val kind: Kind,
    val level: Int,
    /** In dp, from the side where the line starts. */
    val indent: Int,
    val marker: Marker?,
    val bars: List<Int>,
    val folded: Boolean,
    val done: Boolean,
    val rtl: Boolean,
    val align: Layout.Alignment?,
    val picture: String?,
    val pictureVersion: Int,
    val firstOfCode: Boolean,
    val lastOfCode: Boolean,
)

const val MARKER_WIDTH = 32

/** Draws what is around the letters of one line: its indent, bullet, number, box, quote bar and background. */
class LineSpan(val look: Look, private val colors: EditorColors, private val dp: Float, private val latin: Float) :
    MetricAffectingSpan(), LeadingMarginSpan, LineBackgroundSpan, LineHeightSpan {

    override fun updateMeasureState(p: TextPaint) = update(p)

    override fun updateDrawState(p: TextPaint) {
        update(p)
        if (look.folded) p.color = 0
        else if (look.done) { p.color = colors.faint; p.isStrikeThruText = true }
    }

    private fun update(p: TextPaint) {
        if (!look.rtl) p.textSize *= latin
        when {
            look.folded -> p.textSize = 1f
            look.kind == Kind.HEADING -> {
                p.textSize *= when (look.level) { 1 -> 1.45f; 2 -> 1.2f; else -> 1.08f }
                p.typeface = Typeface.create(p.typeface, Typeface.BOLD)
            }
            look.kind == Kind.SUMMARY -> p.typeface = Typeface.create(p.typeface, Typeface.BOLD)
            look.kind == Kind.CODE -> { p.typeface = Typeface.MONOSPACE; p.textSize *= .88f }
        }
    }

    /** The height of the last row above and below its base line, before and after room was added. */
    private var above: Pair<Int, Int>? = null
    private var below: Pair<Int, Int>? = null

    override fun chooseHeight(text: CharSequence, start: Int, end: Int, spanstartv: Int, lineHeight: Int, fm: Paint.FontMetricsInt) {
        if (!look.folded) {
            // Room between the rows, above and below the letters alike. A picture has its own.
            if (look.picture != null || look.kind == Kind.RULE) return
            // Letters that go on from the row before come with what was made of its height, not with their own.
            if (start == 0 || text[start - 1] == '\n') { above = null; below = null }
            above?.let { (own, made) -> if (fm.ascent == made) fm.ascent = own }
            below?.let { (own, made) -> if (fm.descent == made) fm.descent = own }
            val (ascent, descent) = fm.ascent to fm.descent
            val more = (descent - ascent) / 9
            fm.ascent -= more; fm.descent += more
            above = ascent to fm.ascent; below = descent to fm.descent
            fm.top = minOf(fm.top, fm.ascent); fm.bottom = maxOf(fm.bottom, fm.descent)
            return
        }
        fm.ascent = 0; fm.descent = 0; fm.top = 0; fm.bottom = 0; fm.leading = 0
    }

    override fun getLeadingMargin(first: Boolean) = if (look.folded) 0 else (look.indent * dp).toInt()

    override fun drawLeadingMargin(
        c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?,
    ) {
        if (look.folded) return
        val (color, style, width) = Triple(p.color, p.style, p.strokeWidth)
        for (bar in look.bars) {
            p.style = Paint.Style.FILL
            p.color = colors.fill
            val at = x + dir * (bar + 5) * dp
            c.drawRect(at - 1.5f * dp, top.toFloat(), at + 1.5f * dp, bottom.toFloat(), p)
        }
        if (first) look.marker?.let { drawMarker(c, p, it, x + dir * (look.indent - MARKER_WIDTH / 2f - 3) * dp, dir, baseline) }
        p.color = color; p.style = style; p.strokeWidth = width
    }

    private fun drawMarker(c: Canvas, p: Paint, marker: Marker, x: Float, dir: Int, baseline: Int) {
        val size = p.textSize
        val y = baseline - size * .32f
        p.style = Paint.Style.FILL
        when (marker) {
            Marker.Bullet -> { p.color = colors.text; c.drawCircle(x, y, 2.8f * dp, p) }
            is Marker.Number -> {
                val align = p.textAlign
                p.color = colors.faint; p.textAlign = Paint.Align.CENTER
                c.drawText(marker.text, x, baseline.toFloat(), p)
                p.textAlign = align
            }
            is Marker.Check -> {
                val r = 10.5f * dp
                if (marker.done) {
                    p.color = colors.fill
                    c.drawCircle(x, y, r, p)
                    p.color = colors.onFill; p.style = Paint.Style.STROKE; p.strokeWidth = 2f * dp
                    c.drawPath(Path().apply { moveTo(x - 4.5f * dp, y + .5f * dp); lineTo(x - 1.2f * dp, y + 3.8f * dp); lineTo(x + 4.8f * dp, y - 3.6f * dp) }, p)
                } else {
                    p.color = colors.faint; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * dp
                    c.drawCircle(x, y, r - .8f * dp, p)
                }
            }
            is Marker.Fold -> {
                p.color = colors.accent; p.style = Paint.Style.STROKE; p.strokeWidth = 2.2f * dp
                val s = 4.5f * dp
                c.drawPath(Path().apply {
                    if (marker.open) { moveTo(x - s, y - s / 2); lineTo(x, y + s / 2); lineTo(x + s, y - s / 2) }
                    else { moveTo(x - dir * s / 2, y - s); lineTo(x + dir * s / 2, y); lineTo(x - dir * s / 2, y + s) }
                }, p)
            }
        }
    }

    override fun drawBackground(
        c: Canvas, p: Paint, left: Int, right: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence, start: Int, end: Int, lineNumber: Int,
    ) {
        if (look.kind != Kind.CODE || look.folded) return
        val color = p.color
        p.color = colors.code
        val inset = (look.indent - 12) * dp
        val l = if (look.rtl) left.toFloat() else left + inset
        val r = if (look.rtl) right - inset else right.toFloat()
        c.drawRect(l, top.toFloat(), r, bottom.toFloat(), p)
        p.color = color
    }
}

class LetterSpan(val style: Style, val href: String?, private val colors: EditorColors) : MetricAffectingSpan() {
    override fun updateMeasureState(p: TextPaint) = when (style) {
        Style.BOLD -> p.typeface = Typeface.create(p.typeface, if (p.typeface?.isItalic == true) Typeface.BOLD_ITALIC else Typeface.BOLD)
        Style.ITALIC -> p.textSkewX = -.22f // Arabic fonts have no italic letters of their own
        Style.CODE -> { p.typeface = Typeface.MONOSPACE; p.textSize *= .9f }
        else -> Unit
    }

    override fun updateDrawState(p: TextPaint) {
        updateMeasureState(p)
        if (p.color == 0) return // in a closed section
        when (style) {
            Style.LINK -> { p.color = colors.accent; p.isUnderlineText = true }
            Style.UNDERLINE -> p.isUnderlineText = true
            Style.STRIKE -> p.isStrikeThruText = true
            Style.HIGHLIGHT -> p.bgColor = colors.highlight
            Style.CODE -> p.bgColor = colors.code
            else -> Unit
        }
    }
}

/** Shows a web address as the name of its site, on one row. */
class SiteSpan(val site: String, private val room: Int) : ReplacementSpan() {
    private fun shown(p: Paint) = TextUtils.ellipsize(site, TextPaint(p), room.toFloat(), TextUtils.TruncateAt.END).toString()

    override fun getSize(p: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        if (fm != null) p.getFontMetricsInt(fm)
        return ceil(p.measureText(shown(p))).toInt()
    }

    override fun draw(c: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, p: Paint) {
        if (p.color != 0) c.drawText(shown(p), x, y.toFloat(), p) // no colour in a closed section
    }
}

/** A picture or a rule in place of its letter. */
class AtomSpan(private val look: Look, private val bitmap: Bitmap?, private val width: Int, private val colors: EditorColors, private val dp: Float) : ReplacementSpan() {
    private val height = when {
        look.folded -> 0
        look.kind == Kind.RULE -> (24 * dp).toInt()
        bitmap == null -> (120 * dp).toInt()
        else -> minOf(width * bitmap.height / bitmap.width, (520 * dp).toInt())
    }
    /** A tall picture is made narrower, so that it fits the screen. */
    private val shown = if (bitmap == null || look.folded) width else minOf(width, maxOf(1, height * bitmap.width / bitmap.height))

    override fun getSize(p: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val gap = if (look.folded || look.kind == Kind.RULE) 0 else (6 * dp).toInt()
        fm?.apply { ascent = -height - gap; top = ascent; descent = gap; bottom = gap }
        return if (look.folded) 0 else shown
    }

    override fun draw(c: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, p: Paint) {
        if (look.folded) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (look.kind == Kind.RULE) {
            paint.color = colors.line
            c.drawRect(x, y - height / 2f, x + width, y - height / 2f + 1.5f * dp, paint)
            return
        }
        val box = RectF(x, (y - height).toFloat(), x + shown, y.toFloat())
        if (bitmap == null) { paint.color = colors.code; c.drawRoundRect(box, 14 * dp, 14 * dp, paint); return }
        c.save()
        c.clipPath(Path().apply { addRoundRect(box, 14 * dp, 14 * dp, Path.Direction.CW) })
        c.drawBitmap(bitmap, null, box, paint)
        c.restore()
    }
}
