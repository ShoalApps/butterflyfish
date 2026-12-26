@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.blobfish.ui

import io.github.shoalapps.common.expressive.*

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import io.github.shoalapps.common.ui.LocalisedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.withStyle
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.animation.core.animateFloat
import androidx.compose.material.icons.rounded.Check
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import io.github.shoalapps.blobfish.data.Moderation
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.Author
import io.github.shoalapps.blobfish.data.Post
import io.github.shoalapps.blobfish.data.RichText
import io.github.shoalapps.blobfish.data.compact
import io.github.shoalapps.blobfish.data.shortAgo
import io.github.shoalapps.blobfish.data.webUrl
import kotlinx.coroutines.launch

/** Where links inside posts lead. */
class Nav(
    val post: (String) -> Unit,
    val profile: (String) -> Unit,
    val tag: (String) -> Unit,
    val reply: (Post) -> Unit,
    /** "followers" or "follows" for an account. */
    val people: (String, String) -> Unit = { _, _ -> },
    val editProfile: () -> Unit = {},
    /** Opens the composer with this post quoted. */
    val quote: (Post) -> Unit = {},
    /** "likes", "reposts" or "quotes" of a post, by its URI. */
    val engagement: (String, String) -> Unit = { _, _ -> },
    /** Opens search with this already typed in. */
    val search: (String) -> Unit = {},
    /** Previews a feed or list, by its at:// address. */
    val feed: (String) -> Unit = {},
    /** An RSS article, by its key. */
    val article: (String) -> Unit = {},
    /** Everything from one RSS feed, by its address. */
    val rssFeed: (String) -> Unit = {},
    val lemmyPost: (Long) -> Unit = {},
    /** Part of a Lemmy post's comments: the post, the comment to start from, and the one to point out. */
    val lemmyComment: (Long, Long, Long) -> Unit = { _, _, _ -> },
    /** A Lemmy community, as name@server. */
    val lemmyCommunity: (String) -> Unit = {},
    /** Writes a Lemmy post: to a community, as name@server, or to one you choose there. */
    val lemmyWrite: (String?) -> Unit = {},
    /** The Feeds screen, on one of its tabs: "rss" or "lemmy". */
    val sources: (String) -> Unit = {},
    /** Your direct messages. */
    val messages: () -> Unit = {},
    /** One conversation, by its id. */
    val chat: (String) -> Unit = {},
    /** The conversation with one account, by its did. */
    val message: (String) -> Unit = {},
    /** Videos to swipe through, full screen. */
    val videos: () -> Unit = {},
)

fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

fun openLink(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

@Composable
fun Avatar(url: String?, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        if (url == null) Icon(Icons.Rounded.AccountCircle, null, Modifier.fillMaxSize(), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        else AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** Text with mu's formatting: facets, inline code and highlighted fences. Like mu, quotes and bios pass code = false. */
@Composable
fun RichTextView(text: String, facets: List<RichText.Facet>, nav: Nav, maxLines: Int = Int.MAX_VALUE, large: Boolean = false, code: Boolean = true, scale: Float = 1f) {
    val markdown = code && Graph.store.settings.collectAsState().value.richFormatting
    val blocks = remember(text, facets, markdown) { RichText.parse(text, facets, markdown) }
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { b ->
            when (b) {
                is RichText.Paragraph -> {
                    val annotated = remember(b, linkColor, codeBg, scale) {
                        buildAnnotatedString {
                            append(b.text)
                            for (s in b.spans) when (s) {
                                is RichText.InlineCode -> addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg, fontSize = 14.sp * scale), s.start, s.end)
                                is RichText.Link -> addLink(LinkAnnotation.Url(s.uri, TextLinkStyles(SpanStyle(color = linkColor))), s.start, s.end)
                                is RichText.Mention -> addLink(LinkAnnotation.Clickable("m", TextLinkStyles(SpanStyle(color = linkColor))) { nav.profile(s.did) }, s.start, s.end)
                                is RichText.Tag -> addLink(LinkAnnotation.Clickable("t", TextLinkStyles(SpanStyle(color = linkColor))) { nav.tag(s.tag) }, s.start, s.end)
                            }
                        }
                    }
                    val body = if (large) MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp) else MaterialTheme.typography.bodyLarge
                    Text(annotated, style = if (scale == 1f) body else body.copy(fontSize = body.fontSize * scale, lineHeight = body.lineHeight * scale), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
                }
                is RichText.Code -> CodeBlock(b, context, scale)
            }
        }
    }
}

@Composable
private fun CodeBlock(b: RichText.Code, context: Context, scale: Float) {
    val keyword = MaterialTheme.colorScheme.primary
    val string = MaterialTheme.colorScheme.tertiary
    val number = MaterialTheme.colorScheme.secondary
    val comment = MaterialTheme.colorScheme.outline
    val highlighted = remember(b, keyword, string, number, comment) {
        buildAnnotatedString {
            append(b.code)
            RichText.highlight(b.code).forEach { h ->
                addStyle(
                    when (h.token) {
                        RichText.Token.KEYWORD -> SpanStyle(color = keyword, fontWeight = FontWeight.SemiBold)
                        RichText.Token.STRING -> SpanStyle(color = string)
                        RichText.Token.NUMBER -> SpanStyle(color = number)
                        RichText.Token.COMMENT -> SpanStyle(color = comment, fontStyle = FontStyle.Italic)
                    },
                    h.start, h.end,
                )
            }
        }
    }
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
        Box {
            // Like mu, long lines wrap rather than scroll sideways. The copy button is ours.
            Text(
                highlighted,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp * scale,
                lineHeight = 19.sp * scale,
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 44.dp, top = 12.dp, bottom = 12.dp),
            )
            IconButton(
                onClick = {
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("code", b.code))
                    toast(context, "Code copied")
                },
                modifier = Modifier.align(Alignment.TopEnd),
            ) { Icon(Icons.Rounded.ContentCopy, "Copy code", Modifier.size(18.dp)) }
        }
    }
}

@Composable
fun PostCard(
    post: Post,
    nav: Nav,
    modifier: Modifier = Modifier,
    repostedBy: Author? = null,
    replyTo: Author? = null,
    big: Boolean = false,
    /** Pinned to the top of a profile: says so above the post, with a pin. */
    pinned: Boolean = false,
    /** Bluesky's thread line, joining this post's avatar to the post above and/or below. */
    lineAbove: Boolean = false,
    lineBelow: Boolean = false,
) {
    val deletedPosts by Graph.store.deletedPosts.collectAsState()
    if (post.uri in deletedPosts) {
        return
    }

    val prefs by Graph.store.moderation.collectAsState()
    val signedIn = Graph.store.session.collectAsState().value != null
    val decision = remember(post, prefs, signedIn) { Moderation.decide(post, prefs, signedIn) }
    var revealed by remember(post.uri) { mutableStateOf(false) }
    if (decision is Moderation.Decision.Hide) return
    val covered = decision is Moderation.Decision.Warn && !revealed
    val blurMedia = decision is Moderation.Decision.BlurMedia && !revealed
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    Column(
        modifier.fillMaxWidth().clickable(enabled = !big && !covered) { nav.post(post.uri) }
            .drawBehind {
                // Centre of the 40dp avatar, 16dp in; the avatar spans 12dp to 52dp from the top.
                val x = 36.dp.toPx()
                val w = 2.dp.toPx()
                if (lineAbove) drawRect(lineColor, Offset(x - w / 2, 0f), Size(w, 10.dp.toPx()))
                if (lineBelow) drawRect(lineColor, Offset(x - w / 2, 54.dp.toPx()), Size(w, size.height - 54.dp.toPx()))
            }
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = if (lineBelow) 4.dp else 12.dp),
    ) {
        if (pinned) {
            Row(Modifier.padding(start = 46.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PushPin, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Pinned", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
            }
        }
        repostedBy?.let {
            Row(Modifier.padding(start = 46.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Repeat, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Reposted by ${it.name}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
            }
        }
        Row {
            Avatar(post.author.avatar, if (big) 48.dp else 40.dp, Modifier.clickable { nav.profile(post.author.did) })
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(post.author.name, localise = false, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(2f, fill = false))
                    VerifiedBadge(post.author, 15.dp)
                    HandleAndTime(post.author, post.createdAt, MaterialTheme.typography.bodyMedium)
                }
                replyTo?.let {
                    // Bluesky's reply line: a small arrow and the name, under the author's name.
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 1.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.Reply, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Reply to ${it.name}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp))
                    }
                }
                if (covered) {
                    ContentCover((decision as Moderation.Decision.Warn).reason, Modifier.padding(top = 8.dp)) { revealed = true }
                    Actions(post, nav)
                    return@Column
                }
                if (post.text.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    RichTextView(post.text, post.facets, nav, scale = postTextScale())
                }
                if (blurMedia && (post.hasMedia)) {
                    ContentCover((decision as Moderation.Decision.BlurMedia).reason, Modifier.padding(top = 10.dp), media = true) { revealed = true }
                } else {
                    PostMedia(post, Modifier.padding(top = 10.dp))
                    post.card?.let { LinkCardView(it, Modifier.padding(top = 10.dp)) }
                }
                PostQuote(post, nav, Modifier.padding(top = 10.dp))
                CompatibilityNote(post)
                Actions(post, nav)
            }
        }
    }
    if (!lineBelow) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
}

/**
 * Bluesky's verification badges, drawn the Material 3 Expressive way: a tick on a softly scalloped
 * shape that slowly turns, with a little pop when it first appears. Verified accounts get a cookie
 * shape, trusted verifiers (Bluesky, news organisations) a burst, echoing Bluesky's own two badges.
 * Only the drawing animates, so long lists stay smooth; with animations off it stands still.
 */
@Composable
fun VerifiedBadge(author: Author, size: androidx.compose.ui.unit.Dp) {
    if (!author.verifier && !author.verified) return
    val verifier = author.verifier
    val shape = remember(verifier) { PolygonShape(if (verifier) MaterialShapes.SoftBurst else MaterialShapes.Cookie9Sided) }
    val spin = androidx.compose.animation.core.rememberInfiniteTransition(label = "badge")
    // Read only while drawing (graphicsLayer), so turning never recomposes the post.
    val turn = spin.animateFloat(
        0f, 360f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(if (verifier) 14_000 else 20_000, easing = androidx.compose.animation.core.LinearEasing)),
        label = "turn",
    )
    val pop = remember { androidx.compose.animation.core.Animatable(0.6f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 500f)) }
    Box(
        Modifier.padding(start = 3.dp).size(size)
            .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
            .semantics { contentDescription = if (verifier) "Trusted verifier" else "Verified" },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().graphicsLayer { rotationZ = turn.value }.background(Color(0xFF1083FE), shape))
        Icon(Icons.Rounded.Check, null, Modifier.fillMaxSize(0.7f), tint = Color.White)
    }
}

/**
 * The post a thread is about, laid out like Bluesky: author at the top, larger text across the full
 * width, the full date, then counts and actions between dividers.
 */
@Composable
fun AnchorPost(post: Post, nav: Nav, lineAbove: Boolean) {
    val deletedPosts by Graph.store.deletedPosts.collectAsState()
    if (post.uri in deletedPosts) {
        Text("Post deleted")
        return
    }

    val lineColor = MaterialTheme.colorScheme.outlineVariant
    val prefs by Graph.store.moderation.collectAsState()
    val signedIn = Graph.store.session.collectAsState().value != null
    val decision = remember(post, prefs, signedIn) { Moderation.decide(post, prefs, signedIn) }
    var revealed by remember(post.uri) { mutableStateOf(false) }
    if (decision is Moderation.Decision.Hide) {
        // The post this screen is about: say why it's gone rather than leave a gap above the replies.
        if (prefs.relations.blocking(post.author)) Text("You've blocked this account", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Column(
        Modifier.fillMaxWidth()
            .drawBehind { if (lineAbove) drawRect(lineColor, Offset(36.dp.toPx() - 1.dp.toPx(), 0f), Size(2.dp.toPx(), 10.dp.toPx())) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(post.author.avatar, 40.dp, Modifier.clickable { nav.profile(post.author.did) })
            Column(Modifier.padding(start = 12.dp).weight(1f).clickable { nav.profile(post.author.did) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(post.author.name, localise = false, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    VerifiedBadge(post.author, 16.dp)
                }
                if (post.author.named) Text("@${post.author.handle}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        if (decision is Moderation.Decision.Warn && !revealed) {
            ContentCover(decision.reason, Modifier.padding(top = 12.dp)) { revealed = true }
        } else {
            if (post.text.isNotBlank()) {
                Box(Modifier.padding(top = 12.dp)) {
                    RichTextView(post.text, post.facets, nav, large = true, scale = postTextScale())
                }
            }
            if (decision is Moderation.Decision.BlurMedia && !revealed && (post.hasMedia)) {
                ContentCover(decision.reason, Modifier.padding(top = 12.dp), media = true) { revealed = true }
            } else {
                PostMedia(post, Modifier.padding(top = 12.dp))
                post.card?.let { LinkCardView(it, Modifier.padding(top = 12.dp)) }
            }
            PostQuote(post, nav, Modifier.padding(top = 12.dp))
            CompatibilityNote(post)
        }
        Text(
            post.createdAt?.let { fullDate(it) }.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 12.dp),
        )
        HorizontalDivider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
        // Counts, like "12 reposts  3 quotes  45 likes".
        val counts = listOf(post.repostCount to "repost", post.quoteCount to "quote", post.likeCount to "like").filter { it.first > 0 }
        if (counts.isNotEmpty()) {
            // On Bluesky each count opens the list behind it; the taller tap area takes the row's padding.
            val lists = !io.github.shoalapps.blobfish.data.TwitterParse.isTwitter(post.uri)
            Row(Modifier.padding(vertical = if (lists) 0.dp else 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                counts.forEach { (n, word) ->
                    Text(
                        androidx.compose.ui.text.buildAnnotatedString {
                            withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold)) { append(compact(n)) }
                            append(" " + word + if (n == 1) "" else "s")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = if (lists) Modifier.clip(RoundedCornerShape(6.dp))
                            .clickable(role = androidx.compose.ui.semantics.Role.Button) { nav.engagement(word + "s", post.uri) }
                            .heightIn(min = 48.dp).widthIn(min = 48.dp).wrapContentHeight() else Modifier,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
        }
        Actions(post, nav)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
}

/** Keep an unavailable quote in the same position as an available quote. */
@Composable
fun PostQuote(post: Post, nav: Nav, modifier: Modifier = Modifier) {
    val message = when (post.quoteAvailability) {
        io.github.shoalapps.blobfish.data.QuoteAvailability.DELETED -> "Post deleted"
        io.github.shoalapps.blobfish.data.QuoteAvailability.BLOCKED -> "Blocked"
        io.github.shoalapps.blobfish.data.QuoteAvailability.DETACHED -> "Removed by the quoted author"
        else -> null
    }
    if (message == null) {
        post.quote?.let { QuoteCard(it, nav, modifier) }
    } else {
        Surface(
            shape = RoundedCornerShape(16.dp), color = Color.Transparent,
            modifier = modifier.fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                .testTag("quote-placeholder"),
        ) {
            Text(message, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp))
        }
    }
}

/** A quoted post in a rounded box, with its own moderation. */
@Composable
fun QuoteCard(q: Post, nav: Nav, modifier: Modifier = Modifier) {
    val deletedPosts by Graph.store.deletedPosts.collectAsState()
    if (q.uri in deletedPosts) {
        Text("Quoted post deleted")
        return
    }

    val prefs by Graph.store.moderation.collectAsState()
    val signedIn = Graph.store.session.collectAsState().value != null
    val quoteDecision = remember(q, prefs, signedIn) { Moderation.decide(q, prefs, signedIn) }
    if (quoteDecision is Moderation.Decision.Hide) return
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        modifier = modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).clickable { nav.post(q.uri) },
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(q.author.avatar, 20.dp)
                Text(q.author.name, localise = false, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp).weight(2f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                VerifiedBadge(q.author, 13.dp)
                HandleAndTime(q.author, q.createdAt, MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.height(4.dp))
            if (quoteDecision is Moderation.Decision.Warn) Text("Content warning: ${quoteDecision.reason}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else {
                RichTextView(q.text, q.facets, nav, maxLines = 6, code = false, scale = postTextScale())
                CompatibilityNote(q)
                if (quoteDecision is Moderation.Decision.BlurMedia) Text("Media hidden by content warning", style = MaterialTheme.typography.bodyMedium)
                else {
                    PostMedia(q, Modifier.padding(top = 8.dp))
                    q.card?.let { LinkCardView(it, Modifier.padding(top = 8.dp)) }
                }
            }
        }
    }
}

private fun fullDate(at: java.time.Instant): String =
    java.time.format.DateTimeFormatter.ofPattern("h:mm a · d MMM yyyy").withZone(java.time.ZoneId.systemDefault()).format(at)

@Composable
private fun PostMedia(post: Post, modifier: Modifier) {
    if (post.images.isNotEmpty()) Images(post, modifier)
    post.media.forEach { media -> PlayableMediaCard(media, if (post.uri.startsWith("x:")) "https://x.com/i/status/${post.uri.removePrefix("x:")}" else webUrl(post), modifier) }
}

@Composable
private fun Images(post: Post, modifier: Modifier) {
    val shape = RoundedCornerShape(16.dp)
    val imgs = post.images
    var viewing by remember { mutableStateOf<Int?>(null) }
    viewing?.let { ImageViewer(imgs, it) { viewing = null } }
    if (imgs.size == 1) {
        val i = imgs[0]
        // Tall photos get narrower rather than taller, so a post never grows past 520dp of photo.
        val ratio = (i.aspect ?: 1.5f).coerceIn(.5f, 3f)
        androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) {
            val width = minOf(maxWidth, 520.dp * ratio)
            Box(Modifier.width(width).height(width / ratio).clip(shape)) {
                AsyncImage(
                    model = i.thumb,
                    contentDescription = i.alt.ifBlank { null },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { viewing = 0 }.testTag("post-image"),
                )
                AltBadge(i.alt, Modifier.align(Alignment.BottomStart))
            }
        }
        return
    }
    // Two side by side; three as one large and two stacked; four as a 2×2 grid (read across).
    val columns = when (imgs.size) {
        2 -> listOf(listOf(0), listOf(1))
        3 -> listOf(listOf(0), listOf(1, 2))
        else -> listOf(listOf(0, 2), listOf(1, 3))
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) {
        val height = minOf(maxWidth * (if (imgs.size == 2) .62f else .75f), 400.dp)
        Row(Modifier.fillMaxWidth().height(height).clip(shape), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            columns.forEach { col ->
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    col.forEach { index ->
                        val i = imgs[index]
                        if (!post.uri.startsWith("x:") && index == 3 && imgs.size > 4) {
                            Box(Modifier.fillMaxWidth().weight(1f)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable { viewing = index }.testTag("post-image")) {
                                AsyncImage(
                                    model = i.thumb,
                                    contentDescription = i.alt.ifBlank { null },
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)),
                                    contentAlignment = Alignment.Center) {
                                    Text("+${imgs.size - 4}", color = Color.White,
                                        style = MaterialTheme.typography.headlineMedium,
                                        modifier = Modifier.testTag("gallery-overflow"))
                                }
                                AltBadge(i.alt, Modifier.align(Alignment.BottomStart))
                            }
                        } else {
                            Box(Modifier.fillMaxWidth().weight(1f)) {
                                AsyncImage(
                                    model = i.thumb,
                                    contentDescription = i.alt.ifBlank { null },
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { viewing = index }.testTag("post-image"),
                                )
                                AltBadge(i.alt, Modifier.align(Alignment.BottomStart))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LinkCardView(card: io.github.shoalapps.blobfish.data.LinkCard, modifier: Modifier) {
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { openOriginalMedia(context, card.uri) },
    ) {
        Column {
            card.thumb?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(1.91f)) }
            Column(Modifier.padding(12.dp)) {
                Text(Uri.parse(card.uri).host.orEmpty(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (card.title.isNotBlank()) Text(card.title, localise = false, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (card.description.isNotBlank()) Text(card.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Reply, repost, like and share, with optimistic counts and a little pop. */
@Composable
internal fun Actions(post: Post, nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val twitter = io.github.shoalapps.blobfish.data.TwitterParse.isTwitter(post.uri)
    val xId = post.uri.removePrefix(io.github.shoalapps.blobfish.data.TwitterParse.PREFIX)
    val signedIn = if (twitter) XView.signedIn else Graph.store.session.collectAsState().value != null
    // Shared with every other screen showing this post, so they all agree (see Engagement).
    val like = io.github.shoalapps.blobfish.data.Engagement.like(post)
    val repost = io.github.shoalapps.blobfish.data.Engagement.repost(post)
    val app = context.applicationContext
    // Sent from the app's own scope: leaving the screen mustn't cancel a like halfway.
    fun send(block: suspend () -> Throwable?, fallback: String) {
        io.github.shoalapps.blobfish.Graph.scope.launch(kotlinx.coroutines.Dispatchers.Main) { block()?.let { toast(app, friendly(it).ifBlank { fallback }) } }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).testTag("post-actions"), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        val canReply = twitter || !post.replyDisabled
        Action(Icons.Outlined.ChatBubbleOutline, post.replyCount, false,
            if (canReply) "Reply" else "Replies restricted", enabled = canReply) {
            if (signedIn) nav.reply(post) else toast(context, "Sign in to reply")
        }
        var reposting by remember(post.uri) { mutableStateOf(false) }
        fun sendRepost() {
            send({
                io.github.shoalapps.blobfish.data.Engagement.toggleRepost(post,
                    // Twitter: press its own repost (or undo) button and confirm.
                    create = { if (twitter) { if (!XBridge.repost(xId, true)) error("Couldn't repost on ${XBrand.name}; try again"); "x-repost" } else Graph.atp.repost(post) },
                    delete = { was -> if (twitter) { if (!XBridge.repost(xId, false)) error("Couldn't undo the repost on ${XBrand.name}; try again") } else Graph.atp.undo(was) },
                )
            }, "Couldn't repost")
        }
        Box {
            Action(Icons.Rounded.Repeat, repost.count, repost.on, "Repost") {
                if (!signedIn) { toast(context, "Sign in to repost"); return@Action }
                if (twitter) sendRepost() else reposting = true
            }
            if (!twitter) RepostMenu(post, reposting, reposted = repost.on, sending = repost.pending,
                onDismiss = { reposting = false }, onRepost = { sendRepost() }, onQuote = { nav.quote(post) })
        }
        Action(if (like.on) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder, like.count, like.on, "Like", activeColor = Color(0xFFE5486B)) {
            if (!signedIn) { toast(context, "Sign in to like"); return@Action }
            send({
                io.github.shoalapps.blobfish.data.Engagement.toggleLike(post,
                    create = { if (twitter) { if (!XBridge.like(xId, true)) error("Couldn't like on ${XBrand.name}; try again"); "x-like" } else Graph.atp.like(post) },
                    delete = { was -> if (twitter) { if (!XBridge.like(xId, false)) error("Couldn't unlike on ${XBrand.name}; try again") } else Graph.atp.undo(was) },
                )
            }, "Couldn't like")
        }
        IconButton(onClick = {
            val link = if (twitter) "https://x.com/${post.author.handle}/status/$xId" else webUrl(post)
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), "Share"))
        }) { Icon(Icons.Rounded.Share, "Share", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        PostMenu(post)
    }
}

/** More actions for a post: hide it, or mute, block or report. All are saved to your account. */
@Composable
private fun PostMenu(post: Post) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session by Graph.store.session.collectAsState()
    val signedIn = session != null
    val owner = session?.let { it.did + "|" + it.pds }
    val canDelete = session?.did == post.author.did && post.uri.startsWith("at://${post.author.did}/app.bsky.feed.post/")
    var confirming by remember(post.uri, owner) { mutableStateOf(false) }
    var deleting by remember(post.uri, owner) { mutableStateOf(false) }
    if (confirming && owner != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (!deleting) confirming = false },
            title = { Text("Delete this post?") },
            text = { Text("This permanently removes the post from your Bluesky account.") },
            confirmButton = {
                TextButton(enabled = !deleting, onClick = {
                    deleting = true
                    scope.launch {
                        try {
                            Graph.atp.deleteOwnPost(post.uri, owner)
                            toast(context, "Post deleted")
                            confirming = false
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            toast(context, friendly(e))
                        } finally {
                            deleting = false
                        }
                    }
                }) { Text(if (deleting) "Deleting…" else "Delete post") }
            },
            dismissButton = { TextButton(enabled = !deleting, onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
    // Blocking, reporting and muting are Bluesky's, and only make sense for other people.
    val someoneElse = !io.github.shoalapps.blobfish.data.TwitterParse.isTwitter(post.uri) && session?.did != post.author.did
    var blocking by remember(post.uri, owner) { mutableStateOf(false) }
    var reporting by remember(post.uri, owner) { mutableStateOf(false) }
    if (blocking && owner != null) BlockDialog(post.author, owner) { blocking = false }
    if (reporting && owner != null) ReportDialog(post.author, post, owner) { reporting = false }
    var messaging by remember(post.uri, owner) { mutableStateOf(false) }
    if (messaging) SendPost(post) { messaging = false }
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "More", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (canDelete) DropdownMenuItem(
                text = { Text("Delete post") },
                onClick = { open = false; confirming = true },
            )
            // Shown to everyone signed in: where the sign-in doesn't cover messages, the dialog says what to do.
            if (signedIn && !io.github.shoalapps.blobfish.data.TwitterParse.isTwitter(post.uri)) DropdownMenuItem(
                text = { Text("Send in a message") },
                leadingIcon = { Icon(Icons.Rounded.MailOutline, null) },
                onClick = { open = false; messaging = true },
            )
            PostMenuActions(post) { open = false }
            DropdownMenuItem(
                text = { Text("Hide post") },
                leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) },
                onClick = {
                    open = false
                    scope.launch {
                        Graph.changeModeration { it.copy(hiddenPosts = it.hiddenPosts + post.uri) }?.let { toast(context, it) }
                            ?: toast(context, "Post hidden. Undo in Settings → Moderation")
                    }
                },
            )
            if (someoneElse) DropdownMenuItem(
                text = { Text("Mute @${post.author.handle}") },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.VolumeOff, null) },
                onClick = {
                    open = false
                    if (!signedIn) { toast(context, "Sign in to mute accounts"); return@DropdownMenuItem }
                    owner?.let { changeMute(context, post.author, true, it) }
                },
            )
            if (someoneElse) DropdownMenuItem(
                text = { Text("Block @${post.author.handle}") },
                leadingIcon = { Icon(Icons.Rounded.Block, null) },
                onClick = { open = false; if (owner == null) toast(context, "Sign in to block accounts") else blocking = true },
            )
            if (someoneElse) DropdownMenuItem(
                text = { Text("Report post") },
                leadingIcon = { Icon(Icons.Rounded.Flag, null) },
                onClick = { open = false; if (owner == null) toast(context, "Sign in to report posts") else reporting = true },
            )
        }
    }
}

/**
 * Covers a post (or just its pictures) that a moderation rule says to warn about, with the reason
 * and a button to show it anyway.
 */
@Composable
private fun ContentCover(reason: String, modifier: Modifier = Modifier, media: Boolean = false, onShow: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Info, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(reason, style = MaterialTheme.typography.titleSmall)
                if (media) Text("The media is hidden", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onShow) { Text("Show") }
        }
    }
}

@Composable
internal fun Action(icon: ImageVector, count: Int, active: Boolean, label: String, activeColor: Color = MaterialTheme.colorScheme.primary, enabled: Boolean = true, onClick: () -> Unit) {
    val pop = remember { Animatable(1f) }
    LaunchedEffect(active) {
        if (active) { pop.animateTo(1.3f, tween(100)); pop.animateTo(1f, spring(dampingRatio = .35f, stiffness = 500f)) }
    }
    val tint = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
        active -> activeColor
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        Modifier.clip(RoundedCornerShape(50)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, label, Modifier.size(20.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }, tint = tint)
        if (count > 0) Text(compact(count), style = MaterialTheme.typography.labelMedium, color = tint, modifier = Modifier.padding(start = 6.dp).width(36.dp))
        else Spacer(Modifier.width(42.dp))
    }
}

@Composable
fun CenterLoading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(52.dp)) }
}

@Composable
fun Message(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) androidx.compose.material3.FilledTonalButton(onClick = onAction, modifier = Modifier.padding(top = 12.dp)) { Text(action) }
    }
}

/** After a name: the handle, which gives way first when there's no room, then how long ago, which never does. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.HandleAndTime(author: Author, at: java.time.Instant?, style: androidx.compose.ui.text.TextStyle) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    if (author.named) Text(" @${author.handle}", localise = false, style = style, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
    Text(" · ${shortAgo(at)}", localise = false, style = style, color = quiet, maxLines = 1)
}

/** Keep the usable parts visible and provide an escape hatch for unsupported Bluesky data. */
@Composable
private fun CompatibilityNote(post: Post) {
    if (post.unsupportedTypes.isEmpty()) return
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.padding(top = 6.dp)) {
        Text("This post has something CuttleFeed can't show yet", style = MaterialTheme.typography.bodySmall)
        androidx.compose.material3.TextButton(onClick = { openLink(context, webUrl(post)) }) { Text("Open on Bluesky") }
    }
}
