@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package io.github.shoalapps.blobfish.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.shoalapps.blobfish.AppLanguage
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.Author
import io.github.shoalapps.blobfish.data.Chat
import io.github.shoalapps.blobfish.data.ChatEvent
import io.github.shoalapps.blobfish.data.ChatMessage
import io.github.shoalapps.blobfish.data.ChatReaction
import io.github.shoalapps.blobfish.data.Chats
import io.github.shoalapps.blobfish.data.Post
import io.github.shoalapps.blobfish.data.acceptChat
import io.github.shoalapps.blobfish.data.chat
import io.github.shoalapps.blobfish.data.chatMessages
import io.github.shoalapps.blobfish.data.chatWith
import io.github.shoalapps.blobfish.data.chats
import io.github.shoalapps.blobfish.data.deleteMessage
import io.github.shoalapps.blobfish.data.graphemeCount
import io.github.shoalapps.blobfish.data.leaveChat
import io.github.shoalapps.blobfish.data.muteChat
import io.github.shoalapps.blobfish.data.react
import io.github.shoalapps.blobfish.data.readChat
import io.github.shoalapps.blobfish.data.sendMessage
import io.github.shoalapps.blobfish.data.shortAgo
import io.github.shoalapps.blobfish.data.unreadChats
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Conversations with something new, for the badge, and whether this sign-in covers messages at all. Used on the main thread. */
object MessagesBadge {
    private var unread by mutableStateOf<Pair<String, Int>?>(null)
    /** The tokens Bluesky wouldn't give messages to; signing in again brings new ones. */
    private var refused by mutableStateOf<String?>(null)

    fun count(owner: String?): Int = unread?.takeIf { it.first == owner }?.second ?: 0

    /** Null while nobody is signed in. */
    @Composable
    fun allowed(): Boolean? = Graph.store.session.collectAsState().value?.let { Chats.allowed(it) && refused != it.access }

    fun note(e: Throwable) { if (Chats.refused(e)) refused = Graph.store.session.value?.access }

    suspend fun refresh(owner: String) {
        val session = Graph.store.session.value ?: return
        if (!Graph.offline.available() || !Chats.allowed(session) || refused == session.access) return
        try {
            val count = Graph.atp.unreadChats()
            if (Graph.offline.owner() == owner) unread = owner to count
        } catch (e: CancellationException) { throw e } catch (e: Exception) { note(e) /* Otherwise keep the last number. */ }
    }
}

/** Says what's missing when the sign-in is from before messages, or from an app password without them. */
@Composable
private fun MessagesNotAllowed(onSignIn: () -> Unit) {
    val password = Graph.store.session.collectAsState().value?.oauth == false
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Sign in again to use messages", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            if (password) "Your app password doesn't include messages. Sign in on Bluesky's own page, or make an app password that allows access to your direct messages."
            else "You signed in before CuttleFeed had messages, so Bluesky doesn't let it see them yet. Its sign-in page will ask you to allow it.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Button(onClick = onSignIn) { Text("Sign in") }
    }
}

@Composable
fun MessagesScreen(nav: Nav, onBack: () -> Unit, onSignIn: () -> Unit) {
    val session by Graph.store.session.collectAsState()
    val owner = session?.let { it.did + "|" + it.pds }
    val allowed = MessagesBadge.allowed()
    var requests by rememberSaveable { mutableStateOf(false) }
    var starting by rememberSaveable { mutableStateOf(false) }
    val app = LocalContext.current.applicationContext
    LaunchedEffect(owner) { io.github.shoalapps.blobfish.Alerts.clearChats(app) }
    if (starting) NewMessage(onDismiss = { starting = false }) { starting = false; nav.message(it.did) }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            Column {
                TopAppBar(title = { Text("Messages") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } })
                if (allowed == true) Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !requests, onClick = { requests = false }, label = { Text("Chats") })
                    FilterChip(selected = requests, onClick = { requests = true }, label = { Text("Requests") })
                }
            }
        },
        floatingActionButton = { if (allowed == true) FloatingActionButton(onClick = { starting = true }) { Icon(Icons.Rounded.Edit, "New message") } },
    ) { pad ->
        Box(Modifier.padding(top = pad.calculateTopPadding())) {
            when (allowed) {
                null -> Message("Sign in with Bluesky to read and write messages.", "Sign in", onSignIn)
                false -> MessagesNotAllowed(onSignIn)
                true -> {
                    val vm = viewModel(key = "chats-$owner-$requests-${session?.access.hashCode()}") {
                        PagedVm<Chat> { cursor -> try { Graph.atp.chats(requests, cursor) } catch (e: Exception) { MessagesBadge.note(e); throw e } }
                    }
                    key(vm) {
                        // Back from a chat, or something new came in.
                        val unread = MessagesBadge.count(owner)
                        LaunchedEffect(unread) { if (!vm.loading) vm.refresh() }
                        PagedList(vm, empty = if (requests) "No requests. People you don't follow show up here when they write to you." else "No messages yet") { chat ->
                            ChatRow(chat, session?.did.orEmpty(), onChanged = vm::refresh) { nav.chat(chat.id) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessage.summary(names: Map<String, String>): String = when {
    event != null -> eventText(this, names[about])
    deleted -> AppLanguage.text("Message deleted")
    text.isBlank() && post != null -> AppLanguage.text("Shared a post")
    else -> text
}

@Composable
private fun eventText(m: ChatMessage, who: String?): String = AppLanguage.text(when (m.event) {
    ChatEvent.JOINED -> if (who == null) "Someone joined" else "$who joined"
    ChatEvent.LEFT -> if (who == null) "Someone left" else "$who left"
    ChatEvent.RENAMED -> "The group's name changed"
    ChatEvent.LOCKED -> "The chat was locked"
    ChatEvent.UNLOCKED -> "The chat was unlocked"
    else -> "The group's settings changed"
})

@Composable
private fun ChatRow(chat: Chat, me: String, onChanged: () -> Unit, onOpen: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val new = chat.unread > 0
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onOpen, onLongClickLabel = "More", onLongClick = { menu = true }).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(chat.others.firstOrNull()?.avatar, 48.dp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(chat.title, localise = chat.group == null && chat.others.isEmpty(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (chat.muted) Icon(Icons.Rounded.NotificationsOff, "Muted", Modifier.padding(start = 6.dp).size(14.dp), tint = quiet)
                    chat.last?.at?.let { Text(" · " + shortAgo(it), localise = false, style = MaterialTheme.typography.bodySmall, color = quiet) }
                }
                chat.last?.let { last ->
                    val said = last.summary(chat.others.associate { it.did to it.name })
                    val line = if (last.sender == me && last.event == null) AppLanguage.text("You: {0}").replace("{0}", said) else said
                    Text(line, localise = false, style = MaterialTheme.typography.bodyMedium, color = if (new) MaterialTheme.colorScheme.onSurface else quiet, fontWeight = if (new) FontWeight.SemiBold else null, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (new) {
                val spoken = AppLanguage.text("Unread")
                Box(Modifier.padding(start = 12.dp).size(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).semantics { contentDescription = spoken })
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) { ChatChoices(chat, close = { menu = false }, onChanged = onChanged, onLeft = onChanged) }
    }
}

/** Mute and leave, the same in the list and in the chat. */
@Composable
private fun ChatChoices(chat: Chat, close: () -> Unit, onChanged: () -> Unit, onLeft: () -> Unit) {
    val context = LocalContext.current
    fun send(done: () -> Unit, action: suspend () -> Unit) {
        close()
        val app = context.applicationContext
        Graph.scope.launch(Dispatchers.Main) { try { action(); done() } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(app, friendly(e)) } }
    }
    DropdownMenuItem(text = { Text(if (chat.muted) "Unmute" else "Mute") }, onClick = { send(onChanged) { Graph.atp.muteChat(chat.id, !chat.muted) } })
    var sure by remember { mutableStateOf(false) }
    DropdownMenuItem(text = { Text(if (sure) "Tap again to leave" else "Leave this chat") }, onClick = { if (sure) send(onLeft) { Graph.atp.leaveChat(chat.id) } else sure = true })
}

@Composable
private fun NewMessage(onDismiss: () -> Unit, onChoose: (Author) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Author>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        error = null
        if (query.isBlank()) { found = emptyList(); return@LaunchedEffect }
        delay(400)
        try { found = Graph.atp.searchPeople(query.trim(), null).items } catch (e: CancellationException) { throw e } catch (e: Exception) { error = friendly(e) }
    }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("New message") },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search people") }, singleLine = true)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
                LazyColumn(Modifier.padding(top = 8.dp)) { items(found, key = { it.did }) { PersonRow(it) { onChoose(it) } } }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Sends a post to someone: a chat you had lately, or anyone you search for, with words of your own if you like. */
@Composable
internal fun SendPost(post: Post, onDismiss: () -> Unit) {
    val app = LocalContext.current.applicationContext
    if (MessagesBadge.allowed() != true) {
        AlertDialog(
            onDismissRequest = onDismiss, title = { Text("Send in a message") },
            text = { Text("This sign-in doesn't cover messages. Open Messages, at the top of Notifications, to sign in again.") },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        )
        return
    }
    var query by rememberSaveable { mutableStateOf("") }
    var words by rememberSaveable { mutableStateOf("") }
    var chats by remember { mutableStateOf<List<Chat>?>(null) }
    var found by remember { mutableStateOf<List<Author>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    // One of these is who it goes to.
    var chat by remember { mutableStateOf<Chat?>(null) }
    var person by remember { mutableStateOf<Author?>(null) }
    val chosen = chat != null || person != null
    LaunchedEffect(query) {
        error = null
        try {
            if (query.isBlank()) { found = emptyList(); if (chats == null) chats = Graph.atp.chats(requests = false, cursor = null).items.filterNot { it.locked } }
            else { delay(400); found = Graph.atp.searchPeople(query.trim(), null).items }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { MessagesBadge.note(e); error = friendly(e) }
    }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Send in a message") },
        text = {
            Column {
                if (chosen) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(person?.avatar ?: chat?.others?.firstOrNull()?.avatar, 40.dp)
                        Text(person?.name ?: chat?.title.orEmpty(), localise = false, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).weight(1f))
                        TextButton(onClick = { chat = null; person = null }) { Text("Change") }
                    }
                    OutlinedTextField(words, { words = it }, Modifier.fillMaxWidth().padding(top = 12.dp), placeholder = { Text("Add some words, if you like") }, maxLines = 5, isError = graphemeCount(words.trim()) > Chats.LONGEST)
                } else {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search people") }, singleLine = true)
                    if (query.isBlank() && chats == null && error == null) CircularProgressIndicator(Modifier.padding(16.dp).size(24.dp))
                    LazyColumn(Modifier.padding(top = 8.dp)) {
                        if (query.isBlank()) items(chats.orEmpty(), key = { it.id }) { c ->
                            Row(Modifier.fillMaxWidth().clickable { chat = c }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(c.others.firstOrNull()?.avatar, 40.dp)
                                Text(c.title, localise = c.group == null && c.others.isEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
                            }
                        } else items(found, key = { it.did }) { a -> PersonRow(a) { person = a } }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            if (chosen) TextButton(enabled = graphemeCount(words.trim()) <= Chats.LONGEST, onClick = {
                val to = chat; val who = person; val text = words.trim()
                onDismiss()
                // From the app's own scope: leaving the screen mustn't stop it halfway.
                Graph.scope.launch(Dispatchers.Main) {
                    try {
                        Graph.atp.sendMessage(to?.id ?: Graph.atp.chatWith(who!!.did).id, text, post)
                        toast(app, "Post sent")
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(app, friendly(e)) }
                }
            }) { Text("Send") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** One conversation. [with] starts from a person, before its [id] is known. */
class ChatVm(private var id: String?, private val with: String?, private val me: String) : ViewModel() {
    var chat by mutableStateOf<Chat?>(null); private set
    /** Newest first. */
    var messages by mutableStateOf<List<ChatMessage>>(emptyList()); private set
    var people by mutableStateOf<Map<String, Author>>(emptyMap()); private set
    var loading by mutableStateOf(true); private set
    var error by mutableStateOf<String?>(null); private set
    var sending by mutableStateOf<String?>(null); private set
    var draft by mutableStateOf("")
    var older by mutableStateOf<String?>(null); private set
    var loadingOlder by mutableStateOf(false); private set
    /** What was last marked as read, so it's only sent once. */
    private var seen: String? = null

    suspend fun refresh() {
        try {
            val now = chat ?: (id?.let { Graph.atp.chat(it) } ?: Graph.atp.chatWith(with.orEmpty())).also { chat = it; id = it.id; add(it.others) }
            val (page, about) = Graph.atp.chatMessages(now.id, null)
            add(about)
            val merged = Chats.merge(messages, page.items)
            // The first page, or one too far ahead of what was here, starts the list again.
            if (messages.isEmpty() || merged == null || merged.size == page.items.size) older = page.cursor
            messages = merged ?: page.items
            error = null
            loading = false
            val newest = messages.firstOrNull()
            // Reading a request tells the other person nothing until you accept it.
            if (newest != null && newest.id != seen && !now.request) {
                if (now.unread > 0 || (seen != null && newest.sender != me)) {
                    Graph.atp.readChat(now.id)
                    Graph.offline.owner()?.let { MessagesBadge.refresh(it) }
                }
                seen = newest.id
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            MessagesBadge.note(e)
            // A missed check is only worth mentioning when there's nothing to show.
            if (messages.isEmpty()) error = friendly(e)
            loading = false
        }
    }

    private fun add(who: List<Author>) { if (who.any { it.did !in people }) people = people + who.associateBy { it.did } }

    fun retry() { loading = true; error = null; viewModelScope.launch { refresh() } }

    fun loadOlder() {
        val at = older ?: return
        val chat = chat ?: return
        if (loadingOlder) return
        loadingOlder = true
        viewModelScope.launch {
            try {
                val (page, about) = Graph.atp.chatMessages(chat.id, at)
                add(about)
                val had = messages.mapTo(HashSet()) { it.id }
                messages = messages + page.items.filter { it.id !in had }
                older = page.cursor.takeUnless { it == at || page.items.isEmpty() }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { delay(3_000) /* Scrolling on asks again. */ }
            loadingOlder = false
        }
    }

    /** Sent even if you leave the screen. What you wrote comes back if it couldn't be. */
    fun send(onFailed: (String) -> Unit) {
        val text = draft.trim()
        val to = chat ?: return
        if (text.isEmpty() || sending != null) return
        sending = text; draft = ""
        Graph.scope.launch(Dispatchers.Main) {
            try {
                Graph.atp.sendMessage(to.id, text)?.let { m -> if (messages.none { it.id == m.id }) messages = listOf(m) + messages; seen = m.id }
                if (to.request) chat = to.copy(request = false)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { if (draft.isBlank()) draft = text; onFailed(friendly(e)) }
            sending = null
        }
    }

    fun act(onFailed: (String) -> Unit, action: suspend (Chat) -> Unit) {
        val at = chat ?: return
        Graph.scope.launch(Dispatchers.Main) { try { action(at) } catch (e: CancellationException) { throw e } catch (e: Exception) { onFailed(friendly(e)) } }
    }

    fun accept(onFailed: (String) -> Unit) = act(onFailed) { Graph.atp.acceptChat(it.id); chat = it.copy(request = false) }
    fun muted() { chat = chat?.let { it.copy(muted = !it.muted) } }
    fun delete(m: ChatMessage, onFailed: (String) -> Unit) = act(onFailed) { Graph.atp.deleteMessage(it.id, m.id); messages = messages.filterNot { x -> x.id == m.id } }
    fun react(m: ChatMessage, value: String, onFailed: (String) -> Unit) = act(onFailed) {
        val on = m.reactions.none { r -> r.by == me && r.value == value }
        val answer = Graph.atp.react(it.id, m.id, value, on)
        messages = messages.map { x -> if (x.id == m.id) answer ?: x else x }
    }
}

@Composable
fun ChatScreen(id: String?, with: String?, nav: Nav, onBack: () -> Unit, onSignIn: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val session by Graph.store.session.collectAsState()
    val me = session?.did
    val allowed = MessagesBadge.allowed()
    if (me == null || allowed != true) {
        Scaffold(contentWindowInsets = WindowInsets(0), topBar = { TopAppBar(title = { Text("Messages") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } }) }) { pad ->
            Box(Modifier.padding(top = pad.calculateTopPadding())) { if (me == null) Message("Sign in with Bluesky to read and write messages.", "Sign in", onSignIn) else MessagesNotAllowed(onSignIn) }
        }
        return
    }
    val vm = viewModel(key = "chat-$me-$id-$with") { ChatVm(id, with, me) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Bluesky has no push for this; while you're looking, it's asked every few seconds.
    LaunchedEffect(vm, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { vm.refresh(); delay(8_000) } } }
    LaunchedEffect(vm.chat?.id, vm.messages.firstOrNull()?.id) { vm.chat?.let { io.github.shoalapps.blobfish.Alerts.clearChat(app, it.id) } }
    fun failed(why: String) = toast(app, why)
    val chat = vm.chat
    var menu by remember { mutableStateOf(false) }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = {
                    val person = chat?.others?.firstOrNull()?.takeIf { chat.group == null }
                    Row(Modifier.clickable(enabled = person != null) { person?.let { nav.profile(it.did) } }, verticalAlignment = Alignment.CenterVertically) {
                        if (person != null) Avatar(person.avatar, 32.dp, Modifier.padding(end = 10.dp))
                        Text(chat?.title.orEmpty(), localise = false, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = {
                    if (chat != null) Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) { ChatChoices(chat, close = { menu = false }, onChanged = vm::muted, onLeft = onBack) }
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).navigationBarsPadding().imePadding().wrapContentWidth().widthIn(max = 680.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    vm.loading -> CenterLoading()
                    vm.error != null -> Message(vm.error.orEmpty(), "Try again", vm::retry)
                    vm.messages.isEmpty() && vm.sending == null -> Message("No messages yet. Say hello!")
                    else -> ChatMessages(vm, me, chat?.group != null, nav, ::failed)
                }
            }
            when {
                chat == null -> Unit
                chat.locked -> Text("This chat is locked, so nobody can write in it.", textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(16.dp))
                else -> {
                    if (chat.request) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Accept this request?", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.act(::failed) { Graph.atp.leaveChat(it.id); onBack() } }) { Text("Delete") }
                        Button(onClick = { vm.accept(::failed) }) { Text("Accept") }
                    }
                    WriteBox(vm, ::failed)
                }
            }
        }
    }
}

@Composable
private fun WriteBox(vm: ChatVm, failed: (String) -> Unit) {
    val length = remember(vm.draft) { graphemeCount(vm.draft.trim()) }
    val tooLong = length > Chats.LONGEST
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
        OutlinedTextField(
            vm.draft, { vm.draft = it }, Modifier.weight(1f), placeholder = { Text("Write a message") }, maxLines = 6, shape = RoundedCornerShape(24.dp), isError = tooLong,
            supportingText = if (length > Chats.LONGEST - 100) ({ Text("$length / ${Chats.LONGEST}", localise = false) }) else null,
        )
        FilledIconButton(onClick = { vm.send(failed) }, enabled = length > 0 && !tooLong && vm.sending == null, modifier = Modifier.padding(start = 8.dp).size(56.dp)) {
            if (vm.sending != null) CircularProgressIndicator(Modifier.size(24.dp)) else Icon(Icons.AutoMirrored.Rounded.Send, "Send")
        }
    }
}

private val sentFormat = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

/** Whether [m] starts a new stretch, more than half an hour after the one before it, and so shows the time. */
private fun startsStretch(m: ChatMessage, before: ChatMessage?): Boolean {
    val at = m.at ?: return false
    return before?.at?.let { Duration.between(it, at).toMinutes() >= 30 } ?: true
}

@Composable
private fun ChatMessages(vm: ChatVm, me: String, group: Boolean, nav: Nav, failed: (String) -> Unit) {
    val state = rememberLazyListState()
    val newest = vm.messages.firstOrNull()?.id
    // Follows along unless you're reading further up, but always to what you've just sent.
    LaunchedEffect(newest, vm.sending) { if (vm.sending != null || state.firstVisibleItemIndex <= 2) state.animateScrollToItem(0) }
    val nearTop by remember(state) { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= state.layoutInfo.totalItemsCount - 8 } }
    LaunchedEffect(nearTop, vm.older, vm.loadingOlder) { if (nearTop && !vm.loadingOlder) vm.loadOlder() }
    LazyColumn(Modifier.fillMaxSize(), state = state, reverseLayout = true, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom)) {
        vm.sending?.let { text ->
            item(key = "sending") {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .6f)) { Text(text, localise = false, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) }
                }
            }
        }
        itemsIndexed(vm.messages, key = { _, m -> m.id }) { i, m ->
            val before = vm.messages.getOrNull(i + 1)
            val stretch = startsStretch(m, before)
            Column(Modifier.fillMaxWidth()) {
                if (stretch) m.at?.let { at ->
                    Text(whenSent(at), localise = false, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
                }
                if (m.event != null) Text(eventText(m, vm.people[m.about]?.name), localise = false, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                else {
                    val name = vm.people[m.sender]?.name?.takeIf { group && m.sender != me && (stretch || before?.sender != m.sender) }
                    Bubble(m, me, name, nav, onReact = { vm.react(m, it, failed) }, onDelete = { vm.delete(m, failed) })
                }
            }
        }
        if (vm.loadingOlder) item(key = "older") { CenterLoading() }
    }
}

private fun whenSent(at: Instant): String = sentFormat.withLocale(java.util.Locale.getDefault()).withZone(ZoneId.systemDefault()).format(at)

private val quickReactions = listOf("❤️", "👍", "😂", "😮", "😢")

@Composable
private fun Bubble(m: ChatMessage, me: String, name: String?, nav: Nav, onReact: (String) -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val mine = m.sender == me
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        name?.let { Text(it, localise = false, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 2.dp)) }
        Box {
            Surface(
                shape = RoundedCornerShape(20.dp, 20.dp, if (mine) 6.dp else 20.dp, if (mine) 20.dp else 6.dp),
                color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.widthIn(max = 320.dp).combinedClickable(onClick = { if (!m.deleted) menu = true }, onClickLabel = "More"),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (m.deleted) Text("Message deleted", fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (m.text.isNotBlank()) RichTextView(m.text, m.facets, nav, code = false)
                    m.post?.let { QuoteCard(it, nav) }
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                Row(Modifier.padding(horizontal = 4.dp)) {
                    quickReactions.forEach { r ->
                        val on = ChatReaction(r, me) in m.reactions
                        TextButton(onClick = { menu = false; onReact(r) }, contentPadding = PaddingValues(4.dp), modifier = Modifier.size(48.dp).then(if (on) Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)) {
                            Text(r, localise = false, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
                if (m.text.isNotBlank()) DropdownMenuItem(text = { Text("Copy") }, onClick = {
                    menu = false
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("", m.text))
                })
                DropdownMenuItem(text = { Text("Delete for me") }, onClick = { menu = false; onDelete() })
            }
        }
        if (m.reactions.isNotEmpty()) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
            Text(m.reactions.groupingBy { it.value }.eachCount().entries.joinToString("  ") { (r, n) -> if (n > 1) "$r $n" else r }, localise = false, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
        }
    }
}
