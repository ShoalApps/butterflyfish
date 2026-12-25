package io.github.shoalapps.blobfish.ui

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import io.github.shoalapps.blobfish.AppLanguage
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.PlayableMedia
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.lang.ref.WeakReference

/** What the player needs from the window it's in. */
internal interface VideoWindow {
    /** Android's small floating window (picture-in-picture), with no room for controls. */
    val small: Boolean
    val canShrink: Boolean
    var toggle: () -> Unit
    fun shrink()
    /** [shrinks]: whether leaving the app now should shrink the video rather than stop it. */
    fun playing(shrinks: Boolean, playing: Boolean)
}

/** A video on its own, apart from the rest of the app, so it can shrink to a corner while you read on. */
internal class VideoActivity : ComponentActivity(), VideoWindow {
    override var small by mutableStateOf(false)
    override val canShrink by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }
    override var toggle: () -> Unit = {}
    private var shrinks = false
    private var isPlaying = true
    private var shape = Rational(16, 9)
    private val taps = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = toggle() }

    override fun attachBaseContext(base: Context) { super.attachBaseContext(AppLanguage.wrap(base)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val media = intent.getStringExtra(MEDIA)?.let { runCatching { Json.decodeFromString<PlayableMedia>(it) }.getOrNull() }
        if (media == null) { finish(); return }
        // One at a time: a new video takes the place of the one in the corner.
        open?.get()?.takeIf { it !== this }?.finish()
        open = WeakReference(this)
        // Android refuses shapes narrower or wider than these.
        media.aspect?.takeIf { it > 0 }?.let { shape = Rational((it.coerceIn(.42f, 2.38f) * 1000).toInt(), 1000) }
        ContextCompat.registerReceiver(this, taps, IntentFilter(TOGGLE), ContextCompat.RECEIVER_NOT_EXPORTED)
        listening = true
        enableEdgeToEdge()
        setContent {
            val settings by Graph.store.settings.collectAsState()
            SocialTheme(settings) { VideoPlayer(media, intent.getStringExtra(URL).orEmpty(), this, ::finish) }
        }
    }

    private var listening = false

    override fun onDestroy() {
        if (listening) unregisterReceiver(taps)
        super.onDestroy()
    }

    override fun playing(shrinks: Boolean, playing: Boolean) {
        this.shrinks = shrinks
        isPlaying = playing
        if (canShrink) runCatching { setPictureInPictureParams(params()) }
    }

    private fun params(): PictureInPictureParams {
        val label = AppLanguage.translate(if (isPlaying) "Pause" else "Play")
        val tap = PendingIntent.getBroadcast(this, 0, Intent(TOGGLE).setPackage(packageName), PendingIntent.FLAG_IMMUTABLE)
        val icon = Icon.createWithResource(this, if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
        return PictureInPictureParams.Builder().setAspectRatio(shape).setActions(listOf(RemoteAction(icon, label, label, tap)))
            .apply { if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(shrinks) }.build()
    }

    // Turned off for this app in Android's settings, it throws or does nothing: the video just stays as it is.
    override fun shrink() { runCatching { enterPictureInPictureMode(params()) } }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12 and later do this by themselves (setAutoEnterEnabled).
        if (Build.VERSION.SDK_INT < 31 && canShrink && shrinks) shrink()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        small = isInPictureInPictureMode
        // The small window was closed, rather than made big again.
        if (!isInPictureInPictureMode && lifecycle.currentState == Lifecycle.State.CREATED) finish()
    }

    companion object {
        private const val MEDIA = "media"
        private const val URL = "url"
        private const val TOGGLE = "io.github.shoalapps.blobfish.TOGGLE_VIDEO"
        private var open: WeakReference<VideoActivity>? = null

        fun play(context: Context, media: PlayableMedia, originalUrl: String) =
            context.startActivity(Intent(context, VideoActivity::class.java).putExtra(MEDIA, Json.encodeToString(media)).putExtra(URL, originalUrl))
    }
}
