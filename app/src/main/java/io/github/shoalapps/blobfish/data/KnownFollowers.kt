package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** The people you follow who follow someone: how many, and the few Bluesky sends along with a profile. */
data class KnownFollowers(val count: Int, val some: List<Author>) {
    /** "Followed by Ana, Ben and 3 others you follow". */
    val summary: String get() {
        val names = some.take(2).map { it.name }
        val others = count - names.size
        return "Followed by " + when {
            names.isEmpty() -> if (count == 1) "1 person you follow" else "$count people you follow"
            others <= 0 -> names.joinToString(" and ")
            else -> names.joinToString(", ") + " and " + if (others == 1) "1 other you follow" else "$others others you follow"
        }
    }

    companion object {
        /** From a profile's "viewer"; null when there are none, or when signed out. */
        fun parse(viewer: JsonObject?, author: (JsonObject) -> Author?): KnownFollowers? {
            val known = viewer?.get("knownFollowers").obj ?: return null
            val some = (known["followers"] as? JsonArray).orEmpty().mapNotNull { it.obj?.let(author) }
            // The count is the server's: it only ever sends the first few people.
            val count = maxOf(known.int("count"), some.size)
            return if (count == 0) null else KnownFollowers(count, some)
        }
    }
}

/** A bio is stored as plain text, so its links, @handles and #tags have to be found each time. */
object BioText {
    // X handles have no dots. One followed by a dot is a Bluesky handle written in an X bio.
    private val xMention = Regex("""(?<![\w@/])@(\w{1,15})(?![\w@]|\.\w)""")

    /** Facets for a bio. A mention holds a handle rather than a DID; profiles open by either. */
    fun facets(text: String, twitter: Boolean = false): List<RichText.Facet> {
        val found = RichText.detect(text).filter { !twitter || it.kind != RichText.Facet.Kind.MENTION }
        val links = found.filter { it.kind == RichText.Facet.Kind.LINK }
        val onX = if (!twitter) emptyList() else xMention.findAll(text)
            .filter { m -> links.none { it.start <= m.range.first && it.end > m.range.first } }
            .map { RichText.Found(it.range.first, it.range.last + 1, RichText.Facet.Kind.MENTION, TwitterParse.PREFIX + "@" + it.groupValues[1]) }
            .toList()
        return (found + onX).sortedBy { it.start }
            .map { RichText.Facet(RichText.byteIndex(text, it.start), RichText.byteIndex(text, it.end), it.kind, it.value) }
    }
}
