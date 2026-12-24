package io.github.shoalapps.blobfish.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.time.Duration
import java.time.Instant

/** Neighbouring notifications of the same kind about the same thing, shown as one row. Newest first. */
data class NotificationGroup(val items: List<Notification>) {
    val first get() = items.first()
    /** Everyone in it, once each: someone who unliked and liked again still counts as one. */
    val authors: List<Author> = items.map { it.author }.distinctBy { it.did }
    /** Unread while any of them is. */
    val read: Boolean = items.all { it.read }
}

/** Where the background check got to, so nothing is announced twice. */
@Serializable
data class NotificationWatch(
    /** The account it belongs to: switching account starts again. */
    val owner: String,
    /** When the newest notification seen so far arrived, in milliseconds. */
    val since: Long,
    /** The latest ones already looked at, for those arriving in the same instant. */
    val seen: List<String> = emptyList(),
)

/** What notifications say, where they lead and which are new. No Android here, so all of it is tested. */
object NotificationRules {
    /** These are about a post someone else just wrote, which is what you want to open. */
    private val aboutNewPost = setOf("reply", "mention", "quote", "subscribed-post")
    /** These pile up, so neighbours about the same thing share a row. */
    private val grouped = setOf("like", "like-via-repost", "repost", "repost-via-repost", "follow")

    /** A popular post can bring thousands of likes; a cap keeps each row a sensible step through the list. */
    private const val MOST_IN_A_GROUP = 50
    private val longestGroup: Duration = Duration.ofDays(2)

    fun parse(o: JsonObject, author: (JsonObject) -> Author?, post: (JsonObject) -> Post?): Notification? {
        val reason = o.str("reason") ?: ""
        val record = o["record"].obj
        return Notification(
            reason = reason,
            author = o["author"].obj?.let(author) ?: return null,
            // A like of your repost names the repost as its reason, and the post itself in its record.
            subject = record?.get("subject").obj.str("uri") ?: o.str("reasonSubject"),
            text = record.str("text"),
            at = o.str("indexedAt")?.let { runCatching { Instant.parse(it) }.getOrNull() },
            read = o["isRead"].bool == true,
            uri = o.str("uri"),
            post = if (reason in aboutNewPost) post(o) else null,
        )
    }

    private fun isPost(uri: String?) = uri != null && uri.startsWith("at://") && "/app.bsky.feed.post/" in uri

    /** The post a notification opens, or null when it's about a person: open their profile then. */
    fun opens(n: Notification): String? = when (n.reason) {
        in aboutNewPost -> n.uri?.takeIf(::isPost)
        "like", "like-via-repost", "repost", "repost-via-repost" -> n.subject?.takeIf(::isPost)
        "follow", "starterpack-joined", "verified", "unverified", "contact-match" -> null
        // Something newer than this app: its own post if it has one, else the post it refers to.
        else -> n.uri?.takeIf(::isPost) ?: n.subject?.takeIf(::isPost)
    }

    /** "Ana", "Ana and 1 other" or "Ana and 3 others". */
    fun who(authors: List<Author>): String {
        val name = authors.first().name
        val others = authors.size - 1
        return when (others) {
            0 -> name
            1 -> "$name and 1 other"
            else -> "$name and $others others"
        }
    }

    /** What happened, in words. Whole sentences, so each can be translated. */
    fun says(n: Notification, who: String): String = when (n.reason) {
        "like" -> if (n.subject?.contains("/app.bsky.feed.generator/") == true) "$who liked your feed" else "$who liked your post"
        "like-via-repost" -> "$who liked your repost"
        "repost" -> "$who reposted your post"
        "repost-via-repost" -> "$who reposted your repost"
        "follow" -> "$who followed you"
        "reply" -> "$who replied to you"
        "mention" -> "$who mentioned you"
        "quote" -> "$who quoted your post"
        "subscribed-post" -> "$who posted"
        "starterpack-joined" -> "$who joined Bluesky with your starter pack"
        "verified" -> "$who verified you"
        "unverified" -> "$who removed their verification of you"
        "contact-match" -> "Your contact $who is on Bluesky"
        else -> "New activity from $who"
    }

    /** One notification, whichever page or check it came from. */
    fun id(n: Notification): String = n.reason + "|" + (n.uri ?: (n.author.did + "|" + n.at))

    /**
     * Groups neighbours, reading from the newest down. Each group depends only on what's above it,
     * so loading another page can add to the last group but never changes the ones before.
     */
    fun group(items: List<Notification>): List<NotificationGroup> {
        val groups = mutableListOf<MutableList<Notification>>()
        for (n in items.distinctBy(::id)) {
            val last = groups.lastOrNull()
            if (last != null && belongs(last, n)) last += n else groups += mutableListOf(n)
        }
        return groups.map { NotificationGroup(it.toList()) }
    }

    private fun belongs(group: List<Notification>, n: Notification): Boolean {
        val first = group.first()
        if (n.reason != first.reason || n.reason !in grouped || group.size >= MOST_IN_A_GROUP) return false
        // Follows are all about you. Anything else needs to say what it's about.
        if (n.reason != "follow" && (n.subject == null || n.subject != first.subject)) return false
        val newest = first.at ?: return n.at == null
        val at = n.at ?: return false
        return Duration.between(at, newest) <= longestGroup
    }

    // ---- The background check ----

    /**
     * What has arrived since the last check, and where to start next time. The first check for an
     * account only notes where things stand, so turning notifications on doesn't announce old ones.
     */
    fun arrived(watch: NotificationWatch?, owner: String, page: List<Notification>): Pair<NotificationWatch, List<Notification>> {
        val newest = page.mapNotNull { it.at }.maxOrNull()?.toEpochMilli() ?: 0L
        val ids = page.map(::id)
        if (watch == null || watch.owner != owner) return NotificationWatch(owner, newest, ids) to emptyList()
        val seen = watch.seen.toSet()
        val fresh = page.filter { n -> !n.read && n.at != null && n.at.toEpochMilli() >= watch.since && id(n) !in seen }
        return NotificationWatch(owner, maxOf(watch.since, newest), (ids + watch.seen).distinct().take(200)) to fresh
    }

    private fun decision(n: Notification, prefs: Moderation.Prefs, now: Instant): Moderation.Decision =
        // Without a post, the rules about its author still count: muted, blocked or labelled.
        Moderation.decide(n.post ?: Post(
            uri = n.uri.orEmpty(), cid = "", author = n.author, text = "", facets = emptyList(), createdAt = null,
            replyCount = 0, repostCount = 0, likeCount = 0, images = emptyList(), card = null, quote = null,
            myLike = null, myRepost = null, replyRoot = null,
        ), prefs, signedIn = true, now = now)

    /** Whether your moderation settings let this interrupt you. */
    fun mayAnnounce(n: Notification, prefs: Moderation.Prefs, now: Instant = Instant.now()): Boolean =
        decision(n, prefs, now) !is Moderation.Decision.Hide

    /** The post's own words, unless your moderation settings would hide or cover them. */
    fun words(n: Notification, prefs: Moderation.Prefs, now: Instant = Instant.now()): String? =
        n.text?.takeIf { it.isNotBlank() && decision(n, prefs, now) == Moderation.Decision.Show }
}
