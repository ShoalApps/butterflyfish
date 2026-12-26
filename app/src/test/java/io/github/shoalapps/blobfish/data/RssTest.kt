package io.github.shoalapps.blobfish.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.Instant

class RssTest {
    @get:Rule val folder = TemporaryFolder()

    private val rss = """<?xml version="1.0"?>
        <rss version="2.0" xmlns:content="http://purl.org/rss/1.0/modules/content/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:media="http://search.yahoo.com/mrss/" xmlns:atom="http://www.w3.org/2005/Atom">
        <channel><title>News &amp; views</title><atom:link href="https://ex.org/feed" rel="self"/><link>https://ex.org</link>
        <item><title>First &lt;i&gt;one&lt;/i&gt;</title><link>/1</link><guid isPermaLink="false">id-1</guid><pubDate>Thu, 24 Dec 2026 10:00:00 +0100</pubDate><dc:creator><![CDATA[Ada]]></dc:creator>
          <description>Short</description><content:encoded><![CDATA[<p>Long &nbsp;text</p><img src="/a.jpg">]]></content:encoded></item>
        <item><title>Second</title><guid>https://ex.org/2</guid><description><![CDATA[<p>Body</p>]]></description><enclosure url="https://ex.org/e.mp3" type="audio/mpeg"/><media:thumbnail url="https://ex.org/t.jpg"/></item>
        </channel></rss>"""

    @Test fun readsRss() {
        val f = RssParser.parse(rss, "https://ex.org/feed")!!
        assertEquals("News & views", f.title)
        assertEquals("https://ex.org", f.site)
        val (a, b) = f.articles
        assertEquals("First one", a.title); assertEquals("https://ex.org/1", a.link); assertEquals("Ada", a.author); assertEquals("Short", a.summary)
        assertEquals("https://ex.org/a.jpg", a.picture); assertEquals(Instant.parse("2026-12-24T09:00:00Z").toEpochMilli(), a.at)
        assertEquals("https://ex.org/2", b.link); assertEquals("Body", b.summary); assertEquals("https://ex.org/e.mp3", b.audio); assertEquals("https://ex.org/t.jpg", b.picture); assertEquals(0L, b.at)
    }

    @Test fun readsAtomInAllItsWays() {
        val f = RssParser.parse("""<feed xmlns="http://www.w3.org/2005/Atom"><title type="text">A</title><link rel="self" href="https://ex.org/a.xml"/><link href="https://ex.org/"/><author><name>Bo</name></author>
            <entry><id>1</id><title>T &amp;amp; U</title><link rel="alternate" href="p/1"/><updated>2026-01-02T03:04:05Z</updated><content type="xhtml"><div xmlns="http://www.w3.org/1999/xhtml"><p>Read <a href="https://x.y/">this</a> now</p></div></content></entry>
            <entry><id>2</id><title type="html">&lt;b&gt;H&lt;/b&gt;</title><published>2026-01-01T00:00:00+02:00</published><updated>2026-02-01T00:00:00Z</updated><summary>Plain
            text</summary></entry></feed>""", "https://ex.org/a.xml")!!
        assertEquals("A", f.title)
        assertEquals("https://ex.org/p/1", f.articles[0].link)
        assertEquals("Read this now", f.articles[0].summary)
        assertEquals("Bo", f.articles[0].author)
        assertEquals("H", f.articles[1].title)
        assertEquals(Instant.parse("2025-12-31T22:00:00Z").toEpochMilli(), f.articles[1].at)
    }

    @Test fun readsOldRdfAndJsonFeed() {
        val rdf = RssParser.parse("""<rdf:RDF xmlns:rdf="r" xmlns="http://purl.org/rss/1.0/" xmlns:dc="d"><channel><title>Old</title><link>http://o.org/</link></channel><item><title>I</title><link>http://o.org/i</link><dc:date>2020-05-06</dc:date></item></rdf:RDF>""", "https://o.org/r")!!
        assertEquals("I", rdf.articles.single().title)
        val j = RssParser.parse("""{"version":"https://jsonfeed.org/version/1.1","title":"J","items":[{"id":7,"url":"https://j.org/7","title":"a < b","content_text":"one\n\ntwo","date_published":"2026-03-04T05:06:07-08:00","authors":[{"name":"Cy"}]}]}""", "https://j.org/f.json")!!
        assertEquals("a < b", j.articles.single().title); assertEquals("one two", j.articles.single().summary); assertEquals("Cy", j.articles.single().author)
        assertNull(RssParser.parse("""{"error":"no"}""", "https://j.org"))
    }

    @Test fun mendsBrokenXmlAndRefusesTraps() {
        assertEquals("Q&A – é", RssParser.parse("<rss><channel><title>Q&A &ndash; &eacute;</title><item><title>x &amp; y</title></item></channel></rss>", "https://e.org")!!.title)
        assertNull(RssParser.parse("<!DOCTYPE x [<!ENTITY a \"b\">]><rss><channel><title>&a;</title></channel></rss>", "https://e.org"))
        assertNotNull(RssParser.parse("<?xml version=\"1.0\"?><!DOCTYPE rss SYSTEM \"http://127.0.0.1:1/never.dtd\"><rss><channel><title>t</title></channel></rss>", "https://e.org"))
        assertNull(RssParser.parse("<!DOCTYPE html><html></html>", "https://e.org"))
        assertNull(RssParser.parse("<rss><channel>", "https://e.org"))
        assertNull(RssParser.parse("<a>".repeat(100_000), "https://e.org"))
    }

    @Test fun readsDates() {
        fun at(s: String) = RssParser.date(s)?.toString()
        assertEquals("2026-12-24T18:30:00Z", at("Thu, 24 Dec 2026 18:30:00 GMT"))
        assertEquals("2026-12-24T23:30:00Z", at("24 Dec 26 18:30 EST"))
        assertEquals("2026-12-24T17:30:05Z", at("Thursday, 24 December 2026 18:30:05 +0100"))
        assertEquals("2026-12-24T18:30:00Z", at("2026-12-24 18:30:00"))
        assertEquals("2026-12-24T17:30:00.123Z", at("2026-12-24T18:30:00.123+0100"))
        assertNull(at("yesterday")); assertNull(at("99 Foo 2026"))
    }

    @Test fun findsFeedsInPages() {
        val page = """<html><head><LINK rel="stylesheet" href="a.css"><link rel="alternate" type="application/rss+xml" title="Posts" href="/feed/"><link type='application/atom+xml' rel='alternate' href='https://ex.org/atom'></head>"""
        assertEquals(listOf("https://ex.org/feed/" to "Posts", "https://ex.org/atom" to "ex.org"), RssParser.linked(page, "https://ex.org/blog"))
    }

    @Test fun opmlGoesRoundTrip() {
        val list = listOf(Opml.Entry("https://a.org/f?x=1&y=2", "A & \"B\"", ""), Opml.Entry("https://c.org/f", "C", "Tech <3"))
        assertEquals(list, Opml.read(Opml.write(list)))
        assertEquals(listOf(Opml.Entry("https://d.org/f", "D", "")), Opml.read("<opml><body><outline text='D' xmlUrl='http://d.org/f'/><outline text='no address'/></body></opml>"))
    }

    private fun feed(vararg ids: String) = "<rss><channel><title>F</title>" + ids.joinToString("") { "<item><guid>$it</guid><title>$it</title></item>" } + "</channel></rss>"

    @Test fun followsRefreshesAndRemembers() = runBlocking {
        var time = 1_000_000_000L
        var body: String? = feed("a", "b")
        var asked = 0
        var fail = false
        val fetch = { url: String, _: String?, _: String? -> asked++; if (fail) throw IOException("no"); RssAnswer(url, body, "tag") }
        val store = RssStore(folder.root, { time }, fetch)
        assertTrue(store.add("f.org/rss") is RssStore.Found.Added)
        assertEquals(listOf("a", "b"), store.state.value.articles.map { it.id })
        val keyA = store.state.value.articles[0].key
        store.setRead(listOf(keyA), true); store.setStarred(keyA, true)
        assertEquals(1, store.state.value.unread())

        // Too soon to ask again.
        store.refresh(); assertEquals(1, asked)
        time += RssStore.REFRESH_AFTER + 1
        store.setNotify(store.state.value.feeds.single().url, true)
        assertTrue(store.refresh(which = { !it.notify }).isEmpty())
        body = feed("c", "b")
        // Only what wasn't there before, and the bell stays on through a refresh.
        assertEquals(listOf("c"), store.refresh(which = { it.notify }).map { it.id })
        assertTrue(store.state.value.feeds.single().notify)
        assertEquals(listOf("c", "a", "b"), store.state.value.articles.map { it.id })
        body = null
        store.refresh(force = true)
        assertEquals(3, store.state.value.articles.size)
        fail = true
        store.refresh(force = true)
        assertTrue(store.state.value.feeds.single().problem)
        assertEquals(3, store.state.value.articles.size)

        val again = RssStore(folder.root, { time }, fetch)
        again.load()
        assertEquals(store.state.value, again.state.value)
        store.remove("https://f.org/rss")
        assertEquals(RssState(loaded = true), store.state.value)
        assertEquals(listOf("feeds.json"), folder.root.list()!!.toList())
    }

    @Test fun articleHtmlStaysOnDiskUntilAskedFor() = runBlocking {
        var body = """<rss version="2.0"><channel><title>F</title><item><guid>a</guid><title>A</title><description>&lt;p&gt;Hello&lt;/p&gt;</description></item></channel></rss>"""
        val store = RssStore(folder.root) { url, _, _ -> RssAnswer(url, body) }
        store.add("f.org/rss")
        val a = store.state.value.articles.single()
        assertEquals("", a.html)
        assertEquals("<p>Hello</p>", store.html(a))
        // Still there once the feed stops listing it.
        body = body.replace("<guid>a<", "<guid>b<").replace("Hello", "Bye")
        store.refresh(force = true)
        assertEquals(listOf("<p>Bye</p>", "<p>Hello</p>"), store.state.value.articles.sortedByDescending { it.id }.map { store.html(it) })
    }

    @Test fun keepsOnlySoMuchButNeverDropsStars() = runBlocking {
        var time = 1_000_000_000_000L
        var n = 0
        val store = RssStore(folder.root, { time }) { url, _, _ -> n++; RssAnswer(url, feed(*Array(150) { "$n-$it" })) }
        store.add("f.org")
        val first = store.state.value.articles.last().key
        store.setStarred(first, true)
        repeat(3) { time += 1000; store.refresh(force = true) }
        assertEquals(RssStore.KEEP + 1, store.state.value.articles.size)
        assertNotNull(store.state.value.article(first))
    }

    @Test fun addsFromAWebPage() = runBlocking {
        val pages = mapOf(
            "https://one.org" to """<html><link rel="alternate" type="application/rss+xml" href="/f"></html>""", "https://one.org/f" to feed("x"),
            "https://two.org" to """<html><link rel="alternate" type="application/rss+xml" title="A" href="/a"><link rel="alternate" type="application/rss+xml" title="B" href="/b"></html>""",
            "https://bare.org" to "<html></html>", "https://bare.org/rss" to feed("y"),
        )
        val store = RssStore(folder.root) { url, _, _ -> RssAnswer(url, pages[url] ?: throw IOException("404")) }
        assertEquals("https://one.org/f", (store.add("one.org") as RssStore.Found.Added).feed.url)
        assertEquals(listOf("A", "B"), (store.add("two.org") as RssStore.Found.Several).feeds.map { it.second })
        assertEquals("https://bare.org/rss", (store.add("bare.org") as RssStore.Found.Added).feed.url)
        assertEquals(1, store.import(listOf(Opml.Entry("https://one.org/f", "again", ""), Opml.Entry("https://new.org/f", "New", "x"))))
        assertFalse(store.export().contains("again"))
    }

    @Test fun readsTheEncodingItIsGiven() {
        assertEquals("<?xml version='1.0' encoding='ISO-8859-1'?>é", RssStore.decode("<?xml version='1.0' encoding='ISO-8859-1'?>é".toByteArray(Charsets.ISO_8859_1), null))
        assertEquals("é", RssStore.decode("é".toByteArray(), null))
    }

    @Test fun searchWantsEveryWordWhereverItIs() {
        val feeds = listOf(RssFeed("https://a.example/feed", "Le Monde"), RssFeed("https://b.example/feed", "Kitchen"))
        val cafe = RssArticle("https://a.example/feed", "1", "Un Café à Paris", author = "Zoë")
        val soup = RssArticle("https://b.example/feed", "2", "Soup", summary = "Better than any cafe")
        val state = RssState(feeds, listOf(cafe, soup))
        assertEquals(listOf(cafe, soup), state.search("  CAFE "))
        assertEquals(listOf(cafe), state.search("zoe monde café"))
        assertEquals(listOf(soup), state.search("kitchen soup"))
        assertEquals(emptyList<RssArticle>(), state.search("soup paris"))
        assertEquals(emptyList<RssArticle>(), state.search("  "))
    }
}
