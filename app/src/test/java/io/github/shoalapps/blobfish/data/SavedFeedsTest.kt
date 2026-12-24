package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SavedFeedsTest {
    private val discover = "at://did:plc:bsky/app.bsky.feed.generator/whats-hot"
    private val cats = "at://did:plc:a/app.bsky.feed.generator/cats"
    private val dogs = "at://did:plc:a/app.bsky.feed.generator/dogs"
    private val news = "at://did:plc:a/app.bsky.graph.list/news"

    private val account = parse("""[
        {"${'$'}type":"app.bsky.actor.defs#adultContentPref","enabled":true},
        "something odd",
        {"${'$'}type":"app.bsky.actor.defs#savedFeedsPrefV2","future":{"a":1},"items":[
            {"id":"1","type":"timeline","value":"following","pinned":true},
            {"id":"2","type":"feed","value":"$cats","pinned":true,"colour":"red"},
            {"id":"3","type":"hologram","value":"x","pinned":true},
            {"id":"4","type":"list","value":"$news","pinned":true},
            {"id":"5","type":"feed","value":"$dogs","pinned":false,"note":{"b":2}}
        ]},
        {"${'$'}type":"com.example#unheardOf","keep":["me"]}
    ]""")

    private fun parse(text: String) = Json.parseToJsonElement(text).jsonArray
    private fun change(prefs: JsonArray, edit: SavedFeeds.Edit) = SavedFeeds.edit(prefs, edit, discover) { "new" }
    private fun saved(prefs: JsonArray) = prefs.last { (it as? JsonObject)?.get("\$type")?.jsonPrimitive?.content == SavedFeeds.PREF }.jsonObject
    private fun items(prefs: JsonArray): List<JsonElement> = saved(prefs)["items"]!!.jsonArray
    private fun ids(prefs: JsonArray) = items(prefs).map { it.jsonObject["id"]!!.jsonPrimitive.content }
    private fun pinnedIds(prefs: JsonArray) = items(prefs).filter { it.jsonObject["pinned"]!!.jsonPrimitive.content == "true" }
        .map { it.jsonObject["id"]!!.jsonPrimitive.content }

    @Test fun everythingElseIsPassedThroughUntouched() {
        val after = change(account, SavedFeeds.Edit.Add("feed", dogs, pin = true))
        assertEquals(account.size, after.size)
        listOf(0, 1, 3).forEach { assertEquals(account[it], after[it]) }
        assertEquals(saved(account)["future"], saved(after)["future"])
        // The changed feed keeps the fields this app doesn't know, and the rest are identical.
        val before = items(account).associateBy { it.jsonObject["id"] }
        items(after).forEach { item ->
            val old = before.getValue(item.jsonObject["id"]).jsonObject
            assertEquals(old - "pinned", item.jsonObject - "pinned")
        }
        assertEquals(listOf("1", "2", "3", "4", "5"), pinnedIds(after))
    }

    @Test fun aNewPinIsTheLastTabAndANewSaveGoesLast() {
        val feed = "at://did:plc:a/app.bsky.feed.generator/birds"
        assertEquals(listOf("1", "2", "3", "4", "new", "5"), ids(change(account, SavedFeeds.Edit.Add("feed", feed, pin = true))))
        val kept = change(account, SavedFeeds.Edit.Add("feed", feed, pin = false))
        assertEquals(listOf("1", "2", "3", "4", "5", "new"), ids(kept))
        assertEquals(listOf("1", "2", "3", "4"), pinnedIds(kept))
    }

    @Test fun savingAFeedYouHaveNeitherCopiesNorUnpinsIt() {
        assertEquals(account, change(account, SavedFeeds.Edit.Add("feed", cats, pin = false)))
        assertEquals(account, change(account, SavedFeeds.Edit.Add("feed", cats, pin = true)))
    }

    @Test fun unpinningKeepsTheFeedAfterThePinnedOnes() {
        val after = change(account, SavedFeeds.Edit.Unpin("feed", cats))
        assertEquals(listOf("1", "3", "4", "2", "5"), ids(after))
        assertEquals(listOf("1", "3", "4"), pinnedIds(after))
        // One removed in another app meanwhile isn't brought back.
        assertEquals(account, change(account, SavedFeeds.Edit.Unpin("feed", "at://did:plc:a/app.bsky.feed.generator/gone")))
    }

    @Test fun movingSwapsWithTheNextTabYouCanSee() {
        assertEquals(listOf("2", "1", "3", "4", "5"), ids(change(account, SavedFeeds.Edit.Move("feed", cats, up = true))))
        // Past the kind this app can't show, which stays where it was.
        assertEquals(listOf("1", "4", "3", "2", "5"), ids(change(account, SavedFeeds.Edit.Move("feed", cats, up = false))))
        assertEquals(account, change(account, SavedFeeds.Edit.Move("timeline", "following", up = true)))
        assertEquals(account, change(account, SavedFeeds.Edit.Move("list", news, up = false)))
        assertEquals(account, change(account, SavedFeeds.Edit.Move("feed", dogs, up = true)))
    }

    @Test fun followingCanBeUnpinnedButNeverRemoved() {
        assertEquals(account, change(account, SavedFeeds.Edit.Remove("timeline", "following")))
        assertEquals(true, "1" in ids(change(account, SavedFeeds.Edit.Unpin("timeline", "following"))))
        assertEquals(listOf("1", "2", "3", "5"), ids(change(account, SavedFeeds.Edit.Remove("list", news))))
    }

    @Test fun aFirstFeedJoinsFollowingAndDiscoverInsteadOfReplacingThem() {
        val other = parse("""[{"${'$'}type":"com.example#unheardOf"}]""")
        val after = change(other, SavedFeeds.Edit.Add("feed", cats, pin = true))
        assertEquals(other[0], after[0])
        assertEquals(listOf("following", discover, cats), SavedFeeds.shown(items(after)).map { it.uri })
        assertEquals(true, SavedFeeds.shown(items(after)).all { it.pinned })
    }

    @Test fun anOldStyleListIsCarriedOverAndLeftInPlace() {
        val old = parse("""[{"${'$'}type":"app.bsky.actor.defs#savedFeedsPref","pinned":["$cats","$news"],"saved":["$cats","$dogs","$news"],"timelineIndex":1}]""")
        val after = change(old, SavedFeeds.Edit.Add("feed", dogs, pin = true))
        assertEquals(old[0], after[0])
        assertEquals(listOf("feed|$cats", "timeline|following", "list|$news", "feed|$dogs"), SavedFeeds.shown(items(after)).map { it.key })
    }

    @Test fun anUnreadableListIsNeverOverwritten() {
        val broken = parse("""[{"${'$'}type":"${SavedFeeds.PREF}","items":"later"}]""")
        assertThrows(AtpException::class.java) { change(broken, SavedFeeds.Edit.Add("feed", cats, pin = true)) }
    }
}
