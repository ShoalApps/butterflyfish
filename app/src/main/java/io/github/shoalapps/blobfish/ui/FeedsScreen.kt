@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.shoalapps.blobfish.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.FeedInfo
import io.github.shoalapps.blobfish.data.SavedFeeds
import io.github.shoalapps.blobfish.data.SavedFeedsSync
import io.github.shoalapps.blobfish.data.compact
import io.github.shoalapps.blobfish.data.discoverFeeds
import io.github.shoalapps.blobfish.data.feedInfos
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The feeds saved in your account, and more to find. Pinned ones are the tabs on Home. RSS and Lemmy are added here too. */
@Composable
fun FeedsScreen(nav: Nav, onBack: () -> Unit, onSignIn: () -> Unit, open: String? = null) {
    val signedIn = Graph.store.session.collectAsState().value != null
    // Signed out there's nothing of yours to show, so it opens on what there is to browse.
    var tab by rememberSaveable { mutableStateOf(when { open == "rss" -> 2; open == "lemmy" -> 3; signedIn -> 0; else -> 1 }) }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Feeds") },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                )
                androidx.compose.material3.PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 12.dp) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("My feeds") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Discover feeds") })
                    Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("RSS") })
                    Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Lemmy") })
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(top = pad.calculateTopPadding())) {
            when {
                tab == 1 -> DiscoverFeeds(nav, onSignIn)
                tab == 2 -> RssManage(nav)
                tab == 3 -> LemmyManage(nav)
                signedIn -> MyFeeds(nav, onDiscover = { tab = 1 })
                else -> Message("Sign in to save feeds and choose the tabs on Home.", "Sign in", onSignIn)
            }
        }
    }
}

@Composable
private fun MyFeeds(nav: Nav, onDiscover: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session by Graph.store.session.collectAsState()
    val owner = session?.let { it.did + "|" + it.pds }
    val state by SavedFeedsSync.state.collectAsState()
    val items = state.items?.takeIf { state.owner == owner }
    var error by remember(owner) { mutableStateOf<String?>(null) }
    var refreshing by remember(owner) { mutableStateOf(false) }
    var removing by remember(owner) { mutableStateOf<Pair<SavedFeeds.Item, String>?>(null) }
    var loads by remember(owner) { mutableStateOf(0) }
    suspend fun load() {
        error = null
        try { SavedFeedsSync.load(); loads++ }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = friendly(e) }
    }
    LaunchedEffect(owner) { load() }
    // Names and pictures, with which feeds were asked about: one added since is still loading, not
    // missing. Moving feeds around doesn't fetch them again.
    val wanted = items?.map { it.key }?.toSet()
    val details by produceState(FeedDetails(emptySet(), emptyMap()), owner, wanted, loads) {
        if (items != null && wanted != null) value = FeedDetails(wanted, Graph.atp.feedInfos(items))
    }
    fun change(edit: SavedFeeds.Edit) = changeFeeds(context, edit)

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { scope.launch { refreshing = true; try { load() } finally { refreshing = false } } },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 680.dp), contentPadding = PaddingValues(bottom = 96.dp)) {
            item(key = "offline") { OfflineStatus() }
            val problem = error
            if (problem != null) item(key = "error") { Message(problem, "Try again") { scope.launch { load() } } }
            if (items == null) {
                if (problem == null) item(key = "loading") { CenterLoading() }
                return@LazyColumn
            }
            val (pinned, others) = items.partition { it.pinned }
            item(key = "pinned") {
                FeedSection("Pinned", if (pinned.isEmpty()) "Nothing is pinned, so Home shows Following and Discover." else "The tabs on Home, in this order.", state.saving)
            }
            itemsIndexed(pinned, key = { _, item -> item.key }) { i, item ->
                val name = details.name(item)
                SavedFeedRow(item, name, details.info(item), nav, Modifier.animateItem()) {
                    IconButton(enabled = i > 0, onClick = { change(SavedFeeds.Edit.Move(item.type, item.uri, up = true)) }) { Icon(Icons.Rounded.KeyboardArrowUp, "Move $name up") }
                    IconButton(enabled = i < pinned.lastIndex, onClick = { change(SavedFeeds.Edit.Move(item.type, item.uri, up = false)) }) { Icon(Icons.Rounded.KeyboardArrowDown, "Move $name down") }
                    FeedMenu(
                        name, pinned = true,
                        onPin = { change(SavedFeeds.Edit.Unpin(item.type, item.uri)) },
                        onRemove = if (item.type == SavedFeeds.TIMELINE) null else ({ removing = item to name }),
                    )
                }
            }
            if (others.isNotEmpty()) item(key = "others") { FeedSection("Saved", "Kept here without a tab on Home.", false) }
            items(others, key = { it.key }) { item ->
                val name = details.name(item)
                SavedFeedRow(item, name, details.info(item), nav, Modifier.animateItem()) {
                    IconButton(onClick = { change(SavedFeeds.Edit.Add(item.type, item.uri, pin = true)) }) { Icon(Icons.Rounded.PushPin, "Pin $name to Home") }
                    FeedMenu(
                        name, pinned = false,
                        onPin = { change(SavedFeeds.Edit.Add(item.type, item.uri, pin = true)) },
                        onRemove = if (item.type == SavedFeeds.TIMELINE) null else ({ removing = item to name }),
                    )
                }
            }
            item(key = "discover") {
                TextButton(onClick = onDiscover, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) { Text("Find more feeds") }
            }
        }
    }
    removing?.let { (item, name) ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove this feed?") },
            text = { Text("$name will be removed from your saved feeds in every Bluesky app.") },
            confirmButton = { TextButton(onClick = { removing = null; change(SavedFeeds.Edit.Remove(item.type, item.uri)) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

private class FeedDetails(private val asked: Set<String>, private val found: Map<String, FeedInfo>) {
    fun info(item: SavedFeeds.Item) = found[item.key]
    fun name(item: SavedFeeds.Item) = when {
        item.type == SavedFeeds.TIMELINE -> "Following"
        item.key !in asked -> "Loading…"
        else -> found[item.key]?.name ?: if (item.type == "list") "Unavailable list" else "Unavailable feed"
    }
}

@Composable
private fun FeedSection(title: String, body: String, saving: Boolean) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
            if (saving) Text("Saving…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SavedFeedRow(item: SavedFeeds.Item, name: String, info: FeedInfo?, nav: Nav, modifier: Modifier, actions: @Composable () -> Unit) {
    val timeline = item.type == SavedFeeds.TIMELINE
    Row(
        modifier.fillMaxWidth().clickable(enabled = !timeline, onClickLabel = "Open feed") { nav.feed(item.uri) }
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeedPicture(info?.avatar, 40.dp, timeline)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(name, localise = info == null, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (timeline) FeedCaption("Posts from people you follow")
            else info?.creator?.let { FeedCaption("By @${it.handle}") }
        }
        actions()
    }
}

@Composable
private fun FeedMenu(name: String, pinned: Boolean, onPin: () -> Unit, onRemove: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "More options for $name") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(if (pinned) "Unpin from Home" else "Pin to Home") }, onClick = { open = false; onPin() })
            if (onRemove != null) DropdownMenuItem(text = { Text("Remove") }, onClick = { open = false; onRemove() })
        }
    }
}

@Composable
private fun DiscoverFeeds(nav: Nav, onSignIn: () -> Unit) {
    val settings by Graph.store.settings.collectAsState()
    val session by Graph.store.session.collectAsState()
    val prefs by Graph.store.moderation.collectAsState()
    val owner = session?.let { it.did + "|" + it.pds }
    val focus = LocalFocusManager.current
    var typed by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    // Search as you type, once you pause.
    LaunchedEffect(typed) {
        if (typed.trim() == query) return@LaunchedEffect
        if (typed.isNotBlank()) kotlinx.coroutines.delay(400)
        query = typed.trim()
    }
    LaunchedEffect(owner) {
        // Only to mark the ones you have already, so a failure isn't worth a message here.
        try { SavedFeedsSync.load() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }
    val asked = query
    val vm = viewModel(key = "discover-feeds-$owner-${settings.appView}-$asked") {
        PagedVm<FeedInfo> { cursor ->
            // Signed out, feeds made for each person have nothing to show, so they come last.
            Graph.atp.discoverFeeds(asked, cursor).let { p -> if (owner == null) p.copy(items = p.items.sortedBy { it.personal }) else p }
        }
    }
    Column {
        OutlinedTextField(
            typed, { typed = it },
            placeholder = { Text("Search feeds") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (typed.isNotEmpty()) IconButton(onClick = { typed = "" }) { Icon(Icons.Rounded.Close, "Clear search") } },
            singleLine = true,
            shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { query = typed.trim(); focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        androidx.compose.runtime.key(vm) {
            PagedList(vm, empty = if (query.isEmpty()) "No feeds to show right now" else "No feeds found. Try another search.") { feed ->
                if (!feed.hidden(prefs)) DiscoverRow(feed, nav, onSignIn)
            }
        }
    }
}

@Composable
private fun DiscoverRow(feed: FeedInfo, nav: Nav, onSignIn: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open feed") { nav.feed(feed.uri) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FeedPicture(feed.avatar, 44.dp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(feed.name, localise = false, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                feed.creator?.let { FeedCaption("By @${it.handle}") }
            }
        }
        feed.description?.let {
            Text(it, localise = false, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        }
        if (feed.likes > 0) Text(likes(feed.likes), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        FeedButtons(feed.type, feed.uri, feed.name, onSignIn, Modifier.padding(top = 4.dp))
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
}

internal fun likes(count: Int) = if (count == 1) "Liked by 1 person" else "Liked by ${compact(count)} people"

@Composable
internal fun FeedCaption(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** A feed's picture: a rounded square, so it isn't taken for a person. */
@Composable
internal fun FeedPicture(url: String?, size: Dp, timeline: Boolean = false) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(size)) {
        if (url != null) AsyncImage(url, null, Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
        else Box(contentAlignment = Alignment.Center) { Icon(if (timeline) Icons.Rounded.Home else Icons.Rounded.DynamicFeed, null, Modifier.size(size / 2)) }
    }
}

/** Pin, save or remove a feed. Signed out, they ask you to sign in. */
@Composable
internal fun FeedButtons(type: String, uri: String, name: String, onSignIn: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val session by Graph.store.session.collectAsState()
    val owner = session?.let { it.did + "|" + it.pds }
    val state by SavedFeedsSync.state.collectAsState()
    val saved = if (owner != null && state.owner == owner) state.items?.firstOrNull { it.type == type && it.uri == uri } else null
    var asking by remember { mutableStateOf(false) }
    fun change(edit: SavedFeeds.Edit) { if (owner == null) asking = true else changeFeeds(context, edit) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (saved?.pinned == true) {
            OutlinedButton(onClick = { change(SavedFeeds.Edit.Unpin(type, uri)) }, modifier = Modifier.semantics { contentDescription = "Unpin $name from Home" }) { Text("Unpin") }
        } else {
            Button(onClick = { change(SavedFeeds.Edit.Add(type, uri, pin = true)) }, modifier = Modifier.semantics { contentDescription = "Pin $name to Home" }) { Text("Pin to Home") }
        }
        if (saved != null) TextButton(onClick = { change(SavedFeeds.Edit.Remove(type, uri)) }, modifier = Modifier.semantics { contentDescription = "Remove $name from your feeds" }) { Text("Remove") }
        else OutlinedButton(onClick = { change(SavedFeeds.Edit.Add(type, uri, pin = false)) }, modifier = Modifier.semantics { contentDescription = "Save $name without pinning it" }) { Text("Save") }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Sign in to save feeds") },
        text = { Text("Saved feeds are kept in your Bluesky account, so they follow you to every Bluesky app.") },
        confirmButton = { TextButton(onClick = { asking = false; onSignIn() }) { Text("Sign in") } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Not now") } },
    )
}

/**
 * Saves a change to your feeds. It carries on if you leave the screen, and says so if it fails,
 * since by then the list already shows it as done.
 */
internal fun changeFeeds(context: Context, edit: SavedFeeds.Edit) {
    val app = context.applicationContext
    val owner = Graph.offline.owner()
    if (owner == null) { toast(context, "Sign in to save feeds"); return }
    Graph.scope.launch {
        try {
            SavedFeedsSync.change(edit, owner)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            withContext(Dispatchers.Main) { toast(app, friendly(e)) }
            // A lost answer may still have been saved, so look again.
            try { SavedFeedsSync.load() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
    }
}
