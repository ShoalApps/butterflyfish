package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Changing the feeds saved in your account (savedFeedsPrefV2) without disturbing anything else in
 * your preferences. putPreferences replaces the whole list, and other Bluesky apps keep things
 * there this app has never heard of, so every entry and field that isn't being changed is passed
 * through exactly as it came.
 */
object SavedFeeds {
    const val PREF = "app.bsky.actor.defs#savedFeedsPrefV2"
    /** What Bluesky used before 2024. Read once, to start the newer list, and never changed. */
    const val OLD_PREF = "app.bsky.actor.defs#savedFeedsPref"
    const val TIMELINE = "timeline"
    private val types = setOf("feed", "list", TIMELINE)

    data class Item(val type: String, val uri: String, val pinned: Boolean) {
        val key get() = "$type|$uri"
    }

    /** One change to make. Written as what to do, not the finished list, so it can be applied to whatever the server has now. */
    sealed interface Edit {
        val type: String
        val uri: String
        /** Saves a feed. An already saved one is only ever pinned by this, never unpinned. */
        data class Add(override val type: String, override val uri: String, val pin: Boolean) : Edit
        data class Unpin(override val type: String, override val uri: String) : Edit
        data class Remove(override val type: String, override val uri: String) : Edit
        /** Swaps a pinned feed with the pinned one before or after it. */
        data class Move(override val type: String, override val uri: String, val up: Boolean) : Edit
    }

    /** "feed" or "list", from the address. */
    fun typeOf(uri: String) = if (BlueskyLinks.isList(uri)) "list" else "feed"

    private fun item(e: JsonElement): Item? {
        val o = e.obj ?: return null
        val type = o.str("type")?.takeIf { it in types } ?: return null
        return Item(type, o.str("value") ?: return null, o["pinned"].bool == true)
    }

    /** The entries this app can show, in order. */
    fun shown(entries: List<JsonElement>): List<Item> = entries.mapNotNull(::item).distinctBy { it.key }

    /**
     * The saved entries in a list of preferences. An account that has never saved any starts from
     * its older list, or else from the Following and Discover tabs Home shows it, so that adding a
     * first feed doesn't take those away.
     */
    fun entries(preferences: List<JsonElement>, discover: String, newId: () -> String = RecordKeys::next): List<JsonElement> {
        val saved = preferences.lastOrNull { it.obj.str("\$type") == PREF }.obj
        if (saved != null) {
            val items = saved["items"] as? JsonArray
                ?: throw AtpException(502, "Your saved feeds couldn't be read, so nothing was changed. Try again.")
            if (items.isNotEmpty()) return items
        }
        fun entry(type: String, uri: String, pinned: Boolean) = buildJsonObject {
            put("id", newId()); put("type", type); put("value", uri); put("pinned", pinned)
        }
        val old = preferences.lastOrNull { it.obj.str("\$type") == OLD_PREF }.obj
        fun uris(key: String) = (old?.get(key) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.distinct()
        val pinned = uris("pinned")
        val others = uris("saved") - pinned.toSet()
        if (saved == null && (pinned.isNotEmpty() || others.isNotEmpty())) {
            val tabs = pinned.map { entry(typeOf(it), it, true) }.toMutableList()
            tabs.add(old.int("timelineIndex").coerceIn(0, tabs.size), entry(TIMELINE, "following", true))
            return tabs + others.map { entry(typeOf(it), it, false) }
        }
        return listOf(entry(TIMELINE, "following", true), entry("feed", discover, true))
    }

    fun apply(entries: List<JsonElement>, edit: Edit, newId: () -> String = RecordKeys::next): List<JsonElement> {
        fun matches(e: JsonElement) = item(e)?.let { it.type == edit.type && it.uri == edit.uri } == true
        val at = entries.indexOfFirst(::matches)
        return when (edit) {
            is Edit.Add -> when {
                at < 0 -> {
                    val added = buildJsonObject {
                        put("id", newId()); put("type", edit.type); put("value", edit.uri); put("pinned", edit.pin)
                    }
                    if (edit.pin) afterPinned(entries, listOf(added)) else entries + added
                }
                edit.pin && item(entries[at])?.pinned == false ->
                    afterPinned(entries.filterIndexed { i, _ -> i != at }, listOf(pinned(entries[at], true)))
                else -> entries
            }
            is Edit.Unpin -> {
                val (going, staying) = entries.partition { matches(it) && item(it)?.pinned == true }
                if (going.isEmpty()) entries else afterPinned(staying, going.map { pinned(it, false) })
            }
            // Following can be unpinned but not thrown away, as in Bluesky's own app.
            is Edit.Remove -> if (edit.type == TIMELINE) entries else entries.filterNot(::matches)
            is Edit.Move -> {
                val tabs = entries.indices.filter { item(entries[it])?.pinned == true }
                val from = tabs.indexOf(at)
                val other = tabs.getOrNull(if (edit.up) from - 1 else from + 1)
                if (from < 0 || other == null) entries
                else entries.toMutableList().also { it[at] = entries[other]; it[other] = entries[at] }
            }
        }
    }

    /** All your preferences with one change made to the saved feeds. */
    fun edit(preferences: List<JsonElement>, edit: Edit, discover: String, newId: () -> String = RecordKeys::next): JsonArray {
        val before = entries(preferences, discover, newId)
        val after = apply(before, edit, newId)
        if (after == before) return JsonArray(preferences)
        val at = preferences.indexOfLast { it.obj.str("\$type") == PREF }
        val saved = preferences.getOrNull(at).obj ?: buildJsonObject { put("\$type", PREF) }
        val changed = JsonObject(saved + ("items" to JsonArray(after)))
        return JsonArray(if (at < 0) preferences + changed else preferences.toMutableList().also { it[at] = changed })
    }

    private fun pinned(entry: JsonElement, value: Boolean) =
        JsonObject((entry as JsonObject) + ("pinned" to JsonPrimitive(value)))

    /** Newly pinned feeds become the last tab; newly unpinned ones head the rest. */
    private fun afterPinned(entries: List<JsonElement>, moved: List<JsonElement>): List<JsonElement> {
        val end = entries.indexOfLast { it.obj?.get("pinned").bool == true } + 1
        return entries.take(end) + moved + entries.drop(end)
    }
}
