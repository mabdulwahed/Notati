package io.github.mabdulwahed.notati.data

import io.github.mabdulwahed.notati.text.parseHtml
import org.junit.Assert.assertEquals
import org.junit.Test

class LinksTest {
    @Test fun `links are found once each and in order`() {
        val doc = parseHtml("""<p>http://b.org/x#top ثم <a href="https://a.com">هنا</a> و https://b.org/x.</p><p>www.c.net/(1) <a href="mailto:me@d.com">بريد</a></p><pre><code>https://code.com</code></pre>""")
        assertEquals(listOf("https://b.org/x", "https://a.com", "https://www.c.net/(1)"), linksOf(doc).map { it.key })
        assertEquals("c.net", linksOf(doc)[2].host)
        assertEquals(listOf("https://e.com"), linksOf(Note("n", "انظر https://e.com", "<p>نص</p>", "نص")).map { it.key })
    }

    @Test fun `an address is not shown twice on a card`() {
        val note = Note("n", "عنوان", "", "قبل https://a.com/x?y=1 بعد\nhttps://a.com")
        assertEquals("قبل بعد", contentsOf(note).text)
        assertEquals("قبل https://a.com/x?y=1 بعد https://a.com", contentsOf(note, listOf("a.com")).text)
    }

    @Test fun `a page is read in its own letters`() {
        val page = readPage("""<head><meta charset=windows-1256><TITLE>
            خبر &quot;اليوم&quot; </TITLE><meta name='twitter:image' content='//cdn.a.com/p 1.jpg'></head>""".toByteArray(charset("windows-1256")), "text/html", "https://a.com/n/1")
        assertEquals(Page("خبر \"اليوم\"", "https://cdn.a.com/p%201.jpg"), page)
        val og = readPage("""<meta content="A > B" property="og:title"/><title>no</title><meta property="og:image" content="http://a.com/i.png">""".toByteArray(), "text/html;charset=UTF-8", "https://a.com")
        assertEquals(Page("A > B", "https://a.com/i.png"), og)
        assertEquals(Page("", null), readPage(ByteArray(0), null, "https://a.com"))
    }
}
