package io.github.shoalapps.blobfish.data

/**
 * Finds the article on a web page, for feeds that only give the opening lines: the smallest part of the
 * page that holds most of its paragraphs, without menus, share buttons, comments and the like.
 */
object WholeArticle {
    private class Node(val name: String, val tag: String, val parent: Node?) {
        /** Text and elements, in order. */
        val inside = ArrayList<Any>()
        /** Letters outside any smaller block, and how many of those are links. */
        var own = 0
        var linked = 0
        /** Letters in real paragraphs, here and further down. */
        var prose = 0
    }

    private val blocks = setOf("html", "body", "p", "div", "section", "article", "main", "header", "footer", "aside", "nav", "figure", "figcaption", "table", "tbody", "thead", "tr", "td", "th",
        "ul", "ol", "li", "dl", "dt", "dd", "blockquote", "pre", "h1", "h2", "h3", "h4", "h5", "h6", "form", "address", "details", "summary", "center")
    private val single = setOf("br", "img", "hr", "input", "meta", "link", "source", "wbr", "area", "base", "col", "embed", "track", "param")
    private val skipped = setOf("script", "style", "noscript", "template", "svg", "math", "button", "select", "textarea", "head", "object")
    private val never = setOf("nav", "footer", "aside", "form", "dialog")
    private val prose = setOf("p", "div", "section", "article", "main", "td", "pre", "blockquote", "center")
    private val extras = Regex("(^|[\\s_-])(comments?|disqus|shar(e|ing)|social|related|recommend(ed|ations?)?|promos?|sidebar|newsletter|subscribe|sign-?up|cookies?|consent|ads?|advert\\w*|sponsor\\w*|" +
        "nav|navigation|menu|breadcrumbs?|footer|popup|modal|toolbar|read-?more|more-stories|most-(read|popular)|trending|tags?|author-bio|pagination|skip-link)([\\s_-]|$)", RegexOption.IGNORE_CASE)
    private val whole = setOf("p", "pre", "blockquote")
    private const val DEEPEST = 200

    /** The article's HTML from [page], or null when nothing on it looks like one. */
    fun find(page: String): String? {
        val root = read(page)
        prune(root, root.prose)
        val total = root.prose
        if (total < 250) return null
        // A page often says itself where its article is; a short one may only be a teaser for another.
        var best = root
        var most = 0
        fun marked(node: Node) {
            val says = node.name == "article" || node.name == "main" || "articlebody" in node.tag.lowercase()
            if (says && node.prose > most && node.prose * 10 >= total * 3) { best = node; most = node.prose }
            node.inside.forEach { if (it is Node) marked(it) }
        }
        marked(root)
        while (true) {
            val smaller = best.inside.filterIsInstance<Node>().firstOrNull { it.name !in whole && it.prose * 4 >= best.prose * 3 } ?: break
            best = smaller
        }
        return StringBuilder().also { out -> best.inside.forEach { write(it, out) } }.toString()
    }

    private fun read(page: String): Node {
        val root = Node("html", "", null)
        var at = root
        var depth = 0
        var i = 0
        fun close(node: Node) {
            finish(node)
            at = node.parent!!
            depth--
        }
        while (i < page.length) {
            val lt = page.indexOf('<', i).let { if (it < 0) page.length else it }
            if (lt > i) {
                val text = page.substring(i, lt)
                at.inside += text
                at.own += letters(text)
            }
            if (lt == page.length) break
            if (page.startsWith("<!--", lt)) { i = page.indexOf("-->", lt + 4).let { if (it < 0) page.length else it + 3 }; continue }
            val next = page.getOrNull(lt + 1)
            if (next == null || !(next.isLetter() || next == '/' || next == '!' || next == '?')) { at.inside += "&lt;"; i = lt + 1; continue }
            val gt = HtmlReading.tagEnd(page, lt + 1)
            val tag = page.substring(lt + 1, gt)
            i = minOf(gt + 1, page.length)
            val name = tag.removePrefix("/").takeWhile { it.isLetterOrDigit() || it == ':' || it == '-' }.lowercase()
            if (name.isEmpty() || name == "html" || name == "body") continue
            if (tag.startsWith("/")) {
                var open: Node? = at
                while (open != null && open.name != name) open = open.parent
                // A closing tag for something that was never opened is ignored.
                if (open?.parent != null) { while (at !== open) close(at); close(open) }
                continue
            }
            if (name in skipped) {
                if (!tag.endsWith("/")) i = page.indexOf("</$name", i, ignoreCase = true).let { e -> if (e < 0) page.length else page.indexOf('>', e).let { if (it < 0) page.length else it + 1 } }
                continue
            }
            // These end by themselves when the next one starts.
            if (name in blocks && at.name == "p" || name == "li" && at.name == "li") close(at)
            val node = Node(name, tag, at)
            at.inside += node
            if (name !in single && !tag.endsWith("/") && depth < DEEPEST) { at = node; depth++ }
        }
        while (at !== root) close(at)
        finish(root)
        return root
    }

    /**
     * Takes out the parts that aren't the article, unless one holds most of the page's [total]: some sites
     * put everything in a form, or name the part around the article after the sidebar next to it.
     */
    private fun prune(node: Node, total: Int) {
        val inside = node.inside.toList()
        node.inside.clear()
        for (c in inside) {
            if (c is Node) {
                if (c.prose * 5 < total * 3 && (c.name in never || isExtra(c))) { node.prose -= c.prose; continue }
                val had = c.prose
                prune(c, total)
                node.prose -= had - c.prose
            }
            node.inside += c
        }
    }

    /** Adds up what's in [node] once it's complete. */
    private fun finish(node: Node) {
        for (c in node.inside) {
            if (c !is Node) continue
            node.prose += c.prose
            if (c.name !in blocks) { node.own += c.own; node.linked += if (c.name == "a") c.own else c.linked }
        }
        if (node.name in prose && node.own >= 40 && node.linked * 2 < node.own) node.prose += node.own
    }

    private fun isExtra(node: Node): Boolean {
        if (node.name !in blocks || ' ' !in node.tag) return false
        val attrs = HtmlReading.attributes(node.tag.drop(node.name.length).take(2000))
        return "hidden" in attrs || attrs["aria-hidden"] == "true" || attrs["role"] in setOf("navigation", "complementary", "dialog", "banner") ||
            extras.containsMatchIn(attrs["class"].orEmpty()) || extras.containsMatchIn(attrs["id"].orEmpty())
    }

    private fun letters(text: String): Int = text.count { !it.isWhitespace() }

    private fun write(part: Any, out: StringBuilder) {
        if (part !is Node) { out.append(part as String); return }
        out.append('<').append(part.tag).append('>')
        if (part.name in single || part.tag.endsWith("/")) return
        part.inside.forEach { write(it, out) }
        out.append("</").append(part.name).append('>')
    }
}
