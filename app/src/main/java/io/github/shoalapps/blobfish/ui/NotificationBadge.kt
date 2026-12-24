package io.github.shoalapps.blobfish.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.unreadNotifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.Instant

/** How many notifications are unread, for the badge on the Notifications tab. Used on the main thread. */
object NotificationBadge {
    private data class Unread(val owner: String, val count: Int)
    private data class Seen(val owner: String, val at: Instant)

    private var unread by mutableStateOf<Unread?>(null)
    private var seen by mutableStateOf<Seen?>(null)
    /** Marking as read overtakes a count that was asked for before it. */
    private var latest = 0

    /** Always for one account, so another's number never shows after switching. */
    fun count(owner: String?): Int = unread?.takeIf { it.owner == owner }?.count ?: 0

    /** Everything up to here was marked as read from this phone. */
    fun seenAt(owner: String): Instant? = seen?.takeIf { it.owner == owner }?.at

    suspend fun refresh(owner: String) {
        if (!Graph.offline.available()) return
        val request = ++latest
        val count = try {
            Graph.atp.unreadNotifications(owner)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return // Keep the last number; the next check may work.
        }
        if (request == latest && Graph.offline.owner() == owner) unread = Unread(owner, count)
    }

    fun markedRead(owner: String, at: Instant) {
        latest++
        seen = Seen(owner, at)
        unread = Unread(owner, 0)
    }
}

/** Keeps the badge up to date while the app is in front: on opening it, then once a minute. */
@Composable
internal fun NotificationBadgeUpdates() {
    val session by Graph.store.session.collectAsState()
    val online by Graph.offline.online.collectAsState()
    val owner = session?.let { it.did + "|" + it.pds }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, owner, online) {
        if (owner == null || !online) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                NotificationBadge.refresh(owner)
                delay(60_000)
            }
        }
    }
}
