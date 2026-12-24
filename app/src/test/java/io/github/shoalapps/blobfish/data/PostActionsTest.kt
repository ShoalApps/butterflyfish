package io.github.shoalapps.blobfish.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PostActionsTest {
    private val uri = "at://did:plc:a/app.bsky.feed.post/one"

    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    private fun view(viewer: String?, reply: String = "") = """
        {"${'$'}type":"app.bsky.feed.defs#postView","uri":"$uri","cid":"cid-one",
         "author":{"did":"did:plc:a","handle":"a.example"},
         "record":{"${'$'}type":"app.bsky.feed.post","text":"Hello"$reply},
         "indexedAt":"2026-01-01T00:00:00Z"${if (viewer != null) ""","viewer":$viewer""" else ""}}"""

    private fun parse(viewer: String?, reply: String = "") = BlueskyParse().parsePost(json(view(viewer, reply)))!!

    // ---- What Bluesky says about you and the post ----

    @Test fun viewerStateIsRead() {
        val post = parse("""{"bookmarked":true,"threadMuted":true,"embeddingDisabled":true}""")
        assertTrue(post.bookmarked)
        assertTrue(post.threadMuted)
        assertTrue(post.embeddingDisabled)
    }

    @Test fun missingOrMalformedViewerStateMeansOff() {
        for (viewer in listOf(null, "{}", """{"bookmarked":false,"threadMuted":false,"embeddingDisabled":false}""", """{"bookmarked":{},"threadMuted":null,"embeddingDisabled":"yes"}""")) {
            val post = parse(viewer)
            assertFalse(post.bookmarked)
            assertFalse(post.threadMuted)
            assertFalse(post.embeddingDisabled)
        }
    }

    @Test fun aThreadMuteAppliesToTheFirstPost() {
        assertEquals(uri, parse(null).threadRoot)
        val root = "at://did:plc:b/app.bsky.feed.post/root"
        val reply = parse(null, ""","reply":{"root":{"uri":"$root","cid":"r"},"parent":{"uri":"at://did:plc:c/app.bsky.feed.post/mid","cid":"m"}}""")
        assertEquals(root, reply.threadRoot)
    }

    // ---- Saved posts ----

    @Test fun unavailableSavedPostsStayInTheListInOrder() {
        fun entry(key: String, item: String) = """{"subject":{"uri":"at://did:plc:a/app.bsky.feed.post/$key","cid":"cid-$key"},"item":$item}"""
        val page = SavedPost.page(json("""{"cursor":"next","bookmarks":[
            ${entry("one", view(null))},
            ${entry("gone", """{"${'$'}type":"app.bsky.feed.defs#notFoundPost","uri":"at://did:plc:a/app.bsky.feed.post/gone","notFound":true}""")},
            ${entry("wall", """{"${'$'}type":"app.bsky.feed.defs#blockedPost","uri":"at://did:plc:a/app.bsky.feed.post/wall","blocked":true,"author":{"did":"did:plc:a"}}""")},
            ${entry("odd", """{"${'$'}type":"app.bsky.feed.defs#somethingNew"}""")},
            {"item":{}}, "nonsense"]}"""), BlueskyParse()::parsePost)
        assertEquals("next", page.cursor)
        assertEquals(listOf(null, SavedPost.Missing.DELETED, SavedPost.Missing.BLOCKED, SavedPost.Missing.UNREADABLE), page.items.map { it.missing })
        assertEquals("Hello", page.items.first().post!!.text)
        assertTrue("a post in the list is saved", page.items.first().post!!.bookmarked)
        // Enough is kept to remove the ones that can't be shown.
        assertEquals(Ref("at://did:plc:a/app.bsky.feed.post/gone", "cid-gone"), page.items[1].ref)
    }

    // ---- Taps ----

    @Test fun aSaveShowsAtOnceAndLastsPastAnOlderCopy() = runBlocking {
        val flags = Flags(mutableMapOf())
        val answer = CompletableDeferred<Unit>()
        var sent: Boolean? = null
        val tap = async { flags.toggle(uri, false) { sent = it; answer.await() } }
        yield()
        assertEquals(Flag(on = true, sending = true), flags.shown(uri, false))
        // A second tap meanwhile must neither send nor undo anything.
        assertNull(flags.toggle(uri, false) { error("sent twice") })
        answer.complete(Unit)
        assertNull(tap.await())
        assertEquals(true, sent)
        assertEquals(Flag(on = true), flags.shown(uri, false))
    }

    @Test fun aFailureGoesBackToWhatWasShownAndIsReported() = runBlocking {
        val flags = Flags(mutableMapOf())
        val problem = IllegalStateException("no")
        var confirmed = false
        assertSame(problem, flags.toggle(uri, true, onSent = { confirmed = true }) { throw problem })
        assertEquals(Flag(on = true), flags.shown(uri, true))
        assertFalse(confirmed)
    }

    @Test fun anAnswerForAnotherAccountChangesNothing() = runBlocking {
        for (fails in listOf(false, true)) {
            val flags = Flags(mutableMapOf())
            val answer = CompletableDeferred<Unit>()
            var confirmed = false
            val tap = async { flags.toggle(uri, false, onSent = { confirmed = true }) { answer.await(); if (fails) error("late") } }
            yield()
            flags.clear()
            answer.complete(Unit)
            assertNull(tap.await())
            assertEquals(Flag(on = false), flags.shown(uri, false))
            assertFalse(confirmed)
        }
    }

    // ---- Translate links ----

    @Test fun translateLinksCarryTheWholeTextSafely() {
        assertEquals("https://translate.google.com/?sl=auto&tl=en&text=a%20%26%20b%3D1%2B2%20%23tag%0A%C3%A9",
            Translation.url("a & b=1+2 #tag\né", "en-GB"))
    }

    @Test fun languagesUseGooglesCodes() {
        val expected = mapOf("zh-TW" to "zh-TW", "zh-Hant-HK" to "zh-TW", "zh-Hans-CN" to "zh-CN", "zh" to "zh-CN",
            "pt-BR" to "pt", "pt-PT" to "pt-PT", "nb-NO" to "no", "fil-PH" to "tl", "fr-CA" to "fr", "" to "en")
        for ((tag, code) in expected) assertEquals(tag, code, Translation.language(tag))
    }
}
