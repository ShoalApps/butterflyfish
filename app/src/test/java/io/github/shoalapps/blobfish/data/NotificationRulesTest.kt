package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class NotificationRulesTest {
    private val now = Instant.parse("2026-12-24T12:00:00Z")
    private val mine = "at://did:me/app.bsky.feed.post/mine"
    private val parser = BlueskyParse()

    private fun author(name: String) = Author("did:$name", "$name.test", name, null)

    /** [ago] is seconds before now. */
    private fun n(reason: String, who: String, ago: Long = 0, subject: String? = mine, read: Boolean = false) = Notification(
        reason, author(who), if (reason == "follow") null else subject, null, now.minusSeconds(ago), read, uri = "at://did:$who/$reason/$ago",
    )

    private fun parsed(reason: String, record: String, subject: String? = null, extra: String = ""): Notification {
        val json = """{"uri":"at://did:ana/app.bsky.feed.post/new","cid":"c","reason":"$reason","isRead":false,
            "indexedAt":"2026-12-24T11:00:00.000Z","author":{"did":"did:ana","handle":"ana.test","displayName":"Ana"$extra},
            ${subject?.let { "\"reasonSubject\":\"$it\"," }.orEmpty()}"record":$record}"""
        return NotificationRules.parse(Json.parseToJsonElement(json) as JsonObject, parser::parseAuthor, parser::parsePost)!!
    }

    private fun reply(text: String = "Hello", extra: String = "") =
        parsed("reply", """{"${'$'}type":"app.bsky.feed.post","text":"$text","createdAt":"2026-12-24T11:00:00Z"}""", mine, extra)

    // ---- Where they lead ----

    @Test fun newPostsOpenThemselvesNotYourPostTheyReferTo() {
        for (reason in listOf("reply", "mention", "quote", "subscribed-post")) {
            val item = parsed(reason, """{"text":"Hi"}""", subject = mine)
            assertEquals(reason, "at://did:ana/app.bsky.feed.post/new", NotificationRules.opens(item))
        }
    }

    @Test fun likesAndRepostsOpenYourPost() {
        val record = """{"subject":{"uri":"$mine","cid":"c"}}"""
        for (reason in listOf("like", "repost")) assertEquals(mine, NotificationRules.opens(parsed(reason, record, subject = mine)))
        // Through your repost, the reason is the repost record, which isn't something to open.
        for (reason in listOf("like-via-repost", "repost-via-repost")) {
            assertEquals(mine, NotificationRules.opens(parsed(reason, record, subject = "at://did:me/app.bsky.feed.repost/r")))
        }
        // A liked feed isn't a post.
        assertNull(NotificationRules.opens(n("like", "ana", subject = "at://did:me/app.bsky.feed.generator/f")))
    }

    @Test fun peopleOpenTheirProfile() {
        for (reason in listOf("follow", "starterpack-joined", "verified", "unverified", "contact-match")) {
            assertNull(reason, NotificationRules.opens(parsed(reason, """{"subject":"did:me"}""", subject = "at://did:me/app.bsky.graph.starterpack/s")))
        }
    }

    @Test fun everyReasonReadsAsASentence() {
        val reasons = listOf("like", "repost", "follow", "mention", "reply", "quote", "starterpack-joined", "verified", "unverified",
            "like-via-repost", "repost-via-repost", "subscribed-post", "contact-match")
        val said = reasons.map { NotificationRules.says(n(it, "Ana"), "Ana") }
        assertEquals(reasons.size, said.toSet().size)
        said.forEach { assertFalse(it, it.startsWith("New activity")) }
        // Something Bluesky adds later never shows its code.
        assertEquals("New activity from Ana", NotificationRules.says(n("poll-ended", "Ana"), "Ana"))
    }

    // ---- Grouping ----

    @Test fun neighboursAboutTheSamePostShareARow() {
        val group = NotificationRules.group(listOf(n("like", "Ana", 1), n("like", "Ben", 2), n("like", "Cat", 3), n("like", "Dan", 4))).single()
        assertEquals("Ana and 3 others liked your post", NotificationRules.says(group.first, NotificationRules.who(group.authors)))
        // The same person twice is one person.
        val twice = NotificationRules.group(listOf(n("like", "Ana", 1), n("like", "Ana", 2), n("like", "Ben", 3))).single()
        assertEquals("Ana and 1 other", NotificationRules.who(twice.authors))
    }

    @Test fun onlyNeighboursOfTheSameKindAndSubjectAreGrouped() {
        val other = "at://did:me/app.bsky.feed.post/other"
        assertEquals(listOf(1, 1, 1, 1), NotificationRules.group(listOf(
            n("like", "Ana", 1), n("repost", "Ben", 2), n("like", "Cat", 3), n("like", "Dan", 4, subject = other),
        )).map { it.items.size })
        // Conversations always stand alone, and so do likes that don't say of what.
        assertEquals(2, NotificationRules.group(listOf(n("reply", "Ana", 1), n("reply", "Ben", 2))).size)
        assertEquals(2, NotificationRules.group(listOf(n("like", "Ana", 1, subject = null), n("like", "Ben", 2, subject = null))).size)
        assertEquals(1, NotificationRules.group(listOf(n("follow", "Ana", 1), n("follow", "Ben", 2))).size)
        // New likes on Friday don't join last week's.
        assertEquals(2, NotificationRules.group(listOf(n("like", "Ana"), n("like", "Ben", 3 * 86_400L))).size)
    }

    @Test fun aGroupIsUnreadWhileAnyOfItIs() {
        assertFalse(NotificationRules.group(listOf(n("like", "Ana", 1, read = true), n("like", "Ben", 2))).single().read)
        assertTrue(NotificationRules.group(listOf(n("like", "Ana", 1, read = true), n("like", "Ben", 2, read = true))).single().read)
    }

    @Test fun loadingMoreOnlyEverAddsToTheLastGroup() {
        val all = (0L until 130L).map { n(if (it < 5 || it > 9) "like" else "follow", "p$it", it) }
        val whole = NotificationRules.group(all)
        assertTrue(whole.all { it.items.size <= 50 })
        for (loaded in 1..all.size) {
            val part = NotificationRules.group(all.take(loaded))
            assertEquals(whole.take(part.size - 1), part.dropLast(1))
            assertEquals(whole[part.size - 1].first, part.last().first)
        }
        // A page that overlaps the one before doesn't count anyone twice.
        assertEquals(whole, NotificationRules.group(all.take(40) + all.drop(35)))
    }

    // ---- The background check ----

    @Test fun theFirstCheckAnnouncesNothing() {
        val page = listOf(n("like", "Ana", 10), n("follow", "Ben", 20))
        val (watch, fresh) = NotificationRules.arrived(null, "me", page)
        assertTrue(fresh.isEmpty())
        // Nor does the next, if nothing new came.
        assertTrue(NotificationRules.arrived(watch, "me", page).second.isEmpty())
        // Another account starts again, even with older notes about the first.
        assertTrue(NotificationRules.arrived(watch, "other", listOf(n("reply", "Cat"))).second.isEmpty())
    }

    @Test fun onlyUnreadLaterOnesAreNewAndOnlyOnce() {
        val old = n("like", "Ana", 100)
        val watch = NotificationRules.arrived(null, "me", listOf(old)).first
        val sameInstant = n("follow", "Ben", 100)
        val late = n("reply", "Cat", 10)
        val seenElsewhere = n("reply", "Dan", 5, read = true)
        val older = n("like", "Eve", 500) // slides into the page when a newer one is taken back
        val page = listOf(seenElsewhere, late, sameInstant, old, older)
        val (next, fresh) = NotificationRules.arrived(watch, "me", page)
        assertEquals(listOf(late, sameInstant), fresh)
        assertTrue(NotificationRules.arrived(next, "me", page).second.isEmpty())
        // Taking back the newest doesn't make the rest new again.
        assertTrue(NotificationRules.arrived(next, "me", page.drop(2)).second.isEmpty())
    }

    @Test fun anEmptyListStillCountsAsAFirstCheck() {
        val watch = NotificationRules.arrived(null, "me", emptyList()).first
        assertEquals(1, NotificationRules.arrived(watch, "me", listOf(n("follow", "Ana"))).second.size)
    }

    @Test fun moderationDecidesWhatInterruptsYou() {
        val prefs = Moderation.Prefs(mutedWords = listOf(Moderation.MutedWord("spoiler")))
        assertTrue(NotificationRules.mayAnnounce(reply(), prefs, now))
        assertEquals("Hello", NotificationRules.words(reply(), prefs, now))
        assertFalse(NotificationRules.mayAnnounce(reply("A spoiler!"), prefs, now))
        // Muted and blocked people, whatever they did.
        val muted = ""","viewer":{"muted":true}"""
        assertFalse(NotificationRules.mayAnnounce(reply(extra = muted), prefs, now))
        assertFalse(NotificationRules.mayAnnounce(parsed("follow", "{}", extra = muted), prefs, now))
        assertFalse(NotificationRules.mayAnnounce(parsed("like", "{}", extra = ""","viewer":{"blocking":"at://did:me/app.bsky.graph.block/b"}"""), prefs, now))
        // Behind a warning in the app: announced, without its words.
        val warned = reply(extra = ""","labels":[{"val":"graphic-media"}]""")
        assertTrue(NotificationRules.mayAnnounce(warned, prefs, now))
        assertNull(NotificationRules.words(warned, prefs, now))
    }
}
