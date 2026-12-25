package io.github.shoalapps.blobfish.ui

import io.github.shoalapps.blobfish.data.Author
import io.github.shoalapps.blobfish.data.FeedItem
import io.github.shoalapps.blobfish.data.MediaSource
import io.github.shoalapps.blobfish.data.Page
import io.github.shoalapps.blobfish.data.PlayableMedia
import io.github.shoalapps.blobfish.data.Post
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoPageTest {
    private fun item(id: String, media: PlayableMedia? = null) = FeedItem(
        Post("at://a/app.bsky.feed.post/$id", "cid", Author("did:a", "a.test", null, null), "", emptyList(), null, 0, 0, 0,
            images = emptyList(), card = null, quote = null, myLike = null, myRepost = null, replyRoot = null, media = listOfNotNull(media)), null, null)

    private fun clip(audio: Boolean = false, loop: Boolean = false) = PlayableMedia(listOf(MediaSource("https://v.test/a.m3u8", "application/x-mpegURL")), null, "", null, audio, loop)

    @Test fun `keeps looking until there is enough to swipe through`() = runBlocking {
        val asked = mutableListOf<String?>()
        val page = videoPage(null, enough = 2) { at ->
            asked += at
            Page(listOf(item("text$at"), item("video$at", clip()), item("gif$at", clip(loop = true)), item("sound$at", clip(audio = true))), "${(at?.toInt() ?: 0) + 1}")
        }
        assertEquals(listOf(null, "1"), asked)
        assertEquals(listOf("videonull", "video1"), page.items.map { it.post.uri.substringAfterLast('/') })
        assertEquals("2", page.cursor)
    }

    @Test fun `stops at the end, and after a while without any`() = runBlocking {
        var asked = 0
        assertEquals(Page<FeedItem>(emptyList(), null), videoPage(null) { asked++; Page(listOf(item("a")), null) })
        assertEquals(1, asked)
        asked = 0
        assertEquals("6", videoPage(null) { Page(listOf(item("a")), "${++asked}") }.cursor)
        assertEquals(6, asked)
    }
}
