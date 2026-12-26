@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.blobfish

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Search
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import io.github.shoalapps.common.ui.LocalisedText as Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.shoalapps.blobfish.data.BlueskyLink
import io.github.shoalapps.blobfish.data.BlueskyLinks
import io.github.shoalapps.blobfish.data.Post
import io.github.shoalapps.blobfish.ui.Composer
import io.github.shoalapps.blobfish.ui.HomeScreen
import io.github.shoalapps.blobfish.ui.Nav
import io.github.shoalapps.blobfish.ui.NotificationsScreen
import io.github.shoalapps.blobfish.ui.ProfileScreen
import io.github.shoalapps.blobfish.ui.SearchScreen
import io.github.shoalapps.blobfish.ui.SettingsScreen
import io.github.shoalapps.blobfish.ui.ModerationScreen
import io.github.shoalapps.blobfish.ui.SignInScreen
import io.github.shoalapps.blobfish.ui.SocialTheme
import io.github.shoalapps.blobfish.ui.ThreadScreen
import io.github.shoalapps.blobfish.ui.YouScreen

private data class Tab(val route: String, val label: String, val on: ImageVector, val off: ImageVector)


private val tabs = listOf(
    Tab("home", "Home", Icons.Rounded.Home, Icons.Outlined.Home),
    Tab("search", "Search", Icons.Rounded.Search, Icons.Outlined.Search),
    Tab("notifications", "Notifications", Icons.Rounded.Notifications, Icons.Outlined.Notifications),
    Tab("you", "You", Icons.Rounded.AccountCircle, Icons.Outlined.AccountCircle),
)

/** The You tab shows your Bluesky profile picture when you're signed in. */
@Composable
private fun TabIcon(t: Tab, selected: Boolean, unread: Int = 0) {
    if (unread > 0) {
        // The number is read out with the tab's label instead (TabLabel).
        BadgedBox(badge = { Badge(Modifier.clearAndSetSemantics {}) { Text(if (unread > 99) "99+" else "$unread", localise = false) } }) { TabIcon(t, selected) }
        return
    }
    val avatar = Graph.myAvatar
    val signedIn = Graph.store.session.collectAsState().value != null
    if (t.route == "you" && signedIn && avatar != null) {
        coil3.compose.AsyncImage(
            model = avatar,
            contentDescription = t.label,
            modifier = Modifier.size(26.dp).clip(CircleShape)
                .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier),
        )
    } else {
        Icon(if (selected) t.on else t.off, t.label)
    }
}

/** The tab's name; screen readers also hear how many notifications are unread. */
@Composable
private fun TabLabel(t: Tab, unread: Int) {
    val described = AppLanguage.text(if (unread > 0) "${t.label}, $unread unread" else t.label)
    Text(t.label, modifier = if (unread > 0) Modifier.semantics { contentDescription = described } else Modifier)
}

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: android.content.Context) { super.attachBaseContext(io.github.shoalapps.blobfish.AppLanguage.wrap(base)) }
    private val link = mutableStateOf<Uri?>(null)
    private val shared = mutableStateOf<io.github.shoalapps.blobfish.ui.Shared?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Telemetry.askOnce(this)
        DataMover.offerUninstall(this)
        enableEdgeToEdge()
        link.value = intent?.data
        // Not again when Android rebuilds the screen or it's reopened from Recents: that post has been started.
        if (savedInstanceState == null && (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0)
            shared.value = io.github.shoalapps.blobfish.ui.Shared.from(this, intent)
        Graph.checkForUpdate()
        setContent {
            val settings by Graph.store.settings.collectAsState()
            SocialTheme(settings) {
                WhatsNew.Host()
                Root(link.value, { link.value = null }, shared.value) { shared.value = null }
                io.github.shoalapps.blobfish.ui.BreakReminder(settings.breakReminderMinutes, onCloseApp = ::finish)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Graph.pullManagerAccounts()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        link.value = intent.data
        io.github.shoalapps.blobfish.ui.Shared.from(this, intent)?.let { shared.value = it }
    }
}

/** Where a link opens in the app. */
private fun routeTo(link: BlueskyLink): String = when (link) {
    is BlueskyLink.Post -> "post/${Uri.encode(link.uri)}"
    is BlueskyLink.Profile -> "profile/${Uri.encode(link.actor)}"
    is BlueskyLink.Feed -> "feed/${Uri.encode(link.uri)}"
    is BlueskyLink.Search -> "search?q=${Uri.encode(link.query)}"
}

/** [afresh] shows the tab itself, rather than whatever was open on it, such as a post or a chat. */
private fun NavHostController.goTab(route: String, afresh: Boolean = false) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = !afresh
}

@Composable
private fun Root(link: Uri?, onLinkHandled: () -> Unit, shared: io.github.shoalapps.blobfish.ui.Shared?, onSharedHandled: () -> Unit) {
    val navController = rememberNavController()
    // Somewhere to go once CuttleFeed's own screens are showing (they aren't while on your X account).
    var pendingRoute by remember { mutableStateOf<String?>(null) }
    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    var composing by remember { mutableStateOf(false) }
    var replyTo by remember { mutableStateOf<Post?>(null) }
    var quoting by remember { mutableStateOf<Post?>(null) }
    var sharing by remember { mutableStateOf<io.github.shoalapps.blobfish.ui.Shared?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val nav = remember {
        Nav(
            post = { uri -> navController.navigate("post/${Uri.encode(uri)}") },
            profile = { actor -> navController.navigate("profile/${Uri.encode(actor)}") },
            tag = { tag -> navController.navigate("search?q=${Uri.encode("#$tag")}") },
            reply = { p -> replyTo = p; quoting = null; composing = true },
            quote = { p ->
                when {
                    // X posts have no Bluesky record to quote.
                    io.github.shoalapps.blobfish.data.TwitterParse.isTwitter(p.uri) -> Unit
                    Graph.store.session.value == null -> io.github.shoalapps.blobfish.ui.toast(context, "Sign in to quote posts")
                    else -> { replyTo = null; quoting = p; composing = true }
                }
            },
            people = { kind, actor -> navController.navigate("people/$kind/${Uri.encode(actor)}") },
            editProfile = { navController.navigate("editprofile") },
            engagement = { kind, uri -> navController.navigate("engagement/$kind/${Uri.encode(uri)}") },
            search = { q -> navController.navigate("search?q=${Uri.encode(q)}") },
            feed = { uri -> navController.navigate("feed/${Uri.encode(uri)}") },
            article = { key -> navController.navigate("article/${Uri.encode(key)}") },
            rssFeed = { url -> navController.navigate("rssfeed/${Uri.encode(url)}") },
            lemmyPost = { id -> navController.navigate("lemmypost/$id") },
            lemmyComment = { post, from, shown -> navController.navigate("lemmycomment/$post/$from/$shown") },
            lemmyCommunity = { name -> navController.navigate("lemmycommunity/${Uri.encode(name)}") },
            lemmyWrite = { to -> navController.navigate("lemmywrite" + if (to == null) "" else "?to=${Uri.encode(to)}") },
            messages = { navController.navigate("messages") },
            chat = { id -> navController.navigate("chat?id=${Uri.encode(id)}") },
            message = { did -> navController.navigate("chat?with=${Uri.encode(did)}") },
            videos = { navController.navigate("videos") },
            sources = { which -> navController.navigate("feeds?open=$which") },
        )
    }
    // bsky.app and at:// links to accounts, posts, feeds and lists open inside the app.
    LaunchedEffect(link) {
        // Back from Bluesky's sign-in page.
        if (link?.scheme == "io.github.shoalapps") {
            runCatching { io.github.shoalapps.blobfish.data.BskyOAuth.finish(context, Graph.http, link) }
                .onSuccess { Graph.atp.useOAuthSession(it); Graph.syncModeration(); Graph.syncProfile(); io.github.shoalapps.blobfish.ui.toast(context, "Signed in as @${it.handle}") }
                .onFailure { io.github.shoalapps.blobfish.ui.toast(context, io.github.shoalapps.blobfish.ui.friendly(it)) }
            onLinkHandled()
            return@LaunchedEffect
        }
        // From the widget: blobfish://compose, notifications, search, you.
        if (link?.scheme == "blobfish") {
            when (link.host) {
                "compose" -> { replyTo = null; composing = true }
                // These are Bluesky's screens, so they leave your X account if that's what is showing.
                "notifications", "search", "you" -> {
                    if (Graph.store.settings.value.service == "x") Graph.store.updateSettings { it.copy(service = "bluesky") }
                    pendingRoute = link.host
                }
                // From a phone notification about direct messages: all of them, or one chat.
                "messages" -> {
                    if (Graph.store.settings.value.service == "x") Graph.store.updateSettings { it.copy(service = "bluesky") }
                    pendingRoute = link.getQueryParameter("chat")?.let { "chat?id=${Uri.encode(it)}" } ?: "messages"
                }
                // From a phone notification about Lemmy: all of them, or blobfish://lemmy/post/from/shown?reply=its number.
                "lemmy" -> {
                    if (Graph.store.settings.value.service == "x") Graph.store.updateSettings { it.copy(service = "bluesky") }
                    val parts = link.pathSegments.mapNotNull { it.toLongOrNull() }
                    if (parts.size != 3) { io.github.shoalapps.blobfish.ui.LemmyBadge.opening = true; pendingRoute = "notifications" }
                    else {
                        pendingRoute = "lemmycomment/" + parts.joinToString("/")
                        val mention = link.getQueryParameter("mention")?.toLongOrNull()
                        val id = mention ?: link.getQueryParameter("reply")?.toLongOrNull()
                        val account = Graph.store.lemmy.value
                        if (id != null && account?.signedIn == true) io.github.shoalapps.blobfish.ui.readLemmyNotice(account, id, mention != null)
                    }
                }
                // From a phone notification about new articles: all of them, or one.
                "rss", "article" -> {
                    Graph.store.updateSettings { it.copy(homeSource = "rss", service = if (it.service == "x") "bluesky" else it.service) }
                    pendingRoute = link.getQueryParameter("key")?.let { "article/${Uri.encode(it)}" } ?: "home"
                }
                // From Shoal's Accounts screen.
                "signin" -> { Graph.store.updateSettings { it.copy(service = "bluesky") }; pendingRoute = "signin" }
                "x" -> Graph.store.updateSettings { it.copy(showX = true, service = "x") }
            }
            onLinkHandled()
            return@LaunchedEffect
        }
        if (link == null) return@LaunchedEffect
        BlueskyLinks.parse(link.toString())?.let {
            // While your X account is showing, Bluesky's screens aren't there to navigate yet.
            if (Graph.store.settings.value.service == "x") Graph.store.updateSettings { s -> s.copy(service = "bluesky") }
            pendingRoute = routeTo(it)
        }
        onLinkHandled()
    }
    // Something shared from another app starts a new post. One already being written stays as a draft.
    LaunchedEffect(shared) {
        if (shared == null) return@LaunchedEffect
        if (Graph.store.settings.value.service == "x") Graph.store.updateSettings { it.copy(service = "bluesky") }
        when {
            shared.empty -> io.github.shoalapps.blobfish.ui.toast(context, "CuttleFeed can't post that")
            Graph.store.session.value == null -> {
                io.github.shoalapps.blobfish.ui.toast(context, "Sign in to Bluesky first, then share it again")
                pendingRoute = "signin"
            }
            else -> { replyTo = null; quoting = null; sharing = shared; composing = true }
        }
        onSharedHandled()
    }
    val settings by Graph.store.settings.collectAsState()
    LaunchedEffect(Unit) {
        // Compose's frame clock resumes on Main, after the initial frame has been scheduled.
        androidx.compose.runtime.withFrameNanos { }
        androidx.compose.runtime.withFrameNanos { }
        // Only when X is what's open: someone reading Bluesky shouldn't pay for loading x.com.
        if (settings.service == "x" && io.github.shoalapps.blobfish.ui.XView.signedIn)
            io.github.shoalapps.blobfish.ui.XView.get(context)
    }
    var switching by remember { mutableStateOf(false) }
    if (switching) io.github.shoalapps.blobfish.ui.AccountSwitcher(onDismiss = { switching = false }, onSignInBluesky = { Graph.store.updateSettings { it.copy(service = "bluesky") }; pendingRoute = "signin" })
    // Your X account: its website full screen, with a switcher back to Bluesky.
    if (settings.showX && settings.service == "x") {
        io.github.shoalapps.blobfish.ui.XAccountScreen(onSwitch = { switching = true })
        return
    }
    val isTab = tabs.any { it.route == route } || route == null
    io.github.shoalapps.blobfish.ui.NotificationBadgeUpdates()
    val session by Graph.store.session.collectAsState()
    val lemmy by Graph.store.lemmy.collectAsState()
    val badgeOwner = session?.let { it.did + "|" + it.pds }
    val unreadNotifications = io.github.shoalapps.blobfish.ui.NotificationBadge.count(badgeOwner) + io.github.shoalapps.blobfish.ui.LemmyBadge.count(lemmy)
    fun unread(t: Tab) = if (t.route == "notifications") unreadNotifications else 0
    fun tapTab(t: Tab) {
        if (route != t.route) navController.goTab(t.route)
        // Tapping You again opens your accounts, as in Bluesky's app.
        else if (t.route == "you") switching = true
        // The other tabs go back to the top, then refresh.
        else io.github.shoalapps.blobfish.ui.TabReselect.tapped(t.route)
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                WideNavigationRail {
                    tabs.forEach { t ->
                        WideNavigationRailItem(
                            selected = route == t.route,
                            onClick = { tapTab(t) },
                            icon = { TabIcon(t, route == t.route, unread(t)) },
                            label = { TabLabel(t, unread(t)) },
                            railExpanded = false,
                        )
                    }
                }
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                contentWindowInsets = WindowInsets(0),
                bottomBar = {
                    Column {
                        // Whatever is lowest leaves room for the system's own bar.
                        io.github.shoalapps.blobfish.ui.PodcastBar(if (!wide && isTab) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBars)) { navController.navigate("article/${Uri.encode(it)}") }
                        if (!wide && isTab) {
                            // On pitch black, the bar joins the screen and the system's own bar below it.
                            ShortNavigationBar(containerColor = if (MaterialTheme.colorScheme.surface == androidx.compose.ui.graphics.Color.Black) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer) {
                                tabs.forEach { t ->
                                    ShortNavigationBarItem(
                                        selected = route == t.route,
                                        onClick = { tapTab(t) },
                                        icon = { TabIcon(t, route == t.route, unread(t)) },
                                        label = { TabLabel(t, unread(t)) },
                                    )
                                }
                            }
                        }
                    }
                },
            ) { pad ->
                NavHost(navController, startDestination = "home", modifier = Modifier.padding(bottom = pad.calculateBottomPadding()).consumeWindowInsets(androidx.compose.foundation.layout.PaddingValues(bottom = pad.calculateBottomPadding()))) {
                    composable("home") { HomeScreen(nav, onSearch = { navController.goTab("search") }, onCompose = { replyTo = null; composing = true }, onDrafts = { navController.navigate("drafts") }, onFeeds = { navController.navigate("feeds") }) }
                    composable("feeds") { io.github.shoalapps.blobfish.ui.FeedsScreen(nav, onBack = { navController.popBackStack() }, onSignIn = { navController.navigate("signin") }) }
                    composable("feeds?open={open}") { e -> io.github.shoalapps.blobfish.ui.FeedsScreen(nav, onBack = { navController.popBackStack() }, onSignIn = { navController.navigate("signin") }, open = e.arguments?.getString("open")) }
                    // Navigation has already decoded these; web addresses can hold %20 and the like, so not twice.
                    composable("article/{key}") { e ->
                        io.github.shoalapps.blobfish.ui.ArticleScreen(e.arguments?.getString("key").orEmpty(), nav, onBack = { navController.popBackStack() }) { next ->
                            // The next article takes this one's place, so Back still leads to the list.
                            navController.navigate("article/${Uri.encode(next)}") { popUpTo("article/{key}") { inclusive = true } }
                        }
                    }
                    composable("rssfeed/{url}") { e -> io.github.shoalapps.blobfish.ui.RssFeedScreen(e.arguments?.getString("url").orEmpty(), nav, onBack = { navController.popBackStack() }) }
                    composable("lemmypost/{id}") { e -> io.github.shoalapps.blobfish.ui.LemmyPostScreen(e.arguments?.getString("id")?.toLongOrNull() ?: 0, nav, onBack = { navController.popBackStack() }) }
                    composable("lemmycomment/{id}/{from}/{shown}") { e ->
                        fun number(key: String) = e.arguments?.getString(key)?.toLongOrNull()
                        io.github.shoalapps.blobfish.ui.LemmyPostScreen(number("id") ?: 0, nav, onBack = { navController.popBackStack() }, from = number("from"), shown = number("shown"))
                    }
                    composable("messages") { io.github.shoalapps.blobfish.ui.MessagesScreen(nav, onBack = { navController.popBackStack() }, onSignIn = { navController.navigate("signin") }) }
                    composable("chat?id={id}&with={with}") { e ->
                        io.github.shoalapps.blobfish.ui.ChatScreen(e.arguments?.getString("id"), e.arguments?.getString("with"), nav, onBack = { navController.popBackStack() }, onSignIn = { navController.navigate("signin") })
                    }
                    composable("videos") { io.github.shoalapps.blobfish.ui.VideosScreen(nav, covered = composing, onBack = { navController.popBackStack() }) }
                    composable("lemmywrite?to={to}") { e ->
                        io.github.shoalapps.blobfish.ui.LemmyWriteScreen(e.arguments?.getString("to"), onBack = { navController.popBackStack() }) { id -> navController.popBackStack(); navController.navigate("lemmypost/$id") }
                    }
                    composable("lemmycommunity/{name}") { e -> io.github.shoalapps.blobfish.ui.LemmyCommunityScreen(e.arguments?.getString("name").orEmpty(), nav, onBack = { navController.popBackStack() }) }
                    composable("feed/{uri}") { e -> io.github.shoalapps.blobfish.ui.FeedPreviewScreen(Uri.decode(e.arguments?.getString("uri").orEmpty()), nav, onBack = { navController.popBackStack() }, onSignIn = { navController.navigate("signin") }) }
                    composable("drafts") { io.github.shoalapps.blobfish.ui.DraftsScreen(nav, onBack = { navController.popBackStack() }) }
                    composable("search") { SearchScreen(nav, onBack = { navController.popBackStack() }) }
                    composable("search?q={q}") { e -> SearchScreen(nav, onBack = { navController.popBackStack() }, initial = e.arguments?.getString("q")) }
                    composable("notifications") { NotificationsScreen(nav, onSignIn = { navController.navigate("signin") }) }
                    composable("you") { YouScreen(nav, onSignIn = { navController.navigate("signin") }, onSettings = { navController.navigate("settings") }, onAccounts = { switching = true }, onSaved = { navController.navigate("saved") }) }
                    composable("post/{uri}") { e -> ThreadScreen(Uri.decode(e.arguments?.getString("uri").orEmpty()), nav, onBack = { navController.popBackStack() }) }
                    composable("profile/{actor}") { e -> ProfileScreen(Uri.decode(e.arguments?.getString("actor").orEmpty()), nav, onBack = { navController.popBackStack() }) }
                    // Signing in can be noticed twice; only the first may close a screen, or Home would go too and leave nothing.
                    composable("signin") { SignInScreen(onDone = { navController.popBackStack("signin", inclusive = true) }, onBack = { navController.popBackStack() }) }
                    composable("settings") { SettingsScreen(onBack = { navController.popBackStack() }, onSignIn = { navController.navigate("signin") }, onModeration = { navController.navigate("moderation") }) }
                    composable("moderation") { ModerationScreen(onBack = { navController.popBackStack() }) }
                    composable("people/{kind}/{actor}") { e -> io.github.shoalapps.blobfish.ui.PeopleScreen(e.arguments?.getString("kind").orEmpty(), Uri.decode(e.arguments?.getString("actor").orEmpty()), nav, onBack = { navController.popBackStack() }) }
                    composable("saved") { io.github.shoalapps.blobfish.ui.SavedPostsScreen(nav, onBack = { navController.popBackStack() }) }
                    composable("engagement/{kind}/{uri}") { e -> io.github.shoalapps.blobfish.ui.EngagementScreen(e.arguments?.getString("kind").orEmpty(), Uri.decode(e.arguments?.getString("uri").orEmpty()), nav, onBack = { navController.popBackStack() }) }
                    composable("editprofile") { io.github.shoalapps.blobfish.ui.EditProfileScreen(onBack = { navController.popBackStack() }) }
                }
                LaunchedEffect(pendingRoute) { pendingRoute?.let { to -> if (tabs.any { it.route == to }) navController.goTab(to, afresh = true) else navController.navigate(to); pendingRoute = null } }
            }
        }
        UpdatePrompt(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = (if (!wide && isTab) 72.dp else 16.dp) + if (io.github.shoalapps.blobfish.ui.Podcast.key != null) 56.dp else 0.dp))
    }
    if (composing) androidx.compose.runtime.key(sharing) { Composer(replyTo, nav, quote = quoting, shared = sharing) { composing = false; replyTo = null; quoting = null; sharing = null } }
}

@Composable
private fun UpdatePrompt(modifier: Modifier) {
    val host = remember { SnackbarHostState() }
    val available = Graph.Update.available
    val message = Graph.Update.message
    LaunchedEffect(available) {
        if (available == null) return@LaunchedEffect
        val r = host.showSnackbar("A new version of CuttleFeed is ready", actionLabel = "Update", withDismissAction = true, duration = SnackbarDuration.Indefinite)
        if (r == SnackbarResult.ActionPerformed) Graph.installUpdate() else Graph.Update.available = null
    }
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        host.showSnackbar(message)
        Graph.Update.message = null
    }
    Box(modifier.padding(horizontal = 12.dp)) {
        SnackbarHost(host)
        Graph.Update.progress?.let { p ->
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
                Column(Modifier.padding(16.dp).fillMaxWidth()) {
                    Text("Downloading update… ${(p * 100).toInt()}%")
                    LinearWavyProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), color = MaterialTheme.colorScheme.inversePrimary)
                }
            }
        }
    }
}
