package io.github.shoalapps.blobfish.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** The preview of a link in a post being written. [picture] is still on its website; it's copied when the post is sent. */
@Serializable
data class DraftCard(val uri: String, val title: String, val description: String = "", val picture: String? = null)

/** The same preview, ready for a post: [thumb] is its picture after uploading. */
data class LinkAttachment(val uri: String, val title: String, val description: String, val thumb: JsonObject?)

/** What a web page says about itself, and which link in a post to show. */
object LinkPreview {
    /** The link in [text] that needs a preview, or null when [card] will do or it was taken off ([skipped]). */
    fun wanted(text: String, card: DraftCard?, skipped: String?): String? {
        val links = RichText.detect(text).filter { it.kind == RichText.Facet.Kind.LINK }.map { it.value }
        val link = links.firstOrNull() ?: return null
        // Deleting a link letter by letter leaves shorter ones behind, which aren't new links.
        if (skipped?.startsWith(link) == true) return null
        if (card != null && (card.uri in links || card.uri.startsWith(link))) return null
        return link
    }

    /** The preview from [page], which was found at [base], for the link [uri]. Null when the page has no name. */
    fun read(page: String, base: String, uri: String): DraftCard? {
        val said = mutableMapOf<String, String>()
        var name: String? = null
        var metas = 0
        var at = page.indexOf('<')
        while (at >= 0 && metas < MOST_METAS) {
            fun starts(what: String) = page.startsWith(what, at, ignoreCase = true)
            // Code, comments and drawings can hold things that only look like the page's own tags.
            val skip = when {
                starts("<!--") -> "-->"
                starts("<script") -> "</script"
                starts("<style") -> "</style"
                starts("<svg") -> "</svg"
                else -> null
            }
            var next = at + 1
            if (skip != null) next = page.indexOf(skip, at, ignoreCase = true).let { if (it < 0) page.length else it + skip.length }
            else if (starts("<meta")) {
                metas++
                val tag = page.substring(at, minOf(page.length, at + LONGEST_TAG))
                val end = HtmlReading.tagEnd(tag, 0)
                val attrs = HtmlReading.attributes(tag.substring(5, end))
                val key = (attrs["property"] ?: attrs["name"])?.lowercase()
                val content = attrs["content"]?.trim()
                // One cut off halfway can't be trusted.
                if (end < tag.length && key != null && !content.isNullOrEmpty()) said.putIfAbsent(key, content)
                next = at + end
            } else if (name == null && starts("<title")) {
                val start = page.indexOf('>', at) + 1
                val end = page.indexOf('<', start)
                if (start > 0 && end > start) { name = HtmlReading.entities(page.substring(start, end)).takeIf { it.isNotBlank() }; next = end }
            }
            at = page.indexOf('<', next)
        }
        val title = said["og:title"] ?: said["twitter:title"] ?: name ?: return null
        val about = said["og:description"] ?: said["twitter:description"] ?: said["description"]
        val picture = listOf("og:image:secure_url", "og:image", "og:image:url", "twitter:image", "twitter:image:src").firstNotNullOfOrNull { said[it] }
        return DraftCard(uri, tidy(title, 300), tidy(about.orEmpty(), 1000), WebAddress.resolve(base, picture)?.let(::secure))
    }

    private const val MOST_METAS = 300
    private const val LONGEST_TAG = 8000

    private val json = Json { ignoreUnknownKeys = true }

    /** YouTube's own summary of a video, for the link [uri]. */
    fun readYouTube(answer: String, uri: String): DraftCard? {
        val o = runCatching { json.parseToJsonElement(answer) as JsonObject }.getOrNull() ?: return null
        fun text(key: String) = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        return DraftCard(uri, tidy(text("title")?.takeIf { it.isNotBlank() } ?: return null, 300), tidy(text("author_name").orEmpty(), 1000),
            WebAddress.resolve(null, text("thumbnail_url"))?.let(::secure))
    }

    /** YouTube may show a page about cookies instead of the video, so its videos are asked about another way. */
    fun isYouTubeVideo(address: String): Boolean {
        val url = address.toHttpUrlOrNull() ?: return false
        return when (url.host.removePrefix("www.").removePrefix("m.").removePrefix("music.")) {
            "youtu.be" -> url.pathSegments.first().isNotEmpty()
            "youtube.com" -> url.queryParameter("v") != null || url.pathSegments.first() in setOf("shorts", "live")
            else -> false
        }
    }

    /** Android refuses pages that aren't encrypted, and nearly all of them have an encrypted twin. */
    fun secure(address: String) = if (address.startsWith("http://", true)) "https://" + address.substring(7) else address

    private val named = Regex("<meta\\b[^>]*charset\\s*=\\s*[\"']?([\\w.:-]+)", RegexOption.IGNORE_CASE)

    /** The page's words, in the encoding the server names, or else the one the page names, or else UTF-8. */
    fun decode(bytes: ByteArray, charset: java.nio.charset.Charset?): String =
        RssStore.decode(bytes, charset ?: named.find(String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1))
            ?.let { m -> runCatching { java.nio.charset.Charset.forName(m.groupValues[1]) }.getOrNull() })

    private fun tidy(text: String, most: Int) = text.replace(Regex("\\s+"), " ").trim().let { if (it.length <= most) it else it.take(most - 1).trimEnd() + "…" }
}

/** Fetches link previews and whole articles straight from the websites, with no service in between. */
class LinkPreviews(http: OkHttpClient) {
    private val http = http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()

    /** The preview for [link], or null when its website can't be reached or says nothing useful. */
    suspend fun find(link: String): DraftCard? = withContext(Dispatchers.IO) {
        try {
            if (LinkPreview.isYouTubeVideo(link)) {
                val url = "https://www.youtube.com/oembed?format=json&url=" + java.net.URLEncoder.encode(link, "UTF-8")
                val found = http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (r.isSuccessful) LinkPreview.readYouTube(r.body!!.string(), link) else null
                }
                if (found != null) return@withContext found
            }
            // What a page says about itself comes early, so a long one needn't be read to its end.
            page(link, MAX_PAGE)?.let { (html, address) -> LinkPreview.read(html, address, link) }
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) { null }
    }

    /** The article that [link] leads to, or null when its website can't be reached or has none we can find. */
    suspend fun article(link: String): List<ReadingBlock>? = withContext(Dispatchers.IO) {
        try {
            page(link, MAX_ARTICLE)?.let { (html, address) -> WholeArticle.find(html)?.let { HtmlReading.parse(it, address) } }
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) { null }
    }

    /** At most the first [most] bytes of a web page, and the address it was found at in the end. */
    private fun page(link: String, most: Long): Pair<String, String>? =
        http.newCall(Request.Builder().url(LinkPreview.secure(link)).header("Accept", "text/html, application/xhtml+xml;q=0.9").build()).execute().use { r ->
            val type = r.body!!.contentType()
            if (!r.isSuccessful || type != null && "html" !in type.subtype) return@use null
            val source = r.body!!.source()
            source.request(most)
            val bytes = source.buffer.readByteArray(minOf(source.buffer.size, most))
            LinkPreview.decode(bytes, type?.charset()) to r.request.url.toString()
        }

    /** Saves the picture at [address] in [file]. False when it can't be had. */
    suspend fun picture(address: String, file: File): Boolean = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url(address).header("Accept", "image/jpeg, image/png, image/webp, image/*;q=0.8").build()).execute().use { r ->
                if (!r.isSuccessful) return@use false
                val source = r.body!!.source()
                if (source.request(MAX_PICTURE + 1)) return@use false
                file.outputStream().use { source.buffer.writeTo(it) }
                true
            }
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) { false }
    }

    private companion object {
        const val MAX_PAGE = 1_500_000L
        const val MAX_ARTICLE = 4_000_000L
        const val MAX_PICTURE = 12_000_000L
    }
}
