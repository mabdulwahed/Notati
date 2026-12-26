package io.github.mabdulwahed.notati.desktop

import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** The clipboard. Tests put another in its place. */
interface Clip {
    fun put(text: String, html: String)
    fun text(): String?
    fun html(): String?
    /** A picture that was copied from a page or a program, as PNG. */
    fun pictures(): List<Picture>
    fun files(): List<File>
}

object SystemClip : Clip {
    private val HTML = DataFlavor("text/html;class=java.lang.String")
    private val PART = DataFlavor("text/html;class=java.lang.String;document=fragment")
    private val board get() = Toolkit.getDefaultToolkit().systemClipboard

    /** Another program can hold the clipboard for a moment. */
    private fun <T> patiently(work: () -> T): T? {
        repeat(5) { try { return work() } catch (e: IllegalStateException) { Thread.sleep(20) } catch (e: UnsupportedFlavorException) { return null } catch (e: java.io.IOException) { return null } }
        return null
    }

    override fun put(text: String, html: String) { patiently { board.setContents(Copied(text, html), null) } }
    override fun text() = patiently { if (board.isDataFlavorAvailable(DataFlavor.stringFlavor)) board.getData(DataFlavor.stringFlavor) as String else null }
    override fun html() = patiently { listOf(PART, HTML).firstOrNull(board::isDataFlavorAvailable)?.let { board.getData(it) as String } }

    override fun pictures() = patiently { board.getContents(null)?.let(::pictureOf) }.let(::listOfNotNull)
    override fun files() = patiently { board.getContents(null)?.let(::filesOf) }.orEmpty()

    fun filesOf(what: Transferable): List<File> = if (what.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) (what.getTransferData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>() else emptyList()
    fun pictureOf(what: Transferable): Picture? = if (what.isDataFlavorSupported(DataFlavor.imageFlavor)) Picture(null, "image/png", png(what.getTransferData(DataFlavor.imageFlavor) as java.awt.Image)) else null

    private fun png(image: java.awt.Image): ByteArray {
        val flat = image as? BufferedImage ?: BufferedImage(image.getWidth(null), image.getHeight(null), BufferedImage.TYPE_INT_ARGB).also { it.createGraphics().apply { drawImage(image, 0, 0, null); dispose() } }
        return java.io.ByteArrayOutputStream().also { ImageIO.write(flat, "png", it) }.toByteArray()
    }

    private class Copied(private val text: String, private val html: String) : Transferable {
        override fun getTransferDataFlavors() = arrayOf(HTML, DataFlavor.stringFlavor)
        override fun isDataFlavorSupported(flavor: DataFlavor) = flavor in transferDataFlavors
        override fun getTransferData(flavor: DataFlavor): Any = when (flavor) { HTML -> html; DataFlavor.stringFlavor -> text; else -> throw UnsupportedFlavorException(flavor) }
    }
}

/** One without a name was not in a file. */
class Picture(val name: String?, val mime: String, val bytes: ByteArray)

private const val LARGEST_PICTURE = 60L * 1024 * 1024
private fun starts(file: File) = file.inputStream().use { it.readNBytes(12) }.toString(Charsets.ISO_8859_1).let { s -> listOf("\u0089PNG", "\u00ff\u00d8\u00ff", "GIF8", "BM").any(s::startsWith) || s.startsWith("RIFF") && s.endsWith("WEBP") }

/** A file if it is a picture that can be shown. Only its first bytes are read of any other, which can be large. */
fun pictureIn(file: File): Picture? = runCatching {
    if (!starts(file) || file.length() > LARGEST_PICTURE) return null
    val bytes = file.readBytes()
    val kind = Codec.makeFromData(Data.makeFromBytes(bytes)).use { it.encodedImageFormat }
    Picture(file.name, "image/${kind.name.lowercase()}", bytes)
}.getOrNull()
