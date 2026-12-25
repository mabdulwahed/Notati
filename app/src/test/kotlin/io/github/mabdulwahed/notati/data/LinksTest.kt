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

    @Test fun `a post on X is read from what X says of it`() {
        fun post(url: String) = linkOf(url)?.post
        assertEquals(Post("some_one", "20"), post("https://x.com/some_one/status/20?s=46&t=abc"))
        assertEquals(Post("some_one", "20"), post("https://mobile.twitter.com/some_one/status/20/photo/1"))
        assertEquals(Post(null, "20"), post("https://x.com/i/web/status/20"))
        assertEquals(Post(null, "20"), post("https://x.com/i/status/20"))
        for (url in listOf("https://x.com/some_one", "https://netflix.com/a/status/20")) assertEquals(null, post(url))
        val said = readPost("""{"author_name":"اسم الحساب","html":"\u003cblockquote class=\"twitter-tweet\"\u003e\u003cp lang=\"ar\" dir=\"rtl\"\u003eخمس طرق &amp; أكثر\u003cbr\u003eلترتيب العمل \u003ca href=\"https://t.co/a1\"\u003ehttps://t.co/a1\u003c/a\u003e \u003ca href=\"https://t.co/b2\"\u003epic.twitter.com/b2\u003c/a\u003e\u003c/p\u003e&mdash; اسم الحساب (@a) \u003ca href=\"x\"\u003eDecember 25\u003c/a\u003e\u003c/blockquote\u003e"}""")
        assertEquals(Preview("خمس طرق & أكثر لترتيب العمل", null, "اسم الحساب"), said)
        assertEquals(Preview("", null, "A"), readPost("""{"author_name":"A","html":"<p>pic.x.com/b2</p>"}"""))
    }

    @Test fun `titles that say nothing are left out, and long ones are cut between words`() {
        for (title in listOf("X", " Instagram ", "Just a moment...")) assertEquals(true, saysNothing(title))
        assertEquals(false, saysNothing("X-ray"))
        assertEquals("قصير", shortTitle("قصير"))
        assertEquals("one two three…", shortTitle("one two three, four", 16))
        assertEquals("a".repeat(20) + "…", shortTitle("a".repeat(40), 20))
    }
}
