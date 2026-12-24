@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.shoalapps.blobfish.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.Author
import io.github.shoalapps.blobfish.data.BlueskyLink
import io.github.shoalapps.blobfish.data.LocalChoices
import io.github.shoalapps.blobfish.data.PostSearch
import io.github.shoalapps.blobfish.data.SearchFilters
import io.github.shoalapps.blobfish.data.SearchRange
import io.github.shoalapps.blobfish.data.TrendingTopic
import io.github.shoalapps.blobfish.data.suggestPeople
import io.github.shoalapps.blobfish.data.trendingTopics
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Before you've searched: what you looked for lately, and what's trending. */
@Composable
internal fun SearchStart(nav: Nav, modifier: Modifier = Modifier, onSearch: (String) -> Unit) {
    val recent by LocalChoices.searches.collectAsState()
    val settings by Graph.store.settings.collectAsState()
    val moderation by Graph.store.moderation.collectAsState()
    val session by Graph.store.session.collectAsState()
    // Nice to have, so nothing is said when it can't be fetched.
    val topics by produceState(emptyList<TrendingTopic>(), session?.did, settings.appView, moderation.mutedWords) {
        val now = java.time.Instant.now()
        value = try { Graph.atp.trendingTopics(moderation.mutedWords.filterNot { it.expired(now) }.map { it.value }) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
    }
    LazyColumn(modifier.fillMaxSize().wrapContentWidth().widthIn(max = 680.dp), contentPadding = PaddingValues(bottom = 96.dp)) {
        if (recent.isNotEmpty()) {
            item(key = "recent") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SearchHeading("Recent searches", Modifier.weight(1f))
                    TextButton(onClick = { LocalChoices.clearSearches() }) { Text("Clear all") }
                }
            }
            items(recent, key = { "recent-$it" }) { q ->
                SearchRow(Icons.Rounded.History, q, null, Modifier.animateItem(), trailing = {
                    IconButton(onClick = { LocalChoices.removeSearch(q) }) { Icon(Icons.Rounded.Close, "Remove $q from recent searches") }
                }) { onSearch(q) }
            }
        }
        if (topics.isNotEmpty()) {
            item(key = "trending") { SearchHeading("Trending", Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp)) }
            items(topics, key = { "trending-${it.name}" }) { t ->
                SearchRow(Icons.AutoMirrored.Rounded.TrendingUp, t.name, t.description, Modifier.animateItem()) {
                    when (val link = t.link) {
                        is BlueskyLink.Search -> onSearch(link.query)
                        is BlueskyLink.Feed -> nav.feed(link.uri)
                        is BlueskyLink.Post -> nav.post(link.uri)
                        is BlueskyLink.Profile -> nav.profile(link.actor)
                    }
                }
            }
        }
        if (recent.isEmpty() && topics.isEmpty()) item(key = "hint") { Message("Search for posts, people and #tags") }
    }
}

/** While you type: search for exactly that, or go straight to someone. */
@Composable
internal fun SearchSuggestions(query: String, people: List<Author>, nav: Nav, modifier: Modifier = Modifier, onSearch: () -> Unit) {
    LazyColumn(modifier.fillMaxSize().wrapContentWidth().widthIn(max = 680.dp).imePadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "search") { SearchRow(Icons.Rounded.Search, "Search for \"${query.trim()}\"", null, onClick = onSearch) }
        items(people, key = { it.did }) { a -> PersonRow(a) { nav.profile(a.did) } }
    }
}

@Composable
private fun SearchHeading(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = modifier)
}

@Composable
private fun SearchRow(icon: ImageVector, title: String, body: String?, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp).weight(1f)) {
            Text(title, localise = false, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            body?.let { Text(it, localise = false, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        trailing()
    }
}

/** Top or Latest, then what the search is narrowed to. Tap a filter to take it off. */
@Composable
internal fun PostSearchChips(vm: SearchVm) {
    var choosing by remember { mutableStateOf(false) }
    val filters = vm.filters
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !vm.latest, onClick = { vm.sortPosts(false) }, label = { Text("Top") })
        FilterChip(selected = vm.latest, onClick = { vm.sortPosts(true) }, label = { Text("Latest") })
        filters.author?.let { ActiveFilter(if (it.startsWith("did:")) "From one account" else "From @$it") { vm.filterPosts(filters.copy(author = null)) } }
        if (filters.range != SearchRange.ANY) ActiveFilter(filters.range.label) { vm.filterPosts(filters.copy(range = SearchRange.ANY)) }
        filters.language?.let { ActiveFilter(searchLanguageName(it)) { vm.filterPosts(filters.copy(language = null)) } }
        FilterChip(selected = false, onClick = { choosing = true }, label = { Text("Filters") })
    }
    if (choosing) PostFilterSheet(filters, onDismiss = { choosing = false }) { choosing = false; vm.filterPosts(it) }
}

@Composable
private fun ActiveFilter(label: String, onRemove: () -> Unit) {
    FilterChip(
        selected = true, onClick = onRemove, label = { Text(label) },
        trailingIcon = { Icon(Icons.Rounded.Close, "Remove filter", Modifier.size(18.dp)) },
    )
}

private val searchLanguages = listOf("ar", "bn", "ca", "cs", "da", "de", "el", "en", "es", "eu", "fa", "fi", "fr", "ga", "gl", "he",
    "hi", "hu", "id", "it", "ja", "ko", "ms", "nb", "nl", "pl", "pt", "ro", "ru", "sv", "ta", "te", "th", "tl", "tr", "uk", "ur", "vi", "zh")

private fun searchLanguageName(code: String): String {
    val own = java.util.Locale.getDefault()
    return java.util.Locale.forLanguageTag(code).getDisplayLanguage(own).replaceFirstChar { it.titlecase(own) }
}

@Composable
private fun PostFilterSheet(current: SearchFilters, onDismiss: () -> Unit, onApply: (SearchFilters) -> Unit) {
    var from by remember { mutableStateOf(current.author.orEmpty()) }
    var range by remember { mutableStateOf(current.range) }
    var language by remember { mutableStateOf(current.language) }
    var choosingLanguage by remember { mutableStateOf(false) }
    var badAuthor by remember { mutableStateOf(false) }
    var people by remember { mutableStateOf<List<Author>>(emptyList()) }
    // Each keystroke cancels the last lookup, so an old answer can't replace a newer one.
    LaunchedEffect(from) {
        people = emptyList()
        val typed = from.trim().removePrefix("@")
        if (typed.isEmpty() || typed == current.author) return@LaunchedEffect
        delay(250)
        people = try { Graph.atp.suggestPeople(typed).take(4).filterNot { it.handle == typed } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
            Text("Filter posts", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                from, { from = it; badAuthor = false },
                label = { Text("From") },
                placeholder = { Text("Name or @handle") },
                isError = badAuthor,
                supportingText = if (badAuthor) ({ Text("Choose someone, or type their full handle, such as alice.bsky.social") }) else null,
                trailingIcon = { if (from.isNotEmpty()) IconButton(onClick = { from = "" }) { Icon(Icons.Rounded.Close, "Clear From") } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
            people.forEach { a -> PersonRow(a) { from = a.handle; badAuthor = false } }
            Text("Posted", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchRange.entries.forEach { r ->
                    FilterChip(
                        selected = range == r, onClick = { range = r }, label = { Text(r.label) },
                        leadingIcon = if (range == r) ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) }) else null,
                    )
                }
            }
            Text("Language", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp))
            Box {
                val chosen = language
                OutlinedButton(onClick = { choosingLanguage = true }) { Text(if (chosen == null) "Any language" else searchLanguageName(chosen), localise = chosen == null) }
                DropdownMenu(expanded = choosingLanguage, onDismissRequest = { choosingLanguage = false }) {
                    DropdownMenuItem(text = { Text("Any language") }, onClick = { language = null; choosingLanguage = false })
                    val languages = remember { searchLanguages.map { it to searchLanguageName(it) }.sortedBy { it.second.lowercase() } }
                    languages.forEach { (code, name) ->
                        DropdownMenuItem(text = { Text(name, localise = false) }, onClick = { language = code; choosingLanguage = false })
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (current.active) TextButton(onClick = { onApply(SearchFilters()) }) { Text("Clear all") }
                Button(modifier = Modifier.semantics { contentDescription = "Apply filters" }, onClick = {
                    val author = PostSearch.author(from)
                    if (author == null && from.isNotBlank()) badAuthor = true
                    else onApply(SearchFilters(author, range, language))
                }) { Text("Apply") }
            }
        }
    }
}
