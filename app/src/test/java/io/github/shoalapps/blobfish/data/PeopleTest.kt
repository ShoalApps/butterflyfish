package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeopleTest {
    private val ana = Author("did:plc:ana", "ana.test", "Ana", null)
    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject
    private fun post(author: Author, quote: Post? = null) = Post("at://${author.did}/app.bsky.feed.post/1", "cid", author, "Hi", emptyList(), null, 0, 0, 0,
        images = emptyList(), card = null, quote = quote, myLike = null, myRepost = null, replyRoot = null)

    // ---- Reports ----

    @Test fun reportingAPostNamesThatExactVersionOfIt() {
        val body = Reports.body(ReportReason.SPAM, "  Same link everywhere \n", ana.did, Ref("at://p", "c1"))
        assertEquals(json("""{"reasonType":"com.atproto.moderation.defs#reasonSpam","reason":"Same link everywhere",
            "subject":{"${'$'}type":"com.atproto.repo.strongRef","uri":"at://p","cid":"c1"}}"""), body)
    }

    @Test fun reportingAnAccountLeavesOutBlankDetails() {
        assertEquals(json("""{"reasonType":"com.atproto.moderation.defs#reasonOther",
            "subject":{"${'$'}type":"com.atproto.admin.defs#repoRef","did":"did:plc:ana"}}"""), Reports.body(ReportReason.OTHER, "  ", ana.did))
    }

    @Test fun reportDetailsAreLimitedByCharactersAndBytes() {
        assertTrue(Reports.details.accepts("é".repeat(2000)))
        assertFalse(Reports.details.accepts("a".repeat(2001)))
        // A family emoji is one character, but 25 bytes.
        assertFalse(Reports.details.accepts("👨‍👩‍👧‍👦".repeat(900)))
    }

    // ---- Followers you know ----

    @Test fun knownFollowersKeepTheServersCount() {
        val known = KnownFollowers.parse(json("""{"knownFollowers":{"count":5,"followers":[
            {"did":"did:plc:ana","handle":"ana.test","displayName":"Ana"},{"handle":"broken.test"},{"did":"did:plc:ben","handle":"ben.test"}]}}"""),
            BlueskyParse()::parseAuthor)!!
        assertEquals(listOf("did:plc:ana", "did:plc:ben"), known.some.map { it.did })
        assertEquals("Followed by Ana, ben.test and 3 others you follow", known.summary)
    }

    @Test fun noKnownFollowersShowsNothing() {
        val parse = BlueskyParse()::parseAuthor
        assertNull(KnownFollowers.parse(null, parse))
        assertNull(KnownFollowers.parse(json("""{"muted":false}"""), parse))
        assertNull(KnownFollowers.parse(json("""{"knownFollowers":{"count":0,"followers":[]}}"""), parse))
    }

    @Test fun knownFollowersReadNaturallyAtEachSize() {
        val ben = ana.copy(did = "did:plc:ben", displayName = "Ben")
        assertEquals("Followed by Ana", KnownFollowers(1, listOf(ana)).summary)
        assertEquals("Followed by Ana and Ben", KnownFollowers(2, listOf(ana, ben)).summary)
        assertEquals("Followed by Ana, Ben and 1 other you follow", KnownFollowers(3, listOf(ana, ben)).summary)
        assertEquals("Followed by 4 people you follow", KnownFollowers(4, emptyList()).summary)
    }

    // ---- Bios ----

    /** What a bio's facets cover once they're back in characters, which is what gets tapped. */
    private fun tappable(bio: String, twitter: Boolean = false) = BioText.facets(bio, twitter).map {
        bio.substring(RichText.charIndex(bio, it.byteStart), RichText.charIndex(bio, it.byteEnd)) to it.value
    }

    @Test fun bioLinksStayAlignedAfterEmojiAndAccents() {
        assertEquals(
            listOf("@ana.bsky.social" to "ana.bsky.social", "https://example.com/é" to "https://example.com/é", "#fish🐟".removeSuffix("🐟") to "fish"),
            tappable("👩‍🚀 Café 🦋 with @ana.bsky.social 🇬🇧 https://example.com/é #fish🐟"),
        )
        val facet = BioText.facets("🦋 #x").single()
        assertEquals(5 to 7, facet.byteStart to facet.byteEnd)
    }

    @Test fun emailAddressesInBiosAreNotPeople() {
        assertTrue(tappable("Write to me@example.com").isEmpty())
        assertTrue(tappable("Write to me@example.com", twitter = true).isEmpty())
    }

    @Test fun xBiosMentionXHandles() {
        assertEquals(listOf("@jack" to "x:@jack", "https://t.co/@a" to "https://t.co/@a"), tappable("Worked with @jack. https://t.co/@a", twitter = true))
        assertTrue("A Bluesky handle isn't an X one", tappable("Now @ana.bsky.social", twitter = true).isEmpty())
    }

    // ---- Blocks and mutes made in this session ----

    @Test fun blockingHidesPostsLoadedBeforeIt() {
        val blocked = Moderation.Prefs(relations = Relations().withBlock(ana.did, "at://me/app.bsky.graph.block/1"))
        assertEquals(Moderation.Decision.Hide("Blocked"), Moderation.decide(post(ana), blocked, signedIn = true))
        val other = ana.copy(did = "did:plc:ben")
        assertEquals(Moderation.Decision.Show, Moderation.decide(post(other), blocked, signedIn = true))
    }

    @Test fun unblockingAndUnmutingShowPostsLoadedBeforeThem() {
        val old = ana.copy(blocking = true, blockUri = "at://me/app.bsky.graph.block/1", muted = true)
        val lifted = Relations().withBlock(ana.did, null).withMute(ana.did, false)
        assertEquals(Moderation.Decision.Show, Moderation.decide(post(old), Moderation.Prefs(relations = lifted), signedIn = true))
        assertNull(lifted.blockUri(old))
    }

    @Test fun aListsBlockOrMuteOutlastsYourOwn() {
        val listed = ana.copy(blocking = true, blockingByList = true, muted = true, mutedByList = true)
        val lifted = Relations().withBlock(ana.did, null).withMute(ana.did, false)
        assertTrue(lifted.blocking(listed))
        assertTrue(lifted.muted(listed))
    }

    @Test fun blockingAgainUsesTheNewRecord() {
        val old = ana.copy(blocking = true, blockUri = "at://me/app.bsky.graph.block/old")
        assertEquals("at://me/app.bsky.graph.block/new", Relations().withBlock(ana.did, null).withBlock(ana.did, "at://me/app.bsky.graph.block/new").blockUri(old))
    }

    @Test fun savedFeedsRememberBlocksInQuotesAndParentsToo() {
        val me = ana.copy(did = "did:plc:me")
        val saved = Relations().withBlock(ana.did, "at://b").applied(FeedItem(post(me, quote = post(ana)), repostedBy = ana, replyTo = me, parent = post(ana)))
        assertTrue(saved.post.quote!!.author.blocking && saved.parent!!.author.blocking && saved.repostedBy!!.blocking)
        assertFalse(saved.post.author.blocking)
    }

    @Test fun savedViewsArePatchedInBothShapes() {
        val relations = Relations().withBlock(ana.did, "at://b").withMute(ana.did, true)
        val server = relations.patch(json("""{"posts":[{"author":{"did":"did:plc:ana","handle":"ana.test","viewer":{"following":"at://f"}}}]}""")) as JsonObject
        val author = BlueskyParse().parseAuthor(server["posts"]!!.jsonArray.single().jsonObject["author"]!!.jsonObject)!!
        assertEquals(listOf(true, true, true, "at://b"), listOf(author.blocking, author.muted, author.following, author.blockUri))
        // The feeds this app saves keep it on the author itself; a repo's "did" alone isn't an author.
        val ours = relations.patch(json("""{"author":{"did":"did:plc:ana","handle":"ana.test"},"ref":{"did":"did:plc:ana"}}"""))
        assertEquals(json("""{"author":{"did":"did:plc:ana","handle":"ana.test","blocking":true,"blockUri":"at://b","muted":true},"ref":{"did":"did:plc:ana"}}"""), ours)
        val undone = Relations().withBlock(ana.did, null).withMute(ana.did, false).patch(server) as JsonObject
        val again = BlueskyParse().parseAuthor(undone["posts"]!!.jsonArray.single().jsonObject["author"]!!.jsonObject)!!
        assertFalse(again.blocking || again.muted)
    }

    @Test fun relationsAreNeverSavedAsPreferences() {
        val text = Json.encodeToString(Moderation.Prefs.serializer(), Moderation.Prefs(relations = Relations().withBlock(ana.did, "at://b")))
        assertFalse(ana.did in text)
        assertEquals(Relations(), Json.decodeFromString(Moderation.Prefs.serializer(), text).relations)
    }

    @Test fun aListBlockIsReadAsBlocked() {
        val a = BlueskyParse().parseAuthor(json("""{"did":"did:plc:ana","handle":"ana.test","viewer":{"blockingByList":{"uri":"at://l","name":"Spam"}}}"""))!!
        assertTrue(a.blocking && a.blockingByList)
        assertNull(a.blockUri)
    }
}
