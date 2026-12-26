package io.github.shoalapps.blobfish.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.shoalapps.blobfish.AppLanguage
import io.github.shoalapps.blobfish.data.BlueskyText
import io.github.shoalapps.blobfish.data.DraftPart
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text

/** Another post of the thread being written. Tap it to carry on with that one. */
@Composable
internal fun ComposerPart(part: DraftPart, number: Int, enabled: Boolean, onEdit: () -> Unit, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clip(shape).clickable(enabled = enabled, onClickLabel = AppLanguage.text("Edit"), onClick = onEdit)) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$number", localise = false, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (part.text.isNotBlank()) Text(part.text, localise = false, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val extra = when {
                    part.video != null -> "1 video"
                    part.pictures.size == 1 -> "1 picture"
                    part.pictures.isNotEmpty() -> "${part.pictures.size} pictures"
                    part.text.isBlank() && part.card == null -> "Quote"
                    else -> null
                }
                if (extra != null) Text(extra, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else part.card?.let { Text(it.title, localise = false, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (!BlueskyText.post.accepts(part.text)) Text("Too long. Shorten it to continue.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            IconButton(enabled = enabled, onClick = onRemove) { Icon(Icons.Rounded.Close, "Remove post $number") }
        }
    }
}
