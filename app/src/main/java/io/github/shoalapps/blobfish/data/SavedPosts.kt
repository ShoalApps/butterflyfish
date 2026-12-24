package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * One of your saved posts (Bluesky's private bookmarks). [post] is null when there's nothing to
 * show any more, and [missing] says why; [ref] still allows it to be removed from the list.
 */
data class SavedPost(val ref: Ref, val post: Post?, val missing: Missing? = null) {
    enum class Missing { DELETED, BLOCKED, UNREADABLE }

    companion object {
        /** Keeps deleted and blocked posts as entries, so they can be cleared out rather than vanish. */
        fun page(o: JsonObject, parsePost: (JsonObject) -> Post?): Page<SavedPost> = Page(
            (o["bookmarks"] as? JsonArray).orEmpty().mapNotNull { e ->
                val subject = e.obj?.get("subject").obj
                val item = e.obj?.get("item").obj
                val uri = subject.str("uri") ?: item.str("uri") ?: return@mapNotNull null
                val ref = Ref(uri, subject.str("cid") ?: item.str("cid").orEmpty())
                when (item.str("\$type")) {
                    "app.bsky.feed.defs#notFoundPost" -> SavedPost(ref, null, Missing.DELETED)
                    "app.bsky.feed.defs#blockedPost" -> SavedPost(ref, null, Missing.BLOCKED)
                    else -> {
                        // Being in this list means it's saved, whatever the post's own state says.
                        val post = item?.let(parsePost)?.copy(bookmarked = true)
                        SavedPost(ref, post, if (post == null) Missing.UNREADABLE else null)
                    }
                }
            },
            o.str("cursor"),
        )
    }
}
