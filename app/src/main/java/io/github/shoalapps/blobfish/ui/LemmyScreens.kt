@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.shoalapps.blobfish.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.Lemmy
import io.github.shoalapps.blobfish.data.LemmyAccount
import io.github.shoalapps.blobfish.data.LemmyBranch
import io.github.shoalapps.blobfish.data.LemmyComment
import io.github.shoalapps.blobfish.data.LemmyCommunity
import io.github.shoalapps.blobfish.data.LemmyException
import io.github.shoalapps.blobfish.data.LemmyNotice
import io.github.shoalapps.blobfish.data.LemmyPost
import io.github.shoalapps.blobfish.data.LemmyVotes
import io.github.shoalapps.blobfish.data.MarkdownReading
import io.github.shoalapps.blobfish.data.MixedFeed
import io.github.shoalapps.blobfish.data.Page
import io.github.shoalapps.blobfish.data.WebAddress
import io.github.shoalapps.blobfish.data.compact
import io.github.shoalapps.blobfish.data.shortAgo
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private fun account(): LemmyAccount = Graph.store.lemmy.value ?: LemmyAccount(Lemmy.DEFAULT_SERVER)

/** Does something with your Lemmy account that outlasts the screen, or asks you to sign in first. */
private fun withLemmy(context: Context, action: suspend (LemmyAccount) -> Throwable?) {
    val me = account()
    if (!me.signedIn) { toast(context, io.github.shoalapps.blobfish.AppLanguage.translate("Sign in to Lemmy first, on the Feeds screen")); return }
    val app = context.applicationContext
    Graph.scope.launch(Dispatchers.Main) { action(me)?.let { toast(app, friendly(it)) } }
}

/** Opens a link from a post: communities inside the app, everything else outside. */
private fun lemmyLink(context: Context, nav: Nav): (String) -> Unit = { url ->
    val community = Regex("^https://([^/]+)/c/([A-Za-z0-9_]+)(?:@([A-Za-z0-9.-]+))?/?$").find(url)
    if (community != null) nav.lemmyCommunity(community.groupValues[2] + "@" + community.groupValues[3].ifEmpty { community.groupValues[1] })
    else openLink(context, url)
}

@Composable
private fun <T> ChoiceMenu(label: String, choices: List<Pair<T, String>>, selected: T, onChoose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Icon(Icons.AutoMirrored.Rounded.Sort, label, Modifier.size(18.dp))
            Text(choices.firstOrNull { it.first == selected }?.second ?: "$selected", modifier = Modifier.padding(start = 6.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { (key, name) -> DropdownMenuItem(text = { Text(name) }, trailingIcon = if (key == selected) { { Icon(Icons.Rounded.Check, "Selected") } } else null, onClick = { open = false; onChoose(key) }) }
        }
    }
}

private val LemmyAccount.label get() = if (signedIn) "$name@$host" else host

/** Uses another of your Lemmy accounts, and clears the last one's notifications, which only made sense there. */
private fun switchLemmy(context: Context, to: LemmyAccount) {
    Graph.store.setLemmy(to)
    io.github.shoalapps.blobfish.Alerts.clearLemmy(context)
}

/** Switches between your Lemmy accounts. Only there once you have more than one. */
@Composable
private fun LemmyAccountMenu(account: LemmyAccount) {
    val context = LocalContext.current
    val others by Graph.store.otherLemmy.collectAsState()
    if (others.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Icon(Icons.Rounded.Person, "Switch Lemmy account", Modifier.size(18.dp))
            Text(account.label, localise = false, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(account.label, localise = false) }, trailingIcon = { Icon(Icons.Rounded.Check, "Selected") }, onClick = { open = false })
            others.forEach { DropdownMenuItem(text = { Text(it.label, localise = false) }, onClick = { open = false; switchLemmy(context, it) }) }
        }
    }
}

/** Lemmy on Home: what you subscribe to, your server, or everywhere. */
@Composable
internal fun LemmyHome(nav: Nav) {
    val settings by Graph.store.settings.collectAsState()
    val me by Graph.store.lemmy.collectAsState()
    val account = me ?: return
    val listing = settings.lemmyListing.takeIf { it !in setOf("Subscribed", "Saved") || account.signedIn } ?: "All"
    val saved = listing == "Saved"
    LemmyPosts(nav, account, if (saved) "All" else listing, if (saved) "New" else settings.lemmySort, community = null, tab = "home", saved = saved) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOfNotNull(("Subscribed" to "Subscribed").takeIf { account.signedIn }, "Local" to "This server", "All" to "Everywhere", ("Saved" to "Saved").takeIf { account.signedIn }).forEach { (key, label) ->
                FilterChip(selected = listing == key, onClick = { Graph.store.updateSettings { it.copy(lemmyListing = key) } }, label = { Text(label, maxLines = 1) })
            }
        }
        Row {
            if (!saved) ChoiceMenu("Sort posts", Lemmy.sorts, settings.lemmySort) { sort -> Graph.store.updateSettings { it.copy(lemmySort = sort) } }
            LemmyAccountMenu(account)
        }
    }
}

@Composable
private fun LemmyPosts(nav: Nav, account: LemmyAccount, listing: String, sort: String, community: String?, tab: String? = null, saved: Boolean = false, header: @Composable () -> Unit) {
    val vm = viewModel(key = "lemmy-${account.server}-${account.name}-$listing-$sort-$community-$saved") {
        PagedVm<LemmyPost> { cursor -> Graph.lemmy.posts(account, listing, sort, community, saved, cursor) }
    }
    androidx.compose.runtime.key(vm) {
        PagedList(vm, header = { item { header() } }, empty = if (saved) "Posts you save on Lemmy show here" else if (listing == "Subscribed" && community == null) "Subscribe to some communities to fill this list" else "Nothing here yet", tab = tab) { LemmyRow(it, nav) }
    }
}

/** A Lemmy post in a list: its community first, as on Lemmy itself. */
@Composable
internal fun LemmyRow(post: LemmyPost, nav: Nav, inCommunity: Boolean = false) {
    val context = LocalContext.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val summary = remember(post.body) { if (post.body.isBlank()) "" else MarkdownReading.plain(post.body.take(1_000)).take(300) }
    Column(Modifier.fillMaxWidth().clickable { nav.lemmyPost(post.id) }.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
        PostByline(post, nav, showCommunity = !inCommunity)
        Row(Modifier.padding(top = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(post.title, localise = false, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 5, overflow = TextOverflow.Ellipsis)
                if (post.url != null && !post.isPicture) Text(WebAddress.host(post.url), localise = false, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp))
                if (summary.isNotBlank()) Text(summary, localise = false, style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
            if (post.picture != null && !post.isPicture && !post.nsfw) AsyncImage(post.picture, null, contentScale = ContentScale.Crop, modifier = Modifier.padding(start = 12.dp).size(80.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Open link") { post.url?.let { openLink(context, it) } ?: nav.lemmyPost(post.id) })
        }
        // Adult pictures wait until you open the post and choose to see them.
        if (post.isPicture && !post.nsfw) AsyncImage(post.picture, null, contentScale = ContentScale.Crop, modifier = Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 120.dp, max = 420.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh))
        LemmyActions(post) { nav.lemmyPost(post.id) }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
}

@Composable
private fun PostByline(post: LemmyPost, nav: Nav, showCommunity: Boolean = true) {
    val home = account().host
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (showCommunity) {
            CommunityPicture(post.community, 24)
            Text(post.community.handle(home), localise = false, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).clip(RoundedCornerShape(8.dp)).clickable { nav.lemmyCommunity(post.community.address) }.padding(horizontal = 8.dp, vertical = 4.dp))
        }
        Text((if (showCommunity) "· " else "") + post.author.handle(home) + " · " + shortAgo(post.at), localise = false, style = MaterialTheme.typography.labelMedium, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (post.pinned) Icon(Icons.Rounded.PushPin, "Pinned", Modifier.padding(start = 6.dp).size(14.dp), tint = quiet)
        if (post.locked) Icon(Icons.Rounded.Lock, "Locked", Modifier.padding(start = 6.dp).size(14.dp), tint = quiet)
        if (post.nsfw) Text("NSFW", localise = false, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun CommunityPicture(community: LemmyCommunity, size: Int) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        if (community.icon != null) AsyncImage(community.icon, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Rounded.Groups, null, Modifier.size((size * .6f).dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

/** Up, the score, down: Lemmy's own three. */
@Composable
private fun VoteButtons(mine: LemmyVotes.Mine, onVote: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        val up = MaterialTheme.colorScheme.primary
        val down = MaterialTheme.colorScheme.error
        IconButton(onClick = { onVote(1) }) { Icon(Icons.Rounded.ArrowUpward, if (mine.vote == 1) "Take back upvote" else "Upvote", Modifier.size(20.dp), tint = if (mine.vote == 1) up else quiet) }
        Text(if (mine.score < 0) "-" + compact(-mine.score) else compact(mine.score), localise = false, style = MaterialTheme.typography.labelMedium, color = when (mine.vote) { 1 -> up; -1 -> down; else -> quiet })
        IconButton(onClick = { onVote(-1) }) { Icon(Icons.Rounded.ArrowDownward, if (mine.vote == -1) "Take back downvote" else "Downvote", Modifier.size(20.dp), tint = if (mine.vote == -1) down else quiet) }
    }
}

@Composable
private fun LemmyActions(post: LemmyPost, onComments: () -> Unit) {
    val context = LocalContext.current
    val mine = LemmyVotes.of(post)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        VoteButtons(mine) { tapped -> withLemmy(context) { me -> LemmyVotes.vote(post, tapped) { Graph.lemmy.vote(me, post.id, it) } } }
        Action(Icons.Outlined.ChatBubbleOutline, post.comments, false, "Comments", onClick = onComments)
        Action(if (mine.saved) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder, 0, mine.saved, if (mine.saved) "Remove from saved" else "Save") { withLemmy(context) { me -> LemmyVotes.save(post) { Graph.lemmy.save(me, post.id, it) } } }
        IconButton(onClick = { shareLink(context, post.address) }) { Icon(Icons.Rounded.Share, "Share", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

// ---------------- A post and its comments ----------------

class LemmyPostVm(private val account: LemmyAccount, private val id: Long, from: Long? = null) : ViewModel() {
    /** Only this comment and what's under it, until you ask for the rest. */
    var from by mutableStateOf(from); private set
    var post by mutableStateOf<LemmyPost?>(null); private set
    var comments by mutableStateOf<List<LemmyComment>>(emptyList()); private set
    var loading by mutableStateOf(true); private set
    var refreshing by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var sort by mutableStateOf("Hot"); private set
    var collapsed by mutableStateOf<Set<Long>>(emptySet()); private set
    /** Comments whose further replies are on their way. */
    var opening by mutableStateOf<Set<Long>>(emptySet()); private set
    private var request: kotlinx.coroutines.Job? = null

    init { load() }

    fun refresh() { refreshing = true; load() }
    fun sortBy(choice: String) { sort = choice; loading = true; comments = emptyList(); load() }
    fun showAll() { from = null; loading = true; comments = emptyList(); load() }
    fun toggle(comment: Long) { collapsed = if (comment in collapsed) collapsed - comment else collapsed + comment }

    private fun load() {
        request?.cancel()
        request = viewModelScope.launch {
            error = null
            try {
                post = Graph.lemmy.post(account, id)
                comments = Graph.lemmy.comments(account, id, sort, from)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { error = friendly(e) }
            loading = false; refreshing = false
        }
    }

    fun more(under: Long) {
        if (under in opening) return
        opening = opening + under
        viewModelScope.launch {
            try { val found = Graph.lemmy.comments(account, id, sort, under); comments = (comments + found).distinctBy { it.id } }
            catch (e: CancellationException) { throw e } catch (e: Exception) { toast(Graph.app, friendly(e)) }
            opening = opening - under
        }
    }

    fun added(comment: LemmyComment) { comments = listOf(comment) + comments; comment.parent?.let { collapsed = collapsed - it } }
}

@Composable
fun LemmyPostScreen(id: Long, nav: Nav, onBack: () -> Unit, from: Long? = null, shown: Long? = null) {
    val context = LocalContext.current
    val me by Graph.store.lemmy.collectAsState()
    val account = me ?: LemmyAccount(Lemmy.DEFAULT_SERVER)
    // Every server numbers posts its own way, so after a change of server this number is some other post.
    val server = rememberSaveable { account.server }
    if (account.server != server) {
        Column {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Message("You opened this post on ${shortHost(server)}. Switch back to it to keep reading.")
        }
        return
    }
    val vm = viewModel(key = "lemmy-post-${account.server}-${account.name}-$id-$from") { LemmyPostVm(account, id, from) }
    // What you're answering: a comment, or the post itself (null inside).
    var replying by remember { mutableStateOf<Pair<Boolean, LemmyComment?>>(false to null) }
    val link = remember(nav) { lemmyLink(context, nav) }
    fun reply(to: LemmyComment?) {
        when {
            !account.signedIn -> withLemmy(context) { null }
            vm.post?.locked == true -> toast(context, io.github.shoalapps.blobfish.AppLanguage.translate("This post is locked, so nobody can reply."))
            else -> replying = true to to
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(vm.post?.community?.title ?: "Post", localise = vm.post == null, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = { IconButton(onClick = { reply(null) }) { Icon(Icons.AutoMirrored.Rounded.Reply, "Reply to this post") } },
            )
        },
    ) { pad ->
        val tree = remember(vm.comments, vm.collapsed) { Lemmy.thread(vm.comments, vm.collapsed) }
        PullToRefreshBox(isRefreshing = vm.refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize().padding(top = pad.calculateTopPadding())) {
            LazyColumn(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 680.dp), contentPadding = PaddingValues(bottom = 96.dp)) {
                vm.post?.let { post ->
                    item(key = "post") { FullPost(post, nav, link) { reply(null) } }
                    if (vm.from != null) item(key = "part") {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("One conversation", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = vm::showAll) { Text("Show all comments") }
                        }
                    } else item(key = "sort") { ChoiceMenu("Sort comments", Lemmy.commentSorts, vm.sort, vm::sortBy) }
                }
                vm.error?.let { problem -> item(key = "error") { Message(problem, "Try again", vm::refresh) } }
                if (vm.loading) item(key = "loading") { CenterLoading() }
                else if (vm.post != null && tree.isEmpty() && vm.error == null) item(key = "none") { Message("No comments yet") }
                items(tree, key = { it.comment.id }) { branch ->
                    CommentRow(branch, account, vm.post, branch.comment.id in vm.collapsed, branch.comment.id in vm.opening, branch.comment.id == shown, link, onToggle = { vm.toggle(branch.comment.id) }, onReply = { reply(branch.comment) }) { vm.more(branch.comment.id) }
                }
            }
        }
    }
    if (replying.first) ReplyDialog(replying.second?.author?.display ?: vm.post?.author?.display.orEmpty(), onDismiss = { replying = false to null }) { text ->
        Graph.lemmy.reply(account, id, replying.second?.id, text)?.let(vm::added)
    }
}

@Composable
private fun FullPost(post: LemmyPost, nav: Nav, onLink: (String) -> Unit, onReply: () -> Unit) {
    val scale = postTextScale()
    var shown by rememberSaveable(post.id) { mutableStateOf(!post.nsfw) }
    var viewing by remember { mutableStateOf(false) }
    val body = remember(post.body) { MarkdownReading.parse(post.body, account().server) }
    if (viewing && post.url != null) ImageViewer(listOf(io.github.shoalapps.blobfish.data.Image(post.url, post.url, post.title, null)), 0) { viewing = false }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PostByline(post, nav)
        Text(post.title, localise = false, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (!shown) FilledTonalButton(onClick = { shown = true }) { Text("Show adult content") }
        else {
            if (post.isPicture) AsyncImage(post.url, null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp, max = 640.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClickLabel = "Open picture") { viewing = true })
            else if (post.url != null) Surface(onClick = { onLink(post.url) }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    post.picture?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.size(80.dp)) }
                    Column(Modifier.padding(14.dp)) {
                        Text(WebAddress.host(post.url), localise = false, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Text(post.url, localise = false, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (body.isNotEmpty()) ReadingBody(body, onLink, scale = scale)
        }
        LemmyActions(post, onReply)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun CommentRow(branch: LemmyBranch, account: LemmyAccount, post: LemmyPost?, collapsed: Boolean, opening: Boolean, marked: Boolean, onLink: (String) -> Unit, onToggle: () -> Unit, onReply: () -> Unit, onMore: () -> Unit) {
    val context = LocalContext.current
    val c = branch.comment
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val body = remember(c.text) { MarkdownReading.parse(c.text, account.server) }
    // Past eight deep, further indenting would leave no room for the words.
    val depth = minOf(branch.depth, 8)
    val bar = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.secondary)[branch.depth % 3]
    Column(
        Modifier.fillMaxWidth().background(if (marked) MaterialTheme.colorScheme.surfaceContainerHigh else androidx.compose.ui.graphics.Color.Transparent).padding(start = (16 + maxOf(0, depth - 1) * 12).dp, end = 16.dp, top = 2.dp)
            .drawBehind { if (depth > 0) drawRect(bar, Offset.Zero, Size(2.dp.toPx(), size.height)) }.padding(start = if (depth > 0) 12.dp else 0.dp),
    ) {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (collapsed) "Show replies" else "Hide this comment and its replies", onClick = onToggle).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val mine = post != null && c.author.name == post.author.name && c.author.host == post.author.host
            Text(c.author.handle(account.host), localise = false, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (mine) Text("Author", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 6.dp))
            if (c.byModerator) Text("Moderator", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(start = 6.dp))
            Text(" · " + shortAgo(c.at), localise = false, style = MaterialTheme.typography.labelMedium, color = quiet)
            if (collapsed && c.replies > 0) Text(if (c.replies == 1) "1 reply hidden" else "${c.replies} replies hidden", style = MaterialTheme.typography.labelMedium, color = quiet, modifier = Modifier.padding(start = 8.dp))
        }
        if (!collapsed) {
            if (c.gone) Text("This comment was removed", style = MaterialTheme.typography.bodyMedium, color = quiet)
            else ReadingBody(body, onLink, style = MaterialTheme.typography.bodyMedium, scale = postTextScale())
            if (!c.gone) Row(verticalAlignment = Alignment.CenterVertically) {
                VoteButtons(LemmyVotes.of(c)) { tapped -> withLemmy(context) { me -> LemmyVotes.vote(c, tapped) { Graph.lemmy.voteComment(me, c.id, it) } } }
                Spacer(Modifier.size(8.dp))
                IconButton(onClick = onReply) { Icon(Icons.AutoMirrored.Rounded.Reply, "Reply", Modifier.size(20.dp), tint = quiet) }
            }
            if (branch.missing > 0) TextButton(enabled = !opening, onClick = onMore) { Text(when { opening -> "Loading…"; branch.missing == 1 -> "Show 1 more reply"; else -> "Show ${branch.missing} more replies" }) }
        }
    }
}

/** Writing a reply. If it can't be sent, what you wrote stays put. */
@Composable
private fun ReplyDialog(to: String, onDismiss: () -> Unit, send: suspend (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        // Only the buttons close it once there's something written.
        onDismissRequest = { if (!busy && text.isBlank()) onDismiss() },
        title = { Text("Reply to $to") },
        text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 4, maxLines = 12, isError = error != null, supportingText = { Text(error ?: "Markdown works here") }) },
        confirmButton = {
            Button(enabled = text.isNotBlank() && !busy, onClick = {
                busy = true; error = null
                scope.launch {
                    try { send(text.trim()); onDismiss() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = friendly(e) } finally { busy = false }
                }
            }) { Text(if (busy) "Sending…" else "Reply") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------------- Communities ----------------

@Composable
private fun SubscribeButton(community: LemmyCommunity) {
    val context = LocalContext.current
    var subscribed by remember(community) { mutableStateOf(community.subscribed) }
    fun change() = withLemmy(context) { me ->
        val now = !subscribed
        subscribed = now
        try { Graph.lemmy.follow(me, community.id, now); null } catch (e: CancellationException) { throw e } catch (e: Exception) { subscribed = !now; e }
    }
    if (subscribed) OutlinedButton(onClick = { change() }) { Text("Subscribed") } else Button(onClick = { change() }) { Text("Subscribe") }
}

@Composable
fun LemmyCommunityScreen(name: String, nav: Nav, onBack: () -> Unit) {
    val context = LocalContext.current
    val me by Graph.store.lemmy.collectAsState()
    val account = me ?: LemmyAccount(Lemmy.DEFAULT_SERVER)
    // A server knows its own communities by their short name.
    val asked = if (name.substringAfter('@', "") == account.host) name.substringBefore('@') else name
    var community by remember(asked, account) { mutableStateOf<LemmyCommunity?>(null) }
    var sort by rememberSaveable { mutableStateOf("Active") }
    var about by rememberSaveable { mutableStateOf(false) }
    val link = remember(nav) { lemmyLink(context, nav) }
    LaunchedEffect(asked, account) {
        // If this fails the list below says so.
        try { community = Graph.lemmy.community(account, asked) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(community?.title ?: name.substringBefore('@'), localise = false, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
        floatingActionButton = {
            val c = community
            if (account.signedIn && c != null) androidx.compose.material3.FloatingActionButton(onClick = { nav.lemmyWrite(c.address) }) { Icon(Icons.Rounded.Edit, "New post") }
        },
    ) { pad ->
        Box(Modifier.padding(top = pad.calculateTopPadding())) {
            LemmyPosts(nav, account, "All", sort, community = asked) {
                community?.let { c ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CommunityPicture(c, 56)
                            Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                                Text("!" + c.address, localise = false, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${compact(c.subscribers)} subscribers", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            SubscribeButton(c)
                        }
                        if (!c.description.isNullOrBlank()) {
                            if (about) ReadingBody(remember(c.description) { MarkdownReading.parse(c.description, account.server) }, link, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { about = !about }) { Text(if (about) "Hide details" else "About this community") }
                        }
                    }
                }
                ChoiceMenu("Sort posts", Lemmy.sorts, sort) { sort = it }
            }
        }
    }
}

@Composable
internal fun communitiesVm(account: LemmyAccount, search: String): PagedVm<LemmyCommunity> =
    viewModel(key = "lemmy-communities-${account.server}-${account.name}-$search") {
        PagedVm<LemmyCommunity> { cursor ->
            val page = cursor?.toInt() ?: 1
            val found = Graph.lemmy.communities(account, search, page)
            Page(found, "${page + 1}".takeIf { found.size >= 30 })
        }
    }

/** Communities on the Search screen. Your server is only asked once this is showing. */
@Composable
internal fun LemmyCommunityResults(query: String, account: LemmyAccount, nav: Nav, modifier: Modifier = Modifier) {
    val vm = communitiesVm(account, query.trim())
    androidx.compose.runtime.key(vm) {
        PagedList(vm, modifier, empty = "No communities found. Try another search.", tab = "search") { c -> CommunityRow(c, account) { nav.lemmyCommunity(c.address) } }
    }
}

// ---------------- Replies to you, on the Notifications screen ----------------

@Composable
internal fun LemmyNotices(account: LemmyAccount, nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember(account) { mutableStateOf(false) }
    val vm = viewModel(key = "lemmy-notices-${account.server}-${account.name}") {
        fun source(mentions: Boolean) = MixedFeed.Source<LemmyNotice>(if (mentions) "Mentions" else "Replies", { cursor ->
            val page = cursor?.toInt() ?: 1
            val found = Graph.lemmy.notices(account, mentions, page)
            Page(found, "${page + 1}".takeIf { found.size >= Lemmy.NOTICES })
        }) { it.comment.at }
        fun start() = MixedFeed<LemmyNotice>(listOf(source(false), source(true)))
        var mixed = start()
        var pages = 0
        PagedVm<LemmyNotice> { cursor ->
            if (cursor == null) mixed = start()
            val items = mixed.next()
            Page(items, "${++pages}".takeIf { mixed.more })
        }
    }
    val unread = LemmyBadge.count(account)
    LaunchedEffect(account) {
        // You're looking at them now, so they needn't wait in the notification shade.
        io.github.shoalapps.blobfish.Alerts.clearLemmy(context)
        LemmyBadge.refresh(account)
    }
    androidx.compose.runtime.key(vm) {
        val state = rememberLazyListState()
        LaunchedEffect(vm, unread) {
            // The badge knows of more than this list shows: fetch them, unless you're reading further down.
            if (!vm.loading && state.isAtTop(leading = 1) && unread > vm.items.count { !LemmyBadge.isRead(account, it) }) vm.refresh()
        }
        PagedList(vm, empty = "No replies yet", state = state, tab = "notifications", header = {
            if (unread > 0) item {
                TextButton(enabled = !saving, onClick = {
                    saving = true
                    scope.launch {
                        try {
                            for (mentions in listOf(false, true)) {
                                // Each round leaves fewer unread, so the first page is always the one to read. Ten rounds is 200.
                                var rounds = 0
                                while (rounds++ < 10) {
                                    val waiting = Graph.lemmy.notices(account, mentions, 1, unreadOnly = true).filterNot { LemmyBadge.isRead(account, it) }
                                    if (waiting.isEmpty()) break
                                    waiting.forEach { LemmyBadge.markRead(account, it) }
                                }
                            }
                            LemmyBadge.refresh(account)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            toast(context, friendly(e))
                        } finally {
                            saving = false
                        }
                    }
                }) { Text(if (saving) "Marking as read…" else "Mark all as read") }
            }
        }) { notice ->
            NoticeRow(notice, account, LemmyBadge.isRead(account, notice)) {
                readLemmyNotice(account, notice.id, notice.mention)
                // From your own comment when they answered one, so you can see what they're answering.
                nav.lemmyComment(notice.post, notice.comment.parent ?: notice.comment.id, notice.comment.id)
            }
        }
    }
}

/** Opening one reads it. If that can't be saved, it simply stays unread. */
internal fun readLemmyNotice(account: LemmyAccount, id: Long, mention: Boolean) {
    Graph.scope.launch(Dispatchers.Main) {
        try { LemmyBadge.markRead(account, id, mention) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }
}

@Composable
private fun NoticeRow(notice: LemmyNotice, account: LemmyAccount, read: Boolean, onOpen: () -> Unit) {
    val c = notice.comment
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val who = c.author.handle(account.host)
    Row(
        Modifier.fillMaxWidth().background(if (read) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Icon(if (notice.mention) Icons.Rounded.AlternateEmail else Icons.AutoMirrored.Rounded.Reply, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            val says = io.github.shoalapps.blobfish.AppLanguage.text(if (notice.mention) "$who mentioned you" else "$who replied to you")
            Text(says + " · " + shortAgo(c.at), localise = false, style = MaterialTheme.typography.bodyMedium, fontWeight = if (read) null else FontWeight.SemiBold)
            Text(notice.title, localise = false, style = MaterialTheme.typography.labelMedium, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            if (c.gone) Text("This comment was removed", style = MaterialTheme.typography.bodyMedium, color = quiet)
            else Text(c.text, localise = false, style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
        if (!read) {
            val unread = io.github.shoalapps.blobfish.AppLanguage.text("Unread")
            Box(Modifier.padding(start = 8.dp, top = 6.dp).size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).semantics { contentDescription = unread })
        }
    }
}

// ---------------- The Lemmy tab on the Feeds screen ----------------

@Composable
internal fun LemmyManage(nav: Nav) {
    val scope = rememberCoroutineScope()
    val me by Graph.store.lemmy.collectAsState()
    val context = LocalContext.current
    val others by Graph.store.otherLemmy.collectAsState()
    var signInTo by remember { mutableStateOf<String?>(null) }
    var changing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf("") }
    if (changing) ServerPicker(me?.server ?: Lemmy.DEFAULT_SERVER, onDone = { changing = false }) { server -> if (me?.server != server) switchLemmy(context, LemmyAccount(server)) }
    if (adding) ServerPicker(me?.server ?: Lemmy.DEFAULT_SERVER, onDone = { adding = false }) { signInTo = it }
    val account = me
    if (account == null) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Lemmy", localise = false, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Communities that share links and talk about them, spread over many servers that work together. You can read without an account.", style = MaterialTheme.typography.bodyLarge)
            Button(onClick = { changing = true }) { Text("Choose a server") }
        }
        return
    }
    signInTo?.let { LemmySignIn(it) { signInTo = null } }
    LaunchedEffect(query) { if (query.trim() != asked) { kotlinx.coroutines.delay(500); asked = query.trim() } }
    val vm = communitiesVm(account, asked)
    androidx.compose.runtime.key(vm) {
        PagedList(vm, empty = "No communities found. Try another search.", header = {
            item(key = "account") {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(if (account.signedIn) "Signed in as ${account.name} on ${account.host}" else "Reading from ${account.host} without an account", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        if (account.signedIn) OutlinedButton(onClick = {
                            Graph.store.setLemmy(others.firstOrNull() ?: LemmyAccount(account.server), leaving = true)
                            io.github.shoalapps.blobfish.Alerts.clearLemmy(context)
                            // The server is told too, so the old token stops working; if it can't be reached, it's still gone from here.
                            Graph.scope.launch { runCatching { Graph.lemmy.signOut(account) } }
                        }) { Text("Sign out") }
                        else Button(onClick = { signInTo = account.server }) { Text("Sign in") }
                        TextButton(onClick = { changing = true }) { Text("Change server") }
                        // With other accounts to go to, signing out of them comes first.
                        if (others.isEmpty()) TextButton(onClick = {
                            Graph.store.setLemmy(null, leaving = true)
                            if (account.signedIn) Graph.scope.launch { runCatching { Graph.lemmy.signOut(account) } }
                        }) { Text("Remove") }
                    }
                    if (others.isNotEmpty()) Text("Your other accounts", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                    others.forEach { other ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Switch to this account") { switchLemmy(context, other) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Person, null, Modifier.size(20.dp))
                            Text(other.label, localise = false, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).weight(1f))
                        }
                    }
                    if (others.isNotEmpty()) Text("Replies and notifications come from the account you're using.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (account.signedIn || others.isNotEmpty()) TextButton(onClick = { adding = true }) { Text("Add another account") }
                }
            }
            item(key = "search") {
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text("Search communities") }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = CircleShape,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { asked = query.trim() }),
                )
            }
        }) { c -> CommunityRow(c, account) { nav.lemmyCommunity(c.address) } }
    }
}

@Composable
internal fun CommunityRow(c: LemmyCommunity, account: LemmyAccount, subscribe: Boolean = true, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        CommunityPicture(c, 40)
        Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
            Text(c.title, localise = false, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(c.handle(account.host) + " · " + compact(c.subscribers), localise = false, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (account.signedIn && subscribe) SubscribeButton(c)
    }
}

@Composable
private fun ServerPicker(current: String, onDone: () -> Unit, onServer: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(shortHost(current)) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDone() },
        title = { Text("Lemmy server") },
        text = {
            Column {
                Text("Any server shows posts from the others. If you have an account, use the server it's on.", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(address, { address = it; error = null }, Modifier.fillMaxWidth().padding(top = 12.dp), label = { Text("Address") }, singleLine = true, isError = error != null, supportingText = error?.let { { Text(it) } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && address.isNotBlank(), onClick = {
                busy = true
                scope.launch {
                    try {
                        val host = WebAddress.typed(address)?.let { java.net.URI(it) } ?: throw LemmyException(0, null, "That isn't a server address.")
                        val server = "https://" + host.authority
                        Graph.lemmy.check(server)
                        onServer(server)
                        onDone()
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { error = friendly(e) } finally { busy = false }
                }
            }) { Text(if (busy) "Checking…" else "Use this server") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDone) { Text("Cancel") } },
    )
}

@Composable
private fun LemmySignIn(server: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var needsCode by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDone() },
        title = { Text("Sign in to ${shortHost(server)}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your password goes only to this server and isn't kept.", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(name, { name = it }, label = { Text("Username or email") }, singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (needsCode) OutlinedTextField(code, { code = it }, label = { Text("Two-factor code") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && name.isNotBlank() && password.isNotEmpty(), onClick = {
                busy = true; error = null
                scope.launch {
                    try {
                        switchLemmy(context, Graph.lemmy.signIn(server, name, password, code))
                        Graph.store.updateSettings { it.copy(lemmyListing = "Subscribed") }
                        onDone()
                    } catch (e: CancellationException) { throw e } catch (e: Exception) {
                        if ((e as? LemmyException)?.error == "missing_totp_token") needsCode = true
                        error = friendly(e)
                    } finally { busy = false }
                }
            }) { Text(if (busy) "Signing in…" else "Sign in") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDone) { Text("Cancel") } },
    )
}
