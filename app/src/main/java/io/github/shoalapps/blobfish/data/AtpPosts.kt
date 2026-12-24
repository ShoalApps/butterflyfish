package io.github.shoalapps.blobfish.data

import io.github.shoalapps.blobfish.Graph
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Saved posts, muted threads, and who liked, reposted or quoted a post.

/** Saves a post privately to your account, or removes it. [owner] is the account that tapped. */
internal suspend fun Atp.setSaved(ref: Ref, saved: Boolean, owner: String) {
    if (!Graph.offline.available()) throw AtpException(503, "Connect to the internet to change your saved posts")
    if (saved) call("POST", "app.bsky.bookmark.createBookmark", body = buildJsonObject { put("uri", ref.uri); put("cid", ref.cid) }, expectedOwner = owner)
    else call("POST", "app.bsky.bookmark.deleteBookmark", body = buildJsonObject { put("uri", ref.uri) }, expectedOwner = owner)
}

internal suspend fun Atp.savedPosts(cursor: String?, owner: String): Page<SavedPost> =
    SavedPost.page(call("GET", "app.bsky.bookmark.getBookmarks", mapOf("limit" to "30", "cursor" to cursor), expectedOwner = owner)) { parsePost(it) }

/** Stops (or restarts) notifications from a whole thread, named by its first post. */
internal suspend fun Atp.setThreadMuted(root: String, muted: Boolean, owner: String) {
    if (!Graph.offline.available()) throw AtpException(503, "Connect to the internet to mute or unmute a thread")
    call("POST", if (muted) "app.bsky.graph.muteThread" else "app.bsky.graph.unmuteThread", body = buildJsonObject { put("root", root) }, expectedOwner = owner)
}

internal suspend fun Atp.likedBy(uri: String, cursor: String?): Page<Author> {
    val o = call("GET", "app.bsky.feed.getLikes", mapOf("uri" to uri, "limit" to "50", "cursor" to cursor))
    return Page((o["likes"] as? JsonArray).orEmpty().mapNotNull { it.obj?.get("actor").obj?.let { a -> parseAuthor(a) } }, o.str("cursor"))
}

internal suspend fun Atp.repostedBy(uri: String, cursor: String?): Page<Author> {
    val o = call("GET", "app.bsky.feed.getRepostedBy", mapOf("uri" to uri, "limit" to "50", "cursor" to cursor))
    return Page((o["repostedBy"] as? JsonArray).orEmpty().mapNotNull { it.obj?.let { a -> parseAuthor(a) } }, o.str("cursor"))
}

internal suspend fun Atp.quotesOf(uri: String, cursor: String?): Page<Post> {
    val o = call("GET", "app.bsky.feed.getQuotes", mapOf("uri" to uri, "limit" to "30", "cursor" to cursor))
    return Page((o["posts"] as? JsonArray).orEmpty().mapNotNull { it.obj?.let { p -> parsePost(p) } }, o.str("cursor"))
}
