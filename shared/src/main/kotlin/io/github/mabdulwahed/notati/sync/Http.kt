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

/** A word as a part of an address. */
fun encoded(text: String) = buildString { for (b in text.toByteArray()) { val c = b.toInt().toChar(); if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "_-!.~'()*") append(c) else append("%%%02X".format(java.util.Locale.ROOT, b)) } }

/** Goes on to where a server sends it. The key is for the first one only: OneDrive's files are at addresses that are keys by themselves. */
fun request(method: String, url: String, headers: Map<String, String> = emptyMap(), body: Sent? = null): Answer {
    val answer = once(method, url, headers, body)
    if (method != "GET" || answer.status !in setOf(301, 302, 303, 307, 308)) return answer
    var (now, at) = answer to url
    repeat(5) {
        val to = now.headers("Location")?.let { URL(URL(at), it) } ?: return now
        now.close()
        val same = to.authority == URL(at).authority && to.protocol == URL(at).protocol
        at = to.toString()
        now = once(method, at, if (same) headers else headers - "Authorization", null)
        if (now.status !in 301..308 || now.status == 304) return now
    }
    return now
}

private fun once(method: String, url: String, headers: Map<String, String>, body: Sent?): Answer {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.requestMethod = method
        connection.instanceFollowRedirects = false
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
