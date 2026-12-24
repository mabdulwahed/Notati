package io.github.mabdulwahed.notati.sync

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** The answer of a server. `body` is read to its end or not at all, by whoever asked. */
class Answer(val status: Int, val headers: (String) -> String?, private val connection: HttpURLConnection) : AutoCloseable {
    val body: InputStream get() = (if (status < 400) connection.inputStream else connection.errorStream) ?: InputStream.nullInputStream()
    fun text() = body.use { it.readBytes().decodeToString() }
    override fun close() = connection.disconnect()
}

/** What is sent: `write` puts exactly `length` bytes into the stream. */
class Sent(val type: String, val length: Long, val write: (java.io.OutputStream) -> Unit) {
    companion object { fun text(type: String, text: String) = text.toByteArray().let { bytes -> Sent(type, bytes.size.toLong()) { it.write(bytes) } } }
}

fun request(method: String, url: String, headers: Map<String, String> = emptyMap(), body: Sent? = null): Answer {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.requestMethod = method
        connection.connectTimeout = 20_000; connection.readTimeout = 60_000
        headers.forEach(connection::setRequestProperty)
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", body.type)
            connection.setFixedLengthStreamingMode(body.length)
            connection.outputStream.use(body.write)
        }
        return Answer(connection.responseCode, connection::getHeaderField, connection)
    } catch (e: Exception) { connection.disconnect(); throw e }
}
