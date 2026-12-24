package io.github.mabdulwahed.notati.draw

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.withSave
import kotlin.math.hypot
import kotlin.math.max

enum class Tool { PEN, HIGHLIGHTER, ERASER, SELECT }

/** What is drawn, the tool in hand, and what can be undone. */
class Sketch(strokes: List<Stroke>) {
    var strokes by mutableStateOf(strokes)
        private set
    private var before by mutableStateOf<List<List<Stroke>>>(emptyList())
    private var after by mutableStateOf<List<List<Stroke>>>(emptyList())
    val canUndo get() = before.isNotEmpty()
    val canRedo get() = after.isNotEmpty()
    var selected by mutableStateOf<Set<Stroke>>(emptySet())

    var tool by mutableStateOf(Tool.PEN)
    var color by mutableStateOf(Color.BLACK)
    /** In units of the page. */
    var width by mutableStateOf(4f)
    /** One finger draws. Otherwise it moves the page. */
    var finger by mutableStateOf(false)

    fun change(to: List<Stroke>, from: List<Stroke> = strokes) {
        if (to === from) return
        before = (before + listOf(from)).takeLast(100); after = emptyList()
        strokes = to
    }
    /** While the eraser is down. Undoing brings back all it took at once. */
    internal fun show(to: List<Stroke>) { strokes = to }
    fun undo() { selected = emptySet(); after = after + listOf(strokes); strokes = before.last(); before = before.dropLast(1) }
    fun redo() { selected = emptySet(); before = before + listOf(strokes); strokes = after.last(); after = after.dropLast(1) }
    fun choose(to: Tool) { tool = to; selected = emptySet() }
    fun deleteSelected() { val gone = selected; selected = emptySet(); change(strokes.filter { it !in gone }) }
}

/** The page that is drawn on. It is white in the dark too, as the picture it becomes is. */
@SuppressLint("ViewConstructor")
class DrawView(context: Context, private val sketch: Sketch, private val accent: Int) : View(context) {
    /** Not `density`, which a canvas has too. */
    private val dp = resources.displayMetrics.density
    // The page is `zoom` times as wide as the view, and its corner is at (left, top) in pixels.
    private var zoom = 1f
    private var left = 0f
    private var top = 0f
    private val scale get() = width / PAGE * zoom

    private enum class Doing { NOTHING, DRAWING, ERASING, LOOPING, MOVING, PANNING }
    private var doing = Doing.NOTHING
    /** The finger or pen that draws. */
    private var pointer = -1
    private var byPen = false
    /** A hand lies on the screen while a pen is near it. */
    private var penNear = false
    private val points = ArrayList<Float>()
    private val loop = ArrayList<Pair<Float, Float>>()
    private var start = emptyList<Stroke>()
    private var lastX = 0f
    private var lastY = 0f
    private var shiftX = 0f
    private var shiftY = 0f
    private var spread = 0f

    init { contentDescription = context.getString(io.github.mabdulwahed.notati.R.string.drawing) }

    private fun pageX(x: Float) = (x - left) / scale
    private fun pageY(y: Float) = (y - top) / scale

    private fun isPen(e: MotionEvent, i: Int) = e.getToolType(i) == MotionEvent.TOOL_TYPE_STYLUS || e.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER

    override fun onHoverEvent(e: MotionEvent): Boolean {
        penNear = isPen(e, 0) && e.actionMasked != MotionEvent.ACTION_HOVER_EXIT
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                val i = e.actionIndex
                if (isPen(e, i)) { drop(); byPen = true; begin(e, i) }
                else if (byPen || penNear) Unit // the hand that holds the pen
                else if (e.pointerCount == 1 && sketch.finger) begin(e, 0)
                else { drop(); startPan(e) }
            }
            MotionEvent.ACTION_MOVE -> if (doing == Doing.PANNING) pan(e) else if (doing != Doing.NOTHING) {
                val i = e.findPointerIndex(pointer)
                if (i >= 0) {
                    for (h in 0 until e.historySize) go(e.getHistoricalX(i, h), e.getHistoricalY(i, h), e.getHistoricalPressure(i, h))
                    go(e.getX(i), e.getY(i), e.getPressure(i))
                }
            }
            MotionEvent.ACTION_POINTER_UP -> if (doing == Doing.PANNING) startPan(e, without = e.actionIndex) else if (e.getPointerId(e.actionIndex) == pointer) { end(); byPen = false }
            MotionEvent.ACTION_UP -> { if (doing != Doing.PANNING && e.getPointerId(0) == pointer) end(); doing = Doing.NOTHING; byPen = false; performClick() }
            // The phone found out that it was the palm.
            MotionEvent.ACTION_CANCEL -> { drop(); byPen = false }
        }
        invalidate()
        return true
    }

    private fun begin(e: MotionEvent, i: Int) {
        requestUnbufferedDispatch(e)
        pointer = e.getPointerId(i)
        points.clear(); loop.clear()
        start = sketch.strokes
        shiftX = 0f; shiftY = 0f
        lastX = pageX(e.getX(i)); lastY = pageY(e.getY(i))
        val rub = e.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER || e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0
        doing = when {
            rub || sketch.tool == Tool.ERASER -> Doing.ERASING
            sketch.tool != Tool.SELECT -> Doing.DRAWING
            sketch.selected.bounds()?.contains(lastX, lastY) == true -> Doing.MOVING
            else -> { sketch.selected = emptySet(); Doing.LOOPING }
        }
        go(e.getX(i), e.getY(i), e.getPressure(i))
    }

    private fun go(viewX: Float, viewY: Float, pressure: Float) {
        val x = pageX(viewX); val y = pageY(viewY)
        when (doing) {
            Doing.DRAWING -> { points += x.coerceIn(0f, PAGE); points += y.coerceIn(0f, PAGE_HEIGHT); points += if (byPen && sketch.tool == Tool.PEN) (.35f + 1.1f * pressure).coerceAtMost(1.5f) else 1f }
            Doing.ERASING -> { sketch.show(sketch.strokes.erased(lastX, lastY, x, y, eraser)); lastX = x; lastY = y }
            Doing.LOOPING -> loop += x to y
            Doing.MOVING -> sketch.selected.bounds()?.let { b ->
                shiftX = (x - lastX).coerceIn(minOf(0f, -b.left), maxOf(0f, PAGE - b.right))
                shiftY = (y - lastY).coerceIn(minOf(0f, -b.top), maxOf(0f, PAGE_HEIGHT - b.bottom))
            }
            else -> Unit
        }
    }
    /** As large on the screen at every zoom. */
    private val eraser get() = 9 * dp / scale * (sketch.width / 4).coerceIn(.6f, 2.5f)

    private fun current() = Stroke(if (sketch.tool == Tool.HIGHLIGHTER) Ink.HIGHLIGHTER else Ink.PEN, sketch.color, sketch.width, points.toFloatArray())

    private fun end() {
        when (doing) {
            Doing.DRAWING -> if (points.isNotEmpty()) sketch.change(sketch.strokes + current())
            Doing.ERASING -> { val now = sketch.strokes; sketch.show(start); sketch.change(now) }
            Doing.LOOPING -> sketch.selected = sketch.strokes.inside(loop)
            Doing.MOVING -> if (shiftX != 0f || shiftY != 0f) {
                val moved = sketch.selected.associateWith { it.moved(shiftX, shiftY) }
                sketch.change(sketch.strokes.map { moved[it] ?: it })
                sketch.selected = moved.values.toSet()
            }
            else -> Unit
        }
        shiftX = 0f; shiftY = 0f
        points.clear(); loop.clear(); doing = Doing.NOTHING; pointer = -1
    }

    /** Leaves what was begun, as when a second finger shows that the first was not drawing. */
    private fun drop() {
        if (doing == Doing.ERASING) sketch.show(start)
        shiftX = 0f; shiftY = 0f
        points.clear(); loop.clear(); doing = Doing.NOTHING; pointer = -1
    }

    private fun middle(e: MotionEvent, without: Int): Triple<Float, Float, Float> {
        val all = (0 until e.pointerCount).filter { it != without }
        val x = all.sumOf { e.getX(it).toDouble() }.toFloat() / all.size
        val y = all.sumOf { e.getY(it).toDouble() }.toFloat() / all.size
        return Triple(x, y, all.sumOf { hypot(e.getX(it) - x, e.getY(it) - y).toDouble() }.toFloat() / all.size)
    }
    private fun startPan(e: MotionEvent, without: Int = -1) { doing = Doing.PANNING; middle(e, without).let { (x, y, s) -> lastX = x; lastY = y; spread = s } }
    private fun pan(e: MotionEvent) {
        val (x, y, s) = middle(e, -1)
        val by = if (spread > 0 && s > 0) (zoom * s / spread).coerceIn(1f, 6f) / zoom else 1f
        left = x - (lastX - left) * by; top = y - (lastY - top) * by; zoom *= by
        lastX = x; lastY = y; spread = s
        keepIn()
    }
    private fun keepIn() {
        left = left.coerceIn(minOf(0f, width - PAGE * scale), 0f)
        top = top.coerceIn(minOf(0f, height - PAGE_HEIGHT * scale), 0f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (oldw > 0) { left *= w / oldw.toFloat(); top *= w / oldw.toFloat() }
        // An old drawing opens where it is.
        else sketch.strokes.bounds()?.let { top = -max(0f, it.top - 60) * scale }
        keepIn()
    }

    private val lines = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = accent }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.WHITE)
        canvas.withSave {
            translate(left, top); scale(scale, scale)
            val view = RectF(pageX(0f), pageY(0f), pageX(width.toFloat()), pageY(height.toFloat()))
            val held = if (doing == Doing.MOVING) sketch.selected else emptySet()
            draw((if (held.isEmpty()) sketch.strokes else sketch.strokes.filter { it !in held }) + if (doing == Doing.DRAWING && points.isNotEmpty()) listOf(current()) else emptyList(), view)
            translate(shiftX, shiftY)
            if (held.isNotEmpty()) draw(held.toList())
            lines.strokeWidth = 1.5f * dp / scale
            lines.pathEffect = DashPathEffect(floatArrayOf(6 * dp / scale, 4 * dp / scale), 0f)
            sketch.selected.bounds()?.let { drawRoundRect(it, 8 * dp / scale, 8 * dp / scale, lines) }
            if (loop.size > 1) drawPath(Path().apply { loop.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x, y) else lineTo(x, y) } }, lines)
            if (doing == Doing.ERASING) { lines.pathEffect = null; drawCircle(lastX, lastY, eraser, lines) }
        }
    }
}
