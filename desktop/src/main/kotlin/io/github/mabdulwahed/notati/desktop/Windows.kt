package io.github.mabdulwahed.notati.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.FileSystems
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import kotlin.concurrent.thread

private interface Dwm : Library { fun DwmSetWindowAttribute(window: Pointer, attribute: Int, value: IntByReference, size: Int): Int }
private const val DARK = 20
private const val CAPTION_COLOR = 35

/** The bar of the window takes the colour of the folders under it. Windows 10 knows only light and dark. */
fun colorBar(window: Long, dark: Boolean, argb: Int) {
    if ("Windows" !in System.getProperty("os.name")) return
    runCatching {
        val dwm = Native.load("dwmapi", Dwm::class.java)
        fun set(what: Int, to: Int) = dwm.DwmSetWindowAttribute(Pointer(window), what, IntByReference(to), 4)
        set(DARK, if (dark) 1 else 0)
        set(CAPTION_COLOR, (argb and 0xff shl 16) or (argb and 0xff00) or (argb shr 16 and 0xff))
    }
}

/** Two Notatis would write over each other's notes. The second one brings the first to the front in place of opening. */
class OnlyOne(private val folder: File) {
    private val held = runCatching { RandomAccessFile(File(folder, "running"), "rw").channel.tryLock() } // null if another has it, and kept as long as the app runs
    val first = held.isFailure || held.getOrNull() != null
    private val sign = File(folder, "show")

    fun showOther() { sign.writeText("${System.currentTimeMillis()}") }
    fun onShow(show: () -> Unit) = thread(isDaemon = true, name = "show") {
        val watch = FileSystems.getDefault().newWatchService()
        folder.toPath().register(watch, ENTRY_CREATE, ENTRY_MODIFY)
        while (true) {
            val key = watch.take()
            if (key.pollEvents().any { "${it.context()}" == sign.name }) show()
            key.reset()
        }
    }
}
