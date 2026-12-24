package io.github.shoalapps.blobfish.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.Author
import io.github.shoalapps.blobfish.data.KnownFollowers
import io.github.shoalapps.blobfish.data.Page
import io.github.shoalapps.blobfish.data.Post
import io.github.shoalapps.blobfish.data.Profile
import io.github.shoalapps.blobfish.data.Ref
import io.github.shoalapps.blobfish.data.Relations
import io.github.shoalapps.blobfish.data.ReportReason
import io.github.shoalapps.blobfish.data.Reports
import io.github.shoalapps.blobfish.data.TwitterParse
import io.github.shoalapps.blobfish.data.block
import io.github.shoalapps.blobfish.data.graphemeCount
import io.github.shoalapps.blobfish.data.report
import io.github.shoalapps.blobfish.data.setMuted
import io.github.shoalapps.blobfish.data.unblock
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Runs a block, mute or report in the app's own scope: hiding the post it was started from mustn't
 * cancel it halfway. [done] gets null when it worked, or why it didn't.
 */
private fun act(work: suspend () -> Unit, done: (String?) -> Unit) {
    Graph.scope.launch(Dispatchers.Main) {
        val problem = try {
            work()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            friendly(e)
        }
        done(problem)
    }
}

/** Mutes or unmutes from any menu, saying what happened. */
internal fun changeMute(context: Context, a: Author, muted: Boolean, owner: String) {
    val app = context.applicationContext
    act({ Graph.atp.setMuted(a, muted, owner) }) { problem ->
        toast(app, problem ?: if (muted) "Muted. Their posts are hidden; unmute in Settings → Moderation" else "Unmuted")
    }
}

/** Unblocks, saying what happened. [done] runs either way. */
internal fun changeUnblock(context: Context, a: Author, owner: String, done: () -> Unit = {}) {
    val app = context.applicationContext
    act({ Graph.atp.unblock(a, owner) }) { problem -> toast(app, problem ?: "Unblocked"); done() }
}

/** Says plainly what blocking does before doing it. */
@Composable
internal fun BlockDialog(a: Author, owner: String, onDismiss: () -> Unit) {
    val app = LocalContext.current.applicationContext
    var busy by remember(a.did, owner) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Block @${a.handle}?") },
        text = {
            Text(
                "You won't see each other's posts, and they can't reply to you, mention you or otherwise interact with you. " +
                    "Blocks are public on Bluesky, so anyone can find out that you've blocked them. Muting is private.",
            )
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                act({ Graph.atp.block(a, owner) }) { problem ->
                    busy = false
                    toast(app, problem ?: "Blocked. Undo it on their profile or in Settings → Moderation")
                    if (problem == null) onDismiss()
                }
            }) { Text(if (busy) "Blocking…" else "Block", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Reports [post], or the whole account when there's no post, to Bluesky's moderation service. */
@Composable
internal fun ReportDialog(a: Author, post: Post?, owner: String, onDismiss: () -> Unit) {
    val app = LocalContext.current.applicationContext
    var reason by remember { mutableStateOf<ReportReason?>(null) }
    var details by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val valid = Reports.details.accepts(details.trim())
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (post != null) "Report this post" else "Report @${a.handle}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("This goes to Bluesky's moderation service from your account. What's wrong?", style = MaterialTheme.typography.bodyMedium)
                ReportReason.entries.forEach { r ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .selectable(selected = reason == r, enabled = !busy, role = Role.RadioButton, onClick = { reason = r })
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = reason == r, onClick = null)
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(r.label, style = MaterialTheme.typography.bodyLarge)
                            Text(r.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                OutlinedTextField(
                    details, { details = it }, enabled = !busy, label = { Text("Details (optional)") }, minLines = 2, isError = !valid,
                    supportingText = {
                        Text(
                            if (!Reports.details.fitsBytes(details.trim())) "This text takes up too much space. Shorten it to continue."
                            else "${graphemeCount(details.trim())}/${Reports.details.graphemes}",
                        )
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                error?.let { Text("Your report wasn't sent. $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && valid && reason != null, onClick = {
                val chosen = reason ?: return@TextButton
                busy = true
                error = null
                act({ Graph.atp.report(chosen, details, a.did, post?.let { Ref(it.uri, it.cid) }, owner) }) { problem ->
                    busy = false
                    error = problem
                    toast(app, if (problem == null) "Report sent to Bluesky's moderation service" else "Your report wasn't sent")
                    if (problem == null) onDismiss()
                }
            }) { Text(if (busy) "Sending…" else "Send report") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } },
    )
}

/** What the ⋮ menu on a profile offers. X profiles only have the parts that work there. */
@Composable
internal fun ProfileMenu(p: Profile, nav: Nav, isMe: Boolean) {
    val context = LocalContext.current
    val a = p.author
    val twitter = TwitterParse.isTwitter(a.did)
    val owner = Graph.store.session.collectAsState().value?.let { it.did + "|" + it.pds }
    val relations = Graph.store.moderation.collectAsState().value.relations
    var open by remember { mutableStateOf(false) }
    var blocking by remember(a.did, owner) { mutableStateOf(false) }
    var reporting by remember(a.did, owner) { mutableStateOf(false) }
    if (owner != null && blocking) BlockDialog(a, owner) { blocking = false }
    if (owner != null && reporting) ReportDialog(a, null, owner) { reporting = false }
    // An account whose handle has stopped working is still reachable by its DID.
    val working = a.handle != "handle.invalid" && !a.handle.startsWith("did:")
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "More options") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Share profile") },
                leadingIcon = { Icon(Icons.Rounded.Share, null) },
                onClick = {
                    open = false
                    val link = if (twitter) "https://x.com/${a.handle}" else "https://bsky.app/profile/${if (working) a.handle else a.did}"
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), "Share"))
                },
            )
            if (working) DropdownMenuItem(
                text = { Text("Copy handle") },
                leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                onClick = {
                    open = false
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("handle", "@${a.handle}"))
                    toast(context, "Handle copied")
                },
            )
            if (!twitter && working) DropdownMenuItem(
                text = { Text(if (isMe) "Search your posts" else "Search their posts") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                onClick = { open = false; nav.search("from:${a.handle} ") },
            )
            if (!twitter && !isMe) {
                val muted = relations.muted(a)
                // Unmuting only lifts your own mute, so don't offer it for one that comes from a list.
                if (!muted || !a.mutedByList) DropdownMenuItem(
                    text = { Text(if (muted) "Unmute account" else "Mute account") },
                    leadingIcon = { Icon(if (muted) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff, null) },
                    onClick = {
                        open = false
                        if (owner == null) toast(context, "Sign in to mute accounts") else changeMute(context, a, !muted, owner)
                    },
                )
                val blocked = relations.blocking(a)
                DropdownMenuItem(
                    text = { Text(if (blocked) "Unblock account" else "Block account") },
                    leadingIcon = { Icon(Icons.Rounded.Block, null) },
                    onClick = {
                        open = false
                        when {
                            owner == null -> toast(context, "Sign in to block accounts")
                            blocked -> changeUnblock(context, a, owner)
                            else -> blocking = true
                        }
                    },
                )
                DropdownMenuItem(
                    text = { Text("Report account") },
                    leadingIcon = { Icon(Icons.Rounded.Flag, null) },
                    onClick = {
                        open = false
                        if (owner == null) toast(context, "Sign in to report accounts") else reporting = true
                    },
                )
            }
        }
    }
}

/** Why a profile shows no posts, when that's because of a block or a mute. */
internal enum class ProfileStop { BLOCKED, BLOCKS_YOU, MUTED }

internal fun profileStop(a: Author, relations: Relations): ProfileStop? = when {
    TwitterParse.isTwitter(a.did) -> null
    relations.blocking(a) -> ProfileStop.BLOCKED
    a.blockedBy -> ProfileStop.BLOCKS_YOU
    relations.muted(a) -> ProfileStop.MUTED
    else -> null
}

/** Stands in for a profile's posts, with the way back when it's your own doing. */
@Composable
internal fun ProfileStopNotice(a: Author, stop: ProfileStop) {
    val context = LocalContext.current
    val owner = Graph.store.session.collectAsState().value?.let { it.did + "|" + it.pds }
    val relations = Graph.store.moderation.collectAsState().value.relations
    var busy by remember(a.did, owner) { mutableStateOf(false) }
    // A block from a list has no record of yours to delete.
    val byList = when (stop) {
        ProfileStop.BLOCKED -> a.blockingByList && relations.blockUri(a)?.contains("/app.bsky.graph.block/") != true
        ProfileStop.MUTED -> a.mutedByList
        ProfileStop.BLOCKS_YOU -> false
    }
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                if (stop == ProfileStop.MUTED) Icons.AutoMirrored.Rounded.VolumeOff else Icons.Rounded.Block,
                null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                when (stop) {
                    ProfileStop.BLOCKED -> "You've blocked this account"
                    ProfileStop.BLOCKS_YOU -> "This account has blocked you"
                    ProfileStop.MUTED -> "You've muted this account"
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                when {
                    byList -> "This comes from a moderation list you subscribe to. Change it in the Bluesky app."
                    stop == ProfileStop.BLOCKED -> "You can't see each other's posts or reply to each other."
                    stop == ProfileStop.BLOCKS_YOU -> "You can't see their posts or reply to them."
                    else -> "Their posts are hidden from you. They aren't told."
                },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (owner != null && !byList) when (stop) {
                ProfileStop.BLOCKED -> FilledTonalButton(enabled = !busy, onClick = {
                    busy = true
                    changeUnblock(context, a, owner) { busy = false }
                }) { Text(if (busy) "Unblocking…" else "Unblock") }
                ProfileStop.MUTED -> FilledTonalButton(onClick = { changeMute(context, a, false, owner) }) { Text("Unmute") }
                ProfileStop.BLOCKS_YOU -> Unit
            }
        }
    }
}

/** "Followed by Ana, Ben and 3 others you follow", with their pictures; opens the full list. */
@Composable
internal fun KnownFollowersLine(known: KnownFollowers, onOpen: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "See everyone", role = Role.Button, onClick = onOpen)
            .heightIn(min = 48.dp).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
            known.some.take(3).forEach { Avatar(it.avatar, 26.dp, Modifier.border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)) }
        }
        Text(
            known.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = if (known.some.isEmpty()) 0.dp else 8.dp),
        )
    }
}

/** A list of accounts in settings, loaded a page at a time because it can be long. */
internal class AccountPages(private val load: suspend (String?) -> Page<Author>) {
    /** Null until the first page arrives. */
    var people by mutableStateOf<List<Author>?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    var loading by mutableStateOf(false); private set
    var hasMore by mutableStateOf(true); private set
    private var cursor: String? = null

    suspend fun more() {
        if (loading || !hasMore) return
        loading = true
        error = null
        try {
            val requested = cursor
            val page = load(requested)
            people = (people.orEmpty() + page.items).distinctBy { it.did }
            cursor = page.cursor?.takeUnless { it == requested }
            hasMore = cursor != null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = friendly(e)
        } finally {
            loading = false
        }
    }
}
