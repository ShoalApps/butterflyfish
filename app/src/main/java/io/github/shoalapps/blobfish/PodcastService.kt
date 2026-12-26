@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package io.github.shoalapps.blobfish

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** Where you stopped in each episode, so it carries on from there. Kept on the phone only. */
class PodcastPlaces(context: Context) {
    private val prefs = context.getSharedPreferences("podcasts", Context.MODE_PRIVATE)

    operator fun get(key: String): Long = prefs.getLong(key, 0)

    /** The very start and the last few seconds count as not started and finished. */
    fun save(key: String, at: Long, length: Long) {
        val edit = prefs.edit()
        if (at < 5_000 || (length > 0 && at > length - 10_000)) edit.remove(key) else edit.putLong(key, at)
        edit.apply()
    }

    /** How fast you like to listen. */
    var speed: Float
        get() = prefs.getFloat(SPEED, 1f)
        set(times) { prefs.edit().putFloat(SPEED, times).apply() }

    /** Forgets episodes that have left their feeds. */
    fun keepOnly(keys: Set<String>) {
        val gone = prefs.all.keys - keys - SPEED
        if (gone.isNotEmpty()) prefs.edit().apply { gone.forEach(::remove) }.apply()
    }

    private companion object { const val SPEED = "speed" }
}

/** Plays podcast episodes, with the app closed or the screen off too. Android shows its controls in the notifications. */
class PodcastService : MediaSessionService() {
    private var session: MediaSession? = null
    private val places by lazy { PodcastPlaces(this) }
    private val clock = Handler(Looper.getMainLooper())
    private val remember = object : Runnable {
        override fun run() {
            session?.player?.let { if (it.isPlaying) save(it) }
            clock.postDelayed(this, 10_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                clock.removeCallbacks(remember)
                if (isPlaying) clock.postDelayed(remember, 10_000) else save(player)
            }
        })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(object : MediaSession.Callback {
            // An item loses its address on the way here, except in this place.
            override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
                Futures.immediateFuture(mediaItems.map { it.buildUpon().setUri(it.requestMetadata.mediaUri).build() }.toMutableList())
        }).build()
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_stat_cuttle) })
    }

    private fun save(player: Player) {
        val key = player.currentMediaItem?.mediaId ?: return
        places.save(key, player.currentPosition, player.duration.takeIf { it != C.TIME_UNSET } ?: 0)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        clock.removeCallbacks(remember)
        session?.run { save(player); player.release(); release() }
        session = null
        super.onDestroy()
    }
}
