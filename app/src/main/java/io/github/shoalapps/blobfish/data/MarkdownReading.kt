package io.github.shoalapps.blobfish.data

/** Lemmy's Markdown, as far as people use it in posts and comments. Anything unusual stays readable as typed. */
object MarkdownReading {
    private val fence = Regex("""^\s{0,3}(```+|~~~+)\s*(\S*)\s*$""")
    private val headingLine = Regex("""^\s{0,3}(#{1,6})\s+(.+?)\s*#*\s*$""")
    private val rule = Regex("""^\s{0,3}([-*_])(\s*\1){2,}\s*$""")
    private val item = Regex("""^(\s*)([-*+]|\d{1,9}[.)])\s+(.*)$""")
    private val spoiler = Regex("""^\s*:::+\s*(?:spoiler\s*(.*))?$""", RegexOption.IGNORE_CASE)
    private val lonePicture = Regex("""^\s*!\[([^\]]*)]\(\s*<?([^\s)>]+)>?(?:\s+["'][^)]*)?\s*\)\s*$""")

    /** [server] is where /c/ and /u/ links without a host lead. */
    fun parse(markdown: String, server: String? = null): List<ReadingBlock> {
        val out = mutableListOf<ReadingBlock>()
        val lines = markdown.replace("\r\n", "\n").split("\n")
        val paragraph = StringBuilder()
        var quote = 0
        var marker: String? = null
        var indent = 0
        fun flush() {
            if (paragraph.isNotBlank()) words(paragraph.toString(), server, quote = quote, marker = marker, indent = indent)?.let { out += it }
            paragraph.setLength(0)
            marker = null; indent = 0; quote = 0
        }
        var i = 0
        while (i < lines.size) {
            var line = lines[i++]
            var depth = 0
            while (true) { val t = line.trimStart(); if (t.startsWith(">") && line.length - t.length < 4) { depth++; line = t.drop(1).removePrefix(" ") } else break }
            val fenced = fence.find(line)
            if (fenced != null) {
                flush()
                val mark = fenced.groupValues[1]
                val code = StringBuilder()
                while (i < lines.size) {
                    val inner = lines[i++].let { l -> if (depth > 0) l.trimStart().removePrefix(">").removePrefix(" ") else l }
                    if (inner.trim().startsWith(mark) && inner.trim().all { it == mark[0] }) break
                    code.append(inner).append('\n')
                }
                code.toString().trimEnd().takeIf { it.isNotEmpty() }?.let { out += ReadingBlock.Code(it) }
                continue
            }
            if (line.isBlank()) { flush(); continue }
            val hiddenPart = spoiler.find(line)
            if (hiddenPart != null) {
                // A spoiler's title stands above it; the lines that open and close it are left out.
                flush()
                val title = hiddenPart.groupValues[1].trim()
                if (title.isNotEmpty()) words("**$title**", server, quote = depth)?.let { out += it }
                continue
            }
            val picture = lonePicture.find(line)?.let { m -> WebAddress.resolve(server, m.groupValues[2])?.let { ReadingBlock.Picture(it, m.groupValues[1]) } }
            if (picture != null) { flush(); out += picture; continue }
            val h = headingLine.find(line)
            if (h != null) { flush(); words(h.groupValues[2], server, heading = h.groupValues[1].length, quote = depth)?.let { out += it }; continue }
            if (rule.matches(line)) { flush(); out += ReadingBlock.Rule; continue }
            val li = item.find(line)
            if (li != null) {
                flush()
                quote = depth
                val bullet = li.groupValues[2]
                marker = if (bullet[0].isDigit()) bullet.dropLast(1) + "." else "•"
                indent = 1 + li.groupValues[1].replace("\t", "    ").length / 2
                paragraph.append(li.groupValues[3])
                continue
            }
            if (paragraph.isNotEmpty() && depth != quote && depth > 0) flush()
            if (paragraph.isEmpty()) quote = depth
            if (paragraph.isNotEmpty()) paragraph.append('\n')
            paragraph.append(line)
        }
        flush()
        return out
    }

    fun plain(markdown: String): String = parse(markdown).filterIsInstance<ReadingBlock.Words>().joinToString(" ") { it.text }.replace(Regex("\\s+"), " ").trim()

    private fun words(source: String, server: String?, heading: Int = 0, quote: Int = 0, marker: String? = null, indent: Int = 0): ReadingBlock.Words? {
        val w = WordsBuilder()
        // Two spaces or a backslash at a line's end break it; otherwise lines run together.
        val text = source.replace(Regex("(?: {2,}|\\\\)\n"), "\u0001").replace(Regex("\\s*\n\\s*"), " ").replace('\u0001', '\n')
        inline(text, w, server, 0)
        return w.take(heading, quote, marker, indent)
    }

    // Possessive, so a long line with an unmatched bracket is given up on at once.
    private val link = Regex("""^!?\[((?:[^\[\]]++|\[[^\[\]]*+\])*+)\]\(\s*<?((?:[^\s()<>]++|\([^\s()]*+\))++)>?(?:\s+["'][^)]*)?\s*\)""")
    private val address = Regex("""^https?://[^\s<>]+""", RegexOption.IGNORE_CASE)
    private val place = Regex("""^([!@])([A-Za-z0-9_]{2,})@([A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+)""")

    private fun inline(s: String, w: WordsBuilder, server: String?, depth: Int) {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val rest = s.substring(i)
            if (c == '\\' && i + 1 < s.length && s[i + 1] in "\\`*_{}[]()#+-.!~>|^") { w.append(s[i + 1].toString()); i += 2; continue }
            if (c == '`') {
                val ticks = rest.takeWhile { it == '`' }
                val end = s.indexOf(ticks, i + ticks.length)
                if (end > 0) { val start = w.length; w.append(s.substring(i + ticks.length, end).trim()); w.span(start, TextStyleKind.CODE); i = end + ticks.length; continue }
            }
            if ((c == '[' || (c == '!' && rest.startsWith("!["))) && depth < 6) link.find(rest)?.let { m ->
                val start = w.length
                val label = m.groupValues[1].ifBlank { m.groupValues[2] }
                inline(label, w, null, depth + 1)
                WebAddress.resolve(server, m.groupValues[2])?.let { w.span(start, link = it) }
                i += m.value.length
                m
            }?.let { continue }
            if (c == '<') Regex("^<(https?://[^\\s>]+)>").find(rest)?.let { m -> val start = w.length; w.append(m.groupValues[1]); w.span(start, link = m.groupValues[1]); i += m.value.length; m }?.let { continue }
            val wordStart = i == 0 || !s[i - 1].isLetterOrDigit()
            if ((c == 'h' || c == 'H') && wordStart) address.find(rest)?.let { m ->
                var url = m.value.trimEnd('.', ',', ';', ':', '!', '?', '*', '_', '\'', '"')
                if (url.endsWith(")") && url.count { it == ')' } > url.count { it == '(' }) url = url.dropLast(1)
                val start = w.length; w.append(url); w.span(start, link = url); i += url.length; m
            }?.let { continue }
            if ((c == '!' || c == '@') && wordStart) place.find(rest)?.let { m ->
                // !community@server and @person@server, Lemmy's own way of naming places and people.
                val (sign, name, host) = m.destructured
                val start = w.length; w.append(m.value); w.span(start, link = "https://$host/${if (sign == "!") "c" else "u"}/$name"); i += m.value.length; m
            }?.let { continue }
            val style = marks.firstOrNull { rest.startsWith(it.first) }
            if (style != null && depth < 6) {
                val (mark, kind) = style
                val inWord = mark[0] == '_' && i > 0 && s[i - 1].isLetterOrDigit()
                val end = if (inWord || s.getOrNull(i + mark.length)?.isWhitespace() != false) -1 else closing(s, mark, i + mark.length)
                if (end > 0) {
                    val start = w.length
                    inline(s.substring(i + mark.length, end), w, server, depth + 1)
                    kind.forEach { w.span(start, it) }
                    i = end + mark.length
                    continue
                }
                w.append(mark); i += mark.length; continue
            }
            if (c == '&') Regex("^&#?\\w{2,30};").find(rest)?.let { m -> w.append(HtmlReading.entities(m.value)); i += m.value.length; m }?.let { continue }
            w.append(c.toString())
            i++
        }
    }

    private val marks = listOf(
        "***" to listOf(TextStyleKind.BOLD, TextStyleKind.ITALIC), "**" to listOf(TextStyleKind.BOLD), "__" to listOf(TextStyleKind.BOLD),
        "~~" to listOf(TextStyleKind.STRIKE), "*" to listOf(TextStyleKind.ITALIC), "_" to listOf(TextStyleKind.ITALIC),
    )

    /** Where [mark] closes: right after a word, and not part of a longer run of the same mark. */
    private fun closing(s: String, mark: String, from: Int): Int {
        var at = s.indexOf(mark, from)
        while (at >= 0) {
            val after = s.getOrNull(at + mark.length)
            val ok = at > from && !s[at - 1].isWhitespace() && s[at - 1] != '\\' &&
                (mark.length > 1 || (after != mark[0] && s[at - 1] != mark[0])) && (mark[0] != '_' || after?.isLetterOrDigit() != true)
            if (ok) return at
            at = s.indexOf(mark, at + 1)
        }
        return -1
    }
}
