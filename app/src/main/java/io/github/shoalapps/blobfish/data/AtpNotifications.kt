package io.github.shoalapps.blobfish.data

/** How many notifications you haven't read yet, for the badge. */
internal suspend fun Atp.unreadNotifications(owner: String): Int =
    call("GET", "app.bsky.notification.getUnreadCount", expectedOwner = owner).int("count").coerceAtLeast(0)
