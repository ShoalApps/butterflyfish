package io.github.shoalapps.blobfish.data

/** How a stretch of an article's or comment's text looks. */
enum class TextStyleKind { BOLD, ITALIC, STRIKE, CODE }

/** A styled or linked stretch of a [ReadingBlock.Words]. */
data class ReadingSpan(val start: Int, val end: Int, val style: TextStyleKind? = null, val link: String? = null)

/**
 * A piece of an article or a Lemmy post, ready to lay out. Feeds write HTML and Lemmy writes
 * Markdown; both become these, so they read the same (see HtmlReading and MarkdownReading).
 */
sealed interface ReadingBlock {
    data class Words(
        val text: String,
        val spans: List<ReadingSpan> = emptyList(),
        /** 1 to 6 for a heading, 0 for ordinary text. */
        val heading: Int = 0,
        /** How many quotes this is inside. */
        val quote: Int = 0,
        /** A list item's bullet or number. */
        val marker: String? = null,
        /** How deep in lists this is. */
        val indent: Int = 0,
    ) : ReadingBlock
    data class Code(val text: String) : ReadingBlock
    data class Picture(val url: String, val alt: String = "", val link: String? = null) : ReadingBlock
    data object Rule : ReadingBlock
}

/** Web addresses found in feeds. Anything but http(s) is refused, so a feed can't open other apps. */
object WebAddress {
    /** [address] as a full address, worked out from [base] when it's a partial one; null if it isn't one for the web. */
    fun resolve(base: String?, address: String?): String? {
        val raw = address?.trim()?.replace(" ", "%20")?.takeIf { it.isNotEmpty() && !it.startsWith("#") } ?: return null
        val full = when {
            raw.startsWith("//") -> "https:$raw"
            Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(raw) -> raw
            base == null -> return null
            else -> runCatching { java.net.URI(base).let { if (it.path.isNullOrEmpty()) java.net.URI("$base/") else it }.resolve(raw).toString() }.getOrNull() ?: return null
        }
        return full.takeIf { isWeb(it) }
    }

    fun isWeb(address: String) = address.startsWith("https://", true) || address.startsWith("http://", true)

    /** What someone typed, as a secure address: "example.com/feed" becomes "https://example.com/feed". */
    fun typed(text: String): String? {
        val raw = text.trim().removePrefix("feed://").removePrefix("feed:").trim()
        val full = when {
            raw.startsWith("https://", true) -> raw
            raw.startsWith("http://", true) -> "https://" + raw.substring(7)
            "://" in raw -> return null
            else -> "https://$raw"
        }
        val host = runCatching { java.net.URI(full).host }.getOrNull() ?: return null
        return full.takeIf { '.' in host }
    }

    fun host(address: String): String = runCatching { java.net.URI(address).host }.getOrNull().orEmpty().removePrefix("www.")
}

/** Builds [ReadingBlock.Words], keeping spans in step with the text. */
internal class WordsBuilder {
    private val text = StringBuilder()
    private val spans = mutableListOf<ReadingSpan>()
    val length get() = text.length
    val blank get() = text.isBlank()

    fun append(s: String) { text.append(s) }

    /** Adds text the way HTML shows it: runs of spaces and line breaks count as one space. */
    fun appendCollapsed(s: String) {
        for (c in s) {
            if (c == ' ' || c == '\n' || c == '\t' || c == '\r' || c == '\u000C') {
                if (text.isNotEmpty() && text.last() != ' ' && text.last() != '\n') text.append(' ')
            } else text.append(c)
        }
    }

    fun newline() {
        while (text.isNotEmpty() && text.last() == ' ') text.setLength(text.length - 1)
        text.append('\n')
    }

    fun span(start: Int, style: TextStyleKind? = null, link: String? = null) {
        if (length > start) spans += ReadingSpan(start, length, style, link)
    }

    /** The finished text without blank edges, or null if there's nothing in it. Starts afresh after. */
    fun take(heading: Int = 0, quote: Int = 0, marker: String? = null, indent: Int = 0): ReadingBlock.Words? {
        val raw = text.toString()
        val from = raw.indexOfFirst { !it.isWhitespace() }
        val result = if (from < 0) null else {
            val to = raw.indexOfLast { !it.isWhitespace() } + 1
            ReadingBlock.Words(raw.substring(from, to), spans.mapNotNull {
                val start = (it.start - from).coerceIn(0, to - from)
                val end = (it.end - from).coerceIn(0, to - from)
                if (end > start) it.copy(start = start, end = end) else null
            }, heading, quote, marker, indent)
        }
        text.setLength(0)
        spans.clear()
        return result
    }
}
