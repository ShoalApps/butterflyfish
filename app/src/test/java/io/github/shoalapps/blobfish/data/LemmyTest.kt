package io.github.shoalapps.blobfish.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant

class LemmyTest {
    private fun json(s: String) = Json.parseToJsonElement(s) as JsonObject
    private fun c(id: Long, path: String, replies: Int = 0) = LemmyComment(id, path.split('.').map { it.toLong() }, "c$id", null, LemmyPerson("a", "a", "h", null), 1, 0, replies, false, "", false)

    @Test fun readsAPost() {
        val p = Lemmy.post(json("""{"post":{"id":5,"name":"Q &amp; A","url":"https://i.org/a.PNG?x=1","published":"2026-12-24T10:00:00.123456Z","ap_id":"https://i.org/post/5","nsfw":false,"featured_local":true,"locked":true},
            "creator":{"name":"ada","actor_id":"https://b.org/u/ada","avatar":"javascript:x"},"community":{"id":2,"name":"pics","title":"Pictures","actor_id":"https://c.org/c/pics","nsfw":true},
            "counts":{"score":-3,"comments":12},"subscribed":"Pending","my_vote":-1,"saved":true}"""))!!
        assertEquals("Q & A", p.title); assertTrue(p.isPicture); assertEquals(p.url, p.picture); assertEquals(-3, p.score); assertEquals(-1, p.vote)
        assertTrue(p.nsfw && p.saved && p.pinned && p.locked && p.community.subscribed)
        assertEquals("ada@b.org", p.author.handle("c.org")); assertEquals("pics", p.community.handle("c.org")); assertEquals(null, p.author.avatar)
        assertEquals(null, Lemmy.post(json("{}")))
    }

    @Test fun readsReplies() {
        val view = """"comment":{"id":9,"path":"0.4.9","content":"Hi"},"creator":{"name":"ada","actor_id":"https://b.org/u/ada"},"post":{"id":5,"name":"Q &amp; A"},"community":{"id":2,"name":"pics","actor_id":"https://c.org/c/pics"},"counts":{"score":2}}"""
        val reply = Lemmy.notice(json("""{"comment_reply":{"id":3,"comment_id":9,"read":false},$view"""), mention = false)!!
        assertEquals("reply-3", reply.key); assertEquals(5L, reply.post); assertEquals("Q & A", reply.title); assertEquals(4L, reply.comment.parent); assertFalse(reply.read)
        val mention = Lemmy.notice(json("""{"person_mention":{"id":3,"read":true},$view"""), mention = true)!!
        assertEquals("mention-3", mention.key); assertTrue(mention.read)
        assertEquals(null, Lemmy.notice(json("{$view"), mention = false))
    }

    @Test fun announcesOnlyNewReplies() {
        fun n(id: Long, mention: Boolean = false, read: Boolean = false) = LemmyNotice(id, mention, read, c(id, "0.$id"), 1, "t", null)
        val (first, none) = LemmyWatch.arrived(null, "me", listOf(n(3), n(9, mention = true)))
        assertEquals(LemmyWatch("me", 3, 9), first); assertTrue(none.isEmpty())
        // Replies and mentions are numbered separately, and what's already read stays quiet.
        val (next, new) = LemmyWatch.arrived(first, "me", listOf(n(5), n(4, read = true), n(3), n(9, mention = true)))
        assertEquals(LemmyWatch("me", 5, 9), next); assertEquals(listOf(5L), new.map { it.id })
        // Nothing listed doesn't mean starting again; another account does.
        assertEquals(next, LemmyWatch.arrived(next, "me", emptyList()).first)
        assertEquals(LemmyWatch("you", 6, 0) to emptyList<LemmyNotice>(), LemmyWatch.arrived(next, "you", listOf(n(6))))
    }

    @Test fun readsOldTimes() {
        assertEquals(Instant.parse("2023-06-01T01:02:03.5Z"), Lemmy.time("2023-06-01T01:02:03.500"))
        assertEquals(null, Lemmy.time("soon"))
    }

    @Test fun putsCommentsInReadingOrder() {
        val list = listOf(c(1, "0.1"), c(2, "0.2", replies = 4), c(4, "0.1.3.4"), c(3, "0.1.3"), c(5, "0.1.5"), c(9, "0.8.9"))
        assertEquals(listOf(1L to 0, 3L to 1, 4L to 2, 5L to 1, 2L to 0, 9L to 0), Lemmy.thread(list).map { it.comment.id to it.depth })
        assertEquals(4, Lemmy.thread(list).first { it.comment.id == 2L }.missing)
        assertEquals(listOf(1L, 2L, 9L), Lemmy.thread(list, setOf(1)).map { it.comment.id })
    }

    @Test fun survivesVeryDeepThreads() {
        var path = "0"
        val deep = (1L..5000L).map { path += ".$it"; c(it, path) }
        assertEquals(4999, Lemmy.thread(deep).last().depth)
    }

    private fun source(name: String, vararg pages: List<Long>) = MixedFeed.Source<Long>(name, { cur -> val i = cur?.toInt() ?: 0; Page(pages[i], "${i + 1}".takeIf { i + 1 < pages.size }) }, { if (it < 0) null else Instant.ofEpochSecond(it) })

    @Test fun mixesFeedsNewestFirst() = runBlocking {
        val m = MixedFeed(listOf(source("a", listOf(90, 50), listOf(), listOf(10)), source("b", listOf(80, 70, 20))))
        assertEquals(listOf(90L, 80, 70), m.next(3)); assertTrue(m.more)
        assertEquals(listOf(50L, 20, 10), m.next(9)); assertFalse(m.more)
    }

    @Test fun anOldRepostStaysInItsPlace() = runBlocking {
        assertEquals(listOf(90L, -5, 85, 80), MixedFeed(listOf(source("a", listOf(90, -5, 80)), source("b", listOf(85)))).next())
    }

    @Test fun oneBrokenFeedDoesNotSpoilTheRest() = runBlocking {
        val broken = MixedFeed.Source<Long>("x", { throw java.io.IOException("down") }, { null })
        val m = MixedFeed(listOf(broken, source("b", listOf(1))))
        assertEquals(listOf(1L), m.next()); assertEquals(setOf("x"), m.failed.toSet())
        try { MixedFeed(listOf(broken)).next(); fail() } catch (_: java.io.IOException) { }
    }

    @Test fun `other accounts stay signed in when one takes over`() {
        val a = LemmyAccount("https://a.example", "ada", "1")
        val b = LemmyAccount("https://b.example", "ada", "2")
        assertEquals(listOf(a), LemmyAccount.beside(a, emptyList(), b))
        assertEquals(listOf(b), LemmyAccount.beside(b, listOf(a), a))
        // Signing in again replaces the old token, and reading without an account isn't worth keeping.
        assertEquals(emptyList<LemmyAccount>(), LemmyAccount.beside(a, listOf(a), a.copy(name = "Ada", token = "3")))
        assertEquals(listOf(a), LemmyAccount.beside(LemmyAccount("https://b.example"), listOf(a), b))
        assertEquals(listOf(b, a), LemmyAccount.beside(b, listOf(a), null))
    }
}
