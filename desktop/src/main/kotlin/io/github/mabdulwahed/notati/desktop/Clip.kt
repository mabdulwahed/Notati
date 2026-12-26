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
    /** The pictures on it: one that was copied, as PNG, or the picture files that were. */
    fun pictures(): List<Picture>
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

    override fun pictures(): List<Picture> = patiently {
        when {
            board.isDataFlavorAvailable(DataFlavor.javaFileListFlavor) -> (board.getData(DataFlavor.javaFileListFlavor) as List<*>).mapNotNull { (it as? File)?.let(::pictureIn) }
            board.isDataFlavorAvailable(DataFlavor.imageFlavor) -> listOf(Picture(null, "image/png", png(board.getData(DataFlavor.imageFlavor) as java.awt.Image)))
            else -> emptyList()
        }
    }.orEmpty()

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

/** A file if it is a picture that can be shown. */
fun pictureIn(file: File): Picture? = runCatching {
    val bytes = file.readBytes()
    val kind = Codec.makeFromData(Data.makeFromBytes(bytes)).use { it.encodedImageFormat }
    Picture(file.name, "image/${kind.name.lowercase()}", bytes)
}.getOrNull()
