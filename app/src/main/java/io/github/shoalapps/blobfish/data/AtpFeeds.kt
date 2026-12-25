package io.github.shoalapps.blobfish.data

import io.github.shoalapps.blobfish.Graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A feed or list, as shown before you add it. */
data class FeedInfo(
    /** "feed" or "list" */
    val type: String,
    val uri: String,
    val name: String,
    val description: String?,
    val avatar: String?,
    val creator: Author?,
    val likes: Int = 0,
    /** Lists only. */
    val members: Int = 0,
    val labels: List<String> = emptyList(),
    /** False when Bluesky says the feed's own server isn't answering. */
    val working: Boolean = true,
    /** A list for blocking or muting people, which has no posts to read. */
    val moderation: Boolean = false,
) {
    /**
     * Made for each person, going by its own description (Bluesky doesn't say). Signed out, such a
     * feed has nothing to show.
     */
    val personal get() = type == "feed" && description?.let { PERSONAL.containsMatchIn(it) } == true

    /** Left out of feeds you're offered, by the same rules as posts. */
    fun hidden(prefs: Moderation.Prefs): Boolean {
        val all = labels + creator?.labels.orEmpty()
        return creator?.blocking == true || creator?.blockedBy == true || creator?.muted == true ||
            "!hide" in all || all.any { prefs.rule(it) == Moderation.Rule.HIDE }
    }
}

/** A read that must come from Bluesky now: offline it fails instead of answering from the saved copy, and isn't saved itself. */
private suspend fun Atp.readLive(nsid: String, params: Map<String, String?> = emptyMap(), expectedOwner: String? = null) =
    call("GET", nsid, params, sendQueued = true, expectedOwner = expectedOwner)

private fun Atp.parseFeed(o: JsonObject): FeedInfo? = FeedInfo(
    type = "feed",
    uri = o.str("uri") ?: return null,
    name = o.str("displayName")?.takeIf { it.isNotBlank() } ?: "Feed",
    description = o.str("description")?.trim()?.takeIf { it.isNotEmpty() },
    avatar = o.str("avatar"),
    creator = o["creator"].obj?.let(::parseAuthor),
    likes = o.int("likeCount"),
    labels = labels(o),
)

private fun Atp.parseList(o: JsonObject): FeedInfo? = FeedInfo(
    type = "list",
    uri = o.str("uri") ?: return null,
    name = o.str("name")?.takeIf { it.isNotBlank() } ?: "List",
    description = o.str("description")?.trim()?.takeIf { it.isNotEmpty() },
    avatar = o.str("avatar"),
    creator = o["creator"].obj?.let(::parseAuthor),
    members = o.int("listItemCount"),
    labels = labels(o),
    moderation = o.str("purpose") == "app.bsky.graph.defs#modlist",
)

private fun labels(o: JsonObject) = (o["labels"] as? JsonArray).orEmpty()
    .mapNotNull { it.obj }.filter { it["neg"].bool != true }.mapNotNull { it.str("val") }

private const val SUGGESTED = "suggested:"
private val PERSONAL = Regex("""personali[sz]ed|(based on|from) (your|people you|accounts you|users you)\b|\byour (likes|follows|mutuals|followers|network)\b""", RegexOption.IGNORE_CASE)

/**
 * Feeds to discover, most popular first, or those matching [query]. That endpoint is one Bluesky
 * may change without notice, so its suggested feeds stand in when it fails; as those can't be
 * searched, they're narrowed here instead.
 */
internal suspend fun Atp.discoverFeeds(query: String, cursor: String?): Page<FeedInfo> {
    fun page(o: JsonObject) = Page((o["feeds"] as? JsonArray).orEmpty().mapNotNull { it.obj?.let(::parseFeed) }, o.str("cursor"))
    val q = query.trim()
    if (cursor?.startsWith(SUGGESTED) != true) try {
        return page(call("GET", "app.bsky.unspecced.getPopularFeedGenerators",
            mapOf("limit" to "30", "cursor" to cursor, "query" to q.ifEmpty { null })))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Its next page can't be continued by the other endpoint.
        if (cursor != null) throw e
    }
    val suggested = page(call("GET", "app.bsky.feed.getSuggestedFeeds",
        mapOf("limit" to if (q.isEmpty()) "30" else "100", "cursor" to cursor?.removePrefix(SUGGESTED))))
    if (q.isEmpty()) return suggested.copy(cursor = suggested.cursor?.let { SUGGESTED + it })
    return Page(suggested.items.filter { it.name.contains(q, true) || it.description?.contains(q, true) == true }, null)
}

/** A feed's or list's details. Links often name the account by handle, which Bluesky only looks feeds up by once it's a DID. */
internal suspend fun Atp.feedInfo(uri: String): FeedInfo {
    val record = BlueskyLinks.record(uri) ?: throw AtpException(400, "That link doesn't lead to a feed.")
    val did = if (record.authority.startsWith("did:")) record.authority
        else call("GET", "com.atproto.identity.resolveHandle", mapOf("handle" to record.authority)).str("did")
            ?: throw AtpException(404, "Couldn't find @${record.authority}.")
    val address = record.copy(authority = did).uri
    if (record.collection == BlueskyLinks.LIST) {
        val o = call("GET", "app.bsky.graph.getList", mapOf("list" to address, "limit" to "1"))
        return o["list"].obj?.let(::parseList) ?: throw AtpException(404, "Couldn't find that list.")
    }
    val o = call("GET", "app.bsky.feed.getFeedGenerator", mapOf("feed" to address))
    return o["view"].obj?.let(::parseFeed)?.copy(working = o["isOnline"].bool != false && o["isValid"].bool != false)
        ?: throw AtpException(404, "Couldn't find that feed.")
}

/** Details of saved feeds, by [SavedFeeds.Item.key]. Any that can't be found are left out, so one deleted feed doesn't hide the rest. */
internal suspend fun Atp.feedInfos(items: List<SavedFeeds.Item>): Map<String, FeedInfo> {
    suspend fun <T> attempt(block: suspend () -> T): T? =
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    val found = mutableMapOf<String, FeedInfo>()
    items.filter { it.type == "feed" }.map { it.uri }.chunked(25).forEach { uris ->
        val o = attempt { call("GET", "app.bsky.feed.getFeedGenerators", mapOf("feeds" to uris.joinToString(MANY))) }
        (o?.get("feeds") as? JsonArray).orEmpty().mapNotNull { it.obj?.let(::parseFeed) }.forEach { found["feed|" + it.uri] = it }
    }
    items.filter { it.type == "list" }.forEach { item -> attempt { feedInfo(item.uri) }?.let { found[item.key] = it } }
    return found
}

/** People whose name or handle starts with what's been typed so far. */
internal suspend fun Atp.suggestPeople(typed: String): List<Author> {
    val o = readLive("app.bsky.actor.searchActorsTypeahead", mapOf("q" to typed, "limit" to "8"))
    return (o["actors"] as? JsonArray).orEmpty().mapNotNull { it.obj?.let(::parseAuthor) }
        .filterNot { it.blocking || it.blockedBy || "!hide" in it.labels }.distinctBy { it.did }
}

internal suspend fun Atp.trendingTopics(mutedWords: List<String>): List<TrendingTopic> =
    Trending.parse(call("GET", "app.bsky.unspecced.getTrendingTopics", mapOf("limit" to "10")), mutedWords)

/** Your saved feeds as Bluesky has them; offline, as they last were. For showing only, never as the start of a change. */
private suspend fun Atp.savedFeedEntries(owner: String): List<JsonElement> {
    val o = call("GET", "app.bsky.actor.getPreferences", expectedOwner = owner)
    return SavedFeeds.entries((o["preferences"] as? JsonArray).orEmpty(), discoverFeed)
}

/**
 * Makes one change to your saved feeds, starting from what Bluesky has this moment, and returns
 * them as saved. Sent now rather than queued, so a failure is known. Call with
 * [Atp.preferencesLock] held.
 */
private suspend fun Atp.changeSavedFeeds(edit: SavedFeeds.Edit, owner: String): List<JsonElement> {
    if (!Graph.offline.available()) throw OfflineMessage("Connect to the internet to change your feeds. Nothing was changed.")
    // A moderation change still waiting to sync holds a whole copy of your preferences. Sent after
    // this one it would undo it, so it goes first.
    fun waiting() = Graph.offline.writes.value.any { it.owner == owner && it.endpoint == "app.bsky.actor.putPreferences" }
    if (waiting()) {
        Graph.offline.retry()
        Graph.offline.flush()
        if (waiting()) throw AtpException(409, "Your moderation settings are still syncing. Try again in a moment; your feeds weren't changed.")
    }
    val before = readLive("app.bsky.actor.getPreferences", expectedOwner = owner)["preferences"] as? JsonArray
        ?: throw AtpException(502, "Your saved feeds couldn't be read, so nothing was changed. Try again.")
    val after = SavedFeeds.edit(before, edit, discoverFeed)
    if (after != before) call("POST", "app.bsky.actor.putPreferences", sendQueued = true, expectedOwner = owner,
        body = buildJsonObject { put("preferences", after) })
    return SavedFeeds.entries(after, discoverFeed)
}

/**
 * Your saved feeds, shared by every screen that shows or changes them. Changes appear at once and
 * are sent one at a time, each starting from a fresh copy, so quick taps add up instead of
 * overwriting each other; one that fails disappears again.
 */
object SavedFeedsSync {
    /** A change on its way. A class, not a data class, so asking twice for the same thing counts twice. */
    internal class Waiting(val edit: SavedFeeds.Edit)

    class State private constructor(val owner: String?, private val saved: List<JsonElement>?, private val waiting: List<Waiting>) {
        constructor(owner: String? = null) : this(owner, null, emptyList())

        /** Null until they've loaded. */
        val items: List<SavedFeeds.Item>? = saved?.let { list ->
            SavedFeeds.shown(waiting.fold(list) { entries, w -> SavedFeeds.apply(entries, w.edit) { "waiting" } })
        }
        val saving get() = waiting.isNotEmpty()

        internal fun loaded(entries: List<JsonElement>) = State(owner, entries, waiting)
        internal fun plus(change: Waiting) = State(owner, saved, waiting + change)
        internal fun minus(change: Waiting) = State(owner, saved, waiting.filterNot { it === change })
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private val _saves = MutableStateFlow(0)
    /** Goes up whenever a change is saved, so Home fetches its tabs again. */
    val saves: StateFlow<Int> = _saves

    suspend fun load() {
        val owner = Graph.offline.owner()
        _state.update { if (it.owner == owner) it else State(owner) }
        if (owner == null) return
        // Behind any change being sent, so an older answer can't arrive after it.
        Graph.atp.preferencesLock.withLock {
            val entries = Graph.atp.savedFeedEntries(owner)
            _state.update { if (it.owner == owner) it.loaded(entries) else it }
        }
    }

    /** Throws if it couldn't be saved. [owner] is the account it was asked for on, which may not be the one in use by its turn. */
    suspend fun change(edit: SavedFeeds.Edit, owner: String) {
        val waiting = Waiting(edit)
        _state.update { (if (it.owner == owner) it else State(owner)).plus(waiting) }
        try {
            Graph.atp.preferencesLock.withLock {
                val entries = Graph.atp.changeSavedFeeds(edit, owner)
                _state.update { if (it.owner == owner) it.minus(waiting).loaded(entries) else it }
            }
            _saves.update { it + 1 }
        } finally {
            _state.update { it.minus(waiting) }
        }
    }
}
