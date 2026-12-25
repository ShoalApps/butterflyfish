@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package io.github.shoalapps.blobfish.ui

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.view.LayoutInflater
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import io.github.shoalapps.blobfish.AppLanguage
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.R
import io.github.shoalapps.blobfish.data.Engagement
import io.github.shoalapps.blobfish.data.FeedItem
import io.github.shoalapps.blobfish.data.Moderation
import io.github.shoalapps.blobfish.data.Page
import io.github.shoalapps.blobfish.data.PlayableMedia
import io.github.shoalapps.blobfish.data.Post
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Bluesky's own feed of videos. */
private const val VIDEO_FEED = "at://did:plc:z72i7hdynmk6r22z27h6tvur/app.bsky.feed.generator/thevids"

/** The post's video, leaving out sound alone and looping GIFs. */
internal val Post.video: PlayableMedia? get() = media.firstOrNull { !it.audio && !it.loop && it.sources.isNotEmpty() }

/** Only the videos from [load]: goes through up to [most] pages until there are enough of them to swipe through. */
internal suspend fun videoPage(cursor: String?, enough: Int = 5, most: Int = 6, load: suspend (String?) -> Page<FeedItem>): Page<FeedItem> {
    val found = mutableListOf<FeedItem>()
    var at = cursor
    repeat(most) {
        val page = load(at)
        found += page.items.filter { it.post.video != null }
        at = page.cursor.takeUnless { it == at }
        if (at == null || found.size >= enough) return Page(found, at)
    }
    return Page(found, at)
}

/**
 * Videos full screen, one after another: swipe up for the next. Tap to pause, double-tap to like.
 * Only here does anything play without a tap, and only the video you're looking at.
 */
@Composable
fun VideosScreen(nav: Nav, covered: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val session by Graph.store.session.collectAsState()
    val generation by Graph.store.feedGeneration.collectAsState()
    val settings by Graph.store.settings.collectAsState()
    val signedIn = session != null
    var following by rememberSaveable { mutableStateOf(false) }
    val mine = following && signedIn
    val vm = viewModel(key = "videos-$generation-${session?.did}-${settings.appView}-$mine") {
        var feed = VIDEO_FEED
        PagedVm<FeedItem> { cursor ->
            videoPage(cursor) { c ->
                if (mine) Graph.atp.timeline(c)
                else try { Graph.atp.feed(feed, c) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    // Not every service has Bluesky's video feed; Discover has videos in it too.
                    if (c != null || feed != VIDEO_FEED) throw e
                    runCatching { Graph.atp.feed(Graph.atp.discoverFeed, null) }.getOrElse { throw e }.also { feed = Graph.atp.discoverFeed }
                }
            }
        }
    }
    DisposableEffect(view) {
        // White clock and buttons over the video, then whatever the theme had.
        val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        val status = bars?.isAppearanceLightStatusBars == true
        val navigation = bars?.isAppearanceLightNavigationBars == true
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose { bars?.isAppearanceLightStatusBars = status; bars?.isAppearanceLightNavigationBars = navigation }
    }
    // Always dark, whatever the theme: it's all laid over the video.
    MaterialTheme(colorScheme = pitchBlack(darkColours(context, settings))) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            key(vm) { Videos(vm, nav, mine, covered) }
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White) }
                if (signedIn) {
                    FilterChip(selected = !mine, onClick = { following = false }, label = { Text("Discover") })
                    FilterChip(selected = mine, onClick = { following = true }, label = { Text("Following") })
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { videosMuted = !videosMuted }) {
                    Icon(if (videosMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (videosMuted) "Unmute" else "Mute", tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun Videos(vm: PagedVm<FeedItem>, nav: Nav, following: Boolean, covered: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val prefs by Graph.store.moderation.collectAsState()
    val deleted by Graph.store.deletedPosts.collectAsState()
    val signedIn = Graph.store.session.collectAsState().value != null
    val videos = remember(vm.items, prefs, deleted, signedIn) {
        vm.items.filterNot { it.post.uri in deleted || feedRowHidden(it, prefs, following) }.distinctBy { it.post.uri }
    }
    if (videos.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when {
                vm.loading || vm.loadingMore || vm.refreshing -> CenterLoading()
                vm.error != null -> Message(vm.error.orEmpty(), "Try again", vm::refresh)
                vm.pageError != null -> Message(vm.pageError.orEmpty(), "Try again", vm::loadMore)
                vm.hasMore -> Message("No videos so far", "Look further back", vm::loadMore)
                else -> Message("No videos here yet", "Try again", vm::refresh)
            }
        }
        return
    }
    val pager = rememberPagerState { videos.size }
    val player = remember { swipingPlayer(context) }
    var paused by remember { mutableStateOf(false) }
    var inFront by remember { mutableStateOf(true) }
    var drawn by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(true) }
    var progress by remember { mutableFloatStateOf(0f) }
    // Posts behind a warning that you chose to see.
    var revealed by remember { mutableStateOf(emptySet<String>()) }
    fun warning(post: Post): String? = if (post.uri in revealed) null else when (val d = Moderation.decide(post, prefs, signedIn)) {
        is Moderation.Decision.Warn -> d.reason
        is Moderation.Decision.BlurMedia -> d.reason
        else -> null
    }
    val page = pager.settledPage.coerceIn(0, videos.lastIndex)
    val current = videos[page].post

    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { drawn = true }
            override fun onPlayerError(error: PlaybackException) { failed = true }
            override fun onPlaybackStateChanged(state: Int) {
                waiting = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) player.seekTo(player.currentMediaItemIndex, 0)
            }
            // Each video starts over when it ends. Repeating it with the player's own setting would
            // keep the player from getting the next one ready.
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) { player.seekTo(player.currentMediaItemIndex, 0); player.play() }
                // Something else took over the sound, such as a call, or the headphones came out.
                else if (!playWhenReady && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) paused = true
            }
        }
        player.addListener(listener)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) inFront = false else if (event == Lifecycle.Event.ON_START) inFront = true
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); player.release() }
    }
    val loaded = remember { mutableListOf<String>() }
    LaunchedEffect(videos, page) {
        val now = videos.map { it.post.uri }
        if (now != loaded) {
            fun item(v: FeedItem) = v.post.video!!.let { media ->
                val connection = context.getSystemService(ConnectivityManager::class.java)
                val source = media.source(connection.isActiveNetworkMetered, connection.saving) ?: media.sources.first()
                MediaItem.Builder().setMediaId(v.post.uri).setUri(source.url).setMimeType(source.mimeType).build()
            }
            // More at the end leaves what's playing alone; anything else, such as a post you hid, starts from the list again.
            if (loaded.isNotEmpty() && now.size > loaded.size && now.subList(0, loaded.size) == loaded) player.addMediaItems(videos.drop(loaded.size).map(::item))
            else { drawn = false; player.setMediaItems(videos.map(::item), page, 0) }
            loaded.clear(); loaded += now
        }
        if (player.currentMediaItemIndex != page) { drawn = false; player.seekTo(page, 0) }
        if (failed || player.playbackState == Player.STATE_IDLE) { failed = false; player.prepare() }
    }
    LaunchedEffect(page) { paused = false; progress = 0f }
    LaunchedEffect(page, videos.size) { if (page >= videos.size - 3) vm.loadMore() }
    val hidden = warning(current) != null
    val playing = !paused && inFront && !covered && !hidden && !failed
    LaunchedEffect(player, playing) { player.playWhenReady = playing }
    LaunchedEffect(player, videosMuted) {
        player.volume = if (videosMuted) 0f else 1f
        // With the sound off, captions take its place where there are any.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !videosMuted)
            .setSelectUndeterminedTextLanguage(true).setPreferredTextLanguage(java.util.Locale.getDefault().language).build()
    }
    LaunchedEffect(player, playing) {
        while (playing) {
            progress = player.duration.takeIf { it > 0 }?.let { player.currentPosition.toFloat() / it } ?: 0f
            delay(100)
        }
    }
    DisposableEffect(view, playing) { view.keepScreenOn = playing; onDispose { view.keepScreenOn = false } }

    // A short swipe is enough; the usual half a screen is a long way for a thumb.
    VerticalPager(pager, Modifier.fillMaxSize(), flingBehavior = androidx.compose.foundation.pager.PagerDefaults.flingBehavior(pager, snapPositionalThreshold = .2f), key = { videos.getOrNull(it)?.post?.uri ?: it }) { index ->
        val post = videos.getOrNull(index)?.post ?: return@VerticalPager
        val reason = warning(post)
        val here = index == page
        VideoPage(
            post, nav, reason, onReveal = { revealed = revealed + post.uri },
            player = player.takeIf { here && reason == null }, drawn = here && drawn, waiting = here && waiting && !failed && !paused, failed = here && failed, paused = here && paused,
            progress = { if (here) progress else 0f },
            onTap = { if (failed) { failed = false; player.prepare() } else paused = !paused },
        )
    }
}

@Composable
private fun VideoPage(
    post: Post, nav: Nav, warning: String?, onReveal: () -> Unit,
    player: Player?, drawn: Boolean, waiting: Boolean, failed: Boolean, paused: Boolean, progress: () -> Float, onTap: () -> Unit,
) {
    val context = LocalContext.current
    val video = post.video ?: return
    // Upright videos fill the screen, with a little cut off at most; the rest show whole.
    val fills = (video.aspect ?: 1f) in .45f..(.65f)
    val heart = remember { Animatable(0f) }
    var likes by remember { mutableStateOf(0) }
    LaunchedEffect(likes) { if (likes > 0) { heart.snapTo(0f); heart.animateTo(1f, tween(700)) ; heart.snapTo(0f) } }
    fun like() {
        if (Graph.store.session.value == null) { toast(context, "Sign in to like"); return }
        likes++
        if (Engagement.like(post).on) return
        val app = context.applicationContext
        Graph.scope.launch(Dispatchers.Main) { Engagement.toggleLike(post, { Graph.atp.like(post) }, { Graph.atp.undo(it) })?.let { toast(app, friendly(it)) } }
    }
    val spoken = AppLanguage.text(if (paused) "Play" else "Pause")
    val name = video.alt.ifBlank { AppLanguage.text("Video") }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (warning != null) Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(warning, style = MaterialTheme.typography.titleMedium, color = Color.White)
            FilledTonalButton(onClick = onReveal, modifier = Modifier.padding(top = 16.dp)) { Text("Show") }
        } else Box(
            Modifier.fillMaxSize()
                .semantics { contentDescription = name; onClick(spoken) { onTap(); true } }
                .pointerInput(post.uri, failed, paused) { detectTapGestures(onTap = { onTap() }, onDoubleTap = { like() }) },
            contentAlignment = Alignment.Center,
        ) {
            if (player != null) AndroidView(
                factory = { (LayoutInflater.from(it).inflate(R.layout.swiping_video, null) as PlayerView) },
                update = { it.resizeMode = if (fills) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT; it.player = player },
                onRelease = { it.player = null }, modifier = Modifier.fillMaxSize(),
            )
            if (!drawn) AsyncImage(video.thumbnail, null, Modifier.fillMaxSize(), contentScale = if (fills) ContentScale.Crop else ContentScale.Fit)
            when {
                failed -> Text("This video couldn't be played. Tap to try again.", color = Color.White, modifier = Modifier.background(Color.Black.copy(alpha = .6f)).padding(16.dp))
                paused -> Icon(Icons.Rounded.PlayArrow, "Paused", Modifier.size(88.dp), tint = Color.White.copy(alpha = .8f))
                waiting -> CircularProgressIndicator(color = Color.White)
            }
            Icon(Icons.Rounded.Favorite, null, Modifier.size(120.dp).graphicsLayer {
                val at = heart.value
                alpha = if (at == 0f) 0f else (1f - at) * 1.5f
                scaleX = .6f + at * .7f; scaleY = scaleX
            }, tint = Color(0xFFE5486B))
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .75f)))).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 680.dp).padding(start = 16.dp, end = 8.dp, top = 40.dp)) {
                Row(Modifier.clickable { nav.profile(post.author.did) }, verticalAlignment = Alignment.CenterVertically) {
                    Avatar(post.author.avatar, 40.dp)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(post.author.name, localise = false, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("@${post.author.handle}", localise = false, color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (post.text.isNotBlank()) Text(post.text, localise = false, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Open post") { nav.post(post.uri) }.padding(vertical = 8.dp))
                Actions(post, nav)
            }
            // Drawn without recomposing, and left out of what screen readers hear.
            Canvas(Modifier.fillMaxWidth().height(2.dp)) {
                drawRect(Color.White.copy(alpha = .25f))
                drawRect(Color.White, size = size.copy(width = size.width * progress().coerceIn(0f, 1f)))
            }
        }
    }
}

private val ConnectivityManager.saving get() = restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED

/** One player for them all, which gets the next video ready while this one plays, but never much further ahead. */
private fun swipingPlayer(context: Context): ExoPlayer {
    val connection = context.getSystemService(ConnectivityManager::class.java)
    val load = DefaultLoadControl.Builder().setBufferDurationsMs(10_000, 20_000, 1_000, 2_000).setBackBuffer(20_000, true).build()
    return ExoPlayer.Builder(context).setLoadControl(load).build().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        setHandleAudioBecomingNoisy(true)
        pauseAtEndOfMediaItems = true
        val height = if (connection.saving) 360 else if (connection.isActiveNetworkMetered) 720 else 1080
        trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, height).build()
    }
}
