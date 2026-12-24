package io.github.shoalapps.blobfish.data

import android.content.Context
import io.github.shoalapps.blobfish.Graph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Which Home tab a feed is. Tabs are remembered by feed, not position, so reordering them doesn't change what you were reading. */
object HomeTabs {
    fun key(feed: Atp.PinnedFeed) = feed.kind + "|" + feed.uri

    /** Where the remembered tab is now; the first tab if it's gone. */
    fun index(tabs: List<Atp.PinnedFeed>, selected: String?) = tabs.indexOfFirst { key(it) == selected }.coerceAtLeast(0)
}

/** Small things kept on this phone only: where you were on Home and what you searched for. */
object LocalChoices {
    @Serializable private data class SavedTab(val kind: String, val uri: String, val name: String)

    private val json = Json { ignoreUnknownKeys = true }
    private val prefs by lazy { Graph.app.getSharedPreferences("social", Context.MODE_PRIVATE) }

    /** [owner] is the account, or null signed out. Each has its own tabs. */
    fun homeTab(owner: String?): String? = prefs.getString("home-tab|" + (owner ?: "public"), null)
    fun saveHomeTab(owner: String?, tab: String) = prefs.edit().putString("home-tab|" + (owner ?: "public"), tab).apply()

    /** The tabs last seen, so Home opens on the right one straight away rather than after Bluesky answers. */
    fun homeFeeds(owner: String): List<Atp.PinnedFeed> = prefs.getString("home-feeds|$owner", null)?.let {
        runCatching { json.decodeFromString<List<SavedTab>>(it) }.getOrNull()
    }.orEmpty().map { Atp.PinnedFeed(it.kind, it.uri, it.name) }

    fun saveHomeFeeds(owner: String, feeds: List<Atp.PinnedFeed>) =
        prefs.edit().putString("home-feeds|$owner", json.encodeToString(feeds.map { SavedTab(it.kind, it.uri, it.name) })).apply()

    private val _searches by lazy {
        MutableStateFlow(prefs.getString("recent-searches", null)?.let {
            runCatching { json.decodeFromString<List<String>>(it) }.getOrNull()
        }.orEmpty().take(RecentSearches.MAX))
    }
    val searches: StateFlow<List<String>> get() = _searches

    fun addSearch(query: String) = saveSearches(RecentSearches.add(_searches.value, query))
    fun removeSearch(query: String) = saveSearches(RecentSearches.remove(_searches.value, query))
    fun clearSearches() = saveSearches(emptyList())

    private fun saveSearches(list: List<String>) {
        _searches.value = list
        prefs.edit().putString("recent-searches", json.encodeToString(list)).apply()
    }
}
