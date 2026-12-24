package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ThreadOrderTest {
    private fun post(id: String, by: String, likes: Int = 0, at: Int = 0, replies: Int = 0, root: Ref? = null) = Post(
        "at://$by/app.bsky.feed.post/$id", id, Author(by, by, null, null), id, emptyList(),
        java.time.Instant.ofEpochSecond(at.toLong()), replies, 0, likes, images = emptyList(), card = null, quote = null,
        myLike = null, myRepost = null, replyRoot = root)
    private fun node(p: Post, vararg replies: ThreadNode) = ThreadNode(p, replies.toList())
    private fun ids(n: ThreadNode) = n.replies.map { it.post.cid }

    private val thread = node(post("root", "op"),
        node(post("popular", "a", likes = 50, at = 3)),
        node(post("mine", "me", at = 4)),
        node(post("second", "op", at = 5)),
        node(post("first", "op", at = 2, likes = 1)),
        node(post("talked-about", "b", likes = 1, at = 1, replies = 60),
            node(post("someone", "c", likes = 9)), node(post("op-answers", "op")), node(post("b-continues", "b"))))

    @Test fun topPutsTheAuthorsContinuationFirstInTheOrderItWasWritten() {
        val sorted = ThreadOrder.sort(thread, ThreadSort.TOP, "op", "me")
        assertEquals(listOf("first", "second", "mine", "talked-about", "popular"), ids(sorted))
        assertEquals(listOf("b-continues", "op-answers", "someone"), ids(sorted.replies[3]))
    }

    @Test fun otherOrdersGoStrictlyByWhatTheySay() {
        assertEquals(listOf("second", "mine", "popular", "first", "talked-about"), ids(ThreadOrder.sort(thread, ThreadSort.NEWEST, "op")))
        assertEquals(listOf("talked-about", "first", "popular", "mine", "second"), ids(ThreadOrder.sort(thread, ThreadSort.OLDEST, "op")))
        assertEquals("popular", ids(ThreadOrder.sort(thread, ThreadSort.LIKED, "op")).first())
    }

    @Test fun sortingKeepsWhatIsMissing() {
        val sorted = ThreadOrder.sort(ThreadNode(post("p", "a"), listOf(ThreadNode(post("q", "b"), emptyList(), more = true)), listOf(ThreadGap.DELETED)), ThreadSort.TOP, "a")
        assertEquals(listOf(ThreadGap.DELETED), sorted.gaps)
        assertTrue(sorted.replies.single().more)
    }

    @Test fun anUnknownSavedOrderIsTop() = assertEquals(ThreadSort.TOP, ThreadSort.of("from-the-future"))

    @Test fun theThreadsAuthorIsWhoStartedIt() {
        assertEquals("starter", ThreadOrder.author(Thread(emptyList(), node(post("p", "a", root = Ref("at://starter/app.bsky.feed.post/x", "c"))))))
        assertEquals("a", ThreadOrder.author(Thread(emptyList(), node(post("p", "a")))))
    }

    private fun view(id: String, replyCount: Int = 0, parent: JsonObject? = null, replies: List<JsonObject>? = null) = buildJsonObject {
        put("\$type", "app.bsky.feed.defs#threadViewPost")
        putJsonObject("post") {
            put("uri", "at://did:$id/app.bsky.feed.post/$id"); put("cid", id); put("replyCount", replyCount)
            putJsonObject("author") { put("did", "did:$id"); put("handle", id) }
            putJsonObject("record") { put("\$type", "app.bsky.feed.post"); put("text", id) }
        }
        parent?.let { put("parent", it) }
        replies?.let { put("replies", JsonArray(it)) }
    }
    private val deleted = buildJsonObject { put("\$type", "app.bsky.feed.defs#notFoundPost"); put("uri", "at://gone"); put("notFound", true) }
    private val blocked = buildJsonObject {
        put("\$type", "app.bsky.feed.defs#blockedPost"); put("uri", "at://blocked"); put("blocked", true)
        putJsonObject("author") { put("did", "did:x") }
    }
    private fun parse(o: JsonObject, depth: Int = 2) = ThreadParse(depth) { BlueskyParse().parsePost(it) }.thread(o)

    @Test fun missingPostsLeaveAMarkInsteadOfVanishing() {
        val t = parse(view("focus", parent = view("above", parent = deleted), replies = listOf(blocked, view("reply"), deleted, blocked)))!!
        assertEquals(listOf("above"), t.parents.map { it.cid })
        assertEquals(ThreadGap.DELETED, t.above)
        assertEquals(listOf("reply"), ids(t.focus))
        assertEquals(listOf(ThreadGap.BLOCKED, ThreadGap.DELETED, ThreadGap.BLOCKED), t.focus.gaps)
        assertEquals(ThreadGap.BLOCKED, parse(view("focus", parent = blocked))!!.above)
        assertNull(parse(blocked))
    }

    @Test fun aWholeConversationHasNothingMissing() {
        val t = parse(view("focus", parent = view("b", parent = view("a"))))!!
        assertEquals(listOf("a", "b"), t.parents.map { it.cid })
        assertNull(t.above)
        assertTrue(t.focus.gaps.isEmpty())
    }

    @Test fun onlyRepliesCutOffAtTheBottomSayThereIsMore() {
        val t = parse(view("focus", replyCount = 2, replies = listOf(
            view("one", replyCount = 1, replies = listOf(view("two", replyCount = 3))),
            view("hidden-replies", replyCount = 4, replies = emptyList()))))!!
        assertFalse(t.focus.more)
        assertTrue(t.focus.replies[0].replies.single().more)
        assertFalse(t.focus.replies[1].more)
        assertFalse(parse(view("f", replies = listOf(view("one", replies = listOf(view("end")))))) !!.focus.replies[0].replies[0].more)
        assertTrue(ThreadOrder.contains(t.focus, "at://did:two/app.bsky.feed.post/two"))
    }
}
