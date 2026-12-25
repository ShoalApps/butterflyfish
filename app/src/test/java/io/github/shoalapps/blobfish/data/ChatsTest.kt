package io.github.shoalapps.blobfish.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatsTest {
    private val parse = BlueskyParse()
    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject
    private fun messages(vararg ids: Int) = ids.map { ChatMessage("$it", "did:a", null) }

    @Test fun `reads a chat and its last message`() {
        val chat = Chats.chat(json("""{"id":"c","rev":"1","muted":true,"unreadCount":2,"status":"request","members":[{"did":"did:me","handle":"me.test"},{"did":"did:a","handle":"a.test","displayName":"Ada"}],
            "lastMessage":{"${'$'}type":"chat.bsky.convo.defs#messageView","id":"m","rev":"1","text":"Hi","sender":{"did":"did:a"},"sentAt":"2026-12-25T10:00:00Z","reactions":[{"value":"👍","sender":{"did":"did:me"},"createdAt":"2026-12-25T10:01:00Z"}]}}"""), "did:me", parse)!!
        assertEquals("Ada", chat.title)
        assertEquals(1, chat.others.size)
        assertTrue(chat.request && chat.muted && !chat.locked)
        assertEquals("Hi", chat.last!!.text)
        assertEquals(listOf(ChatReaction("👍", "did:me")), chat.last!!.reactions)
    }

    @Test fun `reads groups, deleted messages and what happened`() {
        val group = Chats.chat(json("""{"id":"c","rev":"1","muted":false,"unreadCount":0,"members":[],"kind":{"${'$'}type":"chat.bsky.convo.defs#groupConvo","name":"Fish","lockStatus":"locked"}}"""), "did:me", parse)!!
        assertEquals("Fish", group.title)
        assertTrue(group.locked)
        assertTrue(Chats.message(json("""{"${'$'}type":"chat.bsky.convo.defs#deletedMessageView","id":"m","sender":{"did":"did:a"}}"""), parse)!!.deleted)
        val left = Chats.message(json("""{"${'$'}type":"chat.bsky.convo.defs#systemMessageView","id":"m","data":{"${'$'}type":"chat.bsky.convo.defs#systemMessageDataMemberLeave","member":{"did":"did:a"}}}"""), parse)!!
        assertEquals(ChatEvent.LEFT, left.event)
        assertEquals("did:a", left.about)
    }

    @Test fun `joins the newest page to what was there`() {
        assertEquals(messages(5, 4, 3, 2, 1), Chats.merge(messages(4, 3, 2, 1), messages(5, 4, 3)))
        // 4 was deleted, so it goes from the top part too.
        assertEquals(messages(5, 3, 2, 1), Chats.merge(messages(4, 3, 2, 1), messages(5, 3)))
        assertEquals(messages(2, 1), Chats.merge(emptyList(), messages(2, 1)))
        // Too much has happened since for the two to meet.
        assertNull(Chats.merge(messages(3, 2, 1), (200 downTo 151).map { ChatMessage("$it", "did:a", null) }))
    }

    @Test fun `knows when the sign-in doesn't cover messages`() {
        val session = Session("did:me", "me.test", "a", "r", "https://pds.test", oauth = true)
        assertFalse(Chats.allowed(session))
        assertFalse(Chats.allowed(session.copy(scope = "atproto transition:generic")))
        assertTrue(Chats.allowed(session.copy(scope = "atproto transition:generic transition:chat.bsky")))
        assertTrue(Chats.allowed(session.copy(oauth = false)))
        assertTrue(Chats.refused(AtpException(400, "Bad token method", "InvalidToken")))
        assertTrue(Chats.refused(AtpException(403, "Missing required scope \"rpc:chat.bsky\"", "ScopeMissingError")))
        assertFalse(Chats.refused(AtpException(400, "Nope", "InvalidConvo")))
        assertFalse(Chats.refused(java.io.IOException("scope")))
    }
}
