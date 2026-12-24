package io.github.shoalapps.blobfish.data

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CancellationException

/** Something about a post that's simply on or off, such as saved. [sending] while your tap is on its way. */
data class Flag(val on: Boolean, val sending: Boolean = false)

/**
 * Your changes to one kind of on/off state, over what the server said when a post was loaded.
 * Unlike a like there's no record to point to, so the state itself is what's kept.
 */
class Flags(private val mine: MutableMap<String, Flag>) {
    /** What to show: your latest tap, otherwise the server's copy. */
    fun shown(key: String, server: Boolean): Flag = mine[key] ?: Flag(server)

    /**
     * Shows a tap at once, sends it, and puts things back if it fails. Returns why it failed, or
     * null. A tap while the last one is still being sent is ignored, so the two can't arrive in
     * the wrong order. [onSent] runs only once the server has agreed.
     */
    suspend fun toggle(key: String, server: Boolean, onSent: (Boolean) -> Unit = {}, send: suspend (Boolean) -> Unit): Throwable? {
        val before = shown(key, server)
        if (before.sending) return null
        val next = Flag(!before.on, sending = true)
        mine[key] = next
        // Switching account clears the map: a late answer then belongs to the other account.
        fun stillMine() = mine[key] === next
        return try {
            send(next.on)
            if (stillMine()) { mine[key] = Flag(next.on); onSent(next.on) }
            null
        } catch (e: CancellationException) {
            if (stillMine()) mine[key] = before
            throw e
        } catch (e: Exception) {
            if (!stillMine()) return null
            mine[key] = before
            e
        }
    }

    fun clear() = mine.clear()
}

/** Saved posts and muted threads you've changed in this session, shared by every screen (see [Engagement]). */
object PostFlags {
    /** By post URI. */
    val saved = Flags(mutableStateMapOf())
    /** By the URI of the thread's first post, so every post in a thread agrees. */
    val mutedThreads = Flags(mutableStateMapOf())

    fun clear() { saved.clear(); mutedThreads.clear() }
}

/** The first post of the thread this one is in, which is what a thread mute applies to. */
val Post.threadRoot: String get() = replyRoot?.uri ?: uri
