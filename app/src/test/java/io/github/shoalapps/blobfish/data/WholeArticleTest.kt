package io.github.shoalapps.blobfish.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WholeArticleTest {
    private fun sentence(n: Int) = "This is paragraph $n of the article, which goes on for long enough to look like something worth reading. "
    private val article = (1..6).joinToString("") { "<p>${sentence(it)}</p>" }
    private fun words(page: String) = HtmlReading.parse(WholeArticle.find(page)!!, "https://example.com/a").filterIsInstance<ReadingBlock.Words>().map { it.text }

    @Test fun leavesOutEverythingAround() {
        val found = words("""<html><head><title>T</title></head><body><nav><p>${sentence(90)}</p></nav>
            <div class="page"><div class="social-share"><p>${sentence(91)}</p></div><h2>A heading</h2>$article
            <aside><p>${sentence(92)}</p></aside></div>
            <div id="comments"><p>${sentence(93)}</p><p>${sentence(94)}</p></div><footer><p>${sentence(95)}</p></footer></body></html>""")
        assertEquals(listOf("A heading") + (1..6).map { sentence(it).trim() }, found)
    }

    @Test fun trustsThePageWhenItSaysWhereTheArticleIs() {
        val others = (20..29).joinToString("") { "<div class=card><p>${sentence(it)}</p></div>" }
        assertEquals(6, words("<body><article>$article</article><section>$others</section></body>").size)
        // Not when that's only a teaser.
        assertEquals(6, words("<body><div>$article</div><article><p>${sentence(20)}</p></article></body>").size)
    }

    @Test fun keepsPartsThatHoldTheArticleWhateverTheyAreCalled() {
        assertEquals(6, words("<form id=aspnet><div class='content with-sidebar'>$article</div></form>").size)
    }

    @Test fun joinsAnArticleSplitIntoParts() {
        val parts = (1..6).joinToString("") { "<section><div><p>${sentence(it)}</p></div></section>" }
        assertEquals(6, words("<main>$parts</main>").size)
    }

    @Test fun copesWithTagsLeftOpen() {
        val found = words("<div><p>${sentence(1)}<p>${sentence(2)}</b><p>${sentence(3)} 1 < 2<img src=/x.png><p>${sentence(4)}")
        assertEquals(4, found.size)
        assertTrue(found[2].endsWith("1 < 2"))
        assertTrue(HtmlReading.parse(WholeArticle.find("<div>$article<p><img src=/x.png></p></div>")!!, "https://example.com/a").any { it is ReadingBlock.Picture })
    }

    @Test fun findsNothingOnAPageWithoutAnArticle() {
        assertNull(WholeArticle.find("<p>Please turn on JavaScript.</p>"))
        assertNull(WholeArticle.find("<ul>" + (1..60).joinToString("") { "<li><p><a href=/$it>${sentence(it)}</a></p></li>" } + "</ul>"))
        assertNull(WholeArticle.find(""))
    }

    @Test fun survivesVeryDeepPages() {
        val deep = "<div>".repeat(20_000) + article
        assertFalse(WholeArticle.find(deep).isNullOrEmpty())
    }
}
