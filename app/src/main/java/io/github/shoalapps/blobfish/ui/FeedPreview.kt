@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.shoalapps.blobfish.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.BlueskyLinks
import io.github.shoalapps.blobfish.data.FeedInfo
import io.github.shoalapps.blobfish.data.SavedFeedsSync
import io.github.shoalapps.blobfish.data.compact
import io.github.shoalapps.blobfish.data.feedInfo
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** A feed's or list's details. */
class FeedInfoVm(private val uri: String) : ViewModel() {
    var info by mutableStateOf<FeedInfo?>(null); private set
    var error by mutableStateOf<String?>(null); private set

    init { load() }

    fun load() {
        error = null
        viewModelScope.launch {
            try { info = Graph.atp.feedInfo(uri) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = friendly(e) }
        }
    }
}

/** Reads a feed or list before you add it, with who made it and what it's for at the top. */
@Composable
fun FeedPreviewScreen(uri: String, nav: Nav, onBack: () -> Unit, onSignIn: () -> Unit) {
    val session by Graph.store.session.collectAsState()
    val settings by Graph.store.settings.collectAsState()
    // Read here, not in the view models below, which must keep the one they were made for.
    val generation = Graph.store.feedGeneration.collectAsState().value
    val owner = session?.let { it.did + "|" + it.pds }
    val appView = settings.appView
    val details = viewModel(key = "feed-info-$generation-$owner-$appView-$uri") { FeedInfoVm(uri) }
    LaunchedEffect(owner) {
        // Only to show whether you have it already.
        try { SavedFeedsSync.load() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }
    val info = details.info
    val problem = details.error
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(info?.name ?: if (BlueskyLinks.isList(uri)) "List" else "Feed", localise = info == null, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        Box(Modifier.padding(top = pad.calculateTopPadding())) {
            when {
                info == null && problem != null -> Message(problem, "Try again") { details.load() }
                info == null -> CenterLoading()
                info.moderation -> Column {
                    FeedHeader(info, nav, onSignIn)
                    Message("This is a moderation list, used to mute or block people, so it has no posts to read.")
                }
                owner == null && info.personal -> Column {
                    FeedHeader(info, nav, onSignIn)
                    Message("This feed is made for each person, so it needs you to sign in.", "Sign in", onSignIn)
                }
                else -> {
                    // The address from the details, as the link's may have named its account by handle.
                    val vm = viewModel(key = "feed-preview-$generation-$owner-$appView-${info.uri}") {
                        ReadingFeedVm(cache = null, active = {
                            Graph.store.feedGeneration.value == generation && Graph.store.settings.value.appView == appView && Graph.offline.owner() == owner
                        }) { cursor -> if (info.type == "list") Graph.atp.listFeed(info.uri, cursor) else Graph.atp.feed(info.uri, cursor) }
                    }
                    ReadingFeedList(
                        vm, bluesky = true, headerCount = 1,
                        empty = if (vm.refreshing || vm.restoring) "Loading posts…" else "Nothing here yet",
                        header = { item(key = "feed-header") { FeedHeader(info, nav, onSignIn) } },
                    ) { FeedRow(it, nav) }
                }
            }
        }
    }
}

@Composable
private fun FeedHeader(info: FeedInfo, nav: Nav, onSignIn: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FeedPicture(info.avatar, 56.dp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(info.name, localise = false, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                info.creator?.let { by ->
                    Box(Modifier.heightIn(min = 48.dp).clickable(onClickLabel = "Open profile") { nav.profile(by.did) }, contentAlignment = Alignment.CenterStart) {
                        FeedCaption(if (info.type == "list") "List by @${by.handle}" else "Feed by @${by.handle}")
                    }
                }
            }
        }
        info.description?.let { Text(it, localise = false, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp)) }
        val count = when {
            info.type == "list" && info.members == 1 -> "1 person"
            info.type == "list" && info.members > 0 -> "${compact(info.members)} people"
            info.likes > 0 -> likes(info.likes)
            else -> null
        }
        if (count != null) Text(count, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        if (!info.working) Text("This feed's server isn't answering at the moment, so it may not load.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
        if (!info.moderation) FeedButtons(info.type, info.uri, info.name, onSignIn, Modifier.padding(top = 8.dp))
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
}
