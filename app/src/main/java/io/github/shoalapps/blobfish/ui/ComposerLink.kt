package io.github.shoalapps.blobfish.ui

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import io.github.shoalapps.blobfish.data.DraftCard
import io.github.shoalapps.blobfish.data.LinkAttachment
import io.github.shoalapps.blobfish.data.LinkCard
import kotlinx.coroutines.CancellationException
import java.io.File

/** What another app shared into CuttleFeed, to start a post with. */
class Shared(val text: String, val pictures: List<Uri>, val video: Uri?) {
    val empty get() = text.isBlank() && pictures.isEmpty() && video == null

    companion object {
        /** Null when [intent] isn't about sharing. */
        fun from(context: Context, intent: Intent?): Shared? {
            val several = intent?.action == Intent.ACTION_SEND_MULTIPLE
            if (intent == null || intent.action != Intent.ACTION_SEND && !several) return null
            // Anything can be in here: another app wrote it.
            return runCatching {
                val files = (if (several) IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                    else listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)))
                    // Never a path or CuttleFeed's own files: another app could name private ones, to have them posted.
                    .filter { it.scheme == ContentResolver.SCHEME_CONTENT && it.authority?.contains(context.packageName) == false }
                val video = files.firstOrNull { (context.contentResolver.getType(it) ?: intent.type).orEmpty().startsWith("video/") }
                val words = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                    .ifEmpty { if (files.isEmpty()) intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty() else "" }
                Shared(words.take(10_000), if (video == null) files.take(4) else emptyList(), video)
            }.getOrDefault(Shared("", emptyList(), null))
        }
    }
}

/** Gets the preview ready to post. Without its picture if that can't be fetched: the link matters more. */
internal suspend fun sendCard(context: Context, card: DraftCard): LinkAttachment {
    val file = File(context.cacheDir, "link-${java.util.UUID.randomUUID()}")
    val thumb = try {
        card.picture?.takeIf { Graph.links.picture(it, file) }?.let { uploadImage(context, Uri.fromFile(file), 1200).first }
    } catch (e: CancellationException) { throw e
    } catch (_: Exception) { null } finally { file.delete() }
    return LinkAttachment(card.uri, card.title, card.description, thumb)
}

/** The link's preview in the composer, as it will look in the post. */
@Composable
internal fun ComposerCard(card: DraftCard, enabled: Boolean, onRemove: () -> Unit) {
    Box(Modifier.padding(top = 12.dp)) {
        LinkCardView(LinkCard(card.uri, card.title, card.description, card.picture), Modifier)
        IconButton(enabled = enabled, onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f))) {
            Icon(Icons.Rounded.Close, "Remove link preview", tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun FindingCard() {
    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        Text("Getting a preview of the link…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
    }
}
