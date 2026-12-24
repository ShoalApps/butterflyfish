@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.shoalapps.blobfish.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.FeedItem
import io.github.shoalapps.blobfish.data.LemmyPost
import io.github.shoalapps.blobfish.data.MixedFeed
import io.github.shoalapps.blobfish.data.Page
import io.github.shoalapps.blobfish.data.RssArticle
import io.github.shoalapps.common.ui.LocalisedText as Text
import java.time.Instant

/** What Home can show. X isn't one: its website can't be mixed in, so its chip opens it whole. */
enum class HomeSource(val key: String, val label: String) { ALL("all", "All"), BLUESKY("bluesky", "Bluesky"), RSS("rss", "RSS"), LEMMY("lemmy", "Lemmy") }

/** The sources you've added. Just Bluesky until you add RSS or Lemmy on the Feeds screen. */
@Composable
private fun sourcesAdded(): List<HomeSource> {
    val rss by Graph.rss.state.collectAsState()
    val lemmy by Graph.store.lemmy.collectAsState()
    val added = listOfNotNull(HomeSource.BLUESKY, HomeSource.RSS.takeIf { rss.feeds.isNotEmpty() }, HomeSource.LEMMY.takeIf { lemmy != null })
    return if (added.size > 1) listOf(HomeSource.ALL) + added else added
}

@Composable
internal fun homeSource(): HomeSource {
    LaunchedEffect(Unit) { Graph.rss.load() }
    val settings by Graph.store.settings.collectAsState()
    return sourcesAdded().firstOrNull { it.key == settings.homeSource } ?: HomeSource.BLUESKY
}

/** All, Bluesky, RSS, Lemmy and X. Nothing shows while there's only Bluesky. */
@Composable
internal fun SourceChips(selected: HomeSource) {
    val added = sourcesAdded()
    if (added.size < 2) return
    val settings by Graph.store.settings.collectAsState()
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        added.forEach { s -> FilterChip(selected = s == selected, onClick = { Graph.store.updateSettings { it.copy(homeSource = s.key) } }, label = { Text(s.label) }) }
        if (settings.showX) FilterChip(selected = false, onClick = { Graph.store.updateSettings { it.copy(service = "x") } }, label = { Text(XBrand.name, localise = false) })
    }
}

private sealed interface Mixed {
    data class Bluesky(val item: FeedItem) : Mixed
    data class Rss(val article: RssArticle) : Mixed
    data class Lemmy(val post: LemmyPost) : Mixed
}

/** Everything you follow in one list, newest first. */
@Composable
internal fun AllSourcesFeed(nav: Nav) {
    val session by Graph.store.session.collectAsState()
    val generation by Graph.store.feedGeneration.collectAsState()
    val rss by Graph.rss.state.collectAsState()
    val lemmy by Graph.store.lemmy.collectAsState()
    val prefs by Graph.store.moderation.collectAsState()
    val signedIn = session != null
    val feeds = rss.feeds.map { it.url }.hashCode()
    val vm = viewModel(key = "all-$generation-$signedIn-$feeds-${lemmy?.server}-${lemmy?.name}") {
        val account = lemmy
        val sources = buildList<MixedFeed.Source<Mixed>> {
            add(MixedFeed.Source<Mixed>("Bluesky", { c -> (if (signedIn) Graph.atp.timeline(c) else Graph.atp.feed(Graph.atp.discoverFeed, c)).let { p -> Page(p.items.map { Mixed.Bluesky(it) }, p.cursor) } }) {
                (it as Mixed.Bluesky).item.takeIf { i -> i.repostedBy == null }?.post?.createdAt
            })
            if (rss.feeds.isNotEmpty()) add(MixedFeed.Source<Mixed>("RSS", {
                // A slow website shouldn't hold up everything else; what it has shows next time.
                kotlinx.coroutines.withTimeoutOrNull(6_000) { Graph.rss.refresh() }
                Page(Graph.rss.state.value.articles.map { Mixed.Rss(it) }, null)
            }) { Instant.ofEpochMilli((it as Mixed.Rss).article.at) })
            // Without an account there's nothing you follow on Lemmy, only everything there is.
            if (account?.signedIn == true) add(MixedFeed.Source<Mixed>("Lemmy", { c -> Graph.lemmy.posts(account, "Subscribed", "New", cursor = c).let { p -> Page(p.items.map { Mixed.Lemmy(it) }, p.cursor) } }) { (it as Mixed.Lemmy).post.at })
        }
        var mixed = MixedFeed<Mixed>(sources)
        var pages = 0
        PagedVm<Mixed> { cursor ->
            if (cursor == null) mixed = MixedFeed(sources)
            val items = mixed.next()
            Page(items, "${++pages}".takeIf { mixed.more })
        }
    }
    androidx.compose.runtime.key(vm) {
        PagedList(vm, tab = "home") { m ->
            when (m) {
                is Mixed.Bluesky -> if (!feedRowHidden(m.item, prefs, following = signedIn)) Column { SourceLabel("Bluesky"); FeedRow(m.item, nav, following = signedIn) }
                is Mixed.Rss -> Column { SourceLabel("RSS"); RssRow(m.article, nav) }
                is Mixed.Lemmy -> Column { SourceLabel("Lemmy"); LemmyRow(m.post, nav) }
            }
        }
    }
}

@Composable
private fun SourceLabel(name: String) {
    Text(name, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 10.dp))
}
