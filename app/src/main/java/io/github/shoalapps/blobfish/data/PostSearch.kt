package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** How recent a post has to be. */
enum class SearchRange(val label: String) { ANY("Any time"), TODAY("Today"), WEEK("This week"), MONTH("This month") }

/** What narrows a post search, using the options app.bsky.feed.searchPosts has (it has none for media). */
data class SearchFilters(
    /** A handle or DID. */
    val author: String? = null,
    val range: SearchRange = SearchRange.ANY,
    /** A language code such as "en". */
    val language: String? = null,
) {
    val active get() = this != SearchFilters()

    /**
     * The request parameters, worked out once per search: every page has to ask for the same dates,
     * even if midnight passes while you scroll.
     */
    fun parameters(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Map<String, String> = buildMap {
        author?.let { put("author", it) }
        val from = when (range) {
            SearchRange.ANY -> null
            SearchRange.TODAY -> today
            SearchRange.WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            SearchRange.MONTH -> today.withDayOfMonth(1)
        }
        // Your midnight, not UTC's.
        from?.let { put("since", it.atStartOfDay(zone).toInstant().toString()) }
        language?.let { put("lang", it) }
    }
}

object PostSearch {
    fun parameters(q: String, cursor: String?, latest: Boolean, filters: Map<String, String> = emptyMap()): Map<String, String?> =
        filters + mapOf("q" to q, "limit" to "30", "cursor" to cursor, "sort" to if (latest) "latest" else "top")

    /** A typed author as Bluesky wants it, or null if it isn't a full handle or DID. Copied handles often carry invisible marks. */
    fun author(typed: String): String? = typed.filterNot { it.isWhitespace() || Character.getType(it) == Character.FORMAT.toInt() }
        .removePrefix("@").takeIf(BlueskyLinks::isActor)
}

/** Your last few searches, newest first. */
object RecentSearches {
    const val MAX = 10

    fun add(list: List<String>, query: String): List<String> {
        val q = query.trim()
        return if (q.isEmpty()) list else (listOf(q) + remove(list, q)).take(MAX)
    }

    fun remove(list: List<String>, query: String) = list.filterNot { it.equals(query, ignoreCase = true) }
}

data class TrendingTopic(val name: String, val description: String?, val link: BlueskyLink)

object Trending {
    /** Topics to show. One whose link this app can't open becomes a search for its name. */
    fun parse(response: JsonObject, mutedWords: List<String> = emptyList()): List<TrendingTopic> =
        (response["topics"] as? JsonArray).orEmpty().mapNotNull { e ->
            val topic = e.obj.str("topic")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = e.obj.str("displayName")?.trim()?.takeIf { it.isNotEmpty() } ?: topic
            val muted = mutedWords.map { it.lowercase().trim().removePrefix("#") }.filter { it.isNotEmpty() }
            if (muted.any { Moderation.containsWord(name.lowercase(), it) || Moderation.containsWord(topic.lowercase(), it) }) return@mapNotNull null
            TrendingTopic(name, e.obj.str("description")?.trim()?.takeIf { it.isNotEmpty() },
                e.obj.str("link")?.let(BlueskyLinks::parse) ?: BlueskyLink.Search(topic))
        }.distinctBy { it.name }
}
