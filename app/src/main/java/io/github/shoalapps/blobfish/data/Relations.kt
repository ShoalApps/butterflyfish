package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Accounts you've blocked, unblocked, muted or unmuted in this session, laid over what the server
 * said when a list was loaded. It travels with [Moderation.Prefs], which every screen already uses
 * to decide what to show, so a block takes effect everywhere at once. Cleared when the account changes.
 */
data class Relations(
    /** Account to your block record, or to null once you've unblocked them. */
    val blocks: Map<String, String?> = emptyMap(),
    /** Account to whether you've muted them. */
    val mutes: Map<String, Boolean> = emptyMap(),
) {
    /** Unblocking someone doesn't lift a block that comes from a list you subscribe to. */
    fun blocking(a: Author): Boolean =
        if (a.did in blocks) blocks[a.did] != null || a.blockingByList else a.blocking

    /** Your block record for them, which is what unblocking deletes. */
    fun blockUri(a: Author): String? = if (a.did in blocks) blocks[a.did] else a.blockUri

    fun muted(a: Author): Boolean = mutes[a.did]?.let { it || a.mutedByList } ?: a.muted

    fun hides(a: Author): Boolean = blocking(a) || muted(a)

    fun withBlock(did: String, uri: String?) = copy(blocks = blocks + (did to uri))
    fun withMute(did: String, muted: Boolean) = copy(mutes = mutes + (did to muted))

    /** [a] as the server would now describe them, for lists that are saved to the phone. */
    fun applied(a: Author): Author =
        if (a.did !in blocks && a.did !in mutes) a
        else a.copy(blocking = blocking(a), blockUri = blockUri(a), muted = muted(a))

    private fun applied(p: Post): Post = p.copy(author = applied(p.author), quote = p.quote?.let { applied(it) })

    /** A feed keeps older posts between refreshes, so what it saves has to know about your blocks too. */
    fun applied(item: FeedItem): FeedItem =
        if (blocks.isEmpty() && mutes.isEmpty()) item
        else item.copy(
            post = applied(item.post), parent = item.parent?.let { applied(it) },
            repostedBy = item.repostedBy?.let { applied(it) }, replyTo = item.replyTo?.let { applied(it) },
        )

    /**
     * Brings a saved view up to date with these relations. Views come in two shapes: Bluesky's own
     * answers, which keep this under "viewer", and the feeds Butterflyfish saves, which don't.
     */
    fun patch(element: JsonElement): JsonElement = when (element) {
        is JsonArray -> JsonArray(element.map(::patch))
        is JsonObject -> {
            val result = element.mapValues { patch(it.value) }.toMutableMap()
            val did = element.str("did")
            if (did != null && element.str("handle") != null && (did in blocks || did in mutes)) {
                val viewer = result["viewer"].obj?.toMutableMap()
                val target = viewer ?: result
                if (did in blocks) {
                    val uri = blocks[did]
                    if (viewer != null) {
                        if (uri != null) viewer["blocking"] = JsonPrimitive(uri) else viewer.remove("blocking")
                    } else {
                        result["blocking"] = JsonPrimitive(uri != null)
                        if (uri != null) result["blockUri"] = JsonPrimitive(uri) else result.remove("blockUri")
                    }
                }
                mutes[did]?.let { target["muted"] = JsonPrimitive(it) }
                if (viewer != null) result["viewer"] = JsonObject(viewer)
            }
            JsonObject(result)
        }
        else -> element
    }
}
