package io.github.shoalapps.blobfish.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.blobfish.data.PlayableMedia

/** Streams are prepared only after a tap. No feed autoplay, prefetch or hidden audio. */
@Composable
fun PlayableMediaCard(media: PlayableMedia, originalUrl: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val play = { VideoActivity.play(context, media, originalUrl) }
    Box(modifier.fillMaxWidth().aspectRatio(if (media.audio) 3f else (media.aspect ?: (16f / 9)).coerceIn(.6f, 3f))
        .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .clickable(onClick = play).testTag("post-playable-media"), contentAlignment = Alignment.Center) {
        media.thumbnail?.let { AsyncImage(it, media.alt.ifBlank { null }, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        FilledIconButton(onClick = play, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Rounded.PlayArrow, if (media.audio) "Play audio" else "Play video", Modifier.size(32.dp))
        }
    }
}
