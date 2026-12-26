package io.github.mabdulwahed.notati.desktop

import com.sun.jna.Function
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.logging.Level
import java.util.logging.Logger

/** NOTHING is said where there is neither a face, a finger nor a PIN to ask for, and FAILED where it could not be asked. */
enum class Answer { YES, NO, NOTHING, FAILED }

/** Asks who is at the computer. Not for the main thread. Tests put another in its place. */
interface Hello {
    fun isSetUp(): Boolean
    /** `why` is shown in its window, which lies over ours. */
    fun ask(window: Long, why: String): Answer
}

/** For a system without it. */
object NoHello : Hello { override fun isSetUp() = false; override fun ask(window: Long, why: String) = Answer.NOTHING }

/** Windows Hello, through the functions of Windows itself, as Java has none for it. */
object WindowsHello : Hello {
    private interface Combase : Library {
        fun RoInitialize(type: Int): Int
        fun WindowsCreateString(text: WString, length: Int, out: PointerByReference): Int
        fun WindowsDeleteString(text: Pointer?): Int
        fun RoGetActivationFactory(name: Pointer?, id: Pointer, out: PointerByReference): Int
    }
    private val combase by lazy { Native.load("combase", Combase::class.java) }

    private const val VERIFIER = "Windows.Security.Credentials.UI.UserConsentVerifier"
    private const val STATICS = "AF4F3F91-564C-4DDC-B8B5-973447627C65"
    private const val FOR_WINDOW = "39E050C3-4E74-441A-8DC0-B81104DF949C"
    private const val VERIFYING = "FD596FFD-2318-558F-9DBE-D21DF43764A5" // an operation that ends with an answer
    private const val OPERATION = "00000036-0000-0000-C000-000000000046"
    private const val MULTITHREADED = 1

    private fun id(text: String): Pointer {
        val uuid = UUID.fromString(text)
        val bytes = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).putInt((uuid.mostSignificantBits ushr 32).toInt()).putShort((uuid.mostSignificantBits ushr 16).toShort()).putShort(uuid.mostSignificantBits.toShort())
            .order(ByteOrder.BIG_ENDIAN).putLong(uuid.leastSignificantBits).array()
        return Memory(16).apply { write(0, bytes, 0, 16) }
    }
    private fun check(code: Int) { if (code < 0) throw IOException("Windows answered %08x".format(code)) }

    /** An object of Windows. Its functions are known by their places in a table. */
    private class Thing(val at: Pointer) {
        fun call(place: Int, vararg with: Any?) = check(Function.getFunction(at.getPointer(0).getPointer(place * 8L), Function.ALT_CONVENTION).invokeInt(arrayOf(at, *with)))
        fun get(place: Int, vararg with: Any?) = PointerByReference().also { call(place, *with, it) }.let { Thing(it.value) }
        fun number(place: Int) = IntByReference().also { call(place, it) }.value
        fun release() { Function.getFunction(at.getPointer(0).getPointer(2 * 8L), Function.ALT_CONVENTION).invokeInt(arrayOf(at)) }
    }
    private fun <T> Thing.use(work: (Thing) -> T) = try { work(this) } finally { release() }
    private fun <T> string(text: String, work: (Pointer?) -> T): T {
        val made = PointerByReference().also { check(combase.WindowsCreateString(WString(text), text.length, it)) }.value
        return try { work(made) } finally { combase.WindowsDeleteString(made) }
    }
    private fun factory(id: String) = string(VERIFIER) { name -> PointerByReference().also { check(combase.RoGetActivationFactory(name, id(id), it)) }.let { Thing(it.value) } }

    /** What an operation ends with. */
    private fun Thing.await(seconds: Int): Int = use { going ->
        going.get(0, id(OPERATION)).use { about ->
            val end = System.nanoTime() + seconds * 1_000_000_000L
            while (true) when (about.number(7)) {
                0 -> { if (System.nanoTime() > end) throw IOException("no answer"); Thread.sleep(40) }
                1 -> break
                else -> throw IOException("not asked")
            }
        }
        going.number(8)
    }

    private fun <T> onThread(work: () -> T): T { check(combase.RoInitialize(MULTITHREADED).let { if (it == 0x80010106.toInt()) 0 else it }); return work() }

    /** 0 if it can be asked, 1 to 3 if there is nothing to ask for, and 4 if it is busy. */
    fun state(): Int = onThread { factory(STATICS).use { it.get(6).await(10) } }

    override fun isSetUp() = try { state().let { it == 0 || it == 4 } } catch (e: Exception) { failed(e); false } catch (e: LinkageError) { failed(e); false }

    override fun ask(window: Long, why: String): Answer = try {
        if (state() in 1..3) Answer.NOTHING else when (string(why) { said ->
            // Windows 10 can't be told which window is asking.
            val over = if (window == 0L) null else try { factory(FOR_WINDOW) } catch (e: IOException) { null }
            (over?.use { it.get(6, Pointer(window), said, id(VERIFYING)) } ?: factory(STATICS).use { it.get(7, said) }).await(600)
        }) { 0 -> Answer.YES; 1, 2, 3 -> Answer.NOTHING; 4 -> Answer.FAILED; else -> Answer.NO }
    } catch (e: Exception) { failed(e); Answer.FAILED } catch (e: LinkageError) { failed(e); Answer.FAILED }

    private fun failed(e: Throwable) = Logger.getLogger("Hello").log(Level.WARNING, "Windows Hello could not be asked", e)
}
