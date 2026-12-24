package io.github.mabdulwahed.notati.draw

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.withSave
import java.io.*
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.*

/** The page is this wide on every screen, and all positions and widths are in its units. */
const val PAGE = 1000f
const val PAGE_HEIGHT = 5000f

enum class Ink { PEN, HIGHLIGHTER }

/** One line, from where the pen came down to where it was lifted. `points` holds x, y and how thick the line is there, for each point. */
class Stroke(val ink: Ink, val color: Int, val width: Float, val points: FloatArray) {
    val count get() = points.size / 3
    fun x(i: Int) = points[i * 3]
    fun y(i: Int) = points[i * 3 + 1]
    fun radius(i: Int) = width / 2 * points[i * 3 + 2]

    val bounds: RectF by lazy {
        val b = RectF(x(0), y(0), x(0), y(0))
        for (i in 1 until count) b.union(x(i), y(i))
        b.apply { inset(-width, -width) }
    }
    /** What is filled to draw it. */
    val outline: Path by lazy { outlineOf(this) }

    fun moved(dx: Float, dy: Float) = Stroke(ink, color, width, FloatArray(points.size) { points[it] + when (it % 3) { 0 -> dx; 1 -> dy; else -> 0f } })
}

/** The line as an area, because it is thicker where the pen was pressed. */
private fun outlineOf(s: Stroke): Path {
    val path = Path()
    // Points that are nearly on each other say nothing about the direction. The rest are smoothed a little.
    val xs = ArrayList<Float>(); val ys = ArrayList<Float>(); val rs = ArrayList<Float>()
    for (i in 0 until s.count) {
        val end = i == s.count - 1
        if (xs.isNotEmpty() && hypot(s.x(i) - xs.last(), s.y(i) - ys.last()) < (if (end) .05f else max(.6f, s.radius(i) * .3f))) continue
        fun mean(of: (Int) -> Float) = (of(i - 1) + 2 * of(i) + of(i + 1)) / 4
        // Only the trembling of the hand, not a corner
        val smooth = i > 0 && !end && hypot(mean(s::x) - s.x(i), mean(s::y) - s.y(i)) < max(.5f, s.radius(i) * .3f)
        xs += if (smooth) mean(s::x) else s.x(i); ys += if (smooth) mean(s::y) else s.y(i); rs += if (smooth) mean(s::radius) else s.radius(i)
    }
    fun dot(i: Int) = path.addCircle(xs[i], ys[i], rs[i], Path.Direction.CW)
    dot(0)
    var from = 0
    while (from < xs.lastIndex) {
        // One area goes on until the line turns so sharply that its inner side would cross itself. The next starts there, with a round corner.
        var to = from + 1
        while (to < xs.lastIndex) {
            val (ax, ay) = xs[to] - xs[to - 1] to ys[to] - ys[to - 1]
            val (bx, by) = xs[to + 1] - xs[to] to ys[to + 1] - ys[to]
            val turn = abs(atan2(ax * by - ay * bx, ax * bx + ay * by))
            if (turn > 1f || turn * rs[to] > min(hypot(ax, ay), hypot(bx, by)) * .9f) break
            to++
        }
        val n = to - from + 1
        val side = FloatArray(n * 4)
        for (k in 0 until n) {
            val i = from + k
            val (a, b) = max(from, i - 1) to min(to, i + 1)
            val (dx, dy) = xs[b] - xs[a] to ys[b] - ys[a]
            val r = rs[i] / hypot(dx, dy).coerceAtLeast(.001f)
            side[k * 4] = xs[i] + dy * r; side[k * 4 + 1] = ys[i] - dx * r
            side[k * 4 + 2] = xs[i] - dy * r; side[k * 4 + 3] = ys[i] + dx * r
        }
        path.moveTo(side[0], side[1])
        for (k in 1 until n) curve(path, side, k - 1, k, 0, k == n - 1)
        path.lineTo(side[(n - 1) * 4 + 2], side[(n - 1) * 4 + 3])
        for (k in n - 2 downTo 0) curve(path, side, k + 1, k, 2, k == 0)
        path.close()
        dot(to)
        from = to
    }
    return path
}

/** Bends at `a` towards the middle between `a` and `b`, so that no corners show between points that are far apart. */
private fun curve(path: Path, p: FloatArray, a: Int, b: Int, at: Int, last: Boolean) {
    val (ax, ay) = p[a * 4 + at] to p[a * 4 + at + 1]
    val (bx, by) = p[b * 4 + at] to p[b * 4 + at + 1]
    path.quadTo(ax, ay, (ax + bx) / 2, (ay + by) / 2)
    if (last) path.lineTo(bx, by)
}

private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

/** The highlighter is under the pen, whichever came first. */
fun Canvas.draw(strokes: List<Stroke>, view: RectF? = null) {
    for (ink in listOf(Ink.HIGHLIGHTER, Ink.PEN)) for (s in strokes) if (s.ink == ink && (view == null || RectF.intersects(view, s.bounds))) {
        fill.color = s.color
        if (ink == Ink.HIGHLIGHTER) fill.alpha = 110
        drawPath(s.outline, fill)
    }
}

/** Rubs out what is within `radius` of the way from (ax, ay) to (bx, by). What is left of a line is one or more shorter lines. */
fun List<Stroke>.erased(ax: Float, ay: Float, bx: Float, by: Float, radius: Float): List<Stroke> {
    val area = RectF(min(ax, bx) - radius, min(ay, by) - radius, max(ax, bx) + radius, max(ay, by) + radius)
    if (none { RectF.intersects(area, it.bounds) }) return this
    val (dx, dy) = bx - ax to by - ay
    val long = dx * dx + dy * dy
    fun hit(x: Float, y: Float, r: Float): Boolean {
        val t = if (long == 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / long).coerceIn(0f, 1f)
        return hypot(x - ax - t * dx, y - ay - t * dy) < radius + r
    }
    var changed = false
    val left = flatMap { s ->
        if (!RectF.intersects(area, s.bounds)) return@flatMap listOf(s)
        val pieces = ArrayList<ArrayList<Float>>()
        var open = false; var any = false
        fun point(x: Float, y: Float, f: Float) {
            if (hit(x, y, s.width / 2 * f * .5f)) { open = false; any = true; return }
            if (!open) { pieces += ArrayList<Float>(); open = true }
            pieces.last().apply { add(x); add(y); add(f) }
        }
        for (i in 0 until s.count) {
            if (i > 0) { // a fast line has few points, far apart
                val steps = ceil(hypot(s.x(i) - s.x(i - 1), s.y(i) - s.y(i - 1)) / (radius / 2)).toInt()
                for (k in 1 until steps) {
                    val at = FloatArray(3) { s.points[(i - 1) * 3 + it] + (s.points[i * 3 + it] - s.points[(i - 1) * 3 + it]) * k / steps }
                    point(at[0], at[1], at[2])
                }
            }
            point(s.x(i), s.y(i), s.points[i * 3 + 2])
        }
        if (!any) listOf(s) else { changed = true; pieces.filter { it.size > 3 }.map { Stroke(s.ink, s.color, s.width, it.toFloatArray()) } }
    }
    return if (changed) left else this
}

/** The lines of which most is inside the loop. */
fun List<Stroke>.inside(loop: List<Pair<Float, Float>>): Set<Stroke> {
    fun holds(x: Float, y: Float): Boolean {
        var inside = false
        var j = loop.lastIndex
        for (i in loop.indices) {
            val (xi, yi) = loop[i]; val (xj, yj) = loop[j]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }
    return filterTo(LinkedHashSet()) { s -> (0 until s.count).count { holds(s.x(it), s.y(it)) } * 2 > s.count }
}

fun Collection<Stroke>.bounds(): RectF? = if (isEmpty()) null else RectF(first().bounds).apply { this@bounds.forEach { union(it.bounds) } }

// ---- As a file: a picture for everyone, which holds the lines for this app ----

/** A part of the file that programs which do not know it leave alone, by the rules of PNG. */
private const val CHUNK = "noTi"
private const val SCALE = 1.6f

fun savePicture(strokes: List<Stroke>, to: File) {
    val b = strokes.bounds()!!
    val top = max(0f, b.top - 24)
    val height = (b.bottom + 24 - top).coerceIn(200f, PAGE_HEIGHT)
    val bitmap = Bitmap.createBitmap((PAGE * SCALE).toInt(), (height * SCALE).toInt(), Bitmap.Config.ARGB_8888)
    Canvas(bitmap).apply { drawColor(Color.WHITE); withSave { scale(SCALE, SCALE); translate(0f, -top); draw(strokes) } }
    val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    bitmap.recycle()
    val lines = ByteArrayOutputStream().also { bytes ->
        bytes.write(CHUNK.toByteArray())
        DataOutputStream(DeflaterOutputStream(bytes)).use { out ->
            out.writeInt(1) // the version of what follows
            out.writeInt(strokes.size)
            for (s in strokes) { out.writeByte(s.ink.ordinal); out.writeInt(s.color); out.writeFloat(s.width); out.writeInt(s.count); s.points.forEach(out::writeFloat) }
        }
    }.toByteArray()
    to.parentFile!!.mkdirs()
    DataOutputStream(to.outputStream().buffered()).use { out ->
        out.write(png, 0, png.size - 12) // all but the end mark
        out.writeInt(lines.size - 4); out.write(lines); out.writeInt(CRC32().apply { update(lines) }.value.toInt())
        out.write(png, png.size - 12, 12)
    }
}

/** Null if the file holds no lines, as when another app saved it again. */
fun readDrawing(file: File): List<Stroke>? = runCatching {
    DataInputStream(file.inputStream().buffered()).use { png ->
        png.skipNBytes(8)
        while (true) {
            val size = png.readInt()
            val name = ByteArray(4).also(png::readFully).decodeToString()
            if (name == "IEND") return null
            if (name != CHUNK) { png.skipNBytes(size + 4L); continue }
            val data = DataInputStream(InflaterInputStream(ByteArrayInputStream(ByteArray(size).also(png::readFully))).buffered())
            if (data.readInt() != 1) return null
            return List(data.readInt()) {
                val ink = Ink.entries[data.readByte().toInt()]
                val color = data.readInt(); val width = data.readFloat()
                Stroke(ink, color, width, FloatArray(data.readInt() * 3) { data.readFloat() })
            }
        }
        @Suppress("UNREACHABLE_CODE") null
    }
}.getOrNull()
