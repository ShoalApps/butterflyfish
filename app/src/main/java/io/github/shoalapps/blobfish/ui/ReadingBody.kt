package io.github.shoalapps.blobfish.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.shoalapps.blobfish.data.Image
import io.github.shoalapps.blobfish.data.ReadingBlock
import io.github.shoalapps.blobfish.data.TextStyleKind
import io.github.shoalapps.common.ui.LocalisedText as Text

/** An article, or a Lemmy post or comment, laid out for reading. [onLink] opens a web address. */
@Composable
fun ReadingBody(blocks: List<ReadingBlock>, onLink: (String) -> Unit, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyLarge, scale: Float = 1f) {
    val pictures = remember(blocks) { blocks.filterIsInstance<ReadingBlock.Picture>() }
    var viewing by remember(blocks) { mutableStateOf<Int?>(null) }
    viewing?.let { at -> ImageViewer(pictures.map { Image(it.url, it.url, it.alt, null) }, at) { viewing = null } }
    val body = if (scale == 1f) style else style.copy(fontSize = style.fontSize * scale, lineHeight = style.lineHeight * scale)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        blocks.forEach { block ->
            when (block) {
                is ReadingBlock.Words -> Words(block, body, scale, onLink)
                is ReadingBlock.Code -> Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    Text(block.text, localise = false, softWrap = false, style = body.copy(fontFamily = FontFamily.Monospace, fontSize = body.fontSize * .85f), modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp))
                }
                is ReadingBlock.Picture -> AsyncImage(
                    block.url, block.alt.ifBlank { null }, contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp, max = 640.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { if (block.link != null) onLink(block.link) else viewing = pictures.indexOf(block).coerceAtLeast(0) },
                )
                ReadingBlock.Rule -> HorizontalDivider(Modifier.padding(vertical = 4.dp))
            }
        }
    }
}

@Composable
private fun Words(block: ReadingBlock.Words, body: TextStyle, scale: Float, onLink: (String) -> Unit) {
    val link = MaterialTheme.colorScheme.primary
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerHighest
    val bar = MaterialTheme.colorScheme.outlineVariant
    val text = remember(block, link, codeBackground) {
        buildAnnotatedString {
            append(block.text)
            block.spans.forEach { s ->
                when (s.style) {
                    TextStyleKind.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), s.start, s.end)
                    TextStyleKind.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s.start, s.end)
                    TextStyleKind.STRIKE -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), s.start, s.end)
                    TextStyleKind.CODE -> addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground), s.start, s.end)
                    null -> Unit
                }
                s.link?.let { url -> addLink(LinkAnnotation.Clickable("link", TextLinkStyles(SpanStyle(color = link))) { onLink(url) }, s.start, s.end) }
            }
        }
    }
    val heading = when (block.heading) {
        0 -> null
        1 -> MaterialTheme.typography.headlineSmall
        2 -> MaterialTheme.typography.titleLarge
        else -> MaterialTheme.typography.titleMedium
    }
    val look = heading?.copy(fontWeight = FontWeight.Bold, fontSize = heading.fontSize * scale, lineHeight = heading.lineHeight * scale) ?: body
    Row(
        Modifier.fillMaxWidth()
            .drawBehind { repeat(minOf(block.quote, 4)) { i -> drawRect(bar, Offset((i * 12).dp.toPx(), 0f), Size(3.dp.toPx(), size.height)) } }
            .padding(start = (minOf(block.quote, 4) * 12 + maxOf(0, minOf(block.indent, 6) - 1) * 16).dp),
    ) {
        if (block.marker != null) Box(Modifier.widthIn(min = 24.dp)) { Text(block.marker, localise = false, style = look, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Text(text, style = look, color = if (block.quote > 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}
