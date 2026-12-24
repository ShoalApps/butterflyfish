package io.github.shoalapps.blobfish.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.shoalapps.blobfish.AppLanguage
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.Post
import io.github.shoalapps.blobfish.data.PostFlags
import io.github.shoalapps.blobfish.data.Ref
import io.github.shoalapps.blobfish.data.Translation
import io.github.shoalapps.blobfish.data.TwitterParse
import io.github.shoalapps.blobfish.data.setSaved
import io.github.shoalapps.blobfish.data.setThreadMuted
import io.github.shoalapps.blobfish.data.threadRoot
import io.github.shoalapps.blobfish.data.webUrl
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The web address of a post on the network it came from. */
internal fun postLink(post: Post): String =
    if (TwitterParse.isTwitter(post.uri)) "https://x.com/${post.author.handle}/status/${post.uri.removePrefix(TwitterParse.PREFIX)}" else webUrl(post)

/**
 * Saves a Bluesky post or removes it, from any screen. Sent from the app's own scope, so leaving
 * the screen doesn't cancel it.
 */
internal fun toggleSaved(context: Context, ref: Ref, server: Boolean) {
    val app = context.applicationContext
    val owner = Graph.offline.owner() ?: return toast(context, "Sign in to save posts")
    Graph.scope.launch(Dispatchers.Main) {
        PostFlags.saved.toggle(ref.uri, server,
            onSent = { toast(app, if (it) "Saved. Find it at the top of your profile" else "Removed from your saved posts") },
        ) { Graph.atp.setSaved(ref, it, owner) }?.let { toast(app, friendly(it)) }
    }
}

private fun toggleThreadMute(context: Context, post: Post) {
    val app = context.applicationContext
    val owner = Graph.offline.owner() ?: return toast(context, "Sign in to mute threads")
    Graph.scope.launch(Dispatchers.Main) {
        PostFlags.mutedThreads.toggle(post.threadRoot, post.threadMuted,
            onSent = { toast(app, if (it) "Thread muted. You won't get notifications from it" else "Thread unmuted") },
        ) { Graph.atp.setThreadMuted(post.threadRoot, it, owner) }?.let { toast(app, friendly(it)) }
    }
}

/** What the repost button offers on Bluesky: repost (or undo it), or quote. */
@Composable
internal fun RepostMenu(post: Post, open: Boolean, reposted: Boolean, sending: Boolean, onDismiss: () -> Unit, onRepost: () -> Unit, onQuote: () -> Unit) {
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(if (reposted) "Undo repost" else "Repost") },
            leadingIcon = { Icon(Icons.Rounded.Repeat, null) },
            enabled = !sending,
            onClick = { onDismiss(); onRepost() },
        )
        DropdownMenuItem(
            text = {
                Column {
                    Text("Quote post")
                    if (post.embeddingDisabled) Text("The author has turned off quotes", style = MaterialTheme.typography.bodySmall)
                }
            },
            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
            enabled = !post.embeddingDisabled,
            onClick = { onDismiss(); onQuote() },
        )
    }
}

/** The post menu's entries for keeping, copying and translating a post, and muting its thread. */
@Composable
internal fun PostMenuActions(post: Post, close: () -> Unit) {
    val context = LocalContext.current
    val signedIn = Graph.store.session.collectAsState().value != null
    val language = LocalConfiguration.current.locales[0].toLanguageTag()
    fun copy(text: String, done: String) {
        close()
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("post", text))
        toast(context, done)
    }
    if (!TwitterParse.isTwitter(post.uri)) {
        val saved = PostFlags.saved.shown(post.uri, post.bookmarked)
        DropdownMenuItem(
            text = { Text(if (saved.on) "Remove from saved posts" else "Save post") },
            leadingIcon = { Icon(if (saved.on) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, null) },
            enabled = !saved.sending,
            onClick = { close(); toggleSaved(context, Ref(post.uri, post.cid), post.bookmarked) },
        )
    }
    if (post.text.isNotBlank()) DropdownMenuItem(
        text = { Text("Copy post text") },
        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
        onClick = { copy(post.text, "Post text copied") },
    )
    DropdownMenuItem(
        text = { Text("Copy link") },
        leadingIcon = { Icon(Icons.Rounded.Link, null) },
        onClick = { copy(postLink(post), "Link copied") },
    )
    if (post.text.isNotBlank()) DropdownMenuItem(
        text = { Text("Translate") },
        leadingIcon = { Icon(Icons.Rounded.Translate, null) },
        onClick = { close(); openLink(context, Translation.url(post.text, language)) },
    )
    if (signedIn && !TwitterParse.isTwitter(post.uri)) {
        val muted = PostFlags.mutedThreads.shown(post.threadRoot, post.threadMuted)
        DropdownMenuItem(
            text = { Text(if (muted.on) "Unmute thread" else "Mute thread") },
            leadingIcon = { Icon(if (muted.on) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff, null) },
            enabled = !muted.sending,
            onClick = { close(); toggleThreadMute(context, post) },
        )
    }
}

/** Marks a picture that has a description; tapping it shows the description in full. */
@Composable
internal fun AltBadge(alt: String, modifier: Modifier = Modifier) {
    if (alt.isBlank()) return
    var reading by remember(alt) { mutableStateOf(false) }
    // The badge is small so it doesn't cover the picture, but the area to tap isn't.
    Box(
        modifier.size(48.dp).clickable(onClickLabel = AppLanguage.text("Read the picture description"), role = Role.Button) { reading = true }.testTag("alt-badge"),
        contentAlignment = Alignment.BottomStart,
    ) {
        Text(
            "ALT", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = .7f)).padding(horizontal = 5.dp, vertical = 2.dp),
        )
    }
    if (reading) AlertDialog(
        onDismissRequest = { reading = false },
        title = { Text("Picture description") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SelectionContainer { Text(alt, localise = false) }
            }
        },
        confirmButton = { TextButton(onClick = { reading = false }) { Text("Close") } },
    )
}
