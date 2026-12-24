package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class PostSearchTest {
    private val london = ZoneId.of("Europe/London")
    /** A Thursday, in British Summer Time. */
    private val today = LocalDate.of(2026, 7, 16)

    private fun since(range: SearchRange, day: LocalDate = today) = SearchFilters(range = range).parameters(day, london)["since"]

    @Test fun rangesStartAtYourOwnMidnight() {
        assertNull(since(SearchRange.ANY))
        assertEquals("2026-07-15T23:00:00Z", since(SearchRange.TODAY))
        assertEquals("2026-07-12T23:00:00Z", since(SearchRange.WEEK))
        assertEquals("2026-06-30T23:00:00Z", since(SearchRange.MONTH))
        // On a Monday the week starts that day, not a week before.
        assertEquals("2026-07-12T23:00:00Z", since(SearchRange.WEEK, LocalDate.of(2026, 7, 13)))
    }

    @Test fun filtersGoWithEveryPage() {
        val filters = SearchFilters("alice.bsky.social", SearchRange.TODAY, "en").parameters(today, london)
        val narrowed = mapOf("author" to "alice.bsky.social", "since" to "2026-07-15T23:00:00Z", "lang" to "en")
        val first = PostSearch.parameters("cats", null, latest = false, filters)
        assertEquals(narrowed + mapOf("q" to "cats", "limit" to "30", "cursor" to null, "sort" to "top"), first)
        assertEquals(first + ("cursor" to "30"), PostSearch.parameters("cats", "30", latest = false, filters))
        assertEquals("latest", PostSearch.parameters("cats", null, latest = true)["sort"])
        assertFalse(SearchFilters().active)
        assertEquals(emptyMap<String, String>(), SearchFilters().parameters(today, london))
    }

    @Test fun anAuthorMustBeAFullHandle() {
        assertEquals("alice.bsky.social", PostSearch.author(" @alice.bsky.social\u202c "))
        assertEquals("did:plc:abc", PostSearch.author("did:plc:abc"))
        assertNull(PostSearch.author("alice"))
        assertNull(PostSearch.author("Alice Smith"))
        assertNull(PostSearch.author(""))
    }

    @Test fun recentSearchesKeepTheLastTenOnce() {
        val many = (1..12).fold(emptyList<String>()) { list, i -> RecentSearches.add(list, "search $i") }
        assertEquals((12 downTo 3).map { "search $it" }, many)
        val again = RecentSearches.add(many, "  SEARCH 5 ")
        assertEquals("SEARCH 5", again.first())
        assertEquals(10, again.size)
        assertFalse("search 5" in again)
        assertEquals(many, RecentSearches.add(many, "   "))
        assertEquals(9, RecentSearches.remove(many, "search 12").size)
    }

    @Test fun trendsOpenTheirFeedOrFallBackToASearch() {
        val response = Json.parseToJsonElement("""{"suggested":[],"topics":[
            {"topic":"cats","displayName":"Cats of the day","link":"/profile/did:plc:abc/feed/1"},
            {"topic":"Dogs","link":"/somewhere/new"},
            {"topic":"Spoilers for the finale","link":"/search?q=finale"},
            {"link":"/search?q=nameless"}
        ]}""").jsonObject
        assertEquals(
            listOf(
                TrendingTopic("Cats of the day", null, BlueskyLink.Feed("at://did:plc:abc/app.bsky.feed.generator/1")),
                TrendingTopic("Dogs", null, BlueskyLink.Search("Dogs")),
            ),
            Trending.parse(response, mutedWords = listOf("#Spoilers", " ")),
        )
    }

    @Test fun theHomeTabFollowsItsFeedWhenTabsAreReordered() {
        val following = Atp.PinnedFeed("timeline", "following", "Following")
        val cats = Atp.PinnedFeed("feed", "at://did:plc:a/app.bsky.feed.generator/cats", "Cats")
        val selected = HomeTabs.key(cats)
        assertEquals(1, HomeTabs.index(listOf(following, cats), selected))
        assertEquals(0, HomeTabs.index(listOf(cats, following), selected))
        assertEquals(0, HomeTabs.index(listOf(following), selected))
        assertEquals(0, HomeTabs.index(listOf(following, cats), null))
    }
}
