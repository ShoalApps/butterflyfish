package io.github.shoalapps.blobfish.data

/** Turns the HTML in feeds into text, pictures and code to lay out. Scripts, styles and forms are left out. */
object HtmlReading {
    private val hidden = setOf("script", "style", "head", "noscript", "template", "form", "button", "select", "textarea", "svg", "math", "object")
    private val blocks = setOf("p", "div", "section", "article", "header", "footer", "main", "aside", "figure", "figcaption", "table", "tr", "ul", "ol", "li",
        "blockquote", "pre", "h1", "h2", "h3", "h4", "h5", "h6", "hr", "dl", "dt", "dd", "address", "details", "summary", "body", "html", "center", "video", "audio", "iframe")
    private val styles = mapOf("b" to TextStyleKind.BOLD, "strong" to TextStyleKind.BOLD, "i" to TextStyleKind.ITALIC, "em" to TextStyleKind.ITALIC, "cite" to TextStyleKind.ITALIC,
        "s" to TextStyleKind.STRIKE, "del" to TextStyleKind.STRIKE, "strike" to TextStyleKind.STRIKE, "code" to TextStyleKind.CODE, "kbd" to TextStyleKind.CODE, "samp" to TextStyleKind.CODE, "tt" to TextStyleKind.CODE)
    private val attribute = Regex("""([^\s=/>"']+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+)))?""")

    private class Open(val tag: String, val start: Int, val link: String? = null)
    private class ListState(val ordered: Boolean, var next: Int)

    fun parse(html: String, base: String? = null): List<ReadingBlock> {
        val out = mutableListOf<ReadingBlock>()
        val words = WordsBuilder()
        val open = ArrayDeque<Open>()
        val lists = ArrayDeque<ListState>()
        var heading = 0
        var quote = 0
        var marker: String? = null
        var pre: StringBuilder? = null

        fun flush() {
            // A style can carry on past a paragraph (<b><p>…): close it here and pick it up again after.
            open.forEach { o -> words.span(o.start, styles[o.tag], o.link) }
            words.take(heading, quote, marker, lists.size)?.let { out += it; marker = null }
            val again = open.map { Open(it.tag, 0, it.link) }
            open.clear(); open.addAll(again)
        }
        fun close(tag: String) {
            val at = open.indexOfLast { it.tag == tag }
            if (at < 0) return
            val o = open.removeAt(at)
            words.span(o.start, styles[tag], o.link)
        }

        var i = 0
        while (i < html.length) {
            val lt = html.indexOf('<', i)
            val textEnd = if (lt < 0) html.length else lt
            if (textEnd > i) {
                val text = entities(html.substring(i, textEnd))
                pre?.append(text) ?: words.appendCollapsed(text)
            }
            if (lt < 0) break
            if (html.startsWith("<!--", lt)) { i = html.indexOf("-->", lt + 4).let { if (it < 0) html.length else it + 3 }; continue }
            val next = html.getOrNull(lt + 1)
            if (next == null || !(next.isLetter() || next == '/' || next == '!' || next == '?')) {
                // A stray "<", as in "a < b".
                pre?.append('<') ?: words.append("<")
                i = lt + 1
                continue
            }
            val gt = tagEnd(html, lt + 1)
            val inside = html.substring(lt + 1, gt)
            i = minOf(gt + 1, html.length)
            val closing = inside.startsWith("/")
            val name = inside.removePrefix("/").takeWhile { it.isLetterOrDigit() || it == ':' || it == '-' }.lowercase()
            if (name.isEmpty()) continue
            if (name in hidden) {
                if (!closing && !inside.endsWith("/")) i = endOf(html, name, i)
                continue
            }
            if (pre != null) {
                when {
                    name == "pre" && closing -> { pre.toString().trim('\n').trimEnd().takeIf { it.isNotEmpty() }?.let { out += ReadingBlock.Code(it) }; pre = null }
                    name == "br" -> pre.append('\n')
                }
                continue
            }
            val attrs by lazy(LazyThreadSafetyMode.NONE) { attributes(inside.drop(name.length)) }
            if (name in blocks) flush()
            when (name) {
                "br" -> words.newline()
                "hr" -> out += ReadingBlock.Rule
                "pre" -> if (!closing) pre = StringBuilder()
                "h1", "h2", "h3", "h4", "h5", "h6" -> heading = if (closing) 0 else name[1].digitToInt()
                "blockquote" -> quote = if (closing) maxOf(0, quote - 1) else quote + 1
                "ul", "ol" -> if (closing) { lists.removeLastOrNull(); marker = null } else lists.addLast(ListState(name == "ol", attrs["start"]?.toIntOrNull() ?: 1))
                "li" -> marker = if (closing) null else lists.lastOrNull()?.takeIf { it.ordered }?.let { "${it.next++}." } ?: "•"
                "td", "th" -> if (closing) words.append("  ")
                "q" -> words.append(if (closing) "”" else "“")
                "a" -> if (closing) close("a") else open.addLast(Open("a", words.length, WebAddress.resolve(base, attrs["href"])))
                "img" -> picture(attrs, base)?.let { flush(); out += it.copy(link = open.lastOrNull { o -> o.link != null }?.link) }
                "video", "audio", "iframe" -> if (!closing) {
                    val poster = WebAddress.resolve(base, attrs["poster"])
                    if (poster != null) out += ReadingBlock.Picture(poster)
                    WebAddress.resolve(base, attrs["src"])?.let { src ->
                        val label = if (name == "audio") "Listen" else "Watch"
                        val text = "$label: ${WebAddress.host(src)}"
                        out += ReadingBlock.Words(text, listOf(ReadingSpan(0, text.length, link = watchPage(src))))
                    }
                }
                in styles -> if (closing) close(name) else open.addLast(Open(name, words.length))
            }
        }
        pre?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out += ReadingBlock.Code(it) }
        flush()
        return out
    }

    /** The words alone, on one line: titles and summaries. */
    fun plain(html: String): String = parse(html).filterIsInstance<ReadingBlock.Words>().joinToString(" ") { it.text }.replace(Regex("\\s+"), " ").trim()

    fun firstPicture(blocks: List<ReadingBlock>): String? = blocks.firstNotNullOfOrNull { (it as? ReadingBlock.Picture)?.url }

    /** The tag's closing ">", ignoring any inside quoted attributes. */
    internal fun tagEnd(html: String, from: Int): Int {
        var quoted: Char? = null
        for (i in from until html.length) {
            val c = html[i]
            if (quoted != null) { if (c == quoted) quoted = null }
            else if ((c == '"' || c == '\'') && html.substring(maxOf(from, i - 2), i).trimEnd().endsWith("=")) quoted = c
            else if (c == '>') return i
        }
        // An unclosed quote: settle for the first ">".
        return html.indexOf('>', from).let { if (it < 0) html.length else it }
    }

    private fun endOf(html: String, tag: String, from: Int): Int {
        val end = html.indexOf("</$tag", from, ignoreCase = true)
        return if (end < 0) html.length else html.indexOf('>', end).let { if (it < 0) html.length else it + 1 }
    }

    internal fun attributes(text: String): Map<String, String> = attribute.findAll(text).associate { m ->
        m.groupValues[1].lowercase() to entities(m.groupValues.drop(2).firstOrNull { it.isNotEmpty() }.orEmpty())
    }

    private fun picture(attrs: Map<String, String>, base: String?): ReadingBlock.Picture? {
        // One-pixel pictures count visits. Showing them would report you, so they aren't loaded.
        if (attrs["width"]?.toIntOrNull()?.let { it <= 2 } == true || attrs["height"]?.toIntOrNull()?.let { it <= 2 } == true) return null
        // Pages that load pictures late keep the real address elsewhere.
        val url = listOf("data-src", "data-lazy-src", "src").firstNotNullOfOrNull { WebAddress.resolve(base, attrs[it]) }
            ?: WebAddress.resolve(base, attrs["srcset"]?.substringBefore(',')?.trim()?.substringBefore(' ')) ?: return null
        return ReadingBlock.Picture(url, attrs["alt"].orEmpty().trim())
    }

    /** An embedded player's own page, which opens properly in a browser or video app. */
    private fun watchPage(src: String): String =
        Regex("""youtube(?:-nocookie)?\.com/embed/([\w-]{6,})""").find(src)?.let { "https://www.youtube.com/watch?v=${it.groupValues[1]}" } ?: src

    private val entity = Regex("&(#[xX][0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z][a-zA-Z0-9]{1,30});")
    internal val named = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0", "hellip" to "…", "mdash" to "—", "ndash" to "–",
        "lsquo" to "‘", "rsquo" to "’", "sbquo" to "‚", "ldquo" to "“", "rdquo" to "”", "bdquo" to "„", "laquo" to "«", "raquo" to "»", "lsaquo" to "‹", "rsaquo" to "›",
        "bull" to "•", "middot" to "·", "copy" to "©", "reg" to "®", "trade" to "™", "deg" to "°", "times" to "×", "divide" to "÷", "plusmn" to "±", "minus" to "−",
        "frac12" to "½", "frac14" to "¼", "frac34" to "¾", "euro" to "€", "pound" to "£", "yen" to "¥", "cent" to "¢", "sect" to "§", "para" to "¶", "dagger" to "†",
        "larr" to "←", "rarr" to "→", "uarr" to "↑", "darr" to "↓", "ensp" to "\u2002", "emsp" to "\u2003", "thinsp" to "\u2009", "shy" to "", "zwj" to "\u200D", "zwnj" to "\u200C",
        "agrave" to "à", "aacute" to "á", "acirc" to "â", "atilde" to "ã", "auml" to "ä", "aring" to "å", "aelig" to "æ", "ccedil" to "ç", "egrave" to "è", "eacute" to "é", "ecirc" to "ê", "euml" to "ë",
        "igrave" to "ì", "iacute" to "í", "icirc" to "î", "iuml" to "ï", "ntilde" to "ñ", "ograve" to "ò", "oacute" to "ó", "ocirc" to "ô", "otilde" to "õ", "ouml" to "ö", "oslash" to "ø", "oelig" to "œ",
        "ugrave" to "ù", "uacute" to "ú", "ucirc" to "û", "uuml" to "ü", "yacute" to "ý", "yuml" to "ÿ", "szlig" to "ß",
        "Agrave" to "À", "Aacute" to "Á", "Acirc" to "Â", "Atilde" to "Ã", "Auml" to "Ä", "Aring" to "Å", "AElig" to "Æ", "Ccedil" to "Ç", "Egrave" to "È", "Eacute" to "É", "Ecirc" to "Ê", "Euml" to "Ë",
        "Iacute" to "Í", "Icirc" to "Î", "Ntilde" to "Ñ", "Oacute" to "Ó", "Ocirc" to "Ô", "Ouml" to "Ö", "Oslash" to "Ø", "Uacute" to "Ú", "Ucirc" to "Û", "Uuml" to "Ü",
    )

    fun entities(text: String): String = if ('&' !in text) text else entity.replace(text) { m ->
        val name = m.groupValues[1]
        val code = when {
            name.startsWith("#x", true) -> name.drop(2).toIntOrNull(16)
            name.startsWith("#") -> name.drop(1).toIntOrNull()
            else -> return@replace named[name] ?: m.value
        }
        if (code == null || code == 0 || code in 0xD800..0xDFFF || !Character.isValidCodePoint(code)) "\uFFFD" else String(Character.toChars(code))
    }
}
