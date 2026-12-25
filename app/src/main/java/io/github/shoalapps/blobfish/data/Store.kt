package io.github.shoalapps.blobfish.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Settings(
    /** 0 = follow the phone, 1 = light, 2 = dark */
    val theme: Int = 0,
    val offlineMode: Boolean = false,
    val dynamicColor: Boolean = true,
    /** Render inline code and fenced code blocks the way mu does. */
    val richFormatting: Boolean = true,
    val showReposts: Boolean = true,
    val showReplies: Boolean = true,
    val autoUpdate: Boolean = true,
    val nsfwOnly: Boolean = false,
    val breakReminderMinutes: Int = 0,
    /** Your X account in the account switcher (x.com, signed in on X's own login). */
    val showX: Boolean = true,
    /** Which account CuttleFeed is showing: "bluesky" or "x". */
    val service: String = "bluesky",
    /** Call X "Twitter", with the bird, everywhere in CuttleFeed. On unless you turn it off. */
    val twitterNames: Boolean = true,
    /** Your hosting provider (PDS or entryway) for signing in without a handle. Bluesky's by default. */
    val server: String = DEFAULT_SERVER,
    /** The AppView that builds feeds, profiles and threads; blank for Bluesky's. */
    val appView: String = "",
    /** Dark theme in true black, for OLED screens. */
    val pitchBlack: Boolean = false,
    /** Post text: 0 = small, 1 = default, 2 = large, 3 = extra large; on top of Android's font size. */
    val postTextSize: Int = 1,
    /** Android notifications for new Bluesky notifications (Alerts.kt). */
    val systemNotifications: Boolean = false,
    /** How replies in a thread are ordered (see ThreadSort). */
    val threadSort: String = "top",
    /** Languages you've posted in lately, newest first, for the composer's list. */
    val postLanguages: List<String> = emptyList(),
    /** What Home shows when you have more than Bluesky: "all", "bluesky", "rss" or "lemmy". */
    val homeSource: String = "bluesky",
    /** What Lemmy's list shows, and in what order. */
    val lemmyListing: String = "All",
    val lemmySort: String = "Active",
) {
    companion object {
        const val DEFAULT_SERVER = "https://bsky.social"
        const val BLUESKY_APPVIEW = "https://public.api.bsky.app"
    }
}

@Serializable
private data class SavedSession(val did: String, val handle: String, val access: String, val refresh: String, val pds: String, val oauth: Boolean = false, val tokenUrl: String? = null, val scope: String? = null)

/** Settings and your Bluesky session, kept privately on the phone. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("social", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _settings = MutableStateFlow(prefs.getString("settings", null)?.let { runCatching { json.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings())
    val settings: StateFlow<Settings> = _settings

    private val _session = MutableStateFlow(
        prefs.getString("session", null)?.let { runCatching { json.decodeFromString<SavedSession>(it) }.getOrNull() }
            ?.let { Session(it.did, it.handle, it.access, it.refresh, it.pds, it.oauth, it.tokenUrl, it.scope) },
    )
    val session: StateFlow<Session?> = _session

    /**
     * Every Bluesky account signed in on this phone, in the order they were added; [session] is
     * the one in use. Before multiple accounts there was only the one session, which becomes the list.
     */
    private val _accounts = MutableStateFlow(
        prefs.getString("accounts", null)?.let { runCatching { json.decodeFromString<List<SavedSession>>(it) }.getOrNull() }
            ?.map { Session(it.did, it.handle, it.access, it.refresh, it.pds, it.oauth, it.tokenUrl, it.scope) }
            ?: listOfNotNull(_session.value),
    )
    val accounts: StateFlow<List<Session>> = _accounts

    private fun saveAccounts(list: List<Session>) {
        _accounts.value = list
        prefs.edit().putString("accounts", json.encodeToString(list.map { SavedSession(it.did, it.handle, it.access, it.refresh, it.pds, it.oauth, it.tokenUrl, it.scope) })).apply()
    }

    /** Uses another signed-in account. Nothing is signed out. */
    @Synchronized fun switchTo(key: String) {
        val target = _accounts.value.firstOrNull { AccountList.key(it) == key } ?: return
        setSession(target)
    }

    /** Signs an account out of this phone; signing out the one in use leaves you signed out. */
    @Synchronized fun removeAccount(key: String) {
        if (_session.value?.let(AccountList::key) == key) setSession(null)
        else saveAccounts(AccountList.remove(_accounts.value, key))
    }

    private val _hiddenFollows = MutableStateFlow(readHiddenFollows(_session.value))
    val hiddenFollows: StateFlow<Map<String, String>> = _hiddenFollows

    private fun hiddenFollowKey(session: Session?) =
        "hidden-follows|" + (session?.let { it.did + "|" + it.pds } ?: "public")

    private fun readHiddenFollows(session: Session?): Map<String, String> =
        prefs.getString(hiddenFollowKey(session), null)?.let {
            runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull()
        }.orEmpty()

    @Synchronized
    fun toggleHiddenFollow(did: String, handle: String) {
        val saved = _hiddenFollows.value
        val updated = if (did in saved) saved - did else saved + (did to handle)
        prefs.edit().putString(hiddenFollowKey(_session.value), json.encodeToString(updated)).apply()
        _hiddenFollows.value = updated
    }

    private val _deletedPosts = MutableStateFlow(prefs.getStringSet("deleted-posts", emptySet()).orEmpty().toSet())
    val deletedPosts: StateFlow<Set<String>> = _deletedPosts

    @Synchronized
    fun rememberDeletedPost(uri: String) {
        val updated = (_deletedPosts.value - uri + uri).toList().takeLast(500).toSet()
        prefs.edit().putStringSet("deleted-posts", updated).apply()
        _deletedPosts.value = updated
    }

    fun updateSettings(change: (Settings) -> Settings) {
        _settings.update(change)
        io.github.shoalapps.blobfish.Graph.offline.changed()
        prefs.edit().putString("settings", json.encodeToString(Settings.serializer(), _settings.value)).apply()
    }

    private val _lemmy = MutableStateFlow(prefs.getString("lemmy", null)?.let { runCatching { json.decodeFromString<LemmyAccount>(it) }.getOrNull() })
    /** Your Lemmy server, and your account on it if you've signed in. Null until you add Lemmy. */
    val lemmy: StateFlow<LemmyAccount?> = _lemmy

    private val _otherLemmy = MutableStateFlow(prefs.getString("lemmy-others", null)?.let { runCatching { json.decodeFromString<List<LemmyAccount>>(it) }.getOrNull() }.orEmpty())
    /** Your other Lemmy accounts, still signed in, to switch to. */
    val otherLemmy: StateFlow<List<LemmyAccount>> = _otherLemmy

    /** Uses [account] from now on. The one you were using stays signed in beside it, unless you're [leaving] it. */
    @Synchronized fun setLemmy(account: LemmyAccount?, leaving: Boolean = false) {
        val others = LemmyAccount.beside(_lemmy.value.takeIf { !leaving }, _otherLemmy.value, account)
        _otherLemmy.value = others
        _lemmy.value = account
        LemmyVotes.clear()
        prefs.edit().apply {
            if (account == null) remove("lemmy") else putString("lemmy", json.encodeToString(account))
            if (others.isEmpty()) remove("lemmy-others") else putString("lemmy-others", json.encodeToString(others))
        }.apply()
    }

    private val _feedGeneration = MutableStateFlow(0)
    val feedGeneration: StateFlow<Int> = _feedGeneration

    /** Invalidates retained view models and pending writes when an account changes. */
    @Synchronized fun setSession(s: Session?) {
        val previous = _session.value
        if (previous?.let { it.did + "|" + it.pds } != s?.let { it.did + "|" + it.pds }) {
            _feedGeneration.value += 1
            Engagement.clear()
            _moderation.update { it.copy(relations = Relations()) }
            // Each account has its own moderation settings; they're fetched again for the new one.
            setModeration(Moderation.Prefs())
            if (s == null && previous != null) {
                val owner = "bluesky|" + previous.did + "|" + previous.pds
                clearFeedAnchors(owner, waitForDisk = false)
            }
        }
        if (hiddenFollowKey(previous) != hiddenFollowKey(s)) _hiddenFollows.value = readHiddenFollows(s)
        _session.value = s
        io.github.shoalapps.blobfish.Graph.offline.changed()
        if (s == null) { prefs.edit().remove("session").apply(); setModeration(Moderation.Prefs()) }
        else prefs.edit().putString("session", json.encodeToString(SavedSession.serializer(), SavedSession(s.did, s.handle, s.access, s.refresh, s.pds, s.oauth, s.tokenUrl, s.scope))).apply()
        // Signing in adds the account (or renews its tokens); signing out removes it.
        saveAccounts(if (s != null) AccountList.upsert(_accounts.value, s) else previous?.let { AccountList.remove(_accounts.value, AccountList.key(it)) } ?: _accounts.value)
    }

    /** Moderation preferences: a copy of your account's (or the defaults when signed out). */
    private val _moderation = MutableStateFlow(
        prefs.getString("moderation", null)?.let { runCatching { json.decodeFromString<Moderation.Prefs>(it) }.getOrNull() } ?: Moderation.Prefs(),
    )
    val moderation: StateFlow<Moderation.Prefs> = _moderation

    init {
        // The old "Show reposts" / "Show replies" switches now live in moderation's feed options.
        val old = _settings.value
        if (!prefs.getBoolean("migratedFeedOptions", false)) {
            if (!old.showReposts || !old.showReplies) {
                setModeration(_moderation.value.copy(hideReposts = !old.showReposts, hideReplies = !old.showReplies))
            }
            prefs.edit().putBoolean("migratedFeedOptions", true).apply()
        }
    }

    fun setModeration(p: Moderation.Prefs) {
        // Preferences fetched from the server know nothing of who you've just blocked or muted.
        _moderation.update { p.copy(relations = it.relations) }
        prefs.edit().putString("moderation", json.encodeToString(Moderation.Prefs.serializer(), p)).apply()
    }

    /** Records a block or mute for every screen, unless you've since switched away from [owner]. */
    @Synchronized fun changeRelations(owner: String, change: (Relations) -> Relations) {
        if (_session.value?.let { it.did + "|" + it.pds } != owner) return
        _moderation.update { it.copy(relations = change(it.relations)) }
    }

    // Called on Dispatchers.IO. Commit completes before the background save finishes.
    @Synchronized fun feedAnchor(owner: String, feed: String): FeedAnchor? =
        FeedReading.decode(prefs.getString("feedAnchors", null)).firstOrNull { it.owner == owner && it.feed == feed }

    @Synchronized fun saveFeedAnchor(anchor: FeedAnchor, valid: () -> Boolean = { true }) {
        if (!valid()) return
        val anchors = FeedReading.save(FeedReading.decode(prefs.getString("feedAnchors", null)), anchor)
        prefs.edit().putString("feedAnchors", FeedReading.encode(anchors)).commit()
    }

    @Synchronized fun clearFeedAnchors(owner: String, waitForDisk: Boolean = true) {
        val anchors = FeedReading.decode(prefs.getString("feedAnchors", null)).filterNot { it.owner == owner }
        val edit = prefs.edit().putString("feedAnchors", FeedReading.encode(anchors))
        if (waitForDisk) edit.commit() else edit.apply()
    }

    var lastUpdateCheck: Long
        get() = prefs.getLong("lastUpdateCheck", 0)
        set(value) = prefs.edit().putLong("lastUpdateCheck", value).apply()
}
