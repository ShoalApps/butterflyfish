package io.github.shoalapps.blobfish.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalFeedTest {
    private fun personal(description: String?) = FeedInfo(type = "feed", uri = "at://a/b/c", name = "F", description = description, avatar = null, creator = null).personal

    @Test fun feedsMadeForEachPersonAreToldByTheirDescription() {
        assertTrue(personal("A personalized algorithmic feed based on your likes."))
        assertTrue(personal("The newest posts from people you follow"))
        assertFalse(personal("Trending content from across the network"))
        assertFalse(personal("Post your cat pictures here"))
        assertFalse(personal(null))
    }
}
