@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.shoalapps.blobfish.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.Author
import io.github.shoalapps.blobfish.data.Engagement
import io.github.shoalapps.blobfish.data.Post
import io.github.shoalapps.blobfish.data.PostFlags
import io.github.shoalapps.blobfish.data.SavedPost
import io.github.shoalapps.blobfish.data.likedBy
import io.github.shoalapps.blobfish.data.quotesOf
import io.github.shoalapps.blobfish.data.repostedBy
import io.github.shoalapps.blobfish.data.savedPosts
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text

/** Posts you've saved. The list is private: neither the author nor anyone else can see it. */
@Composable
fun SavedPostsScreen(nav: Nav, onBack: () -> Unit) {
    val session = Graph.store.session.collectAsState().value
    val generation = Graph.store.feedGeneration.collectAsState().value
    val appView = Graph.store.settings.collectAsState().value.appView
    val owner = session?.let { it.did + "|" + it.pds }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text("Saved posts") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        Box(Modifier.padding(top = pad.calculateTopPadding())) {
            if (owner == null) {
                Message("Sign in to see your saved posts.")
            } else {
                val vm = viewModel(key = "saved-$owner-$generation-$appView") {
                    PagedVm<SavedPost> { cursor -> Graph.atp.savedPosts(cursor, owner) }
                }
                PagedList(vm, empty = "No saved posts yet. Choose Save post from a post's menu to keep it here. Only you can see this list.") { SavedRow(it, nav) }
            }
        }
    }
}

@Composable
private fun SavedRow(entry: SavedPost, nav: Nav) {
    val context = LocalContext.current
    val saved = PostFlags.saved.shown(entry.ref.uri, true)
    val deletedHere = entry.ref.uri in Graph.store.deletedPosts.collectAsState().value
    val post = entry.post
    when {
        // The place is kept until the list is refreshed, so a mistaken tap can be undone.
        !saved.on -> SavedNote("Removed from your saved posts", "Undo", enabled = !saved.sending && entry.ref.cid.isNotEmpty()) { toggleSaved(context, entry.ref, true) }
        post != null && !deletedHere -> PostCard(post, nav)
        else -> SavedNote(
            when (if (deletedHere) SavedPost.Missing.DELETED else entry.missing) {
                SavedPost.Missing.DELETED -> "This post was deleted"
                SavedPost.Missing.BLOCKED -> "You can't see this post because of a block"
                else -> "Butterflyfish can't show this post"
            },
            "Remove", enabled = !saved.sending,
        ) { toggleSaved(context, entry.ref, true) }
    }
}

@Composable
private fun SavedNote(text: String, action: String, enabled: Boolean, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        TextButton(enabled = enabled, onClick = onAction) { Text(action) }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
}

/** Who liked ("likes") or reposted ("reposts") a Bluesky post, or the posts quoting it ("quotes"). */
@Composable
fun EngagementScreen(kind: String, uri: String, nav: Nav, onBack: () -> Unit) {
    val session = Graph.store.session.collectAsState().value
    val generation = Graph.store.feedGeneration.collectAsState().value
    val appView = Graph.store.settings.collectAsState().value.appView
    val context = LocalContext.current
    // Follow buttons and hidden posts belong to an account, so each account has its own list.
    val key = "engagement-$kind-${session?.did}-$generation-$appView-$uri"
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(when (kind) { "likes" -> "Liked by"; "reposts" -> "Reposted by"; else -> "Quotes" }) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        val modifier = Modifier.padding(top = pad.calculateTopPadding())
        if (kind == "quotes") {
            val vm = viewModel(key = key) { PagedVm<Post> { cursor -> Graph.atp.quotesOf(uri, cursor) } }
            PagedList(vm, modifier, empty = "No quotes to show") { PostCard(it, nav) }
        } else {
            val vm = viewModel(key = key) {
                PagedVm<Author> { cursor -> if (kind == "likes") Graph.atp.likedBy(uri, cursor) else Graph.atp.repostedBy(uri, cursor) }
            }
            PagedList(vm, modifier, empty = if (kind == "likes") "No likes to show" else "No reposts to show") { a ->
                PersonCard(
                    a, Engagement.follow(a.did, a.followUri).on, session != null && a.did != session.did,
                    onFollow = { toggleFollow(context, a, a.followUri) },
                ) { nav.profile(a.did) }
            }
        }
    }
}
