package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PostOptionsTest {
    private val record = buildJsonObject { put("\$type", "app.bsky.feed.post"); put("text", "Hello") }
    private fun writes(gate: PostGate) = PostRecords.gated("did:plc:me", "key", record, gate, "2026-01-01T00:00:00Z")
        .getValue("writes").jsonArray.map { it.jsonObject }
    private fun rules(gate: PostGate) = gate.threadgate("at://post", "now")!!.getValue("allow").jsonArray
        .map { it.jsonObject.str("\$type")!!.substringAfter('#') }

    @Test fun everyoneNeedsNoRuleAndNobodyIsAnEmptyList() {
        assertNull(PostGate().threadgate("at://post", "now"))
        assertNull(PostGate().postgate("at://post", "now"))
        assertTrue(PostGate().open)
        assertEquals(emptyList<String>(), rules(PostGate(nobody = true)))
        assertEquals(setOf("mentionRule", "followingRule", "followerRule"),
            rules(PostGate(following = true, followers = true, mentioned = true)).toSet())
        assertEquals(listOf("followingRule"), rules(PostGate(following = true)))
    }

    @Test fun choosingGroupsNobodyAndEveryoneReplaceEachOtherButKeepTheQuoteChoice() {
        val groups = PostGate(quotes = false).allowNobody().toggleFollowing().toggleMentioned()
        assertEquals(PostGate(following = true, mentioned = true, quotes = false), groups)
        assertEquals(PostGate(nobody = true, quotes = false), groups.allowNobody())
        assertEquals(PostGate(quotes = false), groups.allowEveryone())
        assertTrue(groups.toggleFollowing().toggleMentioned().everyone)
    }

    @Test fun aPostAndItsLimitsAreOneCommitUnderOneKey() {
        val all = writes(PostGate(nobody = true, quotes = false))
        assertEquals(listOf("app.bsky.feed.post", "app.bsky.feed.threadgate", "app.bsky.feed.postgate"), all.map { it.str("collection") })
        assertEquals(setOf("key"), all.map { it.str("rkey") }.toSet())
        assertEquals(setOf("com.atproto.repo.applyWrites#create"), all.map { it.str("\$type") }.toSet())
        assertEquals(record, all.first()["value"])
        all.drop(1).forEach { assertEquals("at://did:plc:me/app.bsky.feed.post/key", it["value"].obj.str("post")) }
        assertEquals("app.bsky.feed.postgate#disableRule", all.last()["value"].obj!!.getValue("embeddingRules").jsonArray.single().obj.str("\$type"))
        assertEquals(listOf("app.bsky.feed.post", "app.bsky.feed.postgate"), writes(PostGate(quotes = false)).map { it.str("collection") })
    }

    @Test fun aSavedWriteKnowsWhatItCreates() {
        val post = "at://did:plc:me/app.bsky.feed.post/key"
        val commit = SavedWrite(owner = "me", endpoint = PostRecords.APPLY_WRITES,
            body = PostRecords.gated("did:plc:me", "key", record, PostGate(nobody = true), "now"))
        assertEquals(post, PostRecords.created(commit).first())
        val body = buildJsonObject { put("repo", "did:plc:me"); put("collection", "app.bsky.feed.post"); put("rkey", "key") }
        assertEquals(listOf(post), PostRecords.created(SavedWrite(owner = "me", endpoint = "com.atproto.repo.putRecord", body = body)))
        assertTrue(PostRecords.created(SavedWrite(owner = "me", endpoint = "com.atproto.repo.deleteRecord", body = body)).isEmpty())
    }

    @Test fun quotesWithPicturesUseBothKindsOfEmbed() {
        val picture = Atp.Attachment(buildJsonObject { put("ref", "blob") }, "A fish", 4, 3)
        val quote = Ref("at://quoted", "quoted-cid")
        assertNull(PostRecords.embed(emptyList(), null))
        assertEquals("app.bsky.embed.images", PostRecords.embed(listOf(picture), null).str("\$type"))
        val alone = PostRecords.embed(emptyList(), quote)!!
        assertEquals("app.bsky.embed.record", alone.str("\$type"))
        assertEquals("quoted-cid", alone["record"].obj.str("cid"))
        val both = PostRecords.embed(listOf(picture), quote)!!
        assertEquals("app.bsky.embed.recordWithMedia", both.str("\$type"))
        assertEquals("at://quoted", both["record"].obj!!["record"].obj.str("uri"))
        assertEquals("A fish", both["media"].obj!!.getValue("images").jsonArray.single().obj.str("alt"))
    }

    @Test fun postLanguagesFollowTheAppUntilChosen() {
        assertEquals(listOf("en"), PostLanguages.forPost(emptyList(), "en-GB"))
        assertEquals(listOf("he"), PostLanguages.forPost(emptyList(), "iw-IL"))
        assertEquals(listOf("en"), PostLanguages.forPost(emptyList(), ""))
        assertEquals(listOf("cy", "fr", "de"), PostLanguages.forPost(listOf("cy", "fr", "de", "es"), "en-GB"))
    }

    @Test fun languageChoicesKeepOneAndStopAtThree() {
        assertEquals(listOf("en"), PostLanguages.toggle(listOf("en"), "en"))
        assertEquals(listOf("en", "fr"), PostLanguages.toggle(listOf("en"), "fr"))
        assertEquals(listOf("en", "fr", "de"), PostLanguages.toggle(listOf("en", "fr", "de"), "es"))
        assertEquals(listOf("cy", "en", "gd"), PostLanguages.choices(listOf("cy"), "en-GB", listOf("cy", "gd")).take(3))
        assertEquals(listOf("cy", "en"), PostLanguages.remember(listOf("en", "cy"), listOf("cy")))
    }

    @Test fun mentionsAreFoundAroundTheCursor() {
        assertEquals(MentionQuery.Found(3, 6, "al"), MentionQuery.at("hi @al", 6))
        assertEquals(MentionQuery.Found(0, 7, "al"), MentionQuery.at("@alice. x", 3))
        assertEquals("alice.bsky", MentionQuery.at("(@alice.bsky", 12)?.query)
        assertEquals("bo", MentionQuery.at("🐟 @bo", 6)?.query)
        assertNull(MentionQuery.at("me@example", 10))
        assertNull(MentionQuery.at("@", 1))
        assertNull(MentionQuery.at("@al ", 4))
        assertNull(MentionQuery.at("plain", 5))
        assertNull(MentionQuery.at("@al", 9))
    }

    @Test fun choosingSomeoneReplacesTheWholeHandle() {
        fun fill(text: String, cursor: Int) = MentionQuery.fill(text, MentionQuery.at(text, cursor)!!, "alice.example.com")
        assertEquals(MentionQuery.Filled("hi @alice.example.com ", 22), fill("hi @al", 6))
        val middle = fill("hi @alxyz there", 6)
        assertEquals("hi @alice.example.com there", middle.text)
        assertEquals("there", middle.text.substring(middle.cursor))
    }
}
