package io.github.mabdulwahed.notati.desktop

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import kotlin.concurrent.thread

val onWindows = "Windows" in System.getProperty("os.name")

private interface Dwm : Library { fun DwmSetWindowAttribute(window: Pointer, attribute: Int, value: IntByReference, size: Int): Int }
private const val DARK = 20
private const val CAPTION_COLOR = 35

/** The bar of the window takes the colour of the folders under it. Windows 10 knows only light and dark. */
fun colorBar(window: Long, dark: Boolean, argb: Int) {
    if (!onWindows) return
    runCatching {
        val dwm = Native.load("dwmapi", Dwm::class.java)
        fun set(what: Int, to: Int) = dwm.DwmSetWindowAttribute(Pointer(window), what, IntByReference(to), 4)
        set(DARK, if (dark) 1 else 0)
        set(CAPTION_COLOR, (argb and 0xff shl 16) or (argb and 0xff00) or (argb shr 16 and 0xff))
    }
}

// ---- What only this person on this computer can read ----

@Structure.FieldOrder("size", "data")
open class Blob() : Structure() {
    @JvmField var size = 0
    @JvmField var data: Pointer? = null
    constructor(bytes: ByteArray) : this() { size = bytes.size; data = Memory(maxOf(1, bytes.size).toLong()).apply { write(0, bytes, 0, bytes.size) } }
}
private interface Crypt32 : Library {
    fun CryptProtectData(from: Blob, about: WString?, more: Pointer?, none: Pointer?, ask: Pointer?, flags: Int, to: Blob): Boolean
    fun CryptUnprotectData(from: Blob, about: Pointer?, more: Pointer?, none: Pointer?, ask: Pointer?, flags: Int, to: Blob): Boolean
}
private interface Kernel32 : Library { fun LocalFree(what: Pointer?): Pointer? }
private const val NO_QUESTIONS = 1

private fun crypt(bytes: ByteArray, work: Crypt32.(Blob, Blob) -> Boolean): ByteArray {
    if (!onWindows) return bytes
    val to = Blob()
    if (!Native.load("crypt32", Crypt32::class.java).work(Blob(bytes), to)) throw java.io.IOException("Windows did not seal or open it")
    return try { to.data!!.getByteArray(0, to.size) } finally { Native.load("kernel32", Kernel32::class.java).LocalFree(to.data) }
}
fun sealed(bytes: ByteArray) = crypt(bytes) { from, to -> CryptProtectData(from, null, null, null, null, NO_QUESTIONS, to) }
fun unsealed(bytes: ByteArray) = crypt(bytes) { from, to -> CryptUnprotectData(from, null, null, null, null, NO_QUESTIONS, to) }

// ---- Links that open Notati ----

private interface Advapi32 : Library { fun RegSetKeyValueW(root: Pointer, key: WString, name: WString?, type: Int, data: WString, bytes: Int): Int }
private const val WORDS = 1

/** Tells Windows, for this person only, that links starting with `scheme` are for Notati. None are when it runs from its source. */
fun openLinks(scheme: String) {
    val program = System.getProperty("jpackage.app-path") ?: return
    if (!onWindows) return
    val registry = Native.load("advapi32", Advapi32::class.java)
    fun set(key: String, name: String?, value: String) {
        val answer = registry.RegSetKeyValueW(Pointer(0x80000001.toInt().toLong()), WString("Software\\Classes\\$scheme$key"), name?.let(::WString), WORDS, WString(value), (value.length + 1) * 2)
        if (answer != 0) throw java.io.IOException("the registry answered $answer")
    }
    set("", null, "URL:Notati"); set("", "URL Protocol", "")
    set("\\shell\\open\\command", null, "\"$program\" \"%1\"")
}

/** Two Notatis would write over each other's notes. The second one brings the first to the front in place of opening, and hands it the link it was opened with. */
class OnlyOne(private val folder: File) {
    private val held = runCatching { RandomAccessFile(File(folder, "running"), "rw").channel.tryLock() } // null if another has it, and kept as long as the app runs
    val first = held.isFailure || held.getOrNull() != null
    private val sign = File(folder, "show")

    fun showOther(link: String?) = writeWhole(sign, (link ?: "${System.currentTimeMillis()}").toByteArray())
    /** `show` gets what the second one left. */
    fun onShow(show: (String) -> Unit) = thread(isDaemon = true, name = "show") {
        val watch = FileSystems.getDefault().newWatchService()
        folder.toPath().register(watch, ENTRY_CREATE, ENTRY_MODIFY)
        while (true) {
            val key = watch.take()
            if (key.pollEvents().any { "${it.context()}" == sign.name } && sign.exists()) {
                val left = runCatching { sign.readText() }.getOrDefault("")
                sign.delete() // a link is used once
                show(left)
            }
            key.reset()
        }
    }
}

/** All of it or nothing, and never a part. */
fun writeWhole(file: File, bytes: ByteArray) {
    file.parentFile.mkdirs()
    val part = File(file.path + ".part")
    part.writeBytes(bytes)
    Files.move(part.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
}
