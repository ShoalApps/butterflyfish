package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkPreviewTest {
    private val link = "https://example.com/news/a"
    private fun read(page: String) = LinkPreview.read(page, link, link)

    @Test fun readsWhatThePageSaysAboutItself() {
        val card = read("""<html><head><title>Plain &amp; simple</title>
            <meta content='Tom &amp; "Jerry" > the rest' property="og:title">
            <META NAME=description CONTENT="Less wanted"><meta property="og:description" content="Two
              lines"><meta property="og:image" content="/pic.png"></head>""")!!
        assertEquals("Tom & \"Jerry\" > the rest", card.title)
        assertEquals("Two lines", card.description)
        assertEquals("https://example.com/pic.png", card.picture)
        assertEquals(link, card.uri)
    }

    @Test fun makesDoWithTheTitle() {
        val card = read("<title lang=en> It&#39;s\n here </title><meta name=description content=About>")!!
        assertEquals("It's here", card.title)
        assertEquals("About", card.description)
        assertNull(card.picture)
        assertNull(read("<p>No name</p>"))
        assertNull(read("<title></title>"))
        assertNull(read("<title"))
        assertNull(read("<meta property=\"og:title\" content=\""))
    }

    @Test fun ignoresCodeCommentsAndDrawings() {
        val card = read("""<!-- <meta property="og:title" content="Old"> --><script>x = '<meta property="og:title" content="Code">'</script>
            <svg><title>Logo</title></svg><title>Right</title>""")!!
        assertEquals("Right", card.title)
        assertNull(read("<script><title>Never closed</title>"))
    }

    @Test fun refusesPicturesThatAreNotOnTheWeb() {
        assertNull(read("""<title>A</title><meta property="og:image" content="file:///data/secret">""")!!.picture)
        assertEquals("https://a.example/p.jpg", read("""<title>A</title><meta property="og:image" content="http://a.example/p.jpg">""")!!.picture)
    }

    @Test fun usesTheEncodingThePageNames() {
        val bytes = "<meta charset=\"iso-8859-1\"><title>Café</title>".toByteArray(Charsets.ISO_8859_1)
        assertEquals("Café", read(LinkPreview.decode(bytes, null))!!.title)
        assertEquals("Café", read(LinkPreview.decode("<title>Café</title>".toByteArray(), null))!!.title)
    }

    @Test fun knowsYouTubeVideos() {
        for (video in listOf("https://www.youtube.com/watch?v=abc", "https://youtu.be/abc?t=3", "https://m.youtube.com/shorts/abc")) assertTrue(video, LinkPreview.isYouTubeVideo(video))
        for (other in listOf("https://www.youtube.com/@someone", "https://youtu.be/", "https://notyoutube.com/watch?v=abc")) assertFalse(other, LinkPreview.isYouTubeVideo(other))
        val card = LinkPreview.readYouTube("""{"title":"A video","author_name":"Someone","thumbnail_url":"https://i.ytimg.com/vi/abc/hqdefault.jpg"}""", link)!!
        assertEquals(DraftCard(link, "A video", "Someone", "https://i.ytimg.com/vi/abc/hqdefault.jpg"), card)
        assertNull(LinkPreview.readYouTube("Not found", link))
    }

    @Test fun choosesTheLinkToShow() {
        val card = DraftCard(link, "A")
        assertNull(LinkPreview.wanted("No links", null, null))
        assertEquals(link, LinkPreview.wanted("See $link and https://b.example/x", null, null))
        assertEquals("https://example.com", LinkPreview.wanted("See example.com", null, null))
        // It stays once the words are gone, while they're being deleted, or when another link follows.
        assertNull(LinkPreview.wanted("", card, null))
        assertNull(LinkPreview.wanted("https://example.com/ne", card, null))
        assertNull(LinkPreview.wanted("https://b.example/x $link", card, null))
        assertEquals("https://b.example/x", LinkPreview.wanted("https://b.example/x", card, null))
        // Taken off, it doesn't come back, but another link may have one.
        assertNull(LinkPreview.wanted(link, null, link))
        assertEquals("$link/b", LinkPreview.wanted("$link/b", null, link))
    }

    @Test fun postsThePreview() {
        val thumb = JsonObject(mapOf("\$type" to JsonPrimitive("blob")))
        val attachment = LinkAttachment(link, "A", "B", thumb)
        val alone = PostRecords.embed(emptyList(), null, link = attachment)!!
        assertEquals("app.bsky.embed.external", alone["\$type"]!!.jsonPrimitive.content)
        assertEquals(link, alone["external"]!!.jsonObject["uri"]!!.jsonPrimitive.content)
        assertEquals(thumb, alone["external"]!!.jsonObject["thumb"])
        assertFalse("thumb" in PostRecords.embed(emptyList(), null, link = attachment.copy(thumb = null))!!["external"]!!.jsonObject)
        val both = PostRecords.embed(emptyList(), Ref("at://a", "c"), link = attachment)!!
        assertEquals("app.bsky.embed.recordWithMedia", both["\$type"]!!.jsonPrimitive.content)
        assertEquals(alone, both["media"])
        val picture = Atp.Attachment(thumb, "", 1, 1)
        assertEquals("app.bsky.embed.images", PostRecords.embed(listOf(picture), null, link = attachment)!!["\$type"]!!.jsonPrimitive.content)
    }
}
