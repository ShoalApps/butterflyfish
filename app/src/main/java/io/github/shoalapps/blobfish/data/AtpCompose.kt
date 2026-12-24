package io.github.shoalapps.blobfish.data

import io.github.shoalapps.blobfish.Graph
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Saves a new post to send, together with its limits when it has any. Returns the post's URI. */
internal suspend fun Atp.createPost(record: JsonObject, gate: PostGate?): String {
    if (gate == null || gate.open) return createRecord(PostRecords.POST, record)
    val did = requireSession().did
    val key = RecordKeys.next()
    Graph.offline.enqueue(PostRecords.APPLY_WRITES,
        PostRecords.gated(did, key, record, gate, record.str("createdAt") ?: now()))
    return "at://$did/${PostRecords.POST}/$key"
}

/**
 * Whether a commit that Bluesky refused is in fact already there. Unlike putRecord, creating the
 * same records twice is an error, so when the first answer was lost the retry has to look.
 */
internal suspend fun Atp.alreadyApplied(write: SavedWrite): Boolean {
    if (write.endpoint != PostRecords.APPLY_WRITES) return false
    val parts = PostRecords.created(write).firstOrNull()?.removePrefix("at://")?.split("/") ?: return false
    return try {
        call("GET", "com.atproto.repo.getRecord", mapOf("repo" to parts[0], "collection" to parts[1], "rkey" to parts[2]),
            expectedOwner = write.owner).str("uri") != null
    } catch (_: AtpException) { false
    } catch (_: java.io.IOException) { false }
}

/** Checks that a post can still be quoted, and says why when it can't. */
internal suspend fun Atp.checkQuotable(uri: String) {
    val post = (call("GET", "app.bsky.feed.getPosts", mapOf("uris" to uri))["posts"] as? JsonArray)
        .orEmpty().firstNotNullOfOrNull { it.obj }
        ?: throw AtpException(404, "The post you're quoting was deleted or is no longer available. Your draft is still saved.")
    if (post["viewer"].obj?.get("embeddingDisabled").bool == true)
        throw AtpException(403, "The author has turned off quotes for this post. Your draft is still saved.")
}

/** People whose handle or name starts with what's been typed after an @. Read live, so passing suggestions don't fill the offline copies. */
internal suspend fun Atp.mentionSuggestions(query: String): List<Author> =
    (call("GET", "app.bsky.actor.searchActorsTypeahead", mapOf("q" to query, "limit" to "6"), sendQueued = true)["actors"] as? JsonArray)
        .orEmpty().mapNotNull { it.obj?.let(::parseAuthor) }.filterNot { it.blocking || it.blockedBy }
