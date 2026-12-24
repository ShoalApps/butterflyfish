package io.github.shoalapps.blobfish.data

/** Somewhere in Bluesky that a link leads to, and Butterflyfish can open itself. */
sealed interface BlueskyLink {
    data class Profile(val actor: String) : BlueskyLink
    data class Post(val uri: String) : BlueskyLink
    /** A feed generator or a list; [uri] says which (see [BlueskyLinks.isList]). */
    data class Feed(val uri: String) : BlueskyLink
    data class Search(val query: String) : BlueskyLink
}

/**
 * Reads bsky.app web links, the bare paths Bluesky's trending topics use ("/profile/.../feed/...",
 * "/search?q=...") and at:// addresses.
 */
object BlueskyLinks {
    const val POST = "app.bsky.feed.post"
    const val FEED = "app.bsky.feed.generator"
    const val LIST = "app.bsky.graph.list"

    /** An at:// address taken apart. [authority] is a DID, or a handle in links people typed or shared. */
    data class Record(val authority: String, val collection: String, val rkey: String) {
        val uri get() = "at://$authority/$collection/$rkey"
    }

    private val web = Regex("https?://(?:www\\.)?bsky\\.app(?::\\d+)?([/?#].*)?", RegexOption.IGNORE_CASE)
    private val did = Regex("did:[a-z]+:[A-Za-z0-9._:%-]+")
    private val handle = Regex("(?:[A-Za-z0-9-]+\\.)+[A-Za-z][A-Za-z0-9-]*")
    private val recordKey = Regex("[A-Za-z0-9._~:-]{1,512}")

    /** Whether this can stand for an account: a DID or a full handle such as alice.bsky.social. */
    fun isActor(text: String) = did.matches(text) || handle.matches(text)

    fun record(uri: String): Record? {
        if (!uri.startsWith("at://")) return null
        val parts = segments(uri.removePrefix("at://").substringBefore('#').substringBefore('?'))
        if (parts.size != 3 || !isActor(parts[0]) || !recordKey.matches(parts[2])) return null
        return Record(parts[0], parts[1], parts[2])
    }

    fun isList(uri: String) = record(uri)?.collection == LIST

    /** Null for a link to somewhere Butterflyfish has no screen for. */
    fun parse(link: String): BlueskyLink? {
        val text = link.trim()
        if (text.startsWith("at://")) {
            val record = record(text)
                ?: return segments(text.removePrefix("at://").substringBefore('#').substringBefore('?'))
                    .singleOrNull()?.takeIf(::isActor)?.let { BlueskyLink.Profile(it) }
            return when (record.collection) {
                POST -> BlueskyLink.Post(record.uri)
                FEED, LIST -> BlueskyLink.Feed(record.uri)
                "app.bsky.actor.profile" -> BlueskyLink.Profile(record.authority)
                else -> null
            }
        }
        val local = if (text.startsWith("/") && !text.startsWith("//")) text
            else (web.matchEntire(text) ?: return null).groupValues[1]
        val page = local.substringBefore('#')
        val parts = segments(page.substringBefore('?'))
        return when (parts.firstOrNull()) {
            "profile" -> {
                val actor = parts.getOrNull(1)?.takeIf(::isActor) ?: return null
                val key = parts.getOrNull(3)?.takeIf(recordKey::matches)
                when {
                    key != null && parts[2] == "post" -> BlueskyLink.Post(Record(actor, POST, key).uri)
                    key != null && parts[2] == "feed" -> BlueskyLink.Feed(Record(actor, FEED, key).uri)
                    key != null && parts[2] == "lists" -> BlueskyLink.Feed(Record(actor, LIST, key).uri)
                    // Followers, starter packs and so on: the account is the nearest thing to open.
                    else -> BlueskyLink.Profile(actor)
                }
            }
            "search" -> page.substringAfter('?', "").split('&').firstOrNull { it.startsWith("q=") }
                ?.let { decode(it.removePrefix("q=").replace('+', ' ')) }?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { BlueskyLink.Search(it) }
            "hashtag" -> parts.getOrNull(1)?.trim()?.removePrefix("#")?.takeIf { it.isNotEmpty() }
                ?.let { BlueskyLink.Search("#$it") }
            else -> null
        }
    }

    private fun segments(path: String) = path.split('/').filter { it.isNotEmpty() }.map(::decode)

    /** Percent-decoding that leaves a "+" alone, as it only means a space in a search. */
    private fun decode(text: String): String =
        runCatching { java.net.URLDecoder.decode(text.replace("+", "%2B"), "UTF-8") }.getOrDefault(text)
}
