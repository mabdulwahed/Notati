@file:OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)

package io.github.mabdulwahed.notati.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.sync.Syncer
import io.github.mabdulwahed.notati.text.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import java.awt.Component
import java.io.File
import javax.swing.SwingUtilities

/** The whole window over notes in a folder of its own, with keys and a mouse. Its pictures are kept in build/screens. */
abstract class WindowTest {
    @get:Rule val folder = TemporaryFolder()
    /** On Swing's thread, as in the app: Compose comes back there a moment after a frame, and would be in the middle of the next one from another thread. */
    @get:Rule val onScreen = TestRule { test, _ -> object : Statement() {
        override fun evaluate() { var wrong: Throwable? = null; SwingUtilities.invokeAndWait { try { test.evaluate() } catch (e: Throwable) { wrong = e } }; wrong?.let { throw it } }
    } }
    protected class Board : Clip {
        var text: String? = null; var html: String? = null; var pictures = emptyList<Picture>()
        override fun put(text: String, html: String) { this.text = text; this.html = html }
        override fun text() = text; override fun html() = html; override fun pictures() = pictures
        var files = emptyList<java.io.File>(); override fun files() = files
    }
    protected val clip = Board()
    protected var scene: ImageComposeScene? = null
    protected lateinit var desk: Desk
    protected lateinit var shelf: NotesFile
    protected val store get() = desk.store
    private val main = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>()
    /** The window's thread is that of the test, as Compose is not made for two at once. */
    protected val here = object : kotlinx.coroutines.CoroutineDispatcher() { override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { main += { block.run() } } }
    protected var syncer: ((Store) -> Syncer)? = null
    protected var time = 0L
    /** Who is at the computer, and the time on its clock. */
    protected inner class Asked : Hello {
        var setUp = true; var answer = Answer.YES; val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
        override fun isSetUp() = setUp
        override fun ask(window: Long, why: String): Answer { asked += why; return answer }
    }
    protected val hello = Asked()
    protected var minutes = 0L
    protected var loadPage: (String, Int) -> Loaded = { _, _ -> throw java.io.IOException("no web in tests") }

    /** Opens the app on what is in the folder. The first time that is `notes`. */
    protected fun start(notes: List<Note> = emptyList(), folders: List<Folder> = emptyList(), labels: List<Label> = emptyList(), width: Int = 1440, height: Int = 880, prefs: (Prefs) -> Unit = {}, updates: ((Prefs) -> Updates)? = null) {
        val chosen = Prefs(File(folder.root, "prefs.json")).also { if (it.dark == null) it.dark = false }.also(prefs)
        shelf = NotesFile(File(folder.root, "notes.db"))
        val store = Store(shelf, folder.root, chosen.deviceId) { main += it }
        desk = Desk(store, chosen, clip, CoroutineScope(here), sync = syncer?.invoke(store), lock = Lock(chosen, hello) { minutes * 60_000 }, updated = updates?.invoke(chosen)).also { it.loadPage = { url, limit -> loadPage(url, limit) } }
        runBlocking { store.load { notes }.await() }
        while (true) main.poll()?.invoke() ?: break
        store.saveFolders(folders); labels.forEach(store::save)
        scene = ImageComposeScene(width, height, Density(1f), here) { Shell(desk, folder.root) }
        settle()
    }
    protected fun saved() { runBlocking { store.secure() } }
    @After fun close() { scene?.close(); scene = null; if (::shelf.isInitialized) { runBlocking { runCatching { store.written() } }; shelf.close() } }
    protected fun settle() = repeat(6) { while (true) main.poll()?.invoke() ?: break; time += 20; scene!!.render(time * 1_000_000).close() }
    /** Goes on until something of other threads has come. */
    protected fun until(what: String, done: () -> Boolean) { val end = System.nanoTime() + 10_000_000_000; while (!done()) { check(System.nanoTime() < end) { "waited for: $what" }; Thread.sleep(30); settle() }; settle() }
    protected fun picture(name: String) { settle(); Thread.sleep(60); settle(); File("build/screens").apply { mkdirs() }.resolve("$name.png").writeBytes(scene!!.render(time * 1_000_000).encodeToData()!!.bytes) }

    protected val source = object : Component() {}
    protected fun type(s: String) {
        for (c in s) {
            val event = java.awt.event.KeyEvent(source, java.awt.event.KeyEvent.KEY_TYPED, 0, 0, java.awt.event.KeyEvent.VK_UNDEFINED, c)
            KeyEvent(Key.Unknown, KeyEventType.Unknown, c.code, nativeEvent = event).let { if (!desk.onKey(it)) scene!!.sendKeyEvent(it) }
        }
        settle()
    }
    protected fun key(key: Key, ctrl: Boolean = false, shift: Boolean = false, times: Int = 1) = repeat(times) {
        for (way in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) KeyEvent(key, way, isCtrlPressed = ctrl, isShiftPressed = shift).let { if (!desk.onKey(it)) scene!!.sendKeyEvent(it) }
        settle()
    }

    protected fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
    protected fun nodes() = scene!!.semanticsOwners.flatMap { all(it.unmergedRootSemanticsNode) }
    /** What lies over the rest comes last. */
    protected fun named(name: String) = nodes().let { all -> fun names(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        all.lastOrNull { name in names(it) } ?: all.lastOrNull { n -> names(n).any { name in it } } ?: error("no '$name' among ${all.flatMap(::names)}") }
    protected fun press(name: String) { click(named(name).boundsInRoot.center); settle() }
    protected fun mouse(way: PointerEventType, at: Offset, down: Boolean, button: PointerButton? = PointerButton.Primary, shift: Boolean = false) =
        scene!!.sendPointerEvent(way, at, timeMillis = time, buttons = PointerButtons(isPrimaryPressed = down && button != PointerButton.Secondary, isSecondaryPressed = down && button == PointerButton.Secondary), button = if (way == PointerEventType.Move) null else button, keyboardModifiers = PointerKeyboardModifiers(isShiftPressed = shift))
    protected fun click(at: Offset, times: Int = 1, button: PointerButton = PointerButton.Primary, shift: Boolean = false) {
        repeat(times) { mouse(PointerEventType.Move, at, false); mouse(PointerEventType.Press, at, true, button, shift); time += 30; mouse(PointerEventType.Release, at, false, button, shift); time += 30 }
        settle()
    }
    protected fun pause() { time += 1000; settle() }
}
