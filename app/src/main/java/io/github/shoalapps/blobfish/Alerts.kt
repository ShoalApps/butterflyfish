package io.github.shoalapps.blobfish

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.shoalapps.blobfish.data.Chat
import io.github.shoalapps.blobfish.data.ChatWatch
import io.github.shoalapps.blobfish.data.Chats
import io.github.shoalapps.blobfish.data.LemmyAccount
import io.github.shoalapps.blobfish.data.LemmyNotice
import io.github.shoalapps.blobfish.data.LemmyWatch
import io.github.shoalapps.blobfish.data.NotificationGroup
import io.github.shoalapps.blobfish.data.NotificationRules
import io.github.shoalapps.blobfish.data.NotificationWatch
import io.github.shoalapps.blobfish.data.RssArticle
import io.github.shoalapps.blobfish.data.chats
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit

/**
 * Android notifications for what's new on Bluesky, Lemmy and RSS feeds, if you turn them on. There's no push
 * service involved: every so often the phone asks each of them itself, for the account in use only.
 */
object Alerts {
    private const val WORK = "bluesky-notification-check"
    private const val CHANNEL = "bluesky-notifications"
    private const val BUNDLE = "bluesky"
    private const val LEMMY_CHANNEL = "lemmy-notifications"
    /** This and the next two also start the tag of each notification, to tell them from Bluesky's. */
    private const val LEMMY_BUNDLE = "lemmy"
    private const val RSS_CHANNEL = "rss-articles"
    private const val RSS_BUNDLE = "rss"
    private const val CHAT_CHANNEL = "bluesky-messages"
    private const val CHAT_BUNDLE = "chat"
    private const val MOST_AT_ONCE = 6
    private val json = Json { ignoreUnknownKeys = true }

    private fun prefs(context: Context) = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)

    /** Whether Android lets the app show notifications at all. */
    fun allowed(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun turnOn(context: Context) {
        // Start from now, whatever happened since it was last on.
        prefs(context).edit().remove("watch").remove("lemmy-watch").remove("chat-watch").apply()
        Graph.store.updateSettings { it.copy(systemNotifications = true) }
        // Afresh, so it runs now: until it has, there's nothing to compare new ones with.
        schedule(context, androidx.work.ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE)
    }

    fun turnOff(context: Context) {
        Graph.store.updateSettings { it.copy(systemNotifications = false) }
        if (!rssOn(context)) androidx.work.WorkManager.getInstance(context).cancelUniqueWork(WORK)
        prefs(context).edit().remove("watch").remove("lemmy-watch").remove("chat-watch").apply()
        clear(context)
        clearLemmy(context)
        clearChats(context)
    }

    /** Whether any feed has its bell on, noted here so it's known without reading the feeds from disk. */
    private fun rssOn(context: Context) = prefs(context).getBoolean("rss", false)

    /** Turns one feed's bell on or off. Bluesky's and Lemmy's notifications are a setting of their own. */
    suspend fun setRss(context: Context, url: String, on: Boolean) {
        Graph.rss.setNotify(url, on)
        noteRss(context)
        if (on) schedule(context)
    }

    private fun noteRss(context: Context) {
        val any = Graph.rss.state.value.feeds.any { it.notify }
        prefs(context).edit().putBoolean("rss", any).apply()
        if (!any && !Graph.store.settings.value.systemNotifications) androidx.work.WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }

    /** Safe to call at every start: a check that's already planned is kept. */
    fun schedule(context: Context, existing: androidx.work.ExistingPeriodicWorkPolicy = androidx.work.ExistingPeriodicWorkPolicy.KEEP) {
        if (!Graph.store.settings.value.systemNotifications && !rssOn(context)) return
        // 15 minutes is the most often Android allows.
        val request = androidx.work.PeriodicWorkRequestBuilder<AlertsWorker>(15, TimeUnit.MINUTES)
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
            .build()
        androidx.work.WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(WORK, existing, request)
    }

    /** Takes down what's showing from Bluesky: you've opened Notifications, or it belongs to another account now. */
    fun clear(context: Context) = clear(context, null)

    /** The same for Lemmy. */
    fun clearLemmy(context: Context) = clear(context, LEMMY_BUNDLE)

    /** The same for RSS. */
    fun clearRss(context: Context) = clear(context, RSS_BUNDLE)

    /** The same for direct messages. */
    fun clearChats(context: Context) = clear(context, CHAT_BUNDLE)

    /** Takes down one chat's, now that you're reading it. */
    fun clearChat(context: Context, id: String) = NotificationManagerCompat.from(context).cancel("$CHAT_BUNDLE-$id", 1)

    /** [bundle]: null for Bluesky, whose tags are addresses. */
    private fun clear(context: Context, bundle: String?) {
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        // Asking for the list can fail on some phones; then they stay until you swipe them away.
        runCatching { manager.activeNotifications.filter { n -> listOf(LEMMY_BUNDLE, RSS_BUNDLE, CHAT_BUNDLE).firstOrNull { n.tag?.startsWith("$it-") == true } == bundle }.forEach { manager.cancel(it.tag, it.id) } }
    }

    /** Asks each in turn. One that can't be reached doesn't hold up the other. */
    suspend fun check(context: Context) {
        for (ask in listOf(::checkBluesky, ::checkChats, ::checkLemmy, ::checkRss)) {
            try {
                ask(context)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No signal, or it's busy. Nothing was noted, so the next check picks it up.
            }
        }
    }

    private suspend fun checkRss(context: Context) {
        if (!rssOn(context) || !allowed(context) || !Graph.offline.allowed()) return
        Graph.rss.load()
        // A feed you've removed may have been the last with its bell on.
        noteRss(context)
        val recent = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(3)
        // Websites sometimes list old articles again as if they were new.
        val articles = Graph.rss.refresh(which = { it.notify }).filter { it.at > recent }.sortedByDescending { it.at }
        if (articles.isNotEmpty()) showRss(context, articles)
    }

    @SuppressLint("MissingPermission")
    private fun showRss(context: Context, articles: List<RssArticle>) {
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannel(RSS_CHANNEL, AppLanguage.translate("New articles"), android.app.NotificationManager.IMPORTANCE_DEFAULT),
        )
        runCatching {
            articles.take(MOST_AT_ONCE).forEach { a ->
                val notification = builder(context, RSS_CHANNEL, RSS_BUNDLE, "blobfish://article?key=${Uri.encode(a.key)}", a.title)
                    .setSubText(Graph.rss.state.value.feed(a.feed)?.title).setWhen(a.at).setShowWhen(true)
                if (a.summary.isNotBlank()) notification.setContentText(a.summary).setStyle(NotificationCompat.BigTextStyle().bigText(a.summary))
                manager.notify("$RSS_BUNDLE-${a.key}", 1, notification.build())
            }
            val summary = AppLanguage.translate(if (articles.size == 1) "1 new article" else "${articles.size} new articles")
            manager.notify("$RSS_BUNDLE-summary", 0, builder(context, RSS_CHANNEL, RSS_BUNDLE, "blobfish://rss", summary).setGroupSummary(true).build())
        }
    }

    private suspend fun checkLemmy(context: Context) {
        if (!Graph.store.settings.value.systemNotifications) return
        val account = Graph.store.lemmy.value?.takeIf { it.signedIn }
        if (account == null || !allowed(context)) {
            prefs(context).edit().remove("lemmy-watch").apply()
            if (account == null) clearLemmy(context)
            return
        }
        if (!Graph.offline.allowed()) return
        val before = prefs(context).getString("lemmy-watch", null)
            ?.let { runCatching { json.decodeFromString<LemmyWatch>(it) }.getOrNull() }
        val found = Graph.lemmy.notices(account, mentions = false, page = 1) + Graph.lemmy.notices(account, mentions = true, page = 1)
        val (after, arrived) = LemmyWatch.arrived(before, account.server + "|" + account.name, found)
        if (Graph.store.lemmy.value != account || !Graph.store.settings.value.systemNotifications) return
        // Noted before showing them, so an interruption can't announce them twice.
        prefs(context).edit().putString("lemmy-watch", json.encodeToString(after)).commit()
        if (arrived.isNotEmpty()) showLemmy(context, arrived, account)
    }

    @SuppressLint("MissingPermission")
    private fun showLemmy(context: Context, notices: List<LemmyNotice>, account: LemmyAccount) {
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannel(LEMMY_CHANNEL, AppLanguage.translate("Lemmy notifications"), android.app.NotificationManager.IMPORTANCE_DEFAULT),
        )
        runCatching {
            notices.take(MOST_AT_ONCE).forEach { n ->
                val who = n.comment.author.handle(account.host)
                val link = "blobfish://lemmy/${n.post}/${n.comment.parent ?: n.comment.id}/${n.comment.id}?${if (n.mention) "mention" else "reply"}=${n.id}"
                val notification = builder(context, LEMMY_CHANNEL, LEMMY_BUNDLE, link, AppLanguage.translate(if (n.mention) "$who mentioned you" else "$who replied to you"))
                    .setContentText(n.comment.text).setStyle(NotificationCompat.BigTextStyle().bigText(n.comment.text)).setSubText(n.title)
                n.comment.at?.let { notification.setWhen(it.toEpochMilli()).setShowWhen(true) }
                manager.notify("$LEMMY_BUNDLE-${n.key}", 1, notification.build())
            }
            val summary = AppLanguage.translate(if (notices.size == 1) "1 new notification" else "${notices.size} new notifications")
            manager.notify("$LEMMY_BUNDLE-summary", 0, builder(context, LEMMY_CHANNEL, LEMMY_BUNDLE, "blobfish://lemmy", summary).setGroupSummary(true).build())
        }
    }

    private fun builder(context: Context, channel: String, bundle: String, link: String, title: String): NotificationCompat.Builder {
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(Intent.ACTION_VIEW, Uri.parse(link)).setClass(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_cuttle)
            .setContentTitle(title)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setGroup(bundle)
            // One sound for the lot.
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
    }

    private suspend fun checkChats(context: Context) {
        if (!Graph.store.settings.value.systemNotifications) return
        val owner = Graph.offline.owner()
        val session = Graph.store.session.value
        // Not every sign-in covers messages; the Messages screen says how to put that right.
        if (owner == null || session == null || !allowed(context) || !Chats.allowed(session)) {
            prefs(context).edit().remove("chat-watch").apply()
            if (owner == null) clearChats(context)
            return
        }
        if (!Graph.offline.allowed()) return
        val before = prefs(context).getString("chat-watch", null)
            ?.let { runCatching { json.decodeFromString<ChatWatch>(it) }.getOrNull() }
        val (after, arrived) = ChatWatch.arrived(before, owner, session.did, Graph.atp.chats(requests = false, cursor = null).items)
        if (Graph.offline.owner() != owner || !Graph.store.settings.value.systemNotifications) return
        // Noted before showing them, so an interruption can't announce them twice.
        prefs(context).edit().putString("chat-watch", json.encodeToString(after)).commit()
        if (arrived.isNotEmpty()) showChats(context, arrived)
    }

    @SuppressLint("MissingPermission")
    private fun showChats(context: Context, chats: List<Chat>) {
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannel(CHAT_CHANNEL, AppLanguage.translate("Direct messages"), android.app.NotificationManager.IMPORTANCE_HIGH),
        )
        runCatching {
            chats.take(MOST_AT_ONCE).forEach { chat ->
                val last = chat.last ?: return@forEach
                val said = last.text.ifBlank { AppLanguage.translate("Shared a post") }
                val who = chat.others.firstOrNull { it.did == last.sender }?.name
                val words = if (chat.group != null && who != null) "$who: $said" else said
                val notification = builder(context, CHAT_CHANNEL, CHAT_BUNDLE, "blobfish://messages?chat=${Uri.encode(chat.id)}", chat.title)
                    .setContentText(words).setStyle(NotificationCompat.BigTextStyle().bigText(words))
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                last.at?.let { notification.setWhen(it.toEpochMilli()).setShowWhen(true) }
                manager.notify("$CHAT_BUNDLE-${chat.id}", 1, notification.build())
            }
            val summary = AppLanguage.translate(if (chats.size == 1) "1 chat with new messages" else "${chats.size} chats with new messages")
            manager.notify("$CHAT_BUNDLE-summary", 0, builder(context, CHAT_CHANNEL, CHAT_BUNDLE, "blobfish://messages", summary).setGroupSummary(true).build())
        }
    }

    private suspend fun checkBluesky(context: Context) {
        if (!Graph.store.settings.value.systemNotifications) return
        val owner = Graph.offline.owner()
        if (owner == null || !allowed(context)) {
            // Signed out or blocked: when that changes, begin afresh rather than catching up.
            prefs(context).edit().remove("watch").apply()
            if (owner == null) clear(context)
            return
        }
        if (!Graph.offline.allowed()) return
        val before = prefs(context).getString("watch", null)
            ?.let { runCatching { json.decodeFromString<NotificationWatch>(it) }.getOrNull() }
        val page = Graph.atp.notifications(null, emptyList(), owner).items
        val (after, arrived) = NotificationRules.arrived(before, owner, page)
        // Muted words and labels may have changed on another device since this app was last open.
        val moderation = if (arrived.isEmpty()) null else Graph.atp.moderationPrefs()
        if (Graph.offline.owner() != owner || !Graph.store.settings.value.systemNotifications) return
        // Noted before showing them, so an interruption can't announce them twice.
        prefs(context).edit().putString("watch", json.encodeToString(after)).commit()
        if (moderation == null) return
        val groups = NotificationRules.group(arrived.filter { NotificationRules.mayAnnounce(it, moderation) })
        if (groups.isNotEmpty()) show(context, groups, moderation)
    }

    // allowed() has just been checked, and a permission taken away meanwhile only means nothing shows.
    @SuppressLint("MissingPermission")
    private fun show(context: Context, groups: List<NotificationGroup>, moderation: io.github.shoalapps.blobfish.data.Moderation.Prefs) {
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, AppLanguage.translate("Bluesky notifications"), android.app.NotificationManager.IMPORTANCE_DEFAULT),
        )
        // The same link the home-screen widget uses.
        fun builder(title: String) = builder(context, CHANNEL, BUNDLE, "blobfish://notifications", title)
        runCatching {
            groups.take(MOST_AT_ONCE).forEach { group ->
                val n = group.first
                val who = AppLanguage.translate(NotificationRules.who(group.authors))
                val notification = builder(AppLanguage.translate(NotificationRules.says(n, who)))
                NotificationRules.words(n, moderation)?.let {
                    notification.setContentText(it).setStyle(NotificationCompat.BigTextStyle().bigText(it))
                }
                n.at?.let { notification.setWhen(it.toEpochMilli()).setShowWhen(true) }
                manager.notify(NotificationRules.id(n), 1, notification.build())
            }
            val count = groups.sumOf { it.items.size }
            val summary = AppLanguage.translate(if (count == 1) "1 new notification" else "$count new notifications")
            manager.notify(0, builder(summary).setGroupSummary(true).build())
        }
    }
}

class AlertsWorker(context: Context, params: androidx.work.WorkerParameters) : androidx.work.CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Alerts.check(applicationContext)
        return Result.success()
    }
}
