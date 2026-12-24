package io.github.shoalapps.blobfish

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.shoalapps.blobfish.data.NotificationGroup
import io.github.shoalapps.blobfish.data.NotificationRules
import io.github.shoalapps.blobfish.data.NotificationWatch
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit

/**
 * Android notifications for new Bluesky notifications, if you turn them on. There's no push service
 * involved: every so often the phone asks Bluesky itself, for the account in use only.
 */
object Alerts {
    private const val WORK = "bluesky-notification-check"
    private const val CHANNEL = "bluesky-notifications"
    private const val BUNDLE = "bluesky"
    private const val MOST_AT_ONCE = 6
    private val json = Json { ignoreUnknownKeys = true }

    private fun prefs(context: Context) = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)

    /** Whether Android lets the app show notifications at all. */
    fun allowed(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun turnOn(context: Context) {
        // Start from now, whatever happened since it was last on.
        prefs(context).edit().remove("watch").apply()
        Graph.store.updateSettings { it.copy(systemNotifications = true) }
        schedule(context)
    }

    fun turnOff(context: Context) {
        Graph.store.updateSettings { it.copy(systemNotifications = false) }
        androidx.work.WorkManager.getInstance(context).cancelUniqueWork(WORK)
        prefs(context).edit().remove("watch").apply()
        clear(context)
    }

    /** Safe to call at every start: a check that's already planned is kept. */
    fun schedule(context: Context) {
        if (!Graph.store.settings.value.systemNotifications) return
        // 15 minutes is the most often Android allows.
        val request = androidx.work.PeriodicWorkRequestBuilder<AlertsWorker>(15, TimeUnit.MINUTES)
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
            .build()
        androidx.work.WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(WORK, androidx.work.ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Takes down what's showing: you've opened Notifications, or it belongs to another account now. */
    fun clear(context: Context) = NotificationManagerCompat.from(context).cancelAll()

    suspend fun check(context: Context) {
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
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(Intent.ACTION_VIEW, Uri.parse("blobfish://notifications")).setClass(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun builder(title: String) = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_widget_badge)
            .setContentTitle(title)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setGroup(BUNDLE)
            // One sound for the lot.
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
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
        try {
            Alerts.check(applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // No signal, or Bluesky is busy. Nothing was noted, so the next check picks it up.
        }
        return Result.success()
    }
}
