package io.github.shoalapps.blobfish.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LemmyVotesTest {
    @Test fun votingCountsOnceAndTakesBack() {
        val none = LemmyVotes.Mine(0, 10)
        val up = LemmyVotes.after(none, 1)
        assertEquals(LemmyVotes.Mine(1, 11), up)
        assertEquals(none, LemmyVotes.after(up, 1))
        // Changing your mind moves the score by two.
        assertEquals(LemmyVotes.Mine(-1, 9), LemmyVotes.after(up, -1))
    }
}
