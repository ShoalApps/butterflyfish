package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadTest {
    private fun record(json: String) = Json.parseToJsonElement(json).jsonObject

    /** The AT Protocol's own examples: github.com/bluesky-social/atproto-interop-tests, data-model-fixtures.json. */
    @Test fun knowsTheHashBlueskyWillGive() {
        assertEquals("bafyreiclp443lavogvhj3d2ob2cxbfuscni2k5jk7bebjzg7khl3esabwq", RecordCid.of(record("""{"string": "abc", "unicode": "a~öñ©⽘☎𓋓😀👨‍👩‍👧‍👧", "integer": 123, "bool": true, "null": null, "array": ["abc", "def", "ghi"], "object": {"string": "abc", "number": 123, "bool": true, "arr": ["abc", "def", "ghi"]}}""")))
        assertEquals("bafyreihldkhcwijkde7gx4rpkkuw7pl6lbyu5gieunyc7ihactn5bkd2nm", RecordCid.of(record("""{"a": {"${'$'}link": "bafyreidfayvfuwqa7qlnopdjiqrxzs6blmoeu4rujcjtnci5beludirz2a"}, "b": {"${'$'}bytes": "nFERjvLLiw9qm45JrqH9QTzyC2Lu1Xb4ne6+sBrCzI0"}, "c": {"${'$'}type": "blob", "ref": {"${'$'}link": "bafkreiccldh766hwcnuxnf2wh6jgzepf2nlu2lvcllt63eww5p6chi4ity"}, "mimeType": "image/jpeg", "size": 10000}}""")))
        assertEquals("bafyreid3imdulnhgeytpf6uk7zahjvrsqlofkmm5b5ub2maw4kqus6jp4i", RecordCid.of(record("""{"a": {"b": [{"d": [{"${'$'}link": "bafyreidfayvfuwqa7qlnopdjiqrxzs6blmoeu4rujcjtnci5beludirz2a"}, {"${'$'}link": "bafyreidfayvfuwqa7qlnopdjiqrxzs6blmoeu4rujcjtnci5beludirz2a"}], "e": [{"${'$'}bytes": "nFERjvLLiw9qm45JrqH9QTzyC2Lu1Xb4ne6+sBrCzI0"}, {"${'$'}bytes": "iE+sPoHobU9tSIqGI+309LLCcWQIRmEXwxcoDt19tas"}]}]}}""")))
        assertEquals("bafyreigbtj4x7ip5legnfznufuopl4sg4knzc2cof6duas4b3q2fy6swua", RecordCid.of(record("{}")))
    }

    @Test fun writesNumbersInAsFewBytesAsWillDo() {
        fun hex(json: String) = RecordCid.encode(Json.parseToJsonElement(json)).joinToString("") { "%02x".format(it) }
        assertEquals(listOf("17", "1818", "18ff", "190100", "1a00010000", "1b0000000100000000", "20", "3863"),
            listOf("23", "24", "255", "256", "65536", "4294967296", "-1", "-100").map(::hex))
    }

    private fun post(text: String) = buildJsonObject { put("text", text) }
    private fun writes(o: JsonObject) = (o["writes"] as JsonArray).map { it.jsonObject }

    @Test fun eachPostAnswersTheOneBefore() {
        val all = writes(PostRecords.thread("did:me", listOf("a" to post("1"), "b" to post("2"), "c" to post("3")), PostGate(nobody = true), "now"))
        assertEquals(listOf("a", "b", "c", "a"), all.map { it.str("rkey") })
        assertEquals(PostGate.THREADGATE, all.last().str("collection"))
        val records = all.take(3).map { it["value"]!!.jsonObject }
        assertNull(records[0]["reply"])
        val first = record("""{"uri":"at://did:me/app.bsky.feed.post/a","cid":"${RecordCid.of(records[0])}"}""")
        val second = record("""{"uri":"at://did:me/app.bsky.feed.post/b","cid":"${RecordCid.of(records[1])}"}""")
        assertEquals(buildJsonObject { put("root", first); put("parent", first) }, records[1]["reply"])
        assertEquals(buildJsonObject { put("root", first); put("parent", second) }, records[2]["reply"])
    }

    @Test fun aThreadOfRepliesKeepsItsConversation() {
        val root = record("""{"uri":"at://x/app.bsky.feed.post/r","cid":"r"}""")
        val start = buildJsonObject { put("text", "1"); putJsonObject("reply") { put("root", root); put("parent", root) } }
        val records = writes(PostRecords.thread("did:me", listOf("a" to start, "b" to post("2")), null, "now")).map { it["value"]!!.jsonObject }
        assertEquals(2, records.size)
        assertEquals(root, records[1]["reply"]!!.jsonObject["root"])
        assertEquals("at://did:me/app.bsky.feed.post/a", records[1]["reply"]!!.jsonObject["parent"]!!.jsonObject.str("uri"))
    }

    @Test fun movesBetweenPostsWithoutLosingAny() {
        val quote = DraftQuote("at://q", "q", "someone")
        var draft = Draft("one").addPart()
        assertEquals("", draft.text)
        draft = draft.copy(text = "two").addPart().copy(text = "three")
        assertEquals(listOf("one", "two", "three"), draft.parts.map { it.text })
        draft = draft.edit(0)
        assertEquals("one", draft.text)
        assertEquals(listOf("two", "three"), draft.after.map { it.text })
        // Another one goes right after the open post, and is dropped again if nothing was written.
        assertEquals(listOf("one", "", "two", "three"), draft.addPart().parts.map { it.text })
        assertEquals("three", draft.addPart().edit(3).text)
        assertEquals("one", draft.addPart().edit(0).text)
        assertEquals(3, draft.addPart().edit(3).parts.size)
        assertEquals(listOf("one", "three"), draft.remove(1).parts.map { it.text })
        assertEquals(listOf("two", "three"), draft.edit(2).remove(0).parts.map { it.text })
        assertEquals("three", draft.edit(2).remove(0).text)
        // A first post that only quotes stays.
        val quoting = Draft(quote = quote).copy(after = listOf(DraftPart("next")))
        assertEquals(2, quoting.edit(1).parts.size)
        assertEquals(2, quoting.toPost.size)
        assertEquals(1, Draft("one").addPart().toPost.size)
        assertTrue(Draft("one").addPart().hasContent)
        assertFalse(Draft().hasContent)
    }
}
