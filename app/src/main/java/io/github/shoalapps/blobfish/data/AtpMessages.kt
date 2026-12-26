package io.github.shoalapps.blobfish.data

import io.github.shoalapps.blobfish.Graph
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.Instant

/** What happened in a group, for the lines between its messages. */
enum class ChatEvent { JOINED, LEFT, RENAMED, LOCKED, UNLOCKED, OTHER }

data class ChatReaction(val value: String, val by: String)

data class ChatMessage(
    val id: String, val sender: String, val at: Instant?, val text: String = "", val facets: List<RichText.Facet> = emptyList(),
    val post: Post? = null, val reactions: List<ChatReaction> = emptyList(), val deleted: Boolean = false,
    val event: ChatEvent? = null, val about: String? = null,
)

/** A conversation, with one person or, for groups, several. [others] leaves you out. */
data class Chat(
    val id: String, val others: List<Author>, val last: ChatMessage?, val unread: Int, val muted: Boolean,
    /** Someone you don't follow has written, and you haven't accepted yet. */
    val request: Boolean, val group: String?, val locked: Boolean,
) {
    val title get() = group ?: others.firstOrNull()?.name ?: "Deleted account"
}

/** Reading Bluesky's answers about messages, kept apart from the network so it can be tested. */
object Chats {
    /** Who your own server passes these requests on to. */
    const val SERVICE = "did:web:api.bsky.chat#bsky_chat"
    const val SCOPE = "transition:chat.bsky"
    const val PAGE = 50
    /** Bluesky's own limit, in characters as people count them. */
    const val LONGEST = 1000

    /** Whether this sign-in included messages. App passwords don't say; Bluesky answers for them. */
    fun allowed(session: Session): Boolean = !session.oauth || SCOPE in session.scope.orEmpty().split(' ')

    /** Whether Bluesky refused because the sign-in doesn't cover messages, rather than for some other reason. */
    fun refused(e: Throwable): Boolean = e is AtpException && (e.status == 400 || e.status == 401 || e.status == 403) &&
        (e.error in setOf("InvalidToken", "ScopeMissingError", "ScopeMissing", "insufficient_scope") ||
            listOf("scope", "token method").any { e.message.orEmpty().contains(it, ignoreCase = true) })

    private fun type(o: JsonObject) = o.str("\$type").orEmpty().substringAfterLast('#')
    private fun at(o: JsonObject) = o.str("sentAt")?.let { runCatching { Instant.parse(it) }.getOrNull() }

    fun message(o: JsonObject?, parse: BlueskyParse): ChatMessage? {
        val id = o?.str("id") ?: return null
        val sender = o["sender"].obj.str("did").orEmpty()
        return when (type(o)) {
            "deletedMessageView" -> ChatMessage(id, sender, at(o), deleted = true)
            "systemMessageView" -> {
                val data = o["data"].obj
                val event = when (data?.let(::type)) {
                    "systemMessageDataAddMember", "systemMessageDataMemberJoin" -> ChatEvent.JOINED
                    "systemMessageDataRemoveMember", "systemMessageDataMemberLeave" -> ChatEvent.LEFT
                    "systemMessageDataEditGroup" -> ChatEvent.RENAMED
                    "systemMessageDataLockConvo", "systemMessageDataLockConvoPermanently" -> ChatEvent.LOCKED
                    "systemMessageDataUnlockConvo" -> ChatEvent.UNLOCKED
                    else -> ChatEvent.OTHER
                }
                ChatMessage(id, "", at(o), event = event, about = data?.get("member").obj.str("did"))
            }
            // Sending answers with a message that doesn't name its type.
            else -> ChatMessage(id, sender, at(o), o.str("text").orEmpty(), parse.parseFacets(o["facets"]), parse.quote(o["embed"].obj),
                (o["reactions"] as? JsonArray).orEmpty().mapNotNull { r -> r.obj?.let { ChatReaction(it.str("value") ?: return@let null, it["sender"].obj.str("did").orEmpty()) } })
        }
    }

    fun chat(o: JsonObject?, me: String, parse: BlueskyParse): Chat? {
        val id = o?.str("id") ?: return null
        val group = o["kind"].obj?.takeIf { type(it) == "groupConvo" }
        return Chat(
            id, (o["members"] as? JsonArray).orEmpty().mapNotNull { it.obj?.let(parse::parseAuthor) }.filter { it.did != me },
            message(o["lastMessage"].obj, parse), o.int("unreadCount"), o["muted"].bool == true, o.str("status") == "request",
            group?.let { it.str("name").orEmpty().ifBlank { "Group" } }, group.str("lockStatus")?.startsWith("locked") == true,
        )
    }

    /**
     * [had] with the newest page put on top, both newest first. Null when they no longer meet, as
     * after a long time away: then only the new page can be trusted.
     */
    fun merge(had: List<ChatMessage>, fresh: List<ChatMessage>): List<ChatMessage>? {
        if (had.isEmpty()) return fresh
        val oldest = fresh.lastOrNull() ?: return emptyList()
        val meet = had.indexOfFirst { it.id == oldest.id }
        return when {
            meet >= 0 -> fresh + had.drop(meet + 1)
            // A short page is the whole conversation.
            fresh.size < PAGE -> fresh
            else -> null
        }
    }

    /** Bluesky's reasons for not starting a conversation, in words. */
    fun reason(error: String?): String? = when (error) {
        "NotFollowedBySender" -> "This person only takes messages from people they follow."
        "MessagesDisabled" -> "This person doesn't take messages."
        "BlockedActor", "BlockedSubject" -> "You can't message each other because of a block."
        "AccountSuspended", "RecipientNotFound" -> "This account can't get messages."
        "ConvoLocked" -> "This chat is locked, so nobody can write in it."
        "InvalidConvo" -> "This conversation isn't there any more."
        else -> null
    }
}

/** Where the background check got to: when the newest message it saw was sent, by Bluesky's clock. */
@Serializable
data class ChatWatch(val owner: String, val newest: Long = 0) {
    companion object {
        /**
         * The chats where somebody has written since the last check, newest first, and where to start
         * next time. The first check for an account only notes where things stand.
         */
        fun arrived(before: ChatWatch?, owner: String, me: String, chats: List<Chat>): Pair<ChatWatch, List<Chat>> {
            val from = before?.takeIf { it.owner == owner }
            fun sent(chat: Chat) = chat.last?.at?.toEpochMilli() ?: 0
            val after = ChatWatch(owner, maxOf(from?.newest ?: 0, chats.maxOfOrNull(::sent) ?: 0))
            if (from == null) return after to emptyList()
            return after to chats.filter { chat ->
                val last = chat.last
                last != null && sent(chat) > from.newest && chat.unread > 0 && !chat.muted && !chat.request && !last.deleted && last.event == null && last.sender != me
            }.sortedByDescending(::sent)
        }
    }
}

/** None of these are kept for reading offline: messages stay with Bluesky and on the screen. */
private suspend fun Atp.chatCall(method: String, name: String, params: Map<String, String?> = emptyMap(), body: JsonObject? = null): JsonObject = try {
    call(method, "chat.bsky.convo.$name", params, body, sendQueued = true, proxy = Chats.SERVICE)
} catch (e: AtpException) {
    throw Chats.reason(e.error)?.let { AtpException(e.status, it, e.error) } ?: e
}

private fun Atp.me() = Graph.store.session.value?.did.orEmpty()

suspend fun Atp.chats(requests: Boolean, cursor: String?): Page<Chat> {
    val o = chatCall("GET", "listConvos", mapOf("limit" to "30", "status" to if (requests) "request" else "accepted", "cursor" to cursor))
    return Page((o["convos"] as? JsonArray).orEmpty().mapNotNull { Chats.chat(it.obj, me(), parser) }, o.str("cursor"))
}

suspend fun Atp.chat(id: String): Chat =
    Chats.chat(chatCall("GET", "getConvo", mapOf("convoId" to id))["convo"].obj, me(), parser) ?: throw AtpException(404, Chats.reason("InvalidConvo")!!)

/** The conversation with one person, started if there wasn't one. */
suspend fun Atp.chatWith(did: String): Chat =
    Chats.chat(chatCall("GET", "getConvoForMembers", mapOf("members" to did))["convo"].obj, me(), parser) ?: throw AtpException(404, Chats.reason("RecipientNotFound")!!)

/** Newest first, with everyone they're from or about. */
suspend fun Atp.chatMessages(id: String, cursor: String?): Pair<Page<ChatMessage>, List<Author>> {
    val o = chatCall("GET", "getMessages", mapOf("convoId" to id, "limit" to "${Chats.PAGE}", "cursor" to cursor))
    return Page((o["messages"] as? JsonArray).orEmpty().mapNotNull { Chats.message(it.obj, parser) }, o.str("cursor")) to
        (o["relatedProfiles"] as? JsonArray).orEmpty().mapNotNull { it.obj?.let(::parseAuthor) }
}

/** With a [post], that goes along under the words, which may then be left out. */
suspend fun Atp.sendMessage(id: String, text: String, post: Post? = null): ChatMessage? {
    val facets = facetsOf(text)
    return Chats.message(chatCall("POST", "sendMessage", body = buildJsonObject {
        put("convoId", id)
        putJsonObject("message") {
            put("text", text)
            if (facets.isNotEmpty()) put("facets", JsonArray(facets))
            if (post != null) putJsonObject("embed") { put("\$type", "app.bsky.embed.record"); put("record", subject(post)) }
        }
    }), parser)
}

suspend fun Atp.readChat(id: String) { chatCall("POST", "updateRead", body = buildJsonObject { put("convoId", id) }) }
suspend fun Atp.acceptChat(id: String) { chatCall("POST", "acceptConvo", body = buildJsonObject { put("convoId", id) }) }
suspend fun Atp.leaveChat(id: String) { chatCall("POST", "leaveConvo", body = buildJsonObject { put("convoId", id) }) }
suspend fun Atp.muteChat(id: String, on: Boolean) { chatCall("POST", if (on) "muteConvo" else "unmuteConvo", body = buildJsonObject { put("convoId", id) }) }
/** Only for you: the other person keeps their copy. */
suspend fun Atp.deleteMessage(id: String, message: String) { chatCall("POST", "deleteMessageForSelf", body = buildJsonObject { put("convoId", id); put("messageId", message) }) }

suspend fun Atp.react(id: String, message: String, value: String, on: Boolean): ChatMessage? =
    Chats.message(chatCall("POST", if (on) "addReaction" else "removeReaction", body = buildJsonObject { put("convoId", id); put("messageId", message); put("value", value) })["message"].obj, parser)

/** Conversations with something new in them, leaving out requests. */
suspend fun Atp.unreadChats(): Int = chatCall("GET", "getUnreadCounts").int("unreadAcceptedConvos").coerceAtLeast(0)
