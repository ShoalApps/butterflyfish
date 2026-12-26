package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/**
 * The content hash (CID) Bluesky will give a record. Each post in a thread names the one before it by its
 * hash, so knowing it beforehand lets a whole thread go out as one commit: all of it, or none.
 */
object RecordCid {
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz234567"

    fun of(record: JsonObject): String {
        // Version 1, DAG-CBOR, SHA-256, 32 bytes long.
        val hash = MessageDigest.getInstance("SHA-256").digest(encode(record))
        return "b" + base32(byteArrayOf(0x01, 0x71, 0x12, 0x20) + hash)
    }

    internal fun encode(value: JsonElement): ByteArray = ByteArrayOutputStream().also { write(value, it) }.toByteArray()

    private fun write(value: JsonElement, out: ByteArrayOutputStream) {
        when (value) {
            is JsonNull -> out.write(0xf6)
            is JsonPrimitive -> when {
                value.isString -> value.content.toByteArray().let { head(3, it.size.toLong(), out); out.write(it) }
                value.content == "true" -> out.write(0xf5)
                value.content == "false" -> out.write(0xf4)
                // Records have no fractions; a number that isn't whole is refused here.
                else -> value.content.toLong().let { if (it >= 0) head(0, it, out) else head(1, -1 - it, out) }
            }
            is JsonArray -> { head(4, value.size.toLong(), out); value.forEach { write(it, out) } }
            is JsonObject -> {
                val link = value.str("\$link")
                val bytes = value.str("\$bytes")
                if (value.size == 1 && link != null) {
                    out.write(0xd8); out.write(42)
                    val cid = byteArrayOf(0) + unbase32(link.drop(1))
                    head(2, cid.size.toLong(), out); out.write(cid)
                } else if (value.size == 1 && bytes != null) {
                    java.util.Base64.getDecoder().decode(bytes).let { head(2, it.size.toLong(), out); out.write(it) }
                } else {
                    head(5, value.size.toLong(), out)
                    // Shorter names come first, then in the order of their bytes.
                    value.entries.map { it.key.toByteArray() to it.value }.sortedWith { (a, _), (b, _) ->
                        if (a.size != b.size) a.size - b.size
                        else a.indices.firstOrNull { a[it] != b[it] }?.let { (a[it].toInt() and 255) - (b[it].toInt() and 255) } ?: 0
                    }.forEach { (name, v) -> head(3, name.size.toLong(), out); out.write(name); write(v, out) }
                }
            }
        }
    }

    /** A kind of value and its size (or the number itself), in as few bytes as will do. */
    private fun head(kind: Int, n: Long, out: ByteArrayOutputStream) {
        val (code, bytes) = when {
            n < 24 -> n.toInt() to 0
            n < 0x100 -> 24 to 1
            n < 0x10000 -> 25 to 2
            n < 0x100000000 -> 26 to 4
            else -> 27 to 8
        }
        out.write((kind shl 5) or code)
        for (i in bytes - 1 downTo 0) out.write((n ushr (8 * i)).toInt() and 255)
    }

    private fun base32(bytes: ByteArray) = buildString {
        var held = 0
        var bits = 0
        for (b in bytes) {
            held = (held shl 8) or (b.toInt() and 255); bits += 8
            while (bits >= 5) { bits -= 5; append(ALPHABET[(held ushr bits) and 31]) }
            held = held and ((1 shl bits) - 1)
        }
        if (bits > 0) append(ALPHABET[(held shl (5 - bits)) and 31])
    }

    private fun unbase32(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        var held = 0
        var bits = 0
        for (c in text) {
            held = (held shl 5) or ALPHABET.indexOf(c).also { require(it >= 0) { "Not a content address" } }; bits += 5
            if (bits >= 8) { bits -= 8; out.write((held ushr bits) and 255) }
            held = held and ((1 shl bits) - 1)
        }
        return out.toByteArray()
    }
}
