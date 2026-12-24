package io.github.shoalapps.blobfish.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.Moderation
import io.github.shoalapps.blobfish.data.Post
import io.github.shoalapps.blobfish.data.ThreadGap
import io.github.shoalapps.blobfish.data.ThreadSort
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text

/** A quiet line where a post would be, so an answer to something you can't see still makes sense. */
@Composable
internal fun ThreadNote(text: String, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("thread-placeholder")) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.VisibilityOff, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp))
        }
    }
}

internal fun gapText(gap: ThreadGap) = when (gap) {
    ThreadGap.BLOCKED -> "Post by a blocked account"
    ThreadGap.DELETED -> "Post deleted"
}

/** One line for each kind of missing reply, however many there are. */
internal fun replyGapTexts(gaps: List<ThreadGap>): List<String> = gaps.groupingBy { it }.eachCount().toSortedMap().map { (gap, n) ->
    when (gap) {
        ThreadGap.BLOCKED -> if (n == 1) "Reply by a blocked account" else "$n replies by blocked accounts"
        ThreadGap.DELETED -> if (n == 1) "Reply deleted" else "$n replies deleted"
    }
}

/**
 * A post in a conversation, or a note in its place when it's blocked, deleted or (if [joins] other
 * posts to it) hidden by your settings. Other hidden replies just aren't shown, as in feeds.
 */
@Composable
internal fun ThreadPost(post: Post, nav: Nav, lineAbove: Boolean, lineBelow: Boolean, joins: Boolean = lineBelow) {
    val note = hiddenNote(post, joins)
    if (note != null) ThreadNote(note) else PostCard(post, nav, lineAbove = lineAbove, lineBelow = lineBelow)
}

/** Why [post] can't be shown, or null when it can be (or when it's fine to leave it out silently). */
@Composable
internal fun hiddenNote(post: Post, joins: Boolean): String? {
    val deleted by Graph.store.deletedPosts.collectAsState()
    val prefs by Graph.store.moderation.collectAsState()
    val session by Graph.store.session.collectAsState()
    return when {
        post.uri in deleted -> gapText(ThreadGap.DELETED)
        prefs.relations.blocking(post.author) || post.author.blockedBy -> gapText(ThreadGap.BLOCKED)
        joins && Moderation.decide(post, prefs, session != null) is Moderation.Decision.Hide -> "Post hidden by your moderation settings"
        else -> null
    }
}

/** Opens a reply whose own replies weren't loaded or don't fit. */
@Composable
internal fun ContinueThread(modifier: Modifier = Modifier, onOpen: () -> Unit) {
    Row(modifier.fillMaxWidth().padding(start = 60.dp)) {
        TextButton(onClick = onOpen) { Text("Continue this thread") }
    }
}

@Composable
internal fun ThreadSortMenu(sort: ThreadSort) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, "Sort replies") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ThreadSort.entries.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(choice.label) },
                    trailingIcon = if (choice == sort) { { Icon(Icons.Rounded.Check, "Selected") } } else null,
                    onClick = { open = false; Graph.store.updateSettings { it.copy(threadSort = choice.key) } },
                )
            }
        }
    }
}
