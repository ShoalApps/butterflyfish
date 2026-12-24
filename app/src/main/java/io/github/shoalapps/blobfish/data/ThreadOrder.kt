package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** A place in a conversation where there's a post you can't see. */
enum class ThreadGap { BLOCKED, DELETED }

/** How replies are ordered. [key] is what's saved, so renaming one never loses anyone's settings. */
enum class ThreadSort(val key: String, val label: String) {
    TOP("top", "Top replies"), NEWEST("newest", "Newest first"), OLDEST("oldest", "Oldest first"), LIKED("liked", "Most liked");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } ?: TOP }
}

object ThreadOrder {
    /** Orders every level of replies. [author] started the thread; [me] is you, when signed in. */
    fun sort(node: ThreadNode, sort: ThreadSort, author: String, me: String? = null): ThreadNode =
        node.copy(replies = node.replies.map { sort(it, sort, author, me) }.sortedWith(order(sort, node.post.author.did, author, me)))

    private fun time(n: ThreadNode) = n.post.createdAt ?: java.time.Instant.EPOCH
    private fun interest(p: Post) = p.likeCount + p.repostCount + p.quoteCount + p.replyCount

    private fun order(sort: ThreadSort, parent: String, author: String, me: String?): Comparator<ThreadNode> {
        val oldest = compareBy<ThreadNode> { time(it) }
        return when (sort) {
            ThreadSort.NEWEST -> compareByDescending { time(it) }
            ThreadSort.OLDEST -> oldest
            ThreadSort.LIKED -> compareByDescending<ThreadNode> { it.post.likeCount }.then(oldest)
            // As Bluesky does: someone carrying on their own post first (in the order they wrote it),
            // then the thread's author, then you, then whatever people responded to most.
            ThreadSort.TOP -> {
                fun rank(n: ThreadNode) = when (n.post.author.did) { parent -> 0; author -> 1; me -> 2; else -> 3 }
                compareBy<ThreadNode> { rank(it) }
                    .thenByDescending { if (rank(it) == 0) 0 else interest(it.post) }.then(oldest)
            }
        }
    }

    /** Who started the conversation, even when its first posts weren't loaded. */
    fun author(thread: Thread): String =
        thread.focus.post.replyRoot?.uri?.removePrefix("at://")?.substringBefore('/') ?: thread.focus.post.author.did

    /** Every post in the replies, for checking whether one has arrived yet. */
    fun contains(node: ThreadNode, uri: String): Boolean = node.post.uri == uri || node.replies.any { contains(it, uri) }
}

/** Reads getPostThread's answer, keeping note of posts that are blocked, deleted or further down than it goes. */
class ThreadParse(private val depth: Int, private val post: (JsonObject) -> Post?) {
    fun thread(o: JsonObject): Thread? {
        val focus = node(o, 0) ?: return null
        val parents = mutableListOf<Post>()
        var above: ThreadGap? = null
        var p = o["parent"].obj
        while (p != null) {
            // Nothing is sent above a missing post, so this is always the top of what can be shown.
            above = gap(p)
            p["post"].obj?.let(post)?.let { parents.add(0, it) }
            p = p["parent"].obj
        }
        return Thread(parents, focus, above)
    }

    private fun node(o: JsonObject, level: Int): ThreadNode? {
        val focus = o["post"].obj?.let(post) ?: return null
        val children = (o["replies"] as? JsonArray).orEmpty().mapNotNull { it.obj }
        val replies = children.mapNotNull { node(it, level + 1) }
        return ThreadNode(focus, replies, children.mapNotNull(::gap),
            more = level >= depth && children.isEmpty() && focus.replyCount > 0)
    }

    fun gap(o: JsonObject): ThreadGap? = when {
        o["blocked"].bool == true || o.str("\$type") == "app.bsky.feed.defs#blockedPost" -> ThreadGap.BLOCKED
        o["notFound"].bool == true || o.str("\$type") == "app.bsky.feed.defs#notFoundPost" -> ThreadGap.DELETED
        else -> null
    }
}
