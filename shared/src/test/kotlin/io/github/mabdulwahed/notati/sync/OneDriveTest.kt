package io.github.mabdulwahed.notati.sync

import com.sun.net.httpserver.HttpServer
import io.github.mabdulwahed.notati.data.string
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64

/** The requests themselves, against a server on this machine that answers as Microsoft's do. */
class OneDriveTest {
    @get:Rule val folder = TemporaryFolder()
    private class Asked(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray) { val text get() = body.decodeToString() }
    private class Reply(val status: Int, val body: String, vararg val headers: Pair<String, String>)
    private val asked = ArrayList<Asked>()
    private var reply: (Asked) -> Reply = { Reply(500, "") }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val base get() = "http://127.0.0.1:${server.address.port}"
    private val kept = MemoryKept()
    private var time = 1_000_000_000L
    private val account by lazy { Account(kept, "$base/oauth", { time }) }
    private val waits = ArrayList<Long>()
    private val drive by lazy { OneDrive(account, "$base/v1.0") { waits += it } }

    @Before fun open() {
        server.createContext("/") { x ->
            val a = Asked(x.requestMethod, x.requestURI.toString(), x.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() }, x.requestBody.readBytes())
            asked += a
            val r = reply(a)
            r.headers.forEach { (k, v) -> x.responseHeaders.add(k, v) }
            val bytes = r.body.toByteArray()
            x.sendResponseHeaders(r.status, if (bytes.isEmpty()) -1 else bytes.size.toLong()); x.responseBody.use { if (bytes.isNotEmpty()) it.write(bytes) }
        }
        server.start()
    }
    @After fun close() = server.stop(0)

    private fun signedIn() = kept.put("refresh" to "r1", "access" to "a1", "until" to "${time + 3_600_000}")
    private fun decoded(text: String) = URLDecoder.decode(text.replace("+", "%2B"), "UTF-8")
    private fun words(form: String) = form.split('&').associate { it.substringBefore('=') to decoded(it.substringAfter('=')) }
    private fun form(a: Asked) = words(a.text)

    @Test fun `signing in keeps what is needed, and renews it before it ends`() {
        val page = words(account.signInPage().substringAfter("$base/oauth/authorize?"))
        assertEquals("openid profile Files.ReadWrite.AppFolder User.Read offline_access", page["scope"]); assertEquals(Account.RETURN, page["redirect_uri"])
        assertEquals("S256", page["code_challenge_method"])
        assertFalse("not from here", account.finish("${Account.RETURN}?code=c&state=other"))
        val claims = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"me","preferred_username":"أنا@example.com"}""".toByteArray())
        reply = { Reply(200, """{"access_token":"a1","refresh_token":"r1","expires_in":3600,"id_token":"x.$claims.y"}""") }
        assertTrue(account.finish("${Account.RETURN}/?code=c1%2F2&state=${page["state"]}#"))
        val sent = form(asked.single())
        assertEquals("c1/2", sent["code"])
        assertEquals(page["code_challenge"], Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(sent["code_verifier"]!!.toByteArray())))
        assertEquals("me" to "أنا@example.com", account.id to account.email)
        assertEquals("a1", account.token()); assertEquals(1, asked.size)

        time += 56 * 60_000
        reply = { Reply(200, """{"access_token":"a2","refresh_token":"r2","expires_in":3600}""") }
        assertEquals("a2", account.token()); assertEquals("r1", form(asked.last())["refresh_token"])
        time += 60 * 60_000
        reply = { Reply(503, "") }
        assertTrue(runCatching { account.token() }.exceptionOrNull() !is SignedOut); assertTrue("busy is not signed out", account.signedIn)
        reply = { Reply(400, """{"error":"invalid_grant","error_description":"expired"}""") }
        assertTrue(runCatching { account.token() }.exceptionOrNull() is SignedOut); assertFalse(account.signedIn)
    }

    @Test fun `changes come in pages, and a busy server is asked again`() {
        signedIn()
        var busy = true
        reply = { a -> when {
            busy -> { busy = false; Reply(429, "", "Retry-After" to "7") }
            a.path.endsWith("/delta") -> Reply(200, """{"value":[{"id":"1","name":"a.json","eTag":"t1","file":{}},{"id":"2","name":"notes","folder":{}}],"@odata.nextLink":"$base/v1.0/next"}""")
            else -> Reply(200, """{"value":[{"id":"1","name":"a.json","eTag":"t2","file":{}},{"id":"3","deleted":{}}],"@odata.deltaLink":"$base/v1.0/later"}""")
        } }
        val (items, link) = drive.changes(null)
        assertEquals(listOf(7000L), waits)
        assertEquals("$base/v1.0/later", link)
        assertEquals(listOf(Item("1", "a.json", "t2"), Item("2", "notes", isFile = false), Item("3", isFile = false, deleted = true)), items)
        assertEquals("Bearer a1", asked.last().headers["authorization"])
    }

    @Test fun `a refused token is renewed once`() {
        signedIn()
        reply = { a -> when {
            a.path.startsWith("/oauth") -> Reply(200, """{"access_token":"a2","refresh_token":"r2","expires_in":3600}""")
            a.headers["authorization"] == "Bearer a1" -> Reply(401, "{}")
            else -> Reply(200, """{"id":"i","size":5,"file":{}}""")
        } }
        assertEquals(5L, drive.sizeOf("i")); assertEquals(3, asked.size); assertTrue(waits.isEmpty())
        // One that is not taken either is not asked for again and again.
        asked.clear()
        reply = { a -> if (a.path.startsWith("/oauth")) Reply(200, """{"access_token":"a3","expires_in":3600}""") else Reply(401, "{}") }
        assertEquals(401, (runCatching { drive.sizeOf("i") }.exceptionOrNull() as DriveError).status)
        assertEquals(3, asked.size); assertTrue(account.signedIn)
    }

    @Test fun `a file is kept under another name, and the time there is known`() {
        signedIn()
        assertNull(drive.time)
        reply = { Reply(200, if (it.method == "GET") "{cut" else "{}") }
        drive.duplicate("folders.json", "folders-1.json")
        asked.last().let { assertEquals("PUT" to "{cut", it.method to it.text); assertTrue(it.path.endsWith("approot:/folders-1.json:/content")) }
        assertTrue(java.time.Duration.between(drive.time!!, java.time.Instant.now()).abs().toMinutes() < 2)
    }

    @Test fun `a long wait is left for later`() {
        signedIn()
        reply = { Reply(429, "", "Retry-After" to "300") }
        assertEquals(300L, (runCatching { drive.sizeOf("i") }.exceptionOrNull() as DriveError).wait)
        assertEquals(1, asked.size); assertTrue(waits.isEmpty())
        reply = { Reply(503, "", "Retry-After" to "20") }
        assertEquals(20L, (runCatching { drive.sizeOf("i") }.exceptionOrNull() as DriveError).wait)
        assertEquals(listOf(20_000L, 20_000L, 20_000L), waits)
    }

    @Test fun `writing says which version it is written over`() {
        signedIn()
        reply = { Reply(412, """{"error":{"code":"x","message":"changed"}}""") }
        val error = runCatching { drive.write("notes/a.json", buildJsonObject { put("title", "ملاحظة") }, "tag") }.exceptionOrNull() as DriveError
        assertEquals(412 to "OneDrive 412: changed", error.status to error.message)
        asked.single().let { assertEquals("PUT" to "/v1.0/me/drive/special/approot:/notes/a.json:/content", it.method to it.path); assertEquals("tag", it.headers["if-match"]); assertEquals("""{"title":"ملاحظة"}""", it.text) }
        reply = { Reply(404, "") }
        assertNull(drive.readAt("labels.json"))
        drive.remove("x") // is gone already
        reply = { Reply(412, "{}") }
        assertEquals(412, (runCatching { drive.remove("x", "tag") }.exceptionOrNull() as DriveError).status)
        assertEquals("DELETE" to "tag", asked.last().let { it.method to it.headers["if-match"] })
    }

    @Test fun `a large file goes in pieces, and on from where it stopped`() {
        signedIn()
        val size = 7 * 1024 * 1024
        val file = File(folder.root, "big").apply { writeBytes(ByteArray(size) { (it % 251).toByte() }) }
        val got = java.io.ByteArrayOutputStream()
        var fail = true
        reply = { a -> when {
            a.method == "POST" -> Reply(200, """{"uploadUrl":"$base/up"}""")
            a.method == "GET" -> Reply(200, """{"nextExpectedRanges":["${got.size()}-"]}""")
            fail && got.size() > 0 -> { fail = false; Reply(400, "") }
            else -> { assertNull("the address is the key", a.headers["authorization"]); got.write(a.body); if (got.size() == size) Reply(201, """{"id":"i","file":{}}""") else Reply(202, "{}") }
        } }
        val session = object : Drive.Session { override var url: String? = null }
        assertTrue(runCatching { drive.upload("attachments/n/فيديو 1.mp4", file, "video/mp4", session) {} }.isFailure)
        assertEquals("$base/up", session.url)
        assertEquals("i", drive.upload("attachments/n/فيديو 1.mp4", file, "video/mp4", session) {}.id)
        assertNull(session.url)
        assertArrayEquals(file.readBytes(), got.toByteArray())
        assertEquals(1, asked.count { it.method == "POST" })
        assertTrue(decoded(asked.first().path).endsWith("approot:/attachments/n/فيديو 1.mp4:/createUploadSession"))
    }

    @Test fun `it tells the size of a file and which folders are empty`() {
        signedIn()
        reply = { Reply(200, """{"id":"i","size":5000000000,"file":{}}""") }
        assertEquals(5_000_000_000L, drive.sizeOf("i"))
        reply = { Reply(404, "") }
        assertNull(drive.sizeOf("i")); assertTrue(drive.emptyFolders("attachments").isEmpty())
        reply = { a -> if (a.path.contains("children")) Reply(200, """{"value":[{"id":"1","name":"a","folder":{"childCount":0},"lastModifiedDateTime":"2026-12-24T21:33:00Z"},{"id":"2","name":"b","folder":{"childCount":2},"lastModifiedDateTime":"2026-12-24T21:33:00Z"},{"id":"3","name":"c.pdf"}],"@odata.nextLink":"$base/v1.0/next"}""")
            else Reply(200, """{"value":[{"id":"4","name":"d","folder":{"childCount":0},"lastModifiedDateTime":"2026-12-24T21:33:00.123Z"}]}""") }
        assertEquals(listOf("1", "4"), drive.emptyFolders("attachments").map { it.id })
    }

    @Test fun `a file that is cut off is not kept`() {
        signedIn()
        val to = File(folder.root, "x/a.pdf")
        reply = { Reply(404, "") }
        assertTrue(runCatching { drive.download("i", to) }.isFailure); assertFalse(to.exists())
        reply = { Reply(200, "content") }
        drive.download("i", to); assertEquals("content", to.readText()); assertEquals(listOf("a.pdf"), to.parentFile!!.list()!!.toList())
    }

    @Test fun `a file is read from where it is, and the key does not go there`() {
        signedIn()
        val other = "http://localhost:${server.address.port}/files/x"
        reply = { a -> if (a.path == "/files/x") Reply(200, "content") else Reply(302, "", "Location" to other) }
        val to = File(folder.root, "a.pdf"); drive.download("i", to)
        assertEquals("content", to.readText()); assertNull(asked.last().headers["authorization"]); assertEquals("Bearer a1", asked.first().headers["authorization"])
        // On the same server it is still wanted.
        reply = { a -> if (a.path == "/files/x") Reply(200, """{"a":"b"}""") else Reply(302, "", "Location" to "/files/x") }
        assertEquals("b", drive.read("i").string("a")); assertEquals("Bearer a1", asked.last().headers["authorization"])
        reply = { Reply(302, "", "Location" to "/again") }
        assertTrue(runCatching { drive.read("i") }.isFailure)
    }

    @Test fun `what was sent with a token that is refused is sent again`() {
        signedIn()
        reply = { a -> when {
            a.path.startsWith("/oauth") -> Reply(200, """{"access_token":"a2","expires_in":3600}""")
            a.headers["authorization"] == "Bearer a1" -> Reply(401, "{}", "WWW-Authenticate" to "Bearer realm=\"\"")
            else -> Reply(200, """{"id":"i","eTag":"t","file":{}}""")
        } }
        assertEquals("t", drive.write("notes/a.json", buildJsonObject { put("a", "b") }, null).eTag)
        assertEquals("""{"a":"b"}""", asked.last().text)
    }

    @Test fun `words in an address`() = assertEquals("a%20b%2Bc%26%D9%85_-.~", encoded("a b+c&م_-.~"))
}
