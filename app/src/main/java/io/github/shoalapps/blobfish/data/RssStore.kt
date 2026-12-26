package io.github.shoalapps.blobfish.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

@Serializable
data class RssFeed(
    val url: String,
    val title: String,
    val site: String? = null,
    val picture: String? = null,
    val folder: String = "",
    /** What the server said last time, so an unchanged feed isn't sent again. */
    val etag: String? = null,
    val modified: String? = null,
    val fetched: Long = 0,
    /** Set when the last try failed. */
    val problem: Boolean = false,
    /** Whether the phone tells you about new articles (Alerts.kt). */
    val notify: Boolean = false,
    /** Whether its articles are fetched whole from the website when you open them. */
    val whole: Boolean = false,
)

data class RssState(
    val feeds: List<RssFeed> = emptyList(),
    /** Every kept article, newest first, without its HTML: that stays on disk until you open it (see RssStore.html). */
    val articles: List<RssArticle> = emptyList(),
    val read: Set<String> = emptySet(),
    val starred: Set<String> = emptySet(),
    val loaded: Boolean = false,
) {
    fun unread(feed: String? = null) = articles.count { (feed == null || it.feed == feed) && it.key !in read }
    fun article(key: String) = articles.firstOrNull { it.key == key }
    fun feed(url: String) = feeds.firstOrNull { it.url == url }

    /** Articles with every one of these words in the title, the opening lines, the author or the feed's name, newest first. */
    fun search(typed: String): List<RssArticle> {
        val words = plain(typed).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        val names = feeds.associate { it.url to it.title }
        return articles.filter { a ->
            val text = plain(listOfNotNull(a.title, a.summary, a.author, names[a.feed]).joinToString("\n"))
            words.all { it in text }
        }
    }

    /** Without capitals and accents, so "cafe" finds "Café". */
    private fun plain(text: String) = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).replace(MARKS, "").lowercase(java.util.Locale.ROOT)

    private companion object { val MARKS = Regex("\\p{Mn}+") }
}

/** Why a feed couldn't be added, in words for people. */
class FeedProblem(message: String) : IOException(message)

/** What a feed's address answered: [body] is null when nothing has changed since last time. */
data class RssAnswer(val url: String, val body: String?, val etag: String? = null, val modified: String? = null)

/**
 * The feeds you follow and their articles, kept only on this phone. There's no account and no
 * server of ours: the app asks each website for its own feed.
 */
class RssStore(private val dir: File, private val now: () -> Long = System::currentTimeMillis, private val fetch: (url: String, etag: String?, modified: String?) -> RssAnswer) {
    @Serializable private data class Index(val feeds: List<RssFeed> = emptyList(), val read: List<String> = emptyList(), val starred: List<String> = emptyList())

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val lock = Mutex()
    private val refreshing = Mutex()
    private val _state = MutableStateFlow(RssState())
    val state: StateFlow<RssState> = _state

    suspend fun load() = lock.withLock { withContext(Dispatchers.IO) { loadNow() } }

    private fun loadNow() {
        if (_state.value.loaded) return
        val index = decode<Index>(File(dir, "feeds.json")) ?: Index()
        val articles = index.feeds.flatMap { decode<List<RssArticle>>(articleFile(it.url)).orEmpty() }
        _state.value = RssState(index.feeds, sort(articles), index.read.toSet(), index.starred.toSet(), loaded = true)
    }

    private inline fun <reified T> decode(file: File): T? = runCatching { json.decodeFromString<T>(file.readText()) }.getOrNull()
    private fun sort(list: List<RssArticle>) = list.sortedByDescending { it.at }
    private fun articleFile(url: String) =
        File(dir, MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }.take(32) + ".json")
    private fun htmlFile(url: String) = File(dir, "html-" + articleFile(url).name)

    /** An article's own HTML, as much as its feed gave. */
    suspend fun html(article: RssArticle): String = lock.withLock {
        withContext(Dispatchers.IO) { decode<Map<String, String>>(htmlFile(article.feed))?.get(article.id).orEmpty() }
    }

    private fun write(file: File, text: String) {
        dir.mkdirs()
        val part = File(dir, file.name + ".part")
        part.writeText(text)
        if (!part.renameTo(file)) { file.delete(); if (!part.renameTo(file)) throw IOException("Couldn't save your feeds") }
    }

    /** Makes a change and saves the list of feeds. Articles are saved only for [changed] feeds. */
    private suspend fun update(changed: Set<String> = emptySet(), change: (RssState) -> RssState) = lock.withLock {
        withContext(Dispatchers.IO) {
            loadNow()
            val next = change(_state.value)
            changed.forEach { url ->
                if (next.feed(url) == null) { articleFile(url).delete(); htmlFile(url).delete(); return@forEach }
                val mine = next.articles.filter { it.feed == url }
                val ids = mine.mapTo(HashSet()) { it.id }
                val html = decode<Map<String, String>>(htmlFile(url)).orEmpty().filterKeys { it in ids } + mine.filter { it.html.isNotEmpty() }.associate { it.id to it.html }
                write(htmlFile(url), json.encodeToString(html))
                write(articleFile(url), json.encodeToString(mine.map { it.copy(html = "") }))
            }
            // Only what's still kept needs remembering.
            val kept = next.articles.mapTo(HashSet()) { it.key }
            val tidy = next.copy(articles = if (changed.isEmpty()) next.articles else next.articles.map { if (it.html.isEmpty()) it else it.copy(html = "") }, read = next.read.filterTo(LinkedHashSet()) { it in kept }, starred = next.starred.filterTo(LinkedHashSet()) { it in kept })
            write(File(dir, "feeds.json"), json.encodeToString(Index(tidy.feeds, tidy.read.toList(), tidy.starred.toList())))
            _state.value = tidy
        }
    }

    sealed interface Found {
        data class Added(val feed: RssFeed) : Found
        /** The page has several feeds: addresses and names, to choose from. */
        data class Several(val feeds: List<Pair<String, String>>) : Found
    }

    /** Follows a feed, given its address or that of a website that has one. */
    suspend fun add(typed: String, folder: String = ""): Found {
        val address = WebAddress.typed(typed) ?: throw FeedProblem("That doesn't look like a web address.")
        load()
        _state.value.feed(address)?.let { return Found.Added(it) }
        val answer = withContext(Dispatchers.IO) { fetch(address, null, null) }
        val body = answer.body.orEmpty()
        RssParser.parse(body, answer.url)?.let { return Found.Added(follow(answer, it, folder)) }
        val linked = RssParser.linked(body, answer.url).mapNotNull { (url, name) -> WebAddress.typed(url)?.let { it to name } }.distinctBy { it.first }
        // A page's comment feeds are rarely what's wanted.
        val main = linked.filterNot { it.second.contains("comments", true) || it.first.contains("/comments/") }.ifEmpty { linked }
        if (main.size > 1) return Found.Several(main)
        val guesses = main.map { it.first }.ifEmpty { usualPlaces.mapNotNull { WebAddress.resolve(answer.url, it) } }
        for (guess in guesses) {
            val tried = withContext(Dispatchers.IO) { runCatching { fetch(guess, null, null) }.getOrNull() } ?: continue
            RssParser.parse(tried.body.orEmpty(), tried.url)?.let { return Found.Added(follow(tried, it, folder)) }
        }
        throw FeedProblem("No feed found there. Try the address of the feed itself.")
    }

    private suspend fun follow(answer: RssAnswer, parsed: ParsedFeed, folder: String): RssFeed {
        val feed = RssFeed(answer.url, parsed.title, parsed.site, parsed.picture, folder, answer.etag, answer.modified, now())
        update(setOf(feed.url)) { s ->
            if (s.feed(feed.url) != null) s
            else s.copy(feeds = s.feeds + feed, articles = sort(s.articles + merge(emptyList(), parsed.articles, s.starred)))
        }
        return feed
    }

    suspend fun remove(url: String) = update(setOf(url)) { s -> s.copy(feeds = s.feeds.filterNot { it.url == url }, articles = s.articles.filterNot { it.feed == url }) }

    suspend fun rename(url: String, title: String, folder: String) = update { s ->
        s.copy(feeds = s.feeds.map { if (it.url == url) it.copy(title = title.trim().ifBlank { it.title }, folder = folder.trim()) else it })
    }

    suspend fun setWhole(url: String, on: Boolean) = update { s -> s.copy(feeds = s.feeds.map { if (it.url == url) it.copy(whole = on) else it }) }
    suspend fun setNotify(url: String, on: Boolean) = update { s -> s.copy(feeds = s.feeds.map { if (it.url == url) it.copy(notify = on) else it }) }

    suspend fun setRead(keys: Collection<String>, read: Boolean) {
        if (keys.isEmpty() || (_state.value.loaded && keys.all { (it in _state.value.read) == read })) return
        update { s -> s.copy(read = if (read) s.read + keys else s.read - keys.toSet()) }
    }

    suspend fun setStarred(key: String, starred: Boolean) = update { s -> s.copy(starred = if (starred) s.starred + key else s.starred - key) }

    /** Adds the feeds from another reader's list. Returns how many are new. Their articles come with the next refresh. */
    suspend fun import(entries: List<Opml.Entry>): Int {
        var added = 0
        update { s ->
            val new = entries.filter { e -> s.feed(e.url) == null }.distinctBy { it.url }
            added = new.size
            s.copy(feeds = s.feeds + new.map { RssFeed(it.url, it.title, folder = it.folder) })
        }
        return added
    }

    fun export(): String = Opml.write(_state.value.feeds.map { Opml.Entry(it.url, it.title, it.folder) })

    /**
     * Asks every feed for new articles, a few at a time. Unless [force]d, feeds asked in the last
     * half hour are left alone. One that fails is marked and the others carry on. Returns the
     * articles not seen before, except from a feed read for the first time, where that's all of them.
     */
    suspend fun refresh(force: Boolean = false, which: (RssFeed) -> Boolean = { true }): List<RssArticle> = refreshing.withLock {
        load()
        val due = _state.value.feeds.filter { force || now() - it.fetched > REFRESH_AFTER }.filter(which)
        if (due.isEmpty()) return@withLock emptyList()
        var arrived = emptyList<RssArticle>()
        val gate = Semaphore(6)
        val answers = coroutineScope {
            due.map { f ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        try {
                            val answer = fetch(f.url, f.etag, f.modified)
                            val parsed = answer.body?.let { RssParser.parse(it, f.url) }
                            if (answer.body != null && parsed == null) f.copy(problem = true, fetched = now()) to null
                            else f.copy(
                                etag = answer.etag ?: f.etag.takeIf { answer.body == null }, modified = answer.modified ?: f.modified.takeIf { answer.body == null },
                                site = parsed?.site ?: f.site, picture = parsed?.picture ?: f.picture, fetched = now(), problem = false,
                            ) to parsed
                        } catch (_: IOException) {
                            f.copy(problem = true) to null
                        }
                    }
                }
            }.awaitAll()
        }
        val news = answers.filter { it.second != null }.associate { it.first.url to it.second!!.articles }
        val checked = answers.associate { it.first.url to it.first }
        update(news.keys) { s ->
            // You may have renamed or removed a feed while this was going on: only take what the server said.
            val feeds = s.feeds.map { f -> checked[f.url]?.copy(title = f.title, folder = f.folder, notify = f.notify, whole = f.whole) ?: f }
            val still = feeds.mapTo(HashSet()) { it.url }
            val merged = news.filterKeys { it in still }.flatMap { (url, new) -> merge(s.articles.filter { it.feed == url }, new, s.starred) }
            val before = s.articles.mapTo(HashSet()) { it.key }
            val known = s.articles.mapTo(HashSet()) { it.feed }
            arrived = merged.filter { it.feed in known && it.key !in before }.map { it.copy(html = "") }
            s.copy(feeds = feeds, articles = sort(s.articles.filterNot { it.feed in news } + merged))
        }
        arrived
    }

    /** Old and new together: an article seen before keeps its date if the feed gives none, and starred ones are never dropped. */
    private fun merge(old: List<RssArticle>, new: List<RssArticle>, starred: Set<String>): List<RssArticle> {
        val before = old.associateBy { it.id }
        val time = now()
        val fresh = new.mapIndexed { i, a ->
            when {
                // Undated: when it was first seen, in the feed's own order.
                a.at <= 0 -> a.copy(at = before[a.id]?.at ?: (time - i))
                a.at > time -> a.copy(at = before[a.id]?.at ?: time)
                else -> a
            }
        }
        val ids = fresh.mapTo(HashSet()) { it.id }
        val all = sort(fresh + old.filter { it.id !in ids })
        return all.filterIndexed { i, a -> i < KEEP || a.id in ids || a.key in starred }
    }

    companion object {
        const val REFRESH_AFTER = 30 * 60_000L
        /** Articles kept for each feed, besides what it still lists and any with a star. */
        const val KEEP = 200
        private const val MAX_BYTES = 10L * 1024 * 1024
        private val usualPlaces = listOf("/feed", "/rss", "/atom.xml", "/feed.xml", "/rss.xml", "/index.xml")

        fun fetcher(http: OkHttpClient): (String, String?, String?) -> RssAnswer = { url, etag, modified ->
            val request = Request.Builder().url(url)
                .header("Accept", "application/rss+xml, application/atom+xml, application/feed+json, application/xml;q=0.9, text/html;q=0.8, */*;q=0.5")
                .apply { etag?.let { header("If-None-Match", it) }; modified?.let { header("If-Modified-Since", it) } }.build()
            try {
                http.newCall(request).execute()
            } catch (_: java.net.SocketTimeoutException) {
                throw FeedProblem("That website is taking too long to answer. Try again later.")
            }.use { r ->
                if (r.code == 304) return@use RssAnswer(url, null, etag, modified)
                if (!r.isSuccessful) throw FeedProblem(if (r.code == 404 || r.code == 410) "There's nothing at that address any more." else "That website had a problem (${r.code}). Try again later.")
                val source = r.body!!.source()
                source.request(MAX_BYTES + 1)
                if (source.buffer.size > MAX_BYTES) throw FeedProblem("That's too big to be a feed.")
                val bytes = source.readByteArray()
                // A feed that has moved for good keeps its new address; a passing redirect doesn't.
                val moved = r.priorResponse?.let { generateSequence(it) { p -> p.priorResponse }.all { p -> p.code == 301 || p.code == 308 } } == true
                RssAnswer(if (moved || etag == null && modified == null) r.request.url.toString() else url, decode(bytes, r.body!!.contentType()?.charset()), r.header("ETag"), r.header("Last-Modified"))
            }
        }

        /** Text in the encoding the server names, or else the one the XML names, or else UTF-8. */
        internal fun decode(bytes: ByteArray, charset: java.nio.charset.Charset?): String {
            if (bytes.size > 2 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            if (bytes.size > 1 && ((bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) || (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()))) return String(bytes, Charsets.UTF_16)
            val named = charset ?: Regex("""<\?xml[^>]*encoding=["']([\w.:-]+)["']""").find(String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1))
                ?.let { m -> runCatching { java.nio.charset.Charset.forName(m.groupValues[1]) }.getOrNull() }
            return String(bytes, named ?: Charsets.UTF_8)
        }
    }
}
