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
import io.github.shoalapps.blobfish.data.LemmyAccount
import io.github.shoalapps.blobfish.data.LemmyNotice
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

    /** Bluesky knows you've looked, so the number goes. The rows stay marked as new until [leftAfter]. */
    fun cleared(owner: String) {
        latest++
        unread = Unread(owner, 0)
    }

    /** You've left the list, having seen everything up to [at]. */
    fun leftAfter(owner: String, at: Instant) { seen = Seen(owner, at) }
}

/** The same for Lemmy: replies and mentions, for whoever is signed in there. Used on the main thread. */
object LemmyBadge {
    private var unread by mutableStateOf<Pair<LemmyAccount, Int>?>(null)
    private var read by mutableStateOf<Set<String>>(emptySet())
    /** Marking as read overtakes a count that was asked for before it. */
    private var latest = 0

    fun count(account: LemmyAccount?): Int = unread?.takeIf { it.first == account }?.second ?: 0
    fun isRead(account: LemmyAccount, notice: LemmyNotice) = notice.read || key(account, notice.id, notice.mention) in read

    /** Set by a tap on a phone notification: the Notifications screen should open on Lemmy. */
    var opening by mutableStateOf(false)

    suspend fun refresh(account: LemmyAccount) {
        val request = ++latest
        val count = try {
            Graph.lemmy.unread(account)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return // Keep the last number; the next check may work.
        }
        if (request == latest && Graph.store.lemmy.value == account) unread = account to count
    }

    /** Tells the server, and shows it as read once the server agrees. */
    suspend fun markRead(account: LemmyAccount, notice: LemmyNotice) { if (!notice.read) markRead(account, notice.id, notice.mention) }

    suspend fun markRead(account: LemmyAccount, id: Long, mention: Boolean) {
        val key = key(account, id, mention)
        if (key in read) return
        Graph.lemmy.markRead(account, id, mention)
        if (key in read) return
        latest++
        read = read + key
        unread = unread?.let { (who, n) -> who to if (who == account) maxOf(0, n - 1) else n }
    }

    private fun key(account: LemmyAccount, id: Long, mention: Boolean) = "${account.server}|${account.name}|${LemmyNotice.key(id, mention)}"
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
                MessagesBadge.refresh(owner)
                delay(60_000)
            }
        }
    }
    val lemmy by Graph.store.lemmy.collectAsState()
    LaunchedEffect(lifecycle, lemmy, online) {
        val account = lemmy?.takeIf { it.signedIn } ?: return@LaunchedEffect
        if (!online) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                LemmyBadge.refresh(account)
                delay(60_000)
            }
        }
    }
}
