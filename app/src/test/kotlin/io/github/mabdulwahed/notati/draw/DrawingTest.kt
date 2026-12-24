package io.github.mabdulwahed.notati.draw

import android.app.Activity
import android.graphics.*
import android.view.MotionEvent
import android.view.MotionEvent.*
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.*

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class DrawingTest {
    @get:Rule val folder = TemporaryFolder()
    private fun line(vararg xy: Float, ink: Ink = Ink.PEN, width: Float = 6f, color: Int = Color.BLACK) = Stroke(ink, color, width, FloatArray(xy.size / 2 * 3) { if (it % 3 == 2) 1f else xy[it / 3 * 2 + it % 3] })
    private fun render(strokes: List<Stroke>, w: Int = 1000, h: Int = 600) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { Canvas(it).apply { drawColor(Color.WHITE); draw(strokes) } }

    @Test fun `a drawing is a picture that still holds its lines`() {
        val strokes = listOf(line(100f, 500f, 200f, 520f, 300f, 500f), line(100f, 500f, 400f, 500f, ink = Ink.HIGHLIGHTER, width = 34f, color = 0xffffd400.toInt()))
        val file = File(folder.root, "a.png")
        savePicture(strokes, file)
        val back = readDrawing(file)!!
        assertEquals(listOf(Ink.PEN, Ink.HIGHLIGHTER), back.map { it.ink })
        for ((a, b) in strokes.zip(back)) { assertArrayEquals(a.points, b.points, 0f); assertEquals(a.color to a.width, b.color to b.width) }
        val picture = BitmapFactory.decodeFile(file.path)
        assertEquals(1600, picture.width)
        assertTrue("only the part that is drawn on", picture.height in 300..400)
        val plain = File(folder.root, "b.png").apply { outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        assertNull(readDrawing(plain))
    }

    @Test fun `lines have no holes, however they turn`() {
        // Loops and sharp corners that a hand makes, with a thick pen
        val points = (0..240).flatMap { i -> val t = i / 12f; listOf(100 + t * 30 + 26 * cos(t * 2.2f), 300 + 40 * sin(t * 2.2f)) }.toFloatArray()
        val zigzag = floatArrayOf(100f, 100f, 160f, 40f, 164f, 100f, 220f, 40f, 222f, 100f, 100f, 102f)
        for (s in listOf(line(*points, width = 14f), line(*zigzag, width = 14f))) {
            val bitmap = render(listOf(s))
            for (i in 0 until s.count) if (i in 2 until s.count - 2 || s.count < 10) assertEquals("point $i", Color.BLACK, bitmap.getPixel(s.x(i).roundToInt(), s.y(i).roundToInt()))
        }
    }

    @Test fun `the eraser takes only what it passes over`() {
        val strokes = listOf(line(0f, 100f, 900f, 100f), line(0f, 400f, 900f, 400f))
        assertSame("nothing there", strokes, strokes.erased(400f, 250f, 420f, 250f, 20f))
        val left = strokes.erased(450f, 50f, 450f, 150f, 20f)
        assertEquals(3, left.size)
        assertTrue(left[0].bounds.right < 450 && left[1].bounds.left > 420)
        assertSame(strokes[1], left[2])
        assertEquals(1, strokes.erased(0f, 100f, 900f, 100f, 20f).size)
    }

    // ---- What the hand and the pen do ----

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val sketch = Sketch(emptyList()).apply { finger = false }
    private val view = DrawView(activity, sketch, Color.BLUE).also { activity.setContentView(FrameLayout(activity).apply { addView(it) }); it.layout(0, 0, 1000, 1500) }

    private fun event(action: Int, tool: Int, vararg at: Pair<Float, Float>, buttons: Int = 0) {
        val properties = Array(at.size) { i -> PointerProperties().apply { id = i; toolType = tool } }
        val coords = Array(at.size) { i -> PointerCoords().apply { x = at[i].first; y = at[i].second; pressure = .6f; size = 1f } }
        val e = MotionEvent.obtain(0, 0, action, at.size, properties, coords, 0, buttons, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
        view.onTouchEvent(e); e.recycle()
    }
    private fun drag(tool: Int, vararg at: Pair<Float, Float>, buttons: Int = 0) {
        event(ACTION_DOWN, tool, at.first(), buttons = buttons); at.drop(1).forEach { event(ACTION_MOVE, tool, it, buttons = buttons) }; event(ACTION_UP, tool, at.last(), buttons = buttons)
    }
    private val pen = TOOL_TYPE_STYLUS
    private val hand = TOOL_TYPE_FINGER

    @Test fun `the pen draws and the finger moves the page, until it is allowed to draw`() {
        drag(pen, 100f to 100f, 200f to 200f)
        assertEquals(1, sketch.strokes.size)
        drag(hand, 500f to 900f, 500f to 600f)
        assertEquals("nothing was drawn", 1, sketch.strokes.size)
        drag(pen, 100f to 100f, 200f to 100f)
        assertEquals("the page is 300 higher", 400f, sketch.strokes[1].y(0), 1f)
        sketch.finger = true
        drag(hand, 100f to 100f, 200f to 100f)
        assertEquals(3, sketch.strokes.size)
    }

    @Test fun `two fingers move and zoom, and what the first began is dropped`() {
        sketch.finger = true
        event(ACTION_DOWN, hand, 400f to 400f)
        event(ACTION_POINTER_DOWN or (1 shl ACTION_POINTER_INDEX_SHIFT), hand, 400f to 400f, 600f to 400f)
        event(ACTION_MOVE, hand, 300f to 400f, 700f to 400f)
        event(ACTION_POINTER_UP or (1 shl ACTION_POINTER_INDEX_SHIFT), hand, 300f to 400f, 700f to 400f)
        event(ACTION_UP, hand, 300f to 400f)
        assertTrue(sketch.strokes.isEmpty())
        drag(hand, 500f to 400f, 700f to 400f)
        assertEquals("the middle stays where it was", 500f, sketch.strokes[0].x(0), 1f)
        assertEquals("200 pixels are now half as much", 600f, sketch.strokes[0].x(1), 1f)
    }

    @Test fun `erasing, moving a part, and undoing each at once`() {
        drag(pen, 100f to 100f, 500f to 100f); drag(pen, 100f to 500f, 500f to 500f)
        val both = sketch.strokes
        drag(pen, 300f to 50f, 300f to 100f, 300f to 150f, buttons = BUTTON_STYLUS_PRIMARY)
        assertEquals("the pen's button rubs out", 3, sketch.strokes.size)
        sketch.undo(); assertSame(both, sketch.strokes); sketch.redo(); assertEquals(3, sketch.strokes.size); sketch.undo()

        sketch.choose(Tool.SELECT)
        drag(pen, 50f to 400f, 600f to 400f, 600f to 600f, 50f to 600f)
        assertEquals(setOf(both[1]), sketch.selected)
        drag(pen, 300f to 500f, 300f to 650f)
        assertEquals(650f, sketch.strokes[1].y(0), 1f); assertSame(both[0], sketch.strokes[0])
        drag(pen, 300f to 650f, 300f to 650f, -900f to 650f)
        assertTrue("it stays on the page", sketch.strokes[1].bounds.left >= -1f)
        sketch.deleteSelected(); assertEquals(1, sketch.strokes.size)
        repeat(3) { sketch.undo() }; assertSame(both, sketch.strokes)
    }

    @Test fun `the palm is left out while the pen is near`() {
        val hover = MotionEvent.obtain(0, 0, ACTION_HOVER_ENTER, 1, arrayOf(PointerProperties().apply { id = 0; toolType = pen }), arrayOf(PointerCoords()), 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_STYLUS, 0)
        view.onHoverEvent(hover)
        drag(hand, 500f to 900f, 500f to 600f)
        drag(pen, 100f to 100f, 200f to 100f)
        assertEquals("the page did not move", 100f, sketch.strokes[0].y(0), 1f)
    }
}
