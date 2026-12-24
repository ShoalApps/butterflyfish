package io.github.shoalapps.blobfish.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import javax.xml.parsers.SAXParserFactory

/** One article from a feed. [at] is in milliseconds. */
@Serializable
data class RssArticle(
    val feed: String,
    val id: String,
    val title: String,
    val link: String? = null,
    val author: String? = null,
    val at: Long = 0,
    /** A line or two of plain text for the list. */
    val summary: String = "",
    /** The article's own HTML, as much as the feed gives. */
    val html: String = "",
    val picture: String? = null,
    /** A podcast episode or other sound file. */
    val audio: String? = null,
) {
    val key get() = "$feed $id"
}

/** What a feed's address answered with. */
data class ParsedFeed(val title: String, val site: String?, val picture: String?, val articles: List<RssArticle>)

/** A piece of XML: enough of it for feeds and OPML. */
internal class XmlNode(val name: String, val attrs: Map<String, String>) {
    val text = StringBuilder()
    val children = mutableListOf<XmlNode>()
    /** Text and children in the order they came, for text that is itself markup. */
    val parts = mutableListOf<Any>()
    fun child(vararg names: String): XmlNode? = names.firstNotNullOfOrNull { n -> children.firstOrNull { it.name == n && (it.children.isNotEmpty() || it.text.isNotBlank() || it.attrs.isNotEmpty()) } }
    fun all(name: String) = children.filter { it.name == name }
    fun words(vararg names: String): String? = names.firstNotNullOfOrNull { n -> children.firstOrNull { it.name == n && it.text.isNotBlank() }?.text?.toString()?.trim() }
}

internal object Xml {
    private const val MAX_DEPTH = 200

    fun parse(source: String): XmlNode {
        val text = source.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        // Feeds have no use for their own entities, and they can be made to expand without end.
        require(!text.contains("<!ENTITY", ignoreCase = true)) { "Unsafe feed" }
        // Many feeds break XML's rules with stray & signs or HTML's named characters: mend those and try again.
        return runCatching { read(text) }.getOrElse { read(mend(text)) }
    }

    internal fun mend(text: String): String = Regex("&(?!(?:amp|lt|gt|quot|apos|#[0-9]+|#x[0-9a-fA-F]+);)([a-zA-Z][a-zA-Z0-9]*;)?").replace(text) { m ->
        m.groupValues[1].dropLast(1).let(HtmlReading.named::get) ?: ("&amp;" + m.groupValues[1])
    }.filter { it >= ' ' || it == '\n' || it == '\r' || it == '\t' }

    private fun read(text: String): XmlNode {
        val root = XmlNode("", emptyMap())
        val stack = ArrayDeque(listOf(root))
        SAXParserFactory.newInstance().newSAXParser().xmlReader.apply {
            val handler = object : DefaultHandler() {
                // Nothing outside the feed itself is ever fetched while reading it.
                override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))
                override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                    check(stack.size < MAX_DEPTH) { "Feed nested too deeply" }
                    val name = qName?.ifEmpty { null } ?: localName.orEmpty()
                    val node = XmlNode(name.lowercase(), (0 until attributes.length).associate { (attributes.getQName(it)?.ifEmpty { null } ?: attributes.getLocalName(it)).lowercase() to attributes.getValue(it) })
                    stack.last().run { children += node; parts += node }
                    stack.addLast(node)
                }
                override fun characters(ch: CharArray, start: Int, length: Int) { stack.last().let { it.text.append(ch, start, length); it.parts += String(ch, start, length) } }
                override fun endElement(uri: String?, localName: String?, qName: String?) { stack.removeLast() }
            }
            contentHandler = handler
            entityResolver = handler
            errorHandler = handler
        }.parse(InputSource(StringReader(text)))
        return root.children.firstOrNull() ?: throw IllegalArgumentException("Empty feed")
    }

    fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}

/** Reads RSS (0.9 to 2.0), Atom and JSON Feed. */
object RssParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** The feed in [body], or null if it isn't one (a web page, say). [url] is where it came from. */
    fun parse(body: String, url: String): ParsedFeed? {
        val start = body.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (start.startsWith("{")) return runCatching { jsonFeed(json.parseToJsonElement(start) as JsonObject, url) }.getOrNull()
        if (!start.startsWith("<") || start.startsWith("<!doctype html", true) || start.startsWith("<html", true)) return null
        val root = runCatching { Xml.parse(start) }.getOrNull() ?: return null
        return when (root.name) {
            "rss" -> root.child("channel")?.let { rss(it, it.all("item"), url) }
            "rdf:rdf", "rdf" -> root.child("channel")?.let { rss(it, root.all("item"), url) }
            "feed" -> atom(root, url)
            else -> null
        }
    }

    private fun rss(channel: XmlNode, items: List<XmlNode>, url: String): ParsedFeed {
        val site = WebAddress.resolve(url, channel.words("link"))
        val base = site ?: url
        return ParsedFeed(
            title(channel.words("title"), base), site,
            WebAddress.resolve(base, channel.child("image")?.words("url") ?: channel.child("itunes:image")?.attrs?.get("href")),
            items.map { item ->
                val guid = item.words("guid")
                val permalink = guid?.takeIf { item.child("guid")?.attrs?.get("ispermalink") != "false" && WebAddress.isWeb(it) }
                val link = WebAddress.resolve(base, item.words("link", "feedburner:origlink")) ?: permalink
                val html = item.words("content:encoded") ?: item.words("description").orEmpty()
                val enclosures = item.all("enclosure")
                article(
                    url, base, guid, item.words("title", "media:title"), link,
                    item.words("dc:creator", "itunes:author", "author"),
                    item.words("pubdate", "dc:date", "published", "date"),
                    item.words("description"), html,
                    media(item, base) ?: enclosures.firstOrNull { it.attrs["type"].orEmpty().startsWith("image/") }?.attrs?.get("url")?.let { WebAddress.resolve(base, it) },
                    enclosures.firstOrNull { it.attrs["type"].orEmpty().startsWith("audio/") }?.attrs?.get("url")?.let { WebAddress.resolve(base, it) },
                )
            }.distinctBy { it.id },
        )
    }

    private fun atom(feed: XmlNode, url: String): ParsedFeed {
        fun link(node: XmlNode, base: String) = node.all("link").let { links ->
            (links.firstOrNull { it.attrs["rel"] == null || it.attrs["rel"] == "alternate" })?.attrs?.get("href")?.let { WebAddress.resolve(base, it) }
        }
        val site = link(feed, url)
        val base = site ?: url
        val feedAuthor = feed.child("author")?.words("name")
        return ParsedFeed(
            title(feed.words("title"), base), site, WebAddress.resolve(base, feed.words("icon", "logo")),
            feed.all("entry").map { e ->
                val html = e.child("content")?.let(::atomText) ?: e.child("summary")?.let(::atomText) ?: e.child("media:group")?.words("media:description")?.let(::paragraphs).orEmpty()
                article(
                    url, base, e.words("id"), e.child("title")?.let(::atomText), link(e, base),
                    e.child("author")?.words("name") ?: feedAuthor, e.words("published", "issued", "updated", "modified"),
                    e.child("summary")?.let(::atomText), html, media(e, base),
                    e.all("link").firstOrNull { it.attrs["rel"] == "enclosure" && it.attrs["type"].orEmpty().startsWith("audio/") }?.attrs?.get("href")?.let { WebAddress.resolve(base, it) },
                )
            }.distinctBy { it.id },
        )
    }

    /** Atom's text as HTML, whichever of its three ways it's written in. */
    private fun atomText(node: XmlNode): String = when (node.attrs["type"]) {
        "xhtml", "application/xhtml+xml" -> markup(node)
        "html", "text/html" -> node.text.toString()
        else -> if (node.children.isNotEmpty()) markup(node) else paragraphs(node.text.toString())
    }

    private fun paragraphs(text: String) = Xml.escape(text.trim()).replace(Regex("\n{2,}"), "<p>").replace("\n", "<br>")

    private fun markup(node: XmlNode): String = node.parts.joinToString("") { part ->
        if (part !is XmlNode) Xml.escape(part.toString())
        else "<${part.name}${part.attrs.entries.joinToString("") { " ${it.key}=\"${Xml.escape(it.value)}\"" }}>${markup(part)}</${part.name}>"
    }

    private fun jsonFeed(feed: JsonObject, url: String): ParsedFeed? {
        fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }
        if (feed.s("version")?.contains("jsonfeed.org") != true && feed["items"] !is JsonArray) return null
        val site = WebAddress.resolve(url, feed.s("home_page_url"))
        val base = site ?: url
        return ParsedFeed(
            title(feed.s("title"), base), site, WebAddress.resolve(base, feed.s("icon") ?: feed.s("favicon")),
            (feed["items"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { e ->
                val author = ((e["authors"] as? JsonArray)?.firstOrNull() as? JsonObject ?: e["author"] as? JsonObject)?.s("name")
                val html = e.s("content_html") ?: e.s("content_text")?.let(::paragraphs).orEmpty()
                val sound = (e["attachments"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.firstOrNull { it.s("mime_type").orEmpty().startsWith("audio/") }?.s("url")
                article(url, base, e.s("id"), e.s("title")?.let(Xml::escape), WebAddress.resolve(base, e.s("url") ?: e.s("external_url")), author,
                    e.s("date_published") ?: e.s("date_modified"), e.s("summary")?.let(Xml::escape), html, WebAddress.resolve(base, e.s("image") ?: e.s("banner_image")), WebAddress.resolve(base, sound))
            }.distinctBy { it.id },
        )
    }

    private fun title(raw: String?, base: String) = raw?.let(HtmlReading::plain)?.takeIf { it.isNotBlank() } ?: WebAddress.host(base)

    private fun article(feed: String, base: String, id: String?, title: String?, link: String?, author: String?, date: String?, summary: String?, html: String, picture: String?, audio: String?): RssArticle {
        val blocks = HtmlReading.parse(html, link ?: base)
        val text = (summary?.let(HtmlReading::plain)?.takeIf { it.isNotBlank() } ?: blocks.filterIsInstance<ReadingBlock.Words>().joinToString(" ") { it.text }).replace(Regex("\\s+"), " ").trim()
        val name = title?.let(HtmlReading::plain)?.takeIf { it.isNotBlank() } ?: text.take(90).ifBlank { link?.let(WebAddress::host) ?: "Untitled" }
        return RssArticle(
            feed, id ?: link ?: "$name|${date.orEmpty()}", name, link,
            // RSS writes authors as "someone@example.com (Name)".
            author?.let { Regex("""\(([^)]+)\)\s*$""").find(it)?.groupValues?.get(1) ?: it }?.let(HtmlReading::plain)?.takeIf { it.isNotBlank() },
            date?.let(::date)?.toEpochMilli() ?: 0, if (text.length > 280) text.take(280).trimEnd() + "…" else text, html, picture ?: HtmlReading.firstPicture(blocks), audio,
        )
    }

    private fun media(node: XmlNode, base: String): String? {
        val places = listOf(node) + node.all("media:group")
        val found = places.firstNotNullOfOrNull { it.child("media:thumbnail")?.attrs?.get("url") }
            ?: places.flatMap { it.all("media:content") }.firstOrNull { it.attrs["medium"] == "image" || it.attrs["type"].orEmpty().startsWith("image/") }?.attrs?.get("url")
            ?: node.child("itunes:image")?.attrs?.get("href")
        return WebAddress.resolve(base, found)
    }

    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val zones = mapOf("EST" to -5, "EDT" to -4, "CST" to -6, "CDT" to -5, "MST" to -7, "MDT" to -6, "PST" to -8, "PDT" to -7, "BST" to 1, "CET" to 1, "CEST" to 2, "IST" to 0)
    private val mail = Regex("""(\d{1,2})[\s-]+([A-Za-z]{3})[A-Za-z]*[\s-]+(\d{2,4})(?:[\s,]+(\d{1,2}):(\d{2})(?::(\d{2}))?)?\s*([+-]\d{2}:?\d{2}|[A-Za-z]{1,5})?""")

    /** Feeds' dates: email's way (RSS) or ISO's (Atom), with the usual slips. Null if it can't be read. */
    fun date(raw: String): Instant? {
        val text = raw.trim()
        runCatching { return OffsetDateTime.parse(text.replace(' ', 'T').replace(Regex("([+-]\\d{2})(\\d{2})$"), "$1:$2")).toInstant() }
        runCatching { return LocalDateTime.parse(text.replace(' ', 'T')).toInstant(ZoneOffset.UTC) }
        runCatching { return LocalDate.parse(text).atStartOfDay().toInstant(ZoneOffset.UTC) }
        val m = mail.find(text) ?: return null
        val (day, month, year, hour, minute, second, zone) = m.destructured
        val index = months.indexOf(month.lowercase()).takeIf { it >= 0 } ?: return null
        val fullYear = year.toInt().let { if (year.length > 2) it else if (it < 70) 2000 + it else 1900 + it }
        val offset = when {
            zone.startsWith("+") || zone.startsWith("-") -> runCatching { ZoneOffset.of(zone.take(3) + ":" + zone.takeLast(2)) }.getOrDefault(ZoneOffset.UTC)
            else -> ZoneOffset.ofHours(zones[zone.uppercase()] ?: 0)
        }
        return runCatching {
            LocalDateTime.of(fullYear, index + 1, day.toInt(), hour.toIntOrNull() ?: 0, minute.toIntOrNull() ?: 0, minOf(second.toIntOrNull() ?: 0, 59)).toInstant(offset)
        }.getOrNull()
    }

    /** The feeds a web page says it has. */
    fun linked(page: String, url: String): List<Pair<String, String>> = Regex("<link\\s[^>]*>", RegexOption.IGNORE_CASE).findAll(page).mapNotNull { m ->
        val attrs = HtmlReading.attributes(m.value.drop(5).trimEnd('>', '/'))
        val type = attrs["type"].orEmpty().lowercase()
        if (attrs["rel"].orEmpty().lowercase().split(' ').none { it == "alternate" } || !(type.contains("rss") || type.contains("atom") || type == "application/feed+json" || type == "application/json")) return@mapNotNull null
        WebAddress.resolve(url, attrs["href"])?.let { it to (attrs["title"]?.ifBlank { null } ?: WebAddress.host(it)) }
    }.distinctBy { it.first }.toList()
}

/** The list of feeds that readers swap between each other. */
object Opml {
    data class Entry(val url: String, val title: String, val folder: String)

    fun read(text: String): List<Entry> {
        val root = Xml.parse(text)
        require(root.name == "opml") { "Not a list of feeds" }
        val out = mutableListOf<Entry>()
        fun walk(node: XmlNode, folder: String) {
            node.all("outline").forEach { o ->
                val url = o.attrs["xmlurl"]?.let(WebAddress::typed)
                val name = (o.attrs["title"] ?: o.attrs["text"]).orEmpty().trim()
                if (url != null) out += Entry(url, name.ifBlank { WebAddress.host(url) }, folder)
                walk(o, if (url == null) name else folder)
            }
        }
        root.child("body")?.let { walk(it, "") }
        return out.distinctBy { it.url }
    }

    fun write(entries: List<Entry>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<opml version=\"2.0\">\n  <head><title>CuttleFeed subscriptions</title></head>\n  <body>\n")
        fun line(e: Entry, pad: String) = append("$pad<outline type=\"rss\" text=\"${Xml.escape(e.title)}\" title=\"${Xml.escape(e.title)}\" xmlUrl=\"${Xml.escape(e.url)}\"/>\n")
        entries.filter { it.folder.isBlank() }.forEach { line(it, "    ") }
        entries.filter { it.folder.isNotBlank() }.groupBy { it.folder }.forEach { (folder, list) ->
            append("    <outline text=\"${Xml.escape(folder)}\" title=\"${Xml.escape(folder)}\">\n")
            list.forEach { line(it, "      ") }
            append("    </outline>\n")
        }
        append("  </body>\n</opml>\n")
    }
}
