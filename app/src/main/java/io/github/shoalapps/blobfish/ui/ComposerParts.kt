@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.blobfish.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.Author
import io.github.shoalapps.blobfish.data.DraftQuote
import io.github.shoalapps.blobfish.data.MentionQuery
import io.github.shoalapps.blobfish.data.PostGate
import io.github.shoalapps.blobfish.data.PostLanguages
import io.github.shoalapps.blobfish.data.mentionSuggestions
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A post you've just sent, once Bluesky has it, for the screens showing its conversation. */
internal data class SentPost(val uri: String, val replyTo: String?)
internal object SentPosts {
    val latest = kotlinx.coroutines.flow.MutableSharedFlow<SentPost>(extraBufferCapacity = 8)
}

/**
 * Says a post was sent once Bluesky really has it, or that it's waiting when it isn't there yet.
 * In the app's own scope, as the composer has closed by then.
 */
internal fun announceSent(uri: String, replyTo: String?) {
    Graph.scope.launch {
        val sent = Graph.offline.sent(uri)
        withContext(Dispatchers.Main) {
            toast(Graph.app, when {
                !sent -> "Saved to send. Check saved actions for sync status."
                replyTo != null -> "Reply sent"
                else -> "Post sent"
            })
        }
        if (sent) SentPosts.latest.emit(SentPost(uri, replyTo))
    }
}

/** The post being quoted, from the draft's own copy so it shows offline too. Doesn't open: that would leave the composer. */
@Composable
internal fun ComposerQuote(quote: DraftQuote, enabled: Boolean, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Surface(shape = shape, color = Color.Transparent,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape).testTag("composer-quote")) {
        Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 12.dp)) {
            Column(Modifier.weight(1f).padding(top = 8.dp)) {
                Row {
                    Text(quote.name, localise = false, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text(" @${quote.authorHandle}", localise = false, style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (quote.text.isNotBlank()) Text(quote.text, localise = false, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                if (quote.media) Text("Includes media", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            }
            IconButton(enabled = enabled, onClick = onRemove) { Icon(Icons.Rounded.Close, "Remove quote") }
        }
    }
}

/** People to mention, for the @handle being typed. Shows nothing when there's nobody or no connection. */
@Composable
internal fun MentionSuggestions(found: MentionQuery.Found?, onPick: (MentionQuery.Found, Author) -> Unit) {
    var people by remember { mutableStateOf<List<Author>>(emptyList()) }
    val query = found?.query
    LaunchedEffect(query) {
        if (query == null || !Graph.offline.available()) { people = emptyList(); return@LaunchedEffect }
        // Wait for a pause in typing; a new letter cancels this and starts again.
        kotlinx.coroutines.delay(250)
        people = try { Graph.atp.mentionSuggestions(query)
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) { emptyList() }
    }
    // A handle already typed in full needs no help.
    if (found == null || people.isEmpty() || people.any { it.handle.equals(found.query, ignoreCase = true) }) return
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("mention-suggestions")) {
        Column {
            people.forEach { person ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { onPick(found, person) }
                    .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(person.avatar, 32.dp)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(person.name, localise = false, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("@${person.handle}", localise = false, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** The limits on a post in words, one line each; none when anyone can reply and quote. */
internal fun gateSummary(gate: PostGate): List<String> = buildList {
    if (gate.nobody) add("Nobody can reply")
    else if (!gate.everyone) {
        add("Only these people can reply:")
        if (gate.following) add("People you follow")
        if (gate.followers) add("Your followers")
        if (gate.mentioned) add("People you mention")
    }
    if (!gate.quotes) add("Quotes are off")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GateDialog(gate: PostGate, onChange: (PostGate) -> Unit, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Who can reply") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip("Everyone", gate.everyone) { onChange(gate.allowEveryone()) }
                    ChoiceChip("Nobody", gate.nobody) { onChange(gate.allowNobody()) }
                }
                Text("Or choose one or more:", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip("People you follow", gate.following) { onChange(gate.toggleFollowing()) }
                    ChoiceChip("Your followers", gate.followers) { onChange(gate.toggleFollowers()) }
                    ChoiceChip("People you mention", gate.mentioned) { onChange(gate.toggleMentioned()) }
                }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp)
                    .toggleable(gate.quotes, role = Role.Switch) { onChange(gate.copy(quotes = it)) },
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Allow quotes", modifier = Modifier.weight(1f))
                    Switch(gate.quotes, null)
                }
                Text("This applies to this post only.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Done") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LanguageDialog(selected: List<String>, app: String, recent: List<String>, onChange: (List<String>) -> Unit, onDone: () -> Unit) {
    // Fixed while open, so choosing one doesn't move the others about.
    val choices = remember { PostLanguages.choices(selected, app, recent) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Post language") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Choose up to three. This helps people find posts they can read.", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    choices.forEach { tag ->
                        ChoiceChip(languageName(tag), tag in selected, localise = false,
                            enabled = tag in selected || selected.size < PostLanguages.MAX) { onChange(PostLanguages.toggle(selected, tag)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Done") } },
    )
}

/** A language's name in that language, as the app's own language list shows them. */
internal fun languageName(tag: String): String =
    java.util.Locale.forLanguageTag(tag).let { l -> l.getDisplayLanguage(l).replaceFirstChar { it.titlecase(l) } }

/** Ticked as well as coloured when chosen. */
@Composable
private fun ChoiceChip(label: String, selected: Boolean, localise: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) =
    FilterChip(selected = selected, onClick = onClick, enabled = enabled, label = { Text(label, localise = localise) },
        leadingIcon = if (selected) { { Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) } } else null)
