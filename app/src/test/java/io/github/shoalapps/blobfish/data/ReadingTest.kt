package io.github.shoalapps.blobfish.data

import io.github.shoalapps.blobfish.data.ReadingBlock.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingTest {
    private fun words(blocks: List<ReadingBlock>) = blocks.filterIsInstance<Words>()

    @Test fun htmlParagraphsAndStyles() {
        val b = HtmlReading.parse("<p>Hello  <b>big <i>world</i></b>\n!</p><p>Tom &amp; Jerry&#8217;s &nbsp;caf&eacute;</p>")
        assertEquals(listOf("Hello big world !", "Tom & Jerry’s \u00A0café"), words(b).map { it.text })
        assertEquals(setOf(ReadingSpan(6, 15, TextStyleKind.BOLD), ReadingSpan(10, 15, TextStyleKind.ITALIC)), words(b)[0].spans.toSet())
    }

    @Test fun htmlLinksAreResolvedAndOnlyForTheWeb() {
        val b = words(HtmlReading.parse("<a href='/x?a=1&amp;b=2'>one</a> <a href=\"javascript:alert(1)\">two</a> <a href=intent://x>three</a>", "https://ex.org/post/1"))
        assertEquals("one two three", b[0].text)
        assertEquals(listOf(ReadingSpan(0, 3, link = "https://ex.org/x?a=1&b=2")), b[0].spans.filter { it.link != null })
    }

    @Test fun htmlListsQuotesHeadingsAndCode() {
        val b = HtmlReading.parse("<h2>Title</h2><ol start=3><li>a<ul><li>b</li></ul></li><li>c</li></ol><blockquote><p>q</p></blockquote><pre>x &lt; 1\n  y</pre><hr>after")
        assertEquals(Words("Title", heading = 2), b[0])
        assertEquals(listOf("3." to 1, "•" to 2, "4." to 1), words(b).filter { it.marker != null }.map { it.marker to it.indent })
        assertEquals(1, words(b).first { it.text == "q" }.quote)
        assertTrue(Code("x < 1\n  y") in b)
        assertEquals(listOf(Rule, Words("after")), b.takeLast(2))
    }

    @Test fun htmlPicturesAndHiddenParts() {
        val b = HtmlReading.parse("<script>if (a<b) x('</p>')</script><style>p{}</style><p>a<img src='/i.png' alt='A \"cat\"'>b<img src='https://t.co/p.gif' width=1 height=1></p><iframe src='//www.youtube.com/embed/abcdef12345'></iframe>", "https://ex.org/")
        assertEquals(Words("a"), b[0])
        assertEquals(Picture("https://ex.org/i.png", "A \"cat\""), b[1])
        assertEquals(Words("b"), b[2])
        assertEquals("https://www.youtube.com/watch?v=abcdef12345", (b[3] as Words).spans[0].link)
        assertEquals(4, b.size)
    }

    @Test fun htmlSurvivesBrokenMarkup() {
        assertEquals("1 < 2 and it's <3", HtmlReading.plain("1 < 2 and it's <3"))
        assertEquals("a b", HtmlReading.plain("<p title=\"x > y\">a</p><b>b"))
        for (bad in listOf("<", "<a", "<a href=", "<a href='x", "</", "&", "&#xFFFFFF;", "&#55555;", "<!--", "<pre>", "<b><p></b></p>", "<li>")) HtmlReading.parse(bad)
    }

    @Test fun styleCarriesAcrossParagraphs() {
        val b = words(HtmlReading.parse("<b>one<p>two</p></b> three"))
        assertEquals(listOf("one", "two", "three"), b.map { it.text })
        assertEquals(listOf(1, 1, 0), b.map { it.spans.size })
    }

    @Test fun markdownBasics() {
        val b = MarkdownReading.parse("# Hi\n\nSome **bold** and *it* `co*de*`\nsame line  \nnew line\n\n- one\n  - two\n1. three\n\n> quoted\n> more\n\n```kotlin\nval a = 1\n```\n---\nend")
        assertEquals(Words("Hi", heading = 1), b[0])
        val p = b[1] as Words
        assertEquals("Some bold and it co*de* same line\nnew line", p.text)
        assertEquals(setOf(ReadingSpan(5, 9, TextStyleKind.BOLD), ReadingSpan(14, 16, TextStyleKind.ITALIC), ReadingSpan(17, 23, TextStyleKind.CODE)), p.spans.toSet())
        assertEquals(listOf("•" to 1, "•" to 2, "1." to 1), words(b).filter { it.marker != null }.map { it.marker to it.indent })
        assertEquals(Words("quoted more", quote = 1), b[5])
        assertEquals(listOf(Code("val a = 1"), Rule, Words("end")), b.takeLast(3))
    }

    @Test fun markdownLinks() {
        fun links(s: String) = words(MarkdownReading.parse(s, "https://lemmy.world")).flatMap { w -> w.spans.filter { it.link != null }.map { w.text.substring(it.start, it.end) to it.link } }
        assertEquals(listOf("a site" to "https://ex.org/a_(b)"), links("see [a site](https://ex.org/a_(b)) now"))
        assertEquals(listOf("https://ex.org/x_y_z" to "https://ex.org/x_y_z"), links("(https://ex.org/x_y_z)."))
        assertEquals(listOf("!kotlin@programming.dev" to "https://programming.dev/c/kotlin"), links("go to !kotlin@programming.dev!"))
        assertEquals(listOf("here" to "https://lemmy.world/c/news"), links("[here](/c/news)"))
        assertEquals(emptyList<Any>(), links("[bad](javascript:alert(1)) me@example.org"))
        assertEquals(listOf(Picture("https://ex.org/i.png", "alt")), MarkdownReading.parse("![alt](https://ex.org/i.png)"))
    }

    @Test fun markdownLeavesOrdinaryTextAlone() {
        for (s in listOf("snake_case_name stays", "2 * 3 * 4", "a ** b", "wow!", "[not a link]", "5 < 6 & 7")) assertEquals(s, MarkdownReading.plain(s))
        assertEquals("*literal*", MarkdownReading.plain("\\*literal\\*"))
        val long = "[" + "word ".repeat(20_000)
        assertEquals(long.trim(), MarkdownReading.plain(long))
        assertEquals("Plot He wins", MarkdownReading.plain("::: spoiler Plot\nHe wins\n:::"))
    }

    @Test fun addresses() {
        assertEquals("https://example.com/feed", WebAddress.typed(" example.com/feed "))
        assertEquals("https://example.com/rss", WebAddress.typed("feed://example.com/rss"))
        assertEquals("https://example.com/rss", WebAddress.typed("feed:http://example.com/rss"))
        assertNull(WebAddress.typed("not an address"))
        assertNull(WebAddress.typed("ftp://example.com"))
        assertNull(WebAddress.resolve("https://a.b/", "file:///etc/passwd"))
        assertEquals("https://a.b/c.xml", WebAddress.resolve("https://a.b", "c.xml"))
    }
}
