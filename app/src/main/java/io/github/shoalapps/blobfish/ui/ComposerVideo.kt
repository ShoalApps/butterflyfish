@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package io.github.shoalapps.blobfish.ui

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.DraftVideo
import io.github.shoalapps.blobfish.data.VideoAttachment
import io.github.shoalapps.blobfish.data.VideoRules
import io.github.shoalapps.blobfish.data.VideoService
import io.github.shoalapps.blobfish.data.uploadVideo
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** How far sending a video has got: what's happening, and how much of that is done (null when nobody knows). */
internal data class VideoStep(val says: String, val done: Float?)

/** What a chosen video is, before it's copied. Fails with a reason when Bluesky wouldn't take it. */
internal suspend fun readVideo(context: Context, uri: Uri): DraftVideo = withContext(Dispatchers.IO) {
    val about = MediaMetadataRetriever()
    try {
        about.setDataSource(context, uri)
        fun number(key: Int) = about.extractMetadata(key)?.toLongOrNull() ?: 0
        val ms = number(MediaMetadataRetriever.METADATA_KEY_DURATION)
        if (ms > VideoRules.LONGEST_MS) throw IllegalArgumentException("Bluesky takes videos up to 10 minutes long. Trim this one first.")
        val w = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
        val h = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
        val onItsSide = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0L
        val mime = context.contentResolver.getType(uri) ?: about.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: "video/mp4"
        DraftVideo("", mime, if (onItsSide) h else w, if (onItsSide) w else h, ms)
    } catch (e: IllegalArgumentException) { throw e
    } catch (e: RuntimeException) { throw IllegalArgumentException("This video couldn't be read. Try another one.", e)
    } finally { runCatching { about.release() } }
}

/** Uploads the draft's video, made smaller first if it needs it. Leaves the draft's own copy alone. */
internal suspend fun sendVideo(context: Context, video: DraftVideo, onStep: (VideoStep) -> Unit): VideoAttachment {
    val original = File(java.net.URI(video.uri))
    val plan = VideoRules.smaller(video.mime, original.length(), video.ms)
    var smaller: File? = null
    try {
        if (plan != null) {
            val out = File(context.cacheDir, "video-to-send.mp4")
            smaller = out
            onStep(VideoStep("Making the video smaller…", null))
            try {
                makeSmaller(context, original, out, plan, minOf(video.width, video.height)) { onStep(VideoStep("Making the video smaller…", it)) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                // Some phones can't redo some videos. It may still do as it is.
                if (!VideoRules.sendable(video.mime, original.length())) throw IllegalStateException("This phone couldn't make the video small enough for Bluesky. Try a shorter one.", e)
                smaller = null
            }
        }
        val file = smaller ?: original
        val mime = if (smaller != null) "video/mp4" else video.mime
        if (!VideoRules.sendable(mime, file.length())) throw IllegalStateException("This video is too big for Bluesky. Try a shorter one.")
        onStep(VideoStep("Uploading the video…", 0f))
        val blob = Graph.atp.uploadVideo(VideoService(Graph.http), file, mime,
            onUploaded = { onStep(VideoStep("Uploading the video…", it)) },
            onReady = { onStep(VideoStep("Bluesky is getting the video ready…", it.takeIf { done -> done > 0 })) })
        return VideoAttachment(blob, video.alt, video.width, video.height)
    } finally { File(context.cacheDir, "video-to-send.mp4").delete() }
}

private suspend fun makeSmaller(context: Context, from: File, to: File, plan: VideoRules.Smaller, shortSide: Int, onProgress: (Float) -> Unit) = withContext(Dispatchers.Main) {
    to.delete()
    val finished = CompletableDeferred<Unit>()
    val transformer = Transformer.Builder(context.applicationContext)
        .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
        .setEncoderFactory(DefaultEncoderFactory.Builder(context.applicationContext)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(plan.bitrate).build()).build())
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) { finished.complete(Unit) }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { finished.completeExceptionally(exportException) }
        }).build()
    val effects = if (shortSide > plan.shortSide) listOf(Presentation.createForShortSide(plan.shortSide)) else emptyList()
    val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(from))).setEffects(Effects(emptyList(), effects)).build()
    // Newer phones film in HDR, which looks washed out where it isn't expected.
    transformer.start(Composition.Builder(EditedMediaItemSequence.withAudioAndVideoFrom(listOf(item)))
        .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build(), to.path)
    try {
        val progress = ProgressHolder()
        while (!finished.isCompleted) {
            if (transformer.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(progress.progress / 100f)
            delay(300)
        }
        finished.await()
    } finally { if (!finished.isCompleted) transformer.cancel() }
}

/** The chosen video in the composer: its first picture, a way to describe it and one to take it off. */
@Composable
internal fun ComposerVideo(video: DraftVideo, enabled: Boolean, onDescribe: () -> Unit, onRemove: () -> Unit) {
    val context = LocalContext.current
    val still by produceState<Bitmap?>(null, video.uri) {
        value = withContext(Dispatchers.IO) {
            val about = MediaMetadataRetriever()
            runCatching {
                about.setDataSource(context, Uri.parse(video.uri))
                about.getFrameAtTime(0)?.let { full ->
                    val scale = 480f / maxOf(full.width, full.height)
                    if (scale < 1f) Bitmap.createScaledBitmap(full, (full.width * scale).toInt().coerceAtLeast(1), (full.height * scale).toInt().coerceAtLeast(1), true) else full
                }
            }.getOrNull().also { runCatching { about.release() } }
        }
    }
    Box(Modifier.padding(top = 12.dp).size(144.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
        still?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Icon(Icons.Rounded.PlayArrow, "Video", Modifier.align(Alignment.Center).size(40.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)), tint = Color.White)
        IconButton(enabled = enabled, onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd).size(28.dp).padding(2.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f))) {
            Icon(Icons.Rounded.Close, "Remove", tint = Color.White, modifier = Modifier.size(16.dp))
        }
        Text(
            if (video.alt.isBlank()) "+ALT" else "ALT ✓", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = .6f)).clickable(enabled = enabled, onClick = onDescribe).padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Text("%d:%02d".format(video.ms / 60_000, video.ms / 1000 % 60), localise = false, color = Color.White, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = .6f)).padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

/** What sending the video is up to. The phone stays awake for it. */
@Composable
internal fun VideoProgress(step: VideoStep) {
    val view = LocalView.current
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(step.says, style = MaterialTheme.typography.bodyMedium)
        if (step.done == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        else LinearProgressIndicator(progress = { step.done }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    }
}
