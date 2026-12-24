package io.github.shoalapps.blobfish.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlueskyLinksTest {
    private fun open(link: String) = BlueskyLinks.parse(link)

    @Test fun webLinksGoToWhatTheyName() {
        val site = "https://bsky.app/profile/alice.bsky.social"
        assertEquals(BlueskyLink.Profile("alice.bsky.social"), open(site))
        assertEquals(BlueskyLink.Profile("alice.bsky.social"), open("$site/"))
        assertEquals(BlueskyLink.Post("at://alice.bsky.social/app.bsky.feed.post/3kabc"), open("$site/post/3kabc?ref=share#top"))
        assertEquals(BlueskyLink.Feed("at://alice.bsky.social/app.bsky.feed.generator/cats"), open("$site/feed/cats"))
        assertEquals(BlueskyLink.Feed("at://alice.bsky.social/app.bsky.graph.list/3klist"), open("$site/lists/3klist"))
        assertEquals(BlueskyLink.Post("at://alice.bsky.social/app.bsky.feed.post/3kabc"), open("$site/post/3kabc/liked-by"))
        // Nowhere better to go than the account.
        assertEquals(BlueskyLink.Profile("alice.bsky.social"), open("$site/followers"))
        assertEquals(BlueskyLink.Profile("alice.bsky.social"), open("$site/feed"))
    }

    @Test fun encodedAccountsAreDecoded() {
        assertEquals(BlueskyLink.Feed("at://did:plc:abc/app.bsky.feed.generator/cats"), open("https://bsky.app/profile/did%3Aplc%3Aabc/feed/cats"))
    }

    @Test fun trendingTopicsUseBarePaths() {
        assertEquals(BlueskyLink.Feed("at://did:plc:abc/app.bsky.feed.generator/123"), open("/profile/did:plc:abc/feed/123"))
        assertEquals(BlueskyLink.Search("world cup & more"), open("/search?q=world+cup%20%26%20more"))
        assertEquals(BlueskyLink.Search("a+b"), open("/search?sort=top&q=a%2Bb"))
        assertEquals(BlueskyLink.Search("#caturday"), open("/hashtag/caturday"))
        assertNull(open("/search?q="))
    }

    @Test fun atAddressesOpenByCollection() {
        assertEquals(BlueskyLink.Feed("at://did:plc:abc/app.bsky.feed.generator/cats"), open("at://did:plc:abc/app.bsky.feed.generator/cats"))
        assertEquals(BlueskyLink.Feed("at://did:plc:abc/app.bsky.graph.list/one"), open("at://did:plc:abc/app.bsky.graph.list/one"))
        assertEquals(BlueskyLink.Post("at://did:plc:abc/app.bsky.feed.post/3k"), open("at://did:plc:abc/app.bsky.feed.post/3k"))
        assertEquals(BlueskyLink.Profile("alice.bsky.social"), open("at://alice.bsky.social"))
        assertNull(open("at://did:plc:abc/app.bsky.graph.starterpack/3k"))
        assertTrue(BlueskyLinks.isList("at://did:plc:abc/app.bsky.graph.list/one"))
        assertFalse(BlueskyLinks.isList("at://did:plc:abc/app.bsky.feed.generator/one"))
    }

    @Test fun otherSitesAndNonsenseAreLeftAlone() {
        assertNull(open("https://example.com/profile/alice.bsky.social"))
        assertNull(open("https://bsky.app.example.com/profile/alice.bsky.social"))
        assertNull(open("//example.com/profile/alice.bsky.social"))
        assertNull(open("https://bsky.app/profile/not a handle"))
        assertNull(open("https://bsky.app/settings"))
        assertNull(open(""))
        // A bad escape doesn't crash.
        assertNull(open("https://bsky.app/profile/%zz"))
    }
}
