package io.github.shoalapps.blobfish.data

import kotlinx.coroutines.CancellationException
import java.time.Instant

/**
 * Several feeds read as one, newest first. Each is asked for its next page only once everything
 * from its last one has been shown, so nothing turns up out of order. A feed that fails is left
 * out rather than spoiling the others.
 */
class MixedFeed<T>(private val sources: List<Source<T>>) {
    class Source<T>(val name: String, val load: suspend (String?) -> Page<T>, /** Null keeps the item beside the one before it. */ val time: (T) -> Instant?)
    private class Line<T>(val source: Source<T>) { val waiting = ArrayDeque<Pair<T, Instant>>(); var cursor: String? = null; var done = false; var last: Instant = Instant.MAX }

    private val lines = sources.map { Line(it) }
    /** Names of the feeds that couldn't be read. */
    val failed = linkedSetOf<String>()
    val more get() = lines.any { !it.done || it.waiting.isNotEmpty() }

    suspend fun next(count: Int = 30): List<T> {
        val out = mutableListOf<T>()
        var problem: Exception? = null
        while (out.size < count) {
            for (line in lines) {
                // Pages can come back empty with more to follow; give up on one after a few.
                var tries = 0
                while (line.waiting.isEmpty() && !line.done) {
                    try {
                        val page = line.source.load(line.cursor)
                        page.items.forEach { item ->
                            // Within a feed the order is the feed's own: a repost of something old stays where it is.
                            val at = minOf(line.source.time(item) ?: line.last, line.last)
                            line.last = at
                            line.waiting += item to at
                        }
                        line.done = page.cursor == null || page.cursor == line.cursor || ++tries > 3
                        line.cursor = page.cursor
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        problem = problem ?: e
                        failed += line.source.name
                        line.done = true
                    }
                }
            }
            val newest = lines.filter { it.waiting.isNotEmpty() }.maxByOrNull { it.waiting.first().second } ?: break
            out += newest.waiting.removeFirst().first
        }
        if (out.isEmpty() && failed.size == sources.size) problem?.let { throw it }
        return out
    }
}
