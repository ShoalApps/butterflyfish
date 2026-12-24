package io.github.shoalapps.blobfish.data

import androidx.compose.runtime.mutableStateMapOf

/**
 * Votes and saves you've just made on Lemmy, so every screen showing a post or comment agrees at
 * once. Each is sent straight away and undone here if the server refuses it.
 */
object LemmyVotes {
    data class Mine(val vote: Int, val score: Int, val saved: Boolean = false)

    private val posts = mutableStateMapOf<Long, Mine>()
    private val comments = mutableStateMapOf<Long, Mine>()

    fun of(post: LemmyPost) = posts[post.id] ?: Mine(post.vote, post.score, post.saved)
    fun of(comment: LemmyComment) = comments[comment.id] ?: Mine(comment.vote, comment.score)
    fun clear() { posts.clear(); comments.clear() }

    /** Tapping the arrow already chosen takes the vote back. */
    internal fun after(now: Mine, tapped: Int): Mine {
        val vote = if (now.vote == tapped) 0 else tapped
        return now.copy(vote = vote, score = now.score - now.vote + vote)
    }

    suspend fun vote(post: LemmyPost, tapped: Int, send: suspend (Int) -> LemmyPost?): Throwable? {
        val before = of(post)
        val after = after(before, tapped)
        posts[post.id] = after
        return attempt({ if (posts[post.id]?.vote == after.vote) posts[post.id] = (posts[post.id] ?: before).copy(vote = before.vote, score = before.score) }) {
            // The server's own count, unless you've tapped again since.
            send(after.vote)?.let { now -> if (posts[post.id]?.vote == now.vote) posts[post.id] = (posts[post.id] ?: after).copy(score = now.score) }
        }
    }

    suspend fun vote(comment: LemmyComment, tapped: Int, send: suspend (Int) -> LemmyComment?): Throwable? {
        val before = of(comment)
        val after = after(before, tapped)
        comments[comment.id] = after
        return attempt({ if (comments[comment.id]?.vote == after.vote) comments[comment.id] = before }) {
            send(after.vote)?.let { now -> if (comments[comment.id]?.vote == now.vote) comments[comment.id] = after.copy(score = now.score) }
        }
    }

    suspend fun save(post: LemmyPost, send: suspend (Boolean) -> Unit): Throwable? {
        val saved = !of(post).saved
        posts[post.id] = of(post).copy(saved = saved)
        return attempt({ posts[post.id] = of(post).copy(saved = !saved) }) { send(saved) }
    }

    private suspend fun attempt(undo: () -> Unit, send: suspend () -> Unit): Throwable? = try {
        send(); null
    } catch (e: Exception) {
        undo()
        if (e is kotlinx.coroutines.CancellationException) throw e
        e
    }
}
