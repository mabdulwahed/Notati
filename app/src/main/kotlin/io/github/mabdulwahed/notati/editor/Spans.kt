package io.github.mabdulwahed.notati.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.LeadingMarginSpan
import android.text.style.LineBackgroundSpan
import android.text.style.LineHeightSpan
import android.text.style.MetricAffectingSpan
import android.text.style.ReplacementSpan
import io.github.mabdulwahed.notati.text.Kind
import io.github.mabdulwahed.notati.text.Style
import io.github.mabdulwahed.notati.text.Table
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
    /** Whether a link's card takes the place of the line. */
    val card: Boolean,
    val table: Table? = null,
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
            if (look.picture != null || look.card || look.table != null || look.kind == Kind.RULE) return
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
        if (first) look.marker?.let { drawMarker(c, p, it, x + dir * (look.indent - MARKER_WIDTH / 2f - 3) * dp, dir, if (look.card) (top + bottom) / 2 + (p.textSize * .32f).toInt() else baseline) }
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

/** What there is to say of a note that a link leads to, beside its name. */
data class LinkedNote(val state: State, val about: String = "") { enum class State { HERE, TRASHED, LOCKED, GONE } }

class LetterSpan(val style: Style, val href: String?, private val colors: EditorColors, private val note: LinkedNote? = null) : MetricAffectingSpan() {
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
            Style.LINK -> when (note?.state) {
                null -> { p.color = colors.accent; p.isUnderlineText = true }
                LinkedNote.State.GONE -> Unit // its name is a word like any other
                LinkedNote.State.TRASHED -> { p.color = colors.faint; p.isStrikeThruText = true }
                else -> p.color = colors.accent
            }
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

/** The name that stands for a locked note, with a lock before it, on one row. */
class LockedSpan(private val icon: Drawable, private val rtl: Boolean, private val color: Int) : ReplacementSpan() {
    private fun side(p: Paint) = p.textSize * .95f
    override fun getSize(p: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        if (fm != null) p.getFontMetricsInt(fm)
        return ceil(p.measureText(text, start, end) + side(p) * 1.25f).toInt()
    }
    override fun draw(c: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, p: Paint) {
        if (p.color == 0) return
        p.color = color
        val (side, wide) = side(p) to p.measureText(text, start, end)
        val at = if (rtl) x + wide + side * .25f else x
        icon.setBounds(at.toInt(), (y - side * .85f).toInt(), (at + side).toInt(), (y + side * .15f).toInt())
        icon.draw(c)
        c.drawText(text, start, end, if (rtl) x else x + side * 1.25f, y.toFloat(), p)
    }
}

/** What the page a link leads to says about itself. */
data class LinkPreview(val title: String, val picture: Bitmap?, val site: String? = null)

/** A button at the end of a card. */
class CardAction(val name: String, val paint: TextPaint, val back: Int)

/** The card of a page in place of its address: the picture at the side where the interface starts, then the title and the site. */
class CardSpan(
    private val site: String, val preview: LinkPreview?, private val globe: Drawable, val width: Int, private val rtl: Boolean,
    private val titlePaint: TextPaint, private val sitePaint: TextPaint, private val colors: EditorColors, private val dp: Float,
    /** That of a note is lower, as it has no picture. */
    private val low: Boolean = false, private val tile: Int = colors.code, private val action: CardAction? = null,
) : ReplacementSpan() {
    private val side = minOf((if (low) 64 else 92) * dp, width * .3f)
    /** How much of the end of the card its button takes. */
    val actionWidth = action?.let { it.paint.measureText(it.name) + 40 * dp } ?: 0f
    private val room = maxOf(1, (width - side - 28 * dp - actionWidth).toInt())
    private val title = preview?.title?.takeIf { it.isNotEmpty() }?.let {
        StaticLayout.Builder.obtain(it, 0, it.length, titlePaint, room).setMaxLines(if (low) 1 else 2).setEllipsize(TextUtils.TruncateAt.END)
            .setTextDirection(if (rtl) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR).setIncludePad(false).build()
    }
    /** The same with and without a title, so that the text below does not move when the title arrives. */
    val height = maxOf((if (low) 72 else 92) * dp, (if (low) 1 else 2) * titlePaint.fontSpacing + sitePaint.fontSpacing + 24 * dp).toInt()
    private val gap = (6 * dp).toInt()

    override fun getSize(p: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        fm?.apply { ascent = -height - gap; top = ascent; descent = gap; bottom = gap }
        return width
    }

    override fun draw(c: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, p: Paint) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val box = RectF(x, (y - height).toFloat(), x + width, y.toFloat())
        val pictureBox = if (rtl) RectF(box.right - side, box.top, box.right, box.bottom) else RectF(box.left, box.top, box.left + side, box.bottom)
        c.save()
        c.clipPath(Path().apply { addRoundRect(box, CORNER * dp, CORNER * dp, Path.Direction.CW) })
        paint.color = colors.code
        c.drawRect(box, paint)
        val bitmap = preview?.picture
        if (bitmap != null) {
            // The middle of the picture, as much of it as fills its place.
            val scale = maxOf(pictureBox.width() / bitmap.width, pictureBox.height() / bitmap.height)
            val (w, h) = pictureBox.width() / scale to pictureBox.height() / scale
            val (l, t) = (bitmap.width - w) / 2 to (bitmap.height - h) / 2
            c.drawBitmap(bitmap, Rect(l.toInt(), t.toInt(), (l + w).toInt(), (t + h).toInt()), pictureBox, paint)
        } else {
            c.drawRect(pictureBox, paint)
            paint.color = tile
            c.drawRect(pictureBox, paint)
            val half = (13 * dp).toInt()
            val (cx, cy) = pictureBox.centerX().toInt() to pictureBox.centerY().toInt()
            globe.setBounds(cx - half, cy - half, cx + half, cy + half)
            globe.draw(c)
        }
        c.restore()
        if (action != null) {
            val pill = RectF(0f, box.centerY() - 18 * dp, actionWidth - 12 * dp, box.centerY() + 18 * dp).apply { offset(if (rtl) box.left + 12 * dp else box.right - actionWidth, 0f) }
            paint.color = action.back
            c.drawRoundRect(pill, 18 * dp, 18 * dp, paint)
            c.drawText(action.name, pill.centerX() - action.paint.measureText(action.name) / 2, pill.centerY() - (action.paint.fontMetrics.ascent + action.paint.fontMetrics.descent) / 2, action.paint)
        }
        val left = if (rtl) box.left + 14 * dp + actionWidth else pictureBox.right + 14 * dp
        val siteHeight = sitePaint.fontSpacing
        val space = if (title == null) 0f else 4 * dp
        var at = box.centerY() - ((title?.height ?: 0) + space + siteHeight) / 2
        if (title != null) { c.save(); c.translate(left, at); title.draw(c); c.restore(); at += title.height + space }
        // The site is on the side its title starts from.
        val shown = TextUtils.ellipsize(preview?.site ?: site, sitePaint, room.toFloat(), TextUtils.TruncateAt.END).toString()
        val right = if (title != null) title.getParagraphDirection(0) < 0 else rtl
        c.drawText(shown, if (right) left + room - sitePaint.measureText(shown) else left, at - sitePaint.fontMetrics.ascent, sitePaint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = dp; paint.color = colors.line
        box.inset(dp / 2, dp / 2)
        c.drawRoundRect(box, CORNER * dp, CORNER * dp, paint)
    }

    companion object { const val CORNER = 14f }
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
