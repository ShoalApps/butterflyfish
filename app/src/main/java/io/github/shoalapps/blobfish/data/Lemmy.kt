package io.github.shoalapps.blobfish.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant

/** The Lemmy server you read from and, once you've signed in, your account there. */
@Serializable
data class LemmyAccount(val server: String, val name: String = "", val token: String = "") {
    val signedIn get() = token.isNotEmpty()
    val host get() = WebAddress.host(server)
    fun same(other: LemmyAccount) = server == other.server && name.equals(other.name, true)

    companion object {
        /** The accounts to keep beside [next], when it takes over from [before]. Only signed-in ones are worth keeping. */
        fun beside(before: LemmyAccount?, kept: List<LemmyAccount>, next: LemmyAccount?): List<LemmyAccount> =
            (listOfNotNull(before) + kept).filter { it.signedIn && next?.same(it) != true }.distinctBy { it.server to it.name.lowercase() }
    }
}

data class LemmyPerson(val name: String, val display: String, val host: String, val avatar: String?) {
    /** "ada" on your own server, "ada@example.org" from anywhere else. */
    fun handle(home: String) = if (host == home) name else "$name@$host"
}

data class LemmyCommunity(
    val id: Long, val name: String, val title: String, val host: String, val icon: String?,
    val banner: String? = null, val description: String? = null, val subscribers: Int = 0,
    /** Null when nobody is signed in. */
    val subscribed: Boolean = false, val nsfw: Boolean = false,
) {
    fun handle(home: String) = if (host == home) name else "$name@$host"
    val address get() = "$name@$host"
}

data class LemmyPost(
    val id: Long, val title: String, val url: String?, val body: String, val picture: String?, val at: Instant?,
    val author: LemmyPerson, val community: LemmyCommunity, val score: Int, val comments: Int,
    /** 1, -1 or 0. */
    val vote: Int, val saved: Boolean, val nsfw: Boolean, val locked: Boolean, val pinned: Boolean, val address: String, val deleted: Boolean,
) {
    /** The post is the picture itself, not a page with one. */
    val isPicture get() = url != null && Lemmy.isPicture(url)
}

data class LemmyComment(
    val id: Long, val path: List<Long>, val text: String, val at: Instant?, val author: LemmyPerson,
    val score: Int, val vote: Int, val replies: Int, val gone: Boolean, val address: String, val byModerator: Boolean,
) {
    /** The comment this answers, or null when it answers the post. */
    val parent get() = path.getOrNull(path.size - 2)?.takeIf { it != 0L }
}

/** A comment in reading order, with how deep it sits and how many replies under it weren't loaded. */
data class LemmyBranch(val comment: LemmyComment, val depth: Int, val missing: Int)

/** Someone answered you, or wrote your name. [id] is the notice's own, not the comment's. */
data class LemmyNotice(val id: Long, val mention: Boolean, val read: Boolean, val comment: LemmyComment, val post: Long, val title: String, val community: LemmyCommunity?) {
    val key get() = key(id, mention)
    companion object { fun key(id: Long, mention: Boolean) = (if (mention) "mention-" else "reply-") + id }
}

/** Where the background check got to on Lemmy: the newest reply and mention looked at, by number. */
@Serializable
data class LemmyWatch(val owner: String, val reply: Long = 0, val mention: Long = 0) {
    companion object {
        /**
         * What has arrived since the last check, newest first, and where to start next time. The first
         * check for an account only notes where things stand, so old replies aren't announced.
         */
        fun arrived(before: LemmyWatch?, owner: String, notices: List<LemmyNotice>): Pair<LemmyWatch, List<LemmyNotice>> {
            val from = before?.takeIf { it.owner == owner }
            fun newest(mention: Boolean, last: Long?) = maxOf(last ?: 0, notices.filter { it.mention == mention }.maxOfOrNull { it.id } ?: 0)
            val after = LemmyWatch(owner, newest(false, from?.reply), newest(true, from?.mention))
            if (from == null) return after to emptyList()
            return after to notices.filter { !it.read && !it.comment.gone && it.id > if (it.mention) from.mention else from.reply }.sortedByDescending { it.comment.at }
        }
    }
}

class LemmyException(val status: Int, val error: String?, message: String) : IOException(message)

/**
 * A Lemmy server's own API. Version 3 is used because servers on 0.19 have only that one, and
 * Lemmy 1.0 still answers it. Reading needs no account.
 */
class Lemmy(private val http: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun call(account: LemmyAccount, method: String, path: String, params: Map<String, String?> = emptyMap(), body: JsonObject? = null): JsonObject = withContext(Dispatchers.IO) {
        val url = "${account.server}/api/v3/$path".toHttpUrlOrNull()?.newBuilder()?.apply { params.forEach { (k, v) -> if (v != null) addQueryParameter(k, v) } }?.build()
            ?: throw LemmyException(0, null, "That isn't a server address.")
        val request = Request.Builder().url(url).header("Accept", "application/json")
            .apply { if (account.signedIn) header("Authorization", "Bearer ${account.token}") }
            .method(method, body?.toString()?.toRequestBody("application/json".toMediaType())).build()
        try {
            http.newCall(request).execute()
        } catch (_: java.net.SocketTimeoutException) {
            throw LemmyException(0, null, "That server is taking too long to answer. Try again.")
        }.use { r ->
            val answer = runCatching { json.parseToJsonElement(r.body!!.string()) as JsonObject }.getOrNull()
            if (!r.isSuccessful) { val error = answer?.s("error"); throw LemmyException(r.code, error, explain(r.code, error)) }
            answer ?: throw LemmyException(r.code, null, "That server doesn't seem to run Lemmy.")
        }
    }

    /** Checks an address is a Lemmy server, and gives its name. */
    suspend fun check(server: String): String {
        val site = call(LemmyAccount(server), "GET", "site")
        return site.o("site_view").o("site").s("name") ?: throw LemmyException(200, null, "That server doesn't seem to run Lemmy.")
    }

    /** Signs in. Your password goes only to [server]; what's kept is the token it gives back. */
    suspend fun signIn(server: String, name: String, password: String, code: String?): LemmyAccount {
        val answer = call(LemmyAccount(server), "POST", "user/login", body = buildJsonObject {
            put("username_or_email", name.trim()); put("password", password); code?.trim()?.takeIf { it.isNotEmpty() }?.let { put("totp_2fa_token", it) }
        })
        val token = answer.s("jwt") ?: throw LemmyException(200, null, "That server hasn't approved your account yet.")
        val signed = LemmyAccount(server, name.trim(), token)
        // The name you signed in with may have been your email address.
        val mine = runCatching { call(signed, "GET", "site").o("my_user").o("local_user_view").o("person").s("name") }.getOrNull()
        return signed.copy(name = mine ?: signed.name.substringBefore('@'))
    }

    suspend fun signOut(account: LemmyAccount) { call(account, "POST", "user/logout", body = JsonObject(emptyMap())) }

    /** [listing]: Subscribed, Local or All. */
    suspend fun posts(account: LemmyAccount, listing: String, sort: String, community: String? = null, saved: Boolean = false, cursor: String? = null): Page<LemmyPost> {
        val answer = call(account, "GET", "post/list", mapOf(
            "type_" to if (community != null) "All" else listing, "sort" to sort, "limit" to "20", "community_name" to community,
            "saved_only" to "true".takeIf { saved }, "page_cursor" to cursor,
        ))
        return Page(answer.a("posts").mapNotNull { post(it as? JsonObject) }.filterNot { it.deleted }, answer.s("next_page"))
    }

    suspend fun post(account: LemmyAccount, id: Long): LemmyPost =
        post(call(account, "GET", "post", mapOf("id" to "$id")).o("post_view")) ?: throw LemmyException(404, null, "That post isn't there any more.")

    suspend fun comments(account: LemmyAccount, post: Long, sort: String, under: Long? = null): List<LemmyComment> =
        call(account, "GET", "comment/list", mapOf("post_id" to "$post", "sort" to sort, "type_" to "All", "max_depth" to "8", "parent_id" to under?.toString()))
            .a("comments").mapNotNull { comment(it as? JsonObject) }

    suspend fun community(account: LemmyAccount, name: String): LemmyCommunity =
        community(call(account, "GET", "community", mapOf("name" to name)).o("community_view")) ?: throw LemmyException(404, null, "That community isn't there any more.")

    suspend fun communities(account: LemmyAccount, query: String, page: Int): List<LemmyCommunity> {
        val answer = if (query.isBlank()) call(account, "GET", "community/list", mapOf("type_" to "All", "sort" to "TopMonth", "limit" to "30", "page" to "$page"))
        else call(account, "GET", "search", mapOf("q" to query.trim().removePrefix("!").removePrefix("/c/"), "type_" to "Communities", "listing_type" to "All", "sort" to "TopAll", "limit" to "30", "page" to "$page"))
        return answer.a("communities").mapNotNull { community(it as? JsonObject) }
    }

    suspend fun vote(account: LemmyAccount, post: Long, vote: Int): LemmyPost? =
        post(call(account, "POST", "post/like", body = buildJsonObject { put("post_id", post); put("score", vote) }).o("post_view"))

    suspend fun voteComment(account: LemmyAccount, comment: Long, vote: Int): LemmyComment? =
        comment(call(account, "POST", "comment/like", body = buildJsonObject { put("comment_id", comment); put("score", vote) }).o("comment_view"))

    suspend fun save(account: LemmyAccount, post: Long, save: Boolean) {
        call(account, "PUT", "post/save", body = buildJsonObject { put("post_id", post); put("save", save) })
    }

    suspend fun follow(account: LemmyAccount, community: Long, follow: Boolean) {
        call(account, "POST", "community/follow", body = buildJsonObject { put("community_id", community); put("follow", follow) })
    }

    suspend fun reply(account: LemmyAccount, post: Long, parent: Long?, text: String): LemmyComment? =
        comment(call(account, "POST", "comment", body = buildJsonObject { put("content", text); put("post_id", post); parent?.let { put("parent_id", it) } }).o("comment_view"))

    /** Answers to you, newest first; or, with [mentions], where someone wrote your name. */
    suspend fun notices(account: LemmyAccount, mentions: Boolean, page: Int, unreadOnly: Boolean = false): List<LemmyNotice> =
        call(account, "GET", if (mentions) "user/mention" else "user/replies", mapOf("sort" to "New", "limit" to "$NOTICES", "page" to "$page", "unread_only" to "$unreadOnly"))
            .a(if (mentions) "mentions" else "replies").mapNotNull { notice(it as? JsonObject, mentions) }

    /** Leaves out private messages, which this app doesn't show. */
    suspend fun unread(account: LemmyAccount): Int = call(account, "GET", "user/unread_count").let { (it.n("replies") + it.n("mentions")).toInt() }

    /** One at a time: the server's "mark all" would also mark private messages you haven't seen here. */
    suspend fun markRead(account: LemmyAccount, id: Long, mention: Boolean) {
        if (mention) call(account, "POST", "user/mention/mark_as_read", body = buildJsonObject { put("person_mention_id", id); put("read", true) })
        else call(account, "POST", "comment/mark_as_read", body = buildJsonObject { put("comment_reply_id", id); put("read", true) })
    }

    /** Posts to a community and returns the post as everyone sees it. [url] and [body] may be blank. */
    suspend fun write(account: LemmyAccount, community: Long, title: String, url: String, body: String, nsfw: Boolean): LemmyPost =
        post(call(account, "POST", "post", body = buildJsonObject {
            put("community_id", community); put("name", title.trim()); put("nsfw", nsfw)
            // A plain http address stays as you gave it: not every website has the secure kind.
            (url.trim().takeIf { it.startsWith("http://", true) } ?: WebAddress.typed(url)).let { if (url.isNotBlank() && it != null) put("url", it) }
            body.trim().takeIf { it.isNotEmpty() }?.let { put("body", it) }
        }).o("post_view")) ?: throw LemmyException(200, null, "Something went wrong. Try again.")

    companion object {
        const val NOTICES = 20
        /** Lemmy's own limits for a title. */
        val TITLE = 3..200
        const val DEFAULT_SERVER = "https://lemmy.world"
        val sorts = listOf("Active" to "Active", "Hot" to "Hot", "New" to "New", "TopDay" to "Top today", "TopWeek" to "Top this week", "TopMonth" to "Top this month", "TopAll" to "Top of all time")
        val commentSorts = listOf("Hot" to "Hot", "Top" to "Top", "New" to "New", "Old" to "Old")

        fun isPicture(url: String) = Regex("""\.(jpe?g|png|gif|webp|avif)$""", RegexOption.IGNORE_CASE).containsMatchIn(url.substringBefore('?').substringBefore('#'))

        internal fun explain(status: Int, error: String?): String = when (error) {
            "incorrect_login", "couldnt_find_that_username_or_email", "password_incorrect" -> "That name or password isn't right."
            "missing_totp_token" -> "Enter the code from your authenticator app."
            "incorrect_totp_token" -> "That code isn't right. Try the newest one."
            "email_not_verified" -> "Confirm your email address first: the server sent you a link."
            "registration_application_is_pending", "registration_application_pending" -> "That server hasn't approved your account yet."
            "rate_limit_error", "too_many_requests" -> "That server is asking for a pause. Try again in a minute."
            "not_logged_in" -> "Your Lemmy sign-in has ended. Sign in again."
            "couldnt_find_community", "couldnt_find_post", "couldnt_find_comment", "not_found" -> "That isn't there any more."
            "locked" -> "This post is locked, so nobody can reply."
            "banned_from_community", "person_is_banned_from_community", "site_ban" -> "You can't do that because you've been banned there."
            "only_mods_can_post_in_community" -> "Only this community's moderators can post here."
            "invalid_post_title" -> "That title isn't allowed. It needs 3 to 200 characters."
            "invalid_url" -> "That doesn't look like a web address."
            "language_not_allowed" -> "This community only takes posts marked with its own languages, which CuttleFeed can't set yet."
            "downvotes_are_disabled" -> "This server doesn't have downvotes."
            else -> when (status) {
                401 -> "Your Lemmy sign-in has ended. Sign in again."
                404 -> "That server doesn't seem to run Lemmy, or the page is gone."
                429 -> "That server is asking for a pause. Try again in a minute."
                in 500..599 -> "That server is having a problem. Try again later."
                else -> "The server said no" + (error?.let { ": " + it.replace('_', ' ') } ?: " ($status)") + "."
            }
        }

        private fun JsonObject?.s(k: String) = (this?.get(k) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
        private fun JsonObject?.n(k: String) = (this?.get(k) as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: 0
        private fun JsonObject?.b(k: String) = (this?.get(k) as? JsonPrimitive)?.content == "true"
        private fun JsonObject?.o(k: String) = this?.get(k) as? JsonObject
        private fun JsonObject?.a(k: String): List<JsonElement> = (this?.get(k) as? JsonArray).orEmpty()
        /** Older servers leave out the time zone, which is always UTC. */
        internal fun time(text: String?): Instant? = text?.let { runCatching { Instant.parse(if (it.endsWith("Z") || Regex("[+-]\\d{2}:\\d{2}$").containsMatchIn(it)) it else it + "Z") }.getOrNull() }

        internal fun person(o: JsonObject?): LemmyPerson {
            val name = o.s("name").orEmpty()
            return LemmyPerson(name, o.s("display_name") ?: name, WebAddress.host(o.s("actor_id") ?: o.s("ap_id") ?: ""), WebAddress.resolve(null, o.s("avatar")))
        }

        internal fun community(view: JsonObject?): LemmyCommunity? {
            val c = view.o("community") ?: return null
            val name = c.s("name") ?: return null
            return LemmyCommunity(
                c.n("id"), name, c.s("title") ?: name, WebAddress.host(c.s("actor_id") ?: c.s("ap_id") ?: ""), WebAddress.resolve(null, c.s("icon")), WebAddress.resolve(null, c.s("banner")),
                c.s("description"), view.o("counts").n("subscribers").toInt(), view.s("subscribed").let { it == "Subscribed" || it == "Pending" }, c.b("nsfw"),
            )
        }

        internal fun post(view: JsonObject?): LemmyPost? {
            val p = view.o("post") ?: return null
            val counts = view.o("counts")
            val url = WebAddress.resolve(null, p.s("url"))
            val community = community(view) ?: return null
            return LemmyPost(
                p.n("id"), HtmlReading.entities(p.s("name") ?: return null), url, p.s("body").orEmpty(),
                WebAddress.resolve(null, p.s("thumbnail_url")) ?: url?.takeIf(::isPicture), time(p.s("published")), person(view.o("creator")), community,
                counts.n("score").toInt(), counts.n("comments").toInt(), view.n("my_vote").toInt(), view.b("saved"), p.b("nsfw") || community.nsfw, p.b("locked"),
                p.b("featured_community") || p.b("featured_local"), p.s("ap_id").orEmpty(), p.b("deleted") || p.b("removed"),
            )
        }

        internal fun comment(view: JsonObject?): LemmyComment? {
            val c = view.o("comment") ?: return null
            val counts = view.o("counts")
            return LemmyComment(
                c.n("id"), c.s("path").orEmpty().split('.').mapNotNull { it.toLongOrNull() }, c.s("content").orEmpty(), time(c.s("published")), person(view.o("creator")),
                counts.n("score").toInt(), view.n("my_vote").toInt(), counts.n("child_count").toInt(), c.b("deleted") || c.b("removed"), c.s("ap_id").orEmpty(), c.b("distinguished"),
            )
        }

        internal fun notice(view: JsonObject?, mention: Boolean): LemmyNotice? {
            val n = view.o(if (mention) "person_mention" else "comment_reply") ?: return null
            val post = view.o("post") ?: return null
            return LemmyNotice(n.n("id"), mention, n.b("read"), comment(view) ?: return null, post.n("id"), HtmlReading.entities(post.s("name").orEmpty()), community(view))
        }

        /**
         * Comments in reading order: each followed by its replies, siblings in the order the server
         * gave. Anything under a [collapsed] comment is left out. A comment whose parent isn't here
         * still shows, at the top level.
         */
        fun thread(comments: List<LemmyComment>, collapsed: Set<Long> = emptySet()): List<LemmyBranch> {
            val all = comments.distinctBy { it.id }
            val ids = all.mapTo(HashSet()) { it.id }
            val children = all.groupBy { c -> c.parent?.takeIf { it in ids && it != c.id } }
            val out = mutableListOf<LemmyBranch>()
            // A list of what's still to visit, not recursion: threads can go very deep.
            val next = ArrayDeque(children[null].orEmpty().map { it to 0 })
            while (next.isNotEmpty()) {
                val (c, depth) = next.removeFirst()
                val replies = children[c.id].orEmpty()
                val hidden = c.id in collapsed
                out += LemmyBranch(c, depth, if (hidden || replies.isNotEmpty()) 0 else c.replies)
                if (!hidden) replies.asReversed().forEach { next.addFirst(it to depth + 1) }
            }
            return out
        }
    }
}
