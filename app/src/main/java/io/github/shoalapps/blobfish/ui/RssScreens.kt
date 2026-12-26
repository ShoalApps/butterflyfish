@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.shoalapps.blobfish.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.HtmlReading
import io.github.shoalapps.blobfish.data.Opml
import io.github.shoalapps.blobfish.data.ReadingBlock
import io.github.shoalapps.blobfish.data.RssArticle
import io.github.shoalapps.blobfish.data.RssFeed
import io.github.shoalapps.blobfish.data.RssStore
import io.github.shoalapps.blobfish.data.WebAddress
import io.github.shoalapps.blobfish.data.shortAgo
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

/** Changes to your feeds outlast the screen they're made on. */
private fun rss(context: Context, change: suspend RssStore.() -> Unit) {
    val app = context.applicationContext
    Graph.scope.launch {
        try { Graph.rss.change() } catch (e: CancellationException) { throw e } catch (e: Exception) { withContext(Dispatchers.Main) { toast(app, friendly(e)) } }
    }
}

internal fun shareLink(context: Context, link: String) {
    runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), null)) }
}

/** Your articles, from every feed or just [feed]. */
@Composable
internal fun RssList(nav: Nav, feed: String? = null, tab: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Graph.rss.state.collectAsState()
    var show by rememberSaveable { mutableStateOf("unread") }
    var round by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    fun refresh(force: Boolean) = scope.launch {
        if (refreshing) return@launch
        refreshing = true
        try { Graph.rss.refresh(force) } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(context, friendly(e)) } finally { refreshing = false }
        if (force) round++
    }
    LaunchedEffect(Unit) {
        // You're looking at them now, so they needn't wait in the notification shade.
        io.github.shoalapps.blobfish.Alerts.clearRss(context)
        refresh(false)
    }
    if (tab != null) OnTabReselected(tab) { if (!list.glideToTop()) refresh(true) }
    // An article you've just read keeps its place until you refresh, rather than vanishing under your finger.
    val seen = remember(show, round, feed) { mutableSetOf<String>() }
    val articles = remember(state, show, round, feed) {
        state.articles.filter { a -> (feed == null || a.feed == feed) && when (show) {
            "starred" -> a.key in state.starred
            "all" -> true
            else -> a.key !in state.read || a.key in seen
        } }.also { shown -> if (show == "unread") shown.forEach { seen += it.key } }
    }
    val unread = remember(articles, state.read) { articles.filter { it.key !in state.read }.map { it.key } }
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { refresh(true) }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 680.dp), state = list, contentPadding = PaddingValues(bottom = 96.dp)) {
            item(key = "filters") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("unread" to "Unread", "all" to "All articles", "starred" to "Starred").forEach { (key, label) -> FilterChip(selected = show == key, onClick = { show = key }, label = { Text(label) }) }
                    Spacer(Modifier.weight(1f))
                    if (unread.isNotEmpty()) IconButton(onClick = { rss(context) { setRead(unread, true) }; toast(context, io.github.shoalapps.blobfish.AppLanguage.translate("Marked as read")) }) { Icon(Icons.Rounded.DoneAll, "Mark all as read") }
                }
            }
            when {
                !state.loaded -> item(key = "loading") { CenterLoading() }
                state.feeds.isEmpty() -> item(key = "none") { Message("No RSS feeds yet. Add a website you like to read.", "Add a feed") { nav.sources("rss") } }
                articles.isEmpty() -> item(key = "empty") { Message(when (show) { "starred" -> "Star an article to keep it here."; "all" -> "No articles yet"; else -> "You've read everything" }) }
            }
            items(articles, key = { it.key }) { RssRow(it, nav) }
        }
    }
}

/** Articles from your feeds on the Search screen. They're on the phone, so this works offline too. */
@Composable
internal fun RssResults(typed: String, nav: Nav, modifier: Modifier) {
    val state by Graph.rss.state.collectAsState()
    val found by produceState<List<RssArticle>?>(null, state.articles, state.feeds, typed) { value = withContext(Dispatchers.Default) { state.search(typed) } }
    val list = rememberLazyListState()
    OnTabReselected("search") { list.glideToTop() }
    LazyColumn(modifier.fillMaxSize().wrapContentWidth().widthIn(max = 680.dp), state = list, contentPadding = PaddingValues(bottom = 96.dp)) {
        val articles = found
        when {
            articles == null || !state.loaded -> item { CenterLoading() }
            articles.isEmpty() -> item { Message("None of your feeds' articles have those words.") }
            else -> items(articles, key = { it.key }) { RssRow(it, nav) }
        }
    }
}

@Composable
internal fun RssRow(article: RssArticle, nav: Nav) {
    val context = LocalContext.current
    val state by Graph.rss.state.collectAsState()
    val read = article.key in state.read
    val starred = article.key in state.starred
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().clickable { nav.article(article.key) }.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
        Row {
            Column(Modifier.weight(1f)) {
                Text((state.feed(article.feed)?.title ?: WebAddress.host(article.feed)) + " · " + shortAgo(Instant.ofEpochMilli(article.at)), localise = false, style = MaterialTheme.typography.labelMedium, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(article.title, localise = false, style = MaterialTheme.typography.titleMedium, fontWeight = if (read) FontWeight.Normal else FontWeight.Bold, color = if (read) quiet else MaterialTheme.colorScheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                if (article.summary.isNotBlank()) Text(article.summary, localise = false, style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            article.picture?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.padding(start = 12.dp).size(80.dp).clip(RoundedCornerShape(12.dp))) }
        }
        Row(Modifier.padding(top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Action(if (starred) Icons.Rounded.Star else Icons.Outlined.StarBorder, 0, starred, if (starred) "Remove star" else "Star") { rss(context) { setStarred(article.key, !starred) } }
            Action(if (read) Icons.Rounded.CheckCircle else Icons.Outlined.CheckCircle, 0, false, if (read) "Mark as unread" else "Mark as read") { rss(context) { setRead(listOf(article.key), !read) } }
            article.link?.let { link -> Action(Icons.Rounded.Share, 0, false, "Share") { shareLink(context, link) } }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
}

/** One feed's articles. */
@Composable
fun RssFeedScreen(url: String, nav: Nav, onBack: () -> Unit) {
    val state by Graph.rss.state.collectAsState()
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(state.feed(url)?.title.orEmpty(), localise = false, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
    ) { pad -> Box(Modifier.padding(top = pad.calculateTopPadding())) { RssList(nav, feed = url) } }
}

/** An article to read, without the website around it. */
@Composable
fun ArticleScreen(key: String, nav: Nav, onBack: () -> Unit, onNext: (String) -> Unit) {
    val context = LocalContext.current
    val state by Graph.rss.state.collectAsState()
    LaunchedEffect(Unit) { Graph.rss.load() }
    val article = remember(state.articles, key) { state.article(key) }
    val blocks by produceState<List<ReadingBlock>?>(null, article) {
        article?.let { a -> value = withContext(Dispatchers.Default) { HtmlReading.parse(Graph.rss.html(a), a.link ?: a.feed) } }
    }
    // Many feeds only give the opening lines; the rest comes from the website when you ask, or always for this feed.
    val always = article?.let { state.feed(it.feed)?.whole } == true
    var whole by remember(key) { mutableStateOf<List<ReadingBlock>?>(null) }
    var asked by remember(key) { mutableStateOf(false) }
    var missing by remember(key) { mutableStateOf(false) }
    val getting = (asked || always) && whole == null && !missing && article?.link != null
    LaunchedEffect(key, article?.link, getting) {
        val link = article?.link
        if (!getting || link == null) return@LaunchedEffect
        val short = withContext(Dispatchers.Default) { words(HtmlReading.parse(Graph.rss.html(article), link)) }
        val found = Graph.links.article(link)?.filterNot { it is ReadingBlock.Words && it.heading > 0 && it.text.trim().equals(article.title.trim(), ignoreCase = true) }
        // A page behind a cookie notice or a paywall can have less than the feed.
        if (found != null && words(found) > short) whole = found else missing = true
    }
    LaunchedEffect(article?.key) { if (article != null) rss(context) { setRead(listOf(key), true) } }
    val next = remember(state, key) {
        val at = state.articles.indexOfFirst { it.key == key }
        val unread = { a: RssArticle -> a.key != key && a.key !in state.read }
        state.articles.drop(at + 1).firstOrNull(unread) ?: state.articles.firstOrNull(unread)
    }
    val starred = key in state.starred
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(article?.let { state.feed(it.feed)?.title }.orEmpty(), localise = false, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = {
                    TextSizeButton()
                    article?.link?.let { link ->
                        IconButton(onClick = { shareLink(context, link) }) { Icon(Icons.Rounded.Share, "Share") }
                        IconButton(onClick = { openLink(context, link) }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open the website") }
                    }
                },
            )
        },
        bottomBar = {
            if (article != null) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { rss(context) { setStarred(key, !starred) } }) {
                        Icon(if (starred) Icons.Rounded.Star else Icons.Outlined.StarBorder, null)
                        Text(if (starred) "Starred" else "Star", modifier = Modifier.padding(start = 8.dp))
                    }
                    FilledTonalButton(enabled = next != null, onClick = { next?.let { onNext(it.key) } }) { Text("Next unread") }
                }
            }
        },
    ) { pad ->
        if (article == null) {
            Box(Modifier.padding(top = pad.calculateTopPadding())) { if (state.loaded) Message("That article isn't here any more.") else CenterLoading() }
            return@Scaffold
        }
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).wrapContentWidth().widthIn(max = 680.dp).padding(horizontal = 20.dp, vertical = 12.dp)) {
            val scale = postTextScale()
            val title = MaterialTheme.typography.headlineMedium
            Text(article.title, localise = false, style = title.copy(fontSize = title.fontSize * scale, lineHeight = title.lineHeight * scale), fontWeight = FontWeight.Bold)
            Text(listOfNotNull(article.author, readableDate(article.at)).joinToString(" · "), localise = false, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
            article.audio?.let { sound ->
                val feed = state.feed(article.feed)
                EpisodePlayer(article, feed?.title.orEmpty(), article.picture ?: feed?.picture, keep = { state.articles.mapTo(HashSet()) { it.key } }) { openLink(context, sound) }
            }
            val body = whole ?: blocks
            if (getting && blocks != null) Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text("Getting the whole article…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
            }
            when {
                body == null -> CenterLoading()
                else -> {
                    if (article.picture != null && body.none { it is ReadingBlock.Picture }) ReadingBody(listOf(ReadingBlock.Picture(article.picture)), { openLink(context, it) }, Modifier.padding(bottom = 16.dp))
                    ReadingBody(body, { openLink(context, it) }, style = MaterialTheme.typography.bodyLarge.let { it.copy(fontSize = it.fontSize * 1.125f, lineHeight = it.lineHeight * 1.2f) }, scale = scale)
                    article.link?.let { link ->
                        Column(Modifier.padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (missing) Text("Couldn't get the whole article from this website.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (whole == null && !missing && !getting && words(body) < 3_000) Button(onClick = { asked = true }) { Text("Show the whole article") }
                            if (whole != null || always) {
                                val name = state.feed(article.feed)?.title.orEmpty()
                                TextButton(onClick = { rss(context) { setWhole(article.feed, !always) } }) { Text(if (always) "Stop always showing whole articles from $name" else "Always show whole articles from $name") }
                            }
                            OutlinedButton(onClick = { openLink(context, link) }) { Text("Read on the website") }
                        }
                    }
                }
            }
        }
    }
}

/** How many letters there are to read. */
private fun words(blocks: List<ReadingBlock>) = blocks.sumOf { (it as? ReadingBlock.Words)?.text?.length ?: 0 }

private fun readableDate(at: Long): String =
    java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withZone(java.time.ZoneId.systemDefault()).format(Instant.ofEpochMilli(at))

/** The same four sizes as in Settings, without leaving what you're reading. */
@Composable
private fun TextSizeButton() {
    var open by remember { mutableStateOf(false) }
    val settings by Graph.store.settings.collectAsState()
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.FormatSize, "Text size") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf("Small", "Default", "Large", "Extra large").forEachIndexed { i, label ->
                DropdownMenuItem(text = { Text(label, fontWeight = if (settings.postTextSize == i) FontWeight.Bold else null) }, onClick = { Graph.store.updateSettings { it.copy(postTextSize = i) } })
            }
        }
    }
}

/** The RSS tab on the Feeds screen: add, sort and remove feeds, or bring them from another reader. */
@Composable
internal fun RssManage(nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Graph.rss.state.collectAsState()
    var typed by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var several by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var editing by remember { mutableStateOf<RssFeed?>(null) }
    var removing by remember { mutableStateOf<RssFeed?>(null) }
    // The feed whose bell you've just turned on, while Android asks about notifications.
    var belling by rememberSaveable { mutableStateOf<String?>(null) }
    fun bell(url: String, on: Boolean) { val app = context.applicationContext; rss(context) { io.github.shoalapps.blobfish.Alerts.setRss(app, url, on) } }
    val permission = notificationPermission { belling?.let { bell(it, true) }; belling = null }
    LaunchedEffect(Unit) { Graph.rss.load() }
    fun add(address: String) {
        if (busy || address.isBlank()) return
        busy = true; problem = null
        scope.launch {
            try {
                when (val found = Graph.rss.add(address)) {
                    is RssStore.Found.Added -> { typed = ""; toast(context, io.github.shoalapps.blobfish.AppLanguage.translate("Added") + " " + found.feed.title) }
                    is RssStore.Found.Several -> several = found.feeds
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = friendly(e) } finally { busy = false }
        }
    }
    val importing = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) rss(context) {
            val entries = runCatching { Opml.read(context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }.toString(Charsets.UTF_8)) }.getOrElse { throw io.github.shoalapps.blobfish.data.FeedProblem("That file isn't a list of feeds (OPML).") }
            val added = import(entries)
            withContext(Dispatchers.Main) { toast(context.applicationContext, io.github.shoalapps.blobfish.AppLanguage.translate(if (added == 1) "1 feed added" else "$added feeds added")) }
            refresh()
        }
    }
    val exporting = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri ->
        if (uri != null) rss(context) { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(export().toByteArray()) } }
    }
    LazyColumn(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 680.dp), contentPadding = PaddingValues(bottom = 96.dp)) {
        item(key = "add") {
            Column(Modifier.padding(16.dp)) {
                Text("Follow any website, blog, podcast or YouTube channel that has a feed. Your list stays on this phone.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    typed, { typed = it; problem = null }, Modifier.fillMaxWidth().padding(top = 12.dp), label = { Text("Website or feed address") }, placeholder = { Text("example.com", localise = false) }, singleLine = true,
                    isError = problem != null, supportingText = problem?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add(typed) }),
                )
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy && typed.isNotBlank(), onClick = { add(typed) }) { Text(if (busy) "Looking…" else "Add feed") }
                    TextButton(onClick = { importing.launch(arrayOf("*/*")) }) { Text("Import") }
                    if (state.feeds.isNotEmpty()) TextButton(onClick = { exporting.launch("cuttlefeed.opml") }) { Text("Export") }
                }
            }
        }
        state.feeds.groupBy { it.folder }.toSortedMap().forEach { (folder, feeds) ->
            if (folder.isNotBlank()) item(key = "folder $folder") { Text(folder, localise = false, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
            items(feeds.sortedBy { it.title.lowercase() }, key = { it.url }) { feed ->
                val unread = remember(state.articles, state.read) { state.unread(feed.url) }
                Row(Modifier.fillMaxWidth().clickable { nav.rssFeed(feed.url) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(40.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.RssFeed, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            feed.picture?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                        }
                    }
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(feed.title, localise = false, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        FeedCaption(if (feed.problem) "Couldn't be reached last time" else WebAddress.host(feed.site ?: feed.url))
                    }
                    if (feed.notify) Icon(Icons.Rounded.NotificationsActive, "Notifications on", Modifier.padding(end = 8.dp).size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    if (unread > 0) Text("$unread", localise = false, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More options for ${feed.title}") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(if (feed.notify) "Stop notifying me" else "Notify me of new articles") }, onClick = {
                                menu = false
                                if (feed.notify) bell(feed.url, false) else { belling = feed.url; permission.turnOn() }
                            })
                            DropdownMenuItem(text = { Text("Rename or move") }, onClick = { menu = false; editing = feed })
                            DropdownMenuItem(text = { Text("Share") }, onClick = { menu = false; shareLink(context, feed.url) })
                            DropdownMenuItem(text = { Text("Remove") }, onClick = { menu = false; removing = feed })
                        }
                    }
                }
            }
        }
    }
    several?.let { feeds ->
        AlertDialog(
            onDismissRequest = { several = null },
            title = { Text("This website has several feeds") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { feeds.forEach { (url, name) -> TextButton(onClick = { several = null; add(url) }) { Text(name, localise = false) } } } },
            confirmButton = { TextButton(onClick = { several = null }) { Text("Cancel") } },
        )
    }
    editing?.let { feed ->
        var name by remember(feed) { mutableStateOf(feed.title) }
        var folder by remember(feed) { mutableStateOf(feed.folder) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Rename or move") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(folder, { folder = it }, label = { Text("Folder") }, singleLine = true)
                }
            },
            confirmButton = { TextButton(onClick = { editing = null; rss(context) { rename(feed.url, name, folder) } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
    removing?.let { feed ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove this feed?") },
            text = { Text("${feed.title} and its articles, starred ones too, will be removed from this phone.") },
            confirmButton = { TextButton(onClick = { removing = null; rss(context) { remove(feed.url) } }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}
