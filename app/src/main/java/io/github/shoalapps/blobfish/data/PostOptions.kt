package io.github.shoalapps.blobfish.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.Locale

/**
 * Who can reply to a new post, and whether it can be quoted. Kept with the draft rather than as a
 * new default, so limiting one post never quietly limits the next.
 */
@Serializable
data class PostGate(
    val nobody: Boolean = false,
    val following: Boolean = false,
    val followers: Boolean = false,
    val mentioned: Boolean = false,
    val quotes: Boolean = true,
) {
    /** No reply rule at all, which is Bluesky's own default. */
    val everyone get() = !nobody && !following && !followers && !mentioned
    /** Nothing to send beside the post. */
    val open get() = everyone && quotes

    fun allowEveryone() = PostGate(quotes = quotes)
    fun allowNobody() = PostGate(nobody = true, quotes = quotes)
    // Choosing a group leaves "Nobody"; clearing the last group goes back to everyone.
    fun toggleFollowing() = copy(nobody = false, following = !following)
    fun toggleFollowers() = copy(nobody = false, followers = !followers)
    fun toggleMentioned() = copy(nobody = false, mentioned = !mentioned)

    /** The app.bsky.feed.threadgate record: an empty list means nobody, and no record means everyone. */
    fun threadgate(post: String, createdAt: String): JsonObject? = if (everyone) null else buildJsonObject {
        put("\$type", THREADGATE)
        put("post", post)
        putJsonArray("allow") {
            if (!nobody) {
                if (mentioned) add(buildJsonObject { put("\$type", "$THREADGATE#mentionRule") })
                if (following) add(buildJsonObject { put("\$type", "$THREADGATE#followingRule") })
                if (followers) add(buildJsonObject { put("\$type", "$THREADGATE#followerRule") })
            }
        }
        put("createdAt", createdAt)
    }

    /** The app.bsky.feed.postgate record that turns quotes off. */
    fun postgate(post: String, createdAt: String): JsonObject? = if (quotes) null else buildJsonObject {
        put("\$type", POSTGATE)
        put("post", post)
        putJsonArray("embeddingRules") { add(buildJsonObject { put("\$type", "$POSTGATE#disableRule") }) }
        put("createdAt", createdAt)
    }

    companion object {
        const val THREADGATE = "app.bsky.feed.threadgate"
        const val POSTGATE = "app.bsky.feed.postgate"
    }
}

/** The JSON for a new post, apart from the network so it can be tested. */
object PostRecords {
    const val POST = "app.bsky.feed.post"
    const val APPLY_WRITES = "com.atproto.repo.applyWrites"

    /**
     * A post and its gates as one repository commit, saved as one outbox entry: the post never goes
     * out without its limits, and the limits never go out for a post that failed or was discarded.
     */
    fun gated(repo: String, rkey: String, record: JsonObject, gate: PostGate, createdAt: String): JsonObject {
        return commit(repo, listOf(rkey to record), gate, createdAt)
    }

    /**
     * Several posts as one commit, each answering the one before, so a thread goes out whole or not at all.
     * [posts] go by record key. The first may be a reply itself; the others then belong to the same conversation.
     */
    fun thread(repo: String, posts: List<Pair<String, JsonObject>>, gate: PostGate?, createdAt: String): JsonObject {
        var root = posts.first().second["reply"].obj?.get("root").obj
        var parent: JsonObject? = null
        val linked = posts.map { (rkey, post) ->
            val record = parent?.let { p -> JsonObject(post + ("reply" to buildJsonObject { put("root", root!!); put("parent", p) })) } ?: post
            parent = buildJsonObject { put("uri", "at://$repo/$POST/$rkey"); put("cid", RecordCid.of(record)) }
            if (root == null) root = parent
            rkey to record
        }
        return commit(repo, linked, gate, createdAt)
    }

    /** The limits in [gate] are for the first post. */
    private fun commit(repo: String, posts: List<Pair<String, JsonObject>>, gate: PostGate?, createdAt: String): JsonObject {
        val first = posts.first().first
        val uri = "at://$repo/$POST/$first"
        val records = posts.map { (rkey, record) -> Triple(POST, rkey, record) } +
            Triple(PostGate.THREADGATE, first, gate?.threadgate(uri, createdAt)) + Triple(PostGate.POSTGATE, first, gate?.postgate(uri, createdAt))
        return buildJsonObject {
            put("repo", repo)
            put("writes", buildJsonArray {
                records.forEach { (collection, rkey, value) ->
                    // A gate's key must match its post's.
                    if (value != null) add(buildJsonObject {
                        put("\$type", "$APPLY_WRITES#create")
                        put("collection", collection)
                        put("rkey", rkey)
                        put("value", value)
                    })
                }
            })
        }
    }

    /** The URIs a saved write creates: one for putRecord, several for applyWrites. */
    fun created(write: SavedWrite): List<String> {
        val repo = write.body.str("repo") ?: return emptyList()
        fun uri(o: JsonObject?): String? = "at://$repo/${o.str("collection") ?: return null}/${o.str("rkey") ?: return null}"
        return when (write.endpoint) {
            "com.atproto.repo.putRecord" -> listOfNotNull(uri(write.body))
            APPLY_WRITES -> (write.body["writes"] as? JsonArray).orEmpty().mapNotNull { uri(it.obj) }
            else -> emptyList()
        }
    }

    /** Pictures, a video or a link's preview (only one of them, in that order), a quote, or a quote with one of them. */
    fun embed(images: List<Atp.Attachment>, quote: Ref?, video: VideoAttachment? = null, link: LinkAttachment? = null): JsonObject? {
        val media = if (video != null) buildJsonObject {
            put("\$type", "app.bsky.embed.video")
            put("video", video.blob)
            if (video.alt.isNotBlank()) put("alt", video.alt)
            if (video.width > 0 && video.height > 0) putJsonObject("aspectRatio") { put("width", video.width); put("height", video.height) }
        } else if (images.isEmpty()) link?.let {
            buildJsonObject {
                put("\$type", "app.bsky.embed.external")
                putJsonObject("external") {
                    put("uri", it.uri)
                    put("title", it.title)
                    put("description", it.description)
                    if (it.thumb != null) put("thumb", it.thumb)
                }
            }
        } else buildJsonObject {
            put("\$type", "app.bsky.embed.images")
            putJsonArray("images") {
                images.forEach { a ->
                    add(buildJsonObject {
                        put("image", a.blob)
                        put("alt", a.alt)
                        putJsonObject("aspectRatio") { put("width", a.width); put("height", a.height) }
                    })
                }
            }
        }
        val record = quote?.let {
            buildJsonObject {
                put("\$type", "app.bsky.embed.record")
                putJsonObject("record") { put("uri", it.uri); put("cid", it.cid) }
            }
        }
        return if (media != null && record != null) buildJsonObject {
            put("\$type", "app.bsky.embed.recordWithMedia")
            put("record", record)
            put("media", media)
        } else record ?: media
    }
}

/** The language(s) a post says it's written in, as Bluesky's two-letter tags. */
object PostLanguages {
    const val MAX = 3
    private const val RECENT = 6
    private val common = listOf("en", "ja", "pt", "es", "de", "fr", "ko", "zh", "nl", "it", "uk", "tr")

    /** "en-GB" to "en"; null for anything that isn't a language. Goes through toLanguageTag for its modern codes ("he", not "iw"). */
    fun tag(locale: String): String? = Locale.forLanguageTag(locale.trim().replace('_', '-')).toLanguageTag()
        .substringBefore('-').lowercase(Locale.ROOT).takeIf { it != "und" && it.length in 2..3 }

    /** What to post with: the languages chosen for this draft, or the app's. */
    fun forPost(chosen: List<String>, app: String): List<String> =
        chosen.mapNotNull(::tag).distinct().take(MAX).ifEmpty { listOf(tag(app) ?: "en") }

    /** The composer's list: what's chosen, the app's language, those used lately, then common ones. */
    fun choices(selected: List<String>, app: String, recent: List<String>): List<String> =
        (selected + listOfNotNull(tag(app)) + recent.mapNotNull(::tag) + common).distinct()

    /** Adds or removes one, always leaving at least one and never more than Bluesky allows. */
    fun toggle(selected: List<String>, tag: String): List<String> = when {
        tag in selected -> if (selected.size > 1) selected - tag else selected
        selected.size >= MAX -> selected
        else -> selected + tag
    }

    fun remember(recent: List<String>, used: List<String>): List<String> = (used + recent).distinct().take(RECENT)
}

/** Finding and filling in the @handle being typed. */
object MentionQuery {
    data class Found(val start: Int, val end: Int, val query: String)
    data class Filled(val text: String, val cursor: Int)

    private fun handleChar(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '.' || c == '-'

    /** The mention around [cursor], or null. An email address isn't one. */
    fun at(text: String, cursor: Int): Found? {
        if (cursor !in 0..text.length) return null
        var at = cursor - 1
        while (at >= 0 && handleChar(text[at])) at--
        if (at < 0 || text[at] != '@' || cursor - at < 2) return null
        val before = text.getOrNull(at - 1)
        if (before != null && (before.isLetterOrDigit() || before in "_@/.")) return null
        var end = cursor
        while (end < text.length && handleChar(text[end])) end++
        return Found(at, end, text.substring(at + 1, cursor))
    }

    /** Puts [handle] in place of what was typed, with a space to carry on after it. */
    fun fill(text: String, found: Found, handle: String): Filled {
        val rest = text.substring(found.end)
        val gap = if (rest.firstOrNull()?.isWhitespace() == true) "" else " "
        val cursor = found.start + handle.length + 2
        return Filled(text.substring(0, found.start) + "@" + handle + gap + rest, cursor)
    }
}
