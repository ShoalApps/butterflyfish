@file:OptIn(androidx.media3.common.util.UnstableApi::class, ExperimentalMaterial3Api::class)

package io.github.shoalapps.blobfish.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.net.ConnectivityManager
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionDisabled
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import io.github.shoalapps.blobfish.AppLanguage
import io.github.shoalapps.blobfish.data.PlayableMedia
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import kotlinx.coroutines.delay

private const val SKIP_MS = 10_000L

/** Muting one video keeps the next one quiet too, until the app is closed. */
private var muted by mutableStateOf(false)

private fun Context.activity(): Activity? = generateSequence(this) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()

private fun clock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * A video or sound, full screen. Tap for the controls, double-tap a side to skip, hold for double
 * speed, swipe up or down to close. The phone stays awake while it plays, and only then.
 */
@Composable
internal fun VideoPlayer(media: PlayableMedia, originalUrl: String, close: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player = remember(media) { player(context, media) }
    var playing by remember(player) { mutableStateOf(true) }
    var state by remember(player) { mutableIntStateOf(Player.STATE_BUFFERING) }
    var failed by remember(player) { mutableStateOf(false) }
    var tracks by remember(player) { mutableStateOf(Tracks.EMPTY) }
    var position by remember(player) { mutableLongStateOf(0L) }
    var length by remember(player) { mutableLongStateOf(0L) }
    var speed by remember(player) { mutableFloatStateOf(1f) }
    var captions by remember(player) { mutableStateOf(false) }
    // A looping clip has no sound worth starting with.
    var silent by remember(player) { mutableStateOf(media.loop || muted) }
    var controls by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    var fast by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    // Bumped by anything you do, so the controls don't leave while you're using them.
    var touched by remember { mutableIntStateOf(0) }
    val ended = state == Player.STATE_ENDED

    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { playing = playWhenReady }
            override fun onPlaybackStateChanged(playbackState: Int) { state = playbackState; length = player.duration.takeIf { it != C.TIME_UNSET } ?: 0 }
            override fun onPlayerError(error: PlaybackException) { failed = true }
            override fun onTracksChanged(now: Tracks) { tracks = now }
        }
        player.addListener(listener)
        playing = player.playWhenReady; state = player.playbackState; tracks = player.currentTracks
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) player.pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); player.release() }
    }
    LaunchedEffect(player, silent) { player.volume = if (silent) 0f else 1f }
    LaunchedEffect(player, speed, fast) { player.setPlaybackSpeed(if (fast) 2f else speed) }
    LaunchedEffect(player, captions) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !captions).setSelectUndeterminedTextLanguage(true)
            .setPreferredTextLanguage(java.util.Locale.getDefault().language).build()
    }
    LaunchedEffect(player, controls, state) {
        while (true) {
            position = player.currentPosition
            length = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
            if (!controls) break
            delay(500)
        }
    }
    val touchExploration = remember { (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager).isTouchExplorationEnabled }
    // Controls step aside while something plays; they stay for sound alone, and for screen readers.
    LaunchedEffect(controls, playing, ended, failed, menu, scrubbing != null, touched) {
        if (controls && playing && !ended && !failed && !menu && scrubbing == null && !media.audio && !touchExploration) { delay(3_500); controls = false }
    }
    LaunchedEffect(ended, failed) { if (ended || failed) controls = true }

    fun skip(by: Long) {
        player.seekTo((player.currentPosition + by).coerceIn(0, length.takeIf { it > 0 } ?: Long.MAX_VALUE))
        position = player.currentPosition
        touched++
    }
    fun toggle() {
        when {
            failed -> { failed = false; player.prepare(); player.play() }
            ended -> { player.seekTo(0); player.play() }
            playing -> player.pause()
            else -> player.play()
        }
        touched++
    }

    val activity = remember(context) { context.activity() }
    DisposableEffect(activity) {
        val before = activity?.requestedOrientation
        onDispose { if (before != null) activity.requestedOrientation = before }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        // Awake while it plays or loads; once paused, finished or broken, the phone may sleep as usual.
        val awake = playing && !ended && !failed
        DisposableEffect(view, awake) {
            view.keepScreenOn = awake
            onDispose { view.keepScreenOn = false }
        }
        LaunchedEffect(view, controls) {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
            WindowCompat.getInsetsController(window, view).run {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
                if (controls) show(WindowInsetsCompat.Type.systemBars()) else hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        Box(
            Modifier.fillMaxSize().background(Color.Black).testTag("media-player")
                .pointerInput(player) {
                    detectTapGestures(
                        onTap = { controls = !controls },
                        onDoubleTap = { at ->
                            when {
                                at.x < size.width * .35f -> { skip(-SKIP_MS); controls = true }
                                at.x > size.width * .65f -> { skip(SKIP_MS); controls = true }
                                else -> toggle()
                            }
                        },
                        onLongPress = { if (player.isPlaying) fast = true },
                        onPress = { tryAwaitRelease(); fast = false },
                    )
                }
                .pointerInput(player) {
                    detectVerticalDragGestures(
                        onDragEnd = { if (kotlin.math.abs(drag) > size.height * .15f) close() else drag = 0f },
                        onDragCancel = { drag = 0f },
                    ) { change, by -> change.consume(); drag += by }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (media.audio) Icon(Icons.Rounded.MusicNote, null, Modifier.padding(bottom = 220.dp).size(96.dp), tint = Color.White.copy(alpha = .6f))
            AndroidView(
                factory = { PlayerView(it).apply { useController = false; setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER); this.player = player } },
                update = { it.player = player }, onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize().graphicsLayer { translationY = drag }.then(if (media.alt.isBlank()) Modifier else Modifier.semantics { contentDescription = media.alt }),
            )
            if (state == Player.STATE_BUFFERING && !failed && !controls) CircularProgressIndicator(color = Color.White)
            if (fast) Text("2× speed", color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(16.dp).background(Color.Black.copy(alpha = .6f), CircleShape).padding(horizontal = 14.dp, vertical = 6.dp))
            AnimatedVisibility(controls && !fast, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .4f)).safeDrawingPadding()) {
                    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tool(Icons.Rounded.Close, "Close", close)
                        Spacer(Modifier.weight(1f))
                        Tool(Icons.AutoMirrored.Rounded.OpenInNew, "Open original post") { player.pause(); openOriginalMedia(context, originalUrl) }
                    }
                    if (failed) Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("This stream could not be played. Try again or open the original post.", color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        FilledTonalButton(onClick = ::toggle, modifier = Modifier.padding(top = 16.dp)) { Text("Try again") }
                    } else Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { skip(-SKIP_MS) }, modifier = Modifier.size(56.dp)) { Icon(Icons.Rounded.Replay10, "Back 10 seconds", Modifier.size(36.dp), tint = Color.White) }
                        Box(contentAlignment = Alignment.Center) {
                            FilledIconButton(onClick = ::toggle, modifier = Modifier.size(72.dp)) {
                                Icon(if (ended) Icons.Rounded.Replay else if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (ended) "Play again" else if (playing) "Pause" else "Play", Modifier.size(40.dp))
                            }
                            if (state == Player.STATE_BUFFERING) CircularProgressIndicator(Modifier.size(84.dp), color = Color.White)
                        }
                        IconButton(onClick = { skip(SKIP_MS) }, modifier = Modifier.size(56.dp)) { Icon(Icons.Rounded.Forward10, "Forward 10 seconds", Modifier.size(36.dp), tint = Color.White) }
                    }
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp)) {
                        val at = scrubbing?.let { (it * length).toLong() } ?: position
                        if (length > 0) {
                            val spoken = "${clock(at)} / ${clock(length)}"
                            val name = AppLanguage.text("Position in the video")
                            Slider(
                                value = scrubbing ?: (position.toFloat() / length).coerceIn(0f, 1f),
                                onValueChange = { scrubbing = it },
                                onValueChangeFinished = { scrubbing?.let { player.seekTo((it * length).toLong()); position = (it * length).toLong() }; scrubbing = null; touched++ },
                                colors = SliderDefaults.colors(inactiveTrackColor = Color.White.copy(alpha = .3f)),
                                modifier = Modifier.semantics { contentDescription = name; stateDescription = spoken },
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (length > 0) "${clock(at)} / ${clock(length)}" else clock(at), localise = false, color = Color.White, style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.weight(1f))
                            Tool(if (silent) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (silent) "Unmute" else "Mute") { silent = !silent; if (!media.loop) muted = silent; touched++ }
                            if (tracks.containsType(C.TRACK_TYPE_TEXT)) Tool(if (captions) Icons.Rounded.ClosedCaption else Icons.Rounded.ClosedCaptionDisabled, if (captions) "Turn off captions" else "Turn on captions") { captions = !captions; touched++ }
                            Box {
                                Tool(Icons.Rounded.Settings, "Speed and quality") { menu = true }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    PlayerMenu(player, tracks, speed, onSpeed = { speed = it; menu = false }, onDone = { menu = false })
                                }
                            }
                            if (!media.audio && activity != null) Tool(Icons.Rounded.ScreenRotation, "Turn the screen") {
                                val wide = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                                activity.requestedOrientation = if (wide) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                touched++
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, label, tint = Color.White) }
}

@Composable
private fun PlayerMenu(player: ExoPlayer, tracks: Tracks, speed: Float, onSpeed: (Float) -> Unit, onDone: () -> Unit) {
    @Composable
    fun choice(label: String, selected: Boolean, localise: Boolean = false, onClick: () -> Unit) = DropdownMenuItem(
        text = { Text(label, localise = localise, fontWeight = if (selected) FontWeight.Bold else null) },
        trailingIcon = if (selected) { { Icon(Icons.Rounded.Check, "Selected") } } else null, onClick = onClick,
    )
    MenuHeading("Speed")
    listOf(.5f, 1f, 1.25f, 1.5f, 2f).forEach { s -> choice((if (s % 1f == 0f) "${s.toInt()}" else "$s") + "×", s == speed) { onSpeed(s) } }
    // The sizes this video comes in; most of Bluesky's have two or three.
    val group = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO } ?: return
    val sizes = (0 until group.length).filter { group.isTrackSupported(it) }.map { it to group.getTrackFormat(it) }
        .filter { it.second.height > 0 }.sortedByDescending { it.second.height }.distinctBy { it.second.height }
    if (sizes.size < 2) return
    val chosen = player.trackSelectionParameters.overrides[group.mediaTrackGroup]?.trackIndices?.firstOrNull()
    fun choose(track: Int?) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .apply { if (track != null) setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, track)) }.build()
        onDone()
    }
    HorizontalDivider()
    MenuHeading("Quality")
    choice("Automatic", chosen == null, localise = true) { choose(null) }
    sizes.forEach { (track, format) -> choice("${minOf(format.height, format.width.takeIf { it > 0 } ?: format.height)}p", chosen == track) { choose(track) } }
}

@Composable
private fun MenuHeading(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
}

private fun player(context: Context, media: PlayableMedia): ExoPlayer {
    val connection = context.getSystemService(ConnectivityManager::class.java)
    val saver = connection.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    return ExoPlayer.Builder(context).build().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        setHandleAudioBecomingNoisy(true)
        val height = if (saver) 360 else if (connection.isActiveNetworkMetered) 720 else Int.MAX_VALUE
        trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, height).build()
        repeatMode = if (media.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        media.source(connection.isActiveNetworkMetered, saver)?.let {
            setMediaItem(MediaItem.Builder().setUri(it.url).setMimeType(it.mimeType).build())
            prepare()
            playWhenReady = true
        }
    }
}
