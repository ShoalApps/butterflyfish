@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package io.github.shoalapps.blobfish.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.github.shoalapps.blobfish.AppLanguage
import io.github.shoalapps.blobfish.PodcastPlaces
import io.github.shoalapps.blobfish.PodcastService
import io.github.shoalapps.blobfish.data.RssArticle
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import kotlinx.coroutines.delay

/** The episode that's playing or paused, as the screens see it. [PodcastService] does the playing. Main thread only. */
internal object Podcast {
    /** Its article's key, or null when there's nothing to show. */
    var key by mutableStateOf<String?>(null); private set
    var title by mutableStateOf(""); private set
    var feed by mutableStateOf(""); private set
    var playing by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set
    var position by mutableLongStateOf(0L); private set
    var length by mutableLongStateOf(0L); private set
    var speed by mutableFloatStateOf(1f); private set
    /** The article on screen: it has the controls itself, so the bar steps aside. */
    var onScreen by mutableStateOf<String?>(null)
    /** When the sleep timer stops it, on the clock that runs while the phone is awake, as it is while something plays. */
    var stopsAt by mutableStateOf<Long?>(null); private set
    private val clock = Handler(Looper.getMainLooper())
    private val stop = Runnable { controller?.pause() }
    private var controller: MediaController? = null
    private var connecting = false

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = show(player)
    }

    private fun show(player: Player) {
        val ended = player.playbackState == Player.STATE_ENDED
        failed = player.playerError != null
        playing = player.playWhenReady && !ended && !failed
        loading = playing && player.playbackState == Player.STATE_BUFFERING
        speed = player.playbackParameters.speed
        // Once it's stopped for another reason, the timer has nothing left to do.
        if (!playing) sleep(null)
        tick()
    }

    fun tick() {
        val player = controller ?: return
        position = player.currentPosition
        length = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
    }

    fun play(context: Context, article: RssArticle, feedTitle: String, picture: String?, keep: Set<String>) {
        val app = context.applicationContext
        val places = PodcastPlaces(app)
        save(places)
        places.keepOnly(keep + article.key)
        key = article.key; title = article.title; feed = feedTitle
        playing = true; loading = true; failed = false; position = places[article.key]; length = 0
        // Android refuses unprotected addresses, and nearly every podcast server answers on both.
        val address = Uri.parse(article.audio.orEmpty().replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://"))
        val item = MediaItem.Builder().setMediaId(article.key)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(address).build())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(article.title).setArtist(feedTitle).setArtworkUri(picture?.let(Uri::parse)).build())
            .build()
        connect(app) { player ->
            // Something else may have been picked while the player was starting.
            if (key != article.key) return@connect
            player.setMediaItem(item, places[article.key])
            player.setPlaybackSpeed(places.speed)
            player.prepare()
            player.play()
        }
    }

    private fun connect(app: Context, then: (MediaController) -> Unit) {
        controller?.let { return then(it) }
        waiting = then
        if (connecting) return
        connecting = true
        val coming = MediaController.Builder(app, SessionToken(app, ComponentName(app, PodcastService::class.java)))
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(gone: MediaController) { if (controller === gone) forget() }
            }).buildAsync()
        coming.addListener({
            connecting = false
            val made = runCatching { coming.get() }.getOrNull()
            val next = waiting
            waiting = null
            when {
                made == null -> { playing = false; loading = false; failed = true }
                // Closed before it began.
                key == null -> made.release()
                else -> { controller = made; made.addListener(listener); next?.invoke(made) }
            }
        }, ContextCompat.getMainExecutor(app))
    }
    private var waiting: ((MediaController) -> Unit)? = null

    fun toggle() {
        val player = controller ?: return
        when {
            failed -> { player.prepare(); player.play() }
            playing -> player.pause()
            else -> { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() }
        }
    }

    fun seek(to: Long) { controller?.seekTo(to.coerceIn(0, length.takeIf { it > 0 } ?: Long.MAX_VALUE)); position = to }
    fun skip(by: Long) { controller?.let { seek((it.currentPosition + by).coerceIn(0, length.takeIf { ms -> ms > 0 } ?: Long.MAX_VALUE)) } }
    fun speed(context: Context, times: Float) { PodcastPlaces(context).speed = times; controller?.setPlaybackSpeed(times) }

    /** Pauses after this many minutes, or not at all. */
    fun sleep(minutes: Int?) {
        clock.removeCallbacks(stop)
        stopsAt = minutes?.let { SystemClock.uptimeMillis() + it * 60_000L }
        stopsAt?.let { clock.postAtTime(stop, it) }
    }

    private fun save(places: PodcastPlaces) {
        tick()
        val now = key ?: return
        if (controller != null && !loading && !failed) places.save(now, position, length)
    }

    fun close(context: Context) {
        save(PodcastPlaces(context))
        controller?.run { pause(); stop(); clearMediaItems(); release() }
        context.stopService(Intent(context, PodcastService::class.java))
        forget()
    }

    private fun forget() {
        sleep(null)
        controller = null; key = null; playing = false; loading = false; failed = false; position = 0; length = 0; speed = 1f
    }
}

/** Keeps the time shown up to date, only while it's looked at. */
@Composable
private fun Ticking() {
    LaunchedEffect(Podcast.playing) { while (Podcast.playing) { Podcast.tick(); delay(500) } }
}

/** What's playing, above the tabs. Tap it to open the episode. */
@Composable
internal fun PodcastBar(modifier: Modifier = Modifier, open: (String) -> Unit) {
    val key = Podcast.key ?: return
    if (Podcast.onScreen == key) return
    val context = LocalContext.current
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(modifier.fillMaxWidth().clickable { open(key) }.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Podcast.title, localise = false, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (Podcast.failed) Text("Couldn't play this episode.", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else Text(Podcast.feed, localise = false, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = Podcast::toggle) { PlayIcon() }
            IconButton(onClick = { Podcast.close(context) }) { Icon(Icons.Rounded.Close, "Close") }
        }
    }
}

@Composable
private fun PlayIcon() = when {
    Podcast.loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
    Podcast.playing -> Icon(Icons.Rounded.Pause, "Pause")
    else -> Icon(Icons.Rounded.PlayArrow, "Play")
}

/** An episode's controls at the top of its article. */
@Composable
internal fun EpisodePlayer(article: RssArticle, feedTitle: String, picture: String?, keep: () -> Set<String>, elsewhere: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(article.key) {
        Podcast.onScreen = article.key
        onDispose { if (Podcast.onScreen == article.key) Podcast.onScreen = null }
    }
    if (Podcast.key != article.key) {
        val stopped = remember(article.key, Podcast.key) { PodcastPlaces(context)[article.key] }
        FilledTonalButton(onClick = { Podcast.play(context, article, feedTitle, picture, keep()) }, modifier = Modifier.padding(bottom = 16.dp)) {
            Icon(Icons.Rounded.PlayArrow, null)
            Text(if (stopped > 0) "Carry on from ${clock(stopped)}" else "Listen to this episode", modifier = Modifier.padding(start = 8.dp))
        }
        return
    }
    Ticking()
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    var speeds by remember { mutableStateOf(false) }
    var timers by remember { mutableStateOf(false) }
    val length = Podcast.length
    val at = scrubbing?.let { (it * length).toLong() } ?: Podcast.position
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            val name = AppLanguage.text("Position in the episode")
            Slider(
                value = if (length > 0) (at.toFloat() / length).coerceIn(0f, 1f) else 0f, enabled = length > 0,
                onValueChange = { scrubbing = it },
                onValueChangeFinished = { scrubbing?.let { Podcast.seek((it * length).toLong()) }; scrubbing = null },
                modifier = Modifier.semantics { contentDescription = name },
            )
            Row(Modifier.fillMaxWidth()) {
                Text(clock(at), localise = false, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                if (length > 0) Text(clock(length), localise = false, style = MaterialTheme.typography.labelMedium)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { Podcast.skip(-10_000) }) { Icon(Icons.Rounded.Replay10, "Back 10 seconds") }
                FilledIconButton(onClick = Podcast::toggle, modifier = Modifier.padding(horizontal = 8.dp).size(56.dp)) { PlayIcon() }
                IconButton(onClick = { Podcast.skip(30_000) }) { Icon(Icons.Rounded.Forward30, "Forward 30 seconds") }
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                IconButton(onClick = { Podcast.close(context) }) { Icon(Icons.Rounded.Close, "Close") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box {
                    val label = AppLanguage.text("Speed")
                    TextButton(onClick = { speeds = true }, modifier = Modifier.semantics { contentDescription = label + " " + times(Podcast.speed) }) { Text(times(Podcast.speed), localise = false) }
                    DropdownMenu(expanded = speeds, onDismissRequest = { speeds = false }) {
                        listOf(.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                            DropdownMenuItem(text = { Text(times(s), localise = false, fontWeight = if (s == Podcast.speed) FontWeight.Bold else null) }, onClick = { Podcast.speed(context, s); speeds = false })
                        }
                    }
                }
                if (Podcast.playing) androidx.compose.foundation.layout.Box {
                    val left = Podcast.stopsAt?.let { ((it - SystemClock.uptimeMillis()).coerceAtLeast(1) + 59_999) / 60_000 }
                    TextButton(onClick = { timers = true }) { Text(if (left == null) "Sleep timer" else "Stops in $left min") }
                    DropdownMenu(expanded = timers, onDismissRequest = { timers = false }) {
                        listOf(15, 30, 45, 60).forEach { m -> DropdownMenuItem(text = { Text("$m minutes") }, onClick = { Podcast.sleep(m); timers = false }) }
                        if (left != null) DropdownMenuItem(text = { Text("Turn off the timer") }, onClick = { Podcast.sleep(null); timers = false })
                    }
                }
            }
            if (Podcast.failed) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Couldn't play this episode.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(onClick = elsewhere) { Text("Open in another app") }
            }
        }
    }
}

private fun times(speed: Float) = (if (speed % 1f == 0f) "${speed.toInt()}" else "$speed") + "×"
