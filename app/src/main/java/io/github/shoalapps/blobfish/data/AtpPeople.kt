package io.github.shoalapps.blobfish.data

import io.github.shoalapps.blobfish.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Why something is being reported, in the terms Bluesky's moderation service understands. */
enum class ReportReason(val type: String, val label: String, val detail: String) {
    SPAM("reasonSpam", "Spam", "Unwanted or repeated posts, replies or mentions"),
    RUDE("reasonRude", "Harassment or hate", "Bullying, trolling, threats or intolerance"),
    SEXUAL("reasonSexual", "Unwanted sexual content", "Nudity or adult content that isn't labelled"),
    MISLEADING("reasonMisleading", "Misleading", "Impersonation, scams or false claims"),
    VIOLATION("reasonViolation", "Illegal or urgent", "Clearly breaks the law or Bluesky's rules"),
    OTHER("reasonOther", "Something else", "Describe it below"),
}

object Reports {
    /** Limits on the details, from com.atproto.moderation.createReport. */
    val details = BlueskyText.Limit(2000, 20_000)

    /** A report on [post], or on the whole account when there's no post. */
    fun body(reason: ReportReason, details: String, did: String, post: Ref? = null): JsonObject = buildJsonObject {
        put("reasonType", "com.atproto.moderation.defs#" + reason.type)
        details.trim().takeIf { it.isNotEmpty() }?.let { put("reason", it) }
        putJsonObject("subject") {
            if (post != null) {
                put("\$type", "com.atproto.repo.strongRef"); put("uri", post.uri); put("cid", post.cid)
            } else {
                put("\$type", "com.atproto.admin.defs#repoRef"); put("did", did)
            }
        }
    }
}

private const val BLOCK = "app.bsky.graph.block"

/**
 * Sends a report to Bluesky's moderation service. Never queued: it's only said to be sent once the
 * service has taken it.
 */
internal suspend fun Atp.report(reason: ReportReason, details: String, did: String, post: Ref?, owner: String) {
    requireSession()
    check(Graph.offline.available()) { "Connect to the internet to send a report. Nothing was sent." }
    require(Reports.details.accepts(details.trim())) { "Shorten the details to send this report" }
    call(
        "POST", "com.atproto.moderation.createReport", body = Reports.body(reason, details, did, post),
        expectedOwner = owner, proxy = Moderation.BLUESKY_LABELER + "#atproto_labeler",
    )
}

/** Blocks [a]. Sent straight away, so it's never shown as in force before it is. */
internal suspend fun Atp.block(a: Author, owner: String) {
    val me = requireSession().did
    require(a.did != me) { "You can't block yourself" }
    check(Graph.offline.available()) { "Connect to the internet to block someone. They aren't blocked yet." }
    val uri = call("POST", "com.atproto.repo.createRecord", expectedOwner = owner, body = buildJsonObject {
        put("repo", me); put("collection", BLOCK)
        putJsonObject("record") { put("\$type", BLOCK); put("subject", a.did); put("createdAt", now()) }
    }).str("uri") ?: throw AtpException(502, "Bluesky didn't confirm the block. Check their profile before trying again.")
    remember(owner) { it.withBlock(a.did, uri) }
}

/** Unblocks [a] by deleting your block record for them. */
internal suspend fun Atp.unblock(a: Author, owner: String) {
    val me = requireSession().did
    check(Graph.offline.available()) { "Connect to the internet to unblock someone. They're still blocked." }
    val uri = Graph.store.moderation.value.relations.blockUri(a)
        // A list saved by an older version knows they're blocked, but not by which record.
        ?: profile(a.did).author.blockUri
    val prefix = "at://$me/$BLOCK/"
    val key = uri?.removePrefix(prefix)
    if (uri == null || !uri.startsWith(prefix) || key.isNullOrEmpty())
        throw AtpException(400, "This block comes from a list you subscribe to. Change it in the Bluesky app.")
    call("POST", "com.atproto.repo.deleteRecord", expectedOwner = owner, body = buildJsonObject {
        put("repo", me); put("collection", BLOCK); put("rkey", key)
    })
    remember(owner) { it.withBlock(a.did, null) }
}

/** Mutes or unmutes [a]. Offline it's kept and sent later, like likes. */
internal suspend fun Atp.setMuted(a: Author, muted: Boolean, owner: String) {
    if (Graph.offline.owner() != owner) throw AtpException(401, "You've switched to another account")
    if (muted) mute(a.did) else unmute(a.did)
    remember(owner) { it.withMute(a.did, muted) }
}

/** Applies a change to what's on screen, then to the views saved on the phone. */
private suspend fun remember(owner: String, change: (Relations) -> Relations) {
    Graph.store.changeRelations(owner, change)
    withContext(Dispatchers.IO) { runCatching { Graph.offline.rewriteViews(owner, change(Relations())::patch) } }
}

/** Accounts you've blocked yourself, a page at a time. */
internal suspend fun Atp.blockedAccounts(cursor: String?): Page<Author> = authors("app.bsky.graph.getBlocks", "blocks", cursor)

/** Accounts you've muted yourself, a page at a time. */
internal suspend fun Atp.mutedAccounts(cursor: String?): Page<Author> = authors("app.bsky.graph.getMutes", "mutes", cursor)

/** The followers of [actor] that you follow too. */
internal suspend fun Atp.knownFollowers(actor: String, cursor: String?): Page<Author> =
    authors("app.bsky.graph.getKnownFollowers", "followers", cursor, actor)

private suspend fun Atp.authors(nsid: String, key: String, cursor: String?, actor: String? = null): Page<Author> {
    val o = call("GET", nsid, mapOf("actor" to actor, "limit" to "50", "cursor" to cursor))
    return Page((o[key] as? JsonArray).orEmpty().mapNotNull { it.obj?.let(::parseAuthor) }, o.str("cursor"))
}

/** Posts you've liked. Bluesky only gives this out for your own account. */
internal suspend fun Atp.actorLikes(actor: String, cursor: String?): Page<FeedItem> =
    call("GET", "app.bsky.feed.getActorLikes", mapOf("actor" to actor, "limit" to "30", "cursor" to cursor)).let(::feedPage)
