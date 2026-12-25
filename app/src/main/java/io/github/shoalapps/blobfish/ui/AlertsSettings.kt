package io.github.shoalapps.blobfish.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.shoalapps.blobfish.Alerts
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.common.ui.LocalisedText as Text

/** Turns Android notifications on or off, asking Android's permission when it's needed. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SystemNotificationsToggle(shapes: ListItemShapes) {
    val context = LocalContext.current
    val settings by Graph.store.settings.collectAsState()
    val lemmy by Graph.store.lemmy.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var allowed by remember { mutableStateOf(Alerts.allowed(context)) }
    var blocked by remember { mutableStateOf(false) }
    // It can be changed in Android's settings while this screen waits behind them.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { allowed = Alerts.allowed(context) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = Alerts.allowed(context)
        if (allowed) Alerts.turnOn(context) else blocked = true
    }
    // Shown as off while Android blocks them, so turning it on is also how to put that right.
    Toggle(
        "Notify me on this phone",
        if (lemmy?.signedIn == true) "Checks Bluesky and Lemmy directly about every 15 minutes, with no Google push. Only for the accounts in use."
        else "Checks for new notifications about every 15 minutes, on Bluesky directly, with no Google push. Only for the account in use.",
        settings.systemNotifications && allowed, shapes,
    ) { on ->
        when {
            !on -> Alerts.turnOff(context)
            Alerts.allowed(context) -> { allowed = true; Alerts.turnOn(context) }
            Build.VERSION.SDK_INT >= 33 -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> blocked = true
        }
    }
    if (blocked) AlertDialog(
        onDismissRequest = { blocked = false },
        title = { Text("Notifications are blocked") },
        text = { Text("Android isn't letting CuttleFeed show notifications. You can allow them in Android's settings.") },
        confirmButton = {
            TextButton(onClick = {
                blocked = false
                // Remembered as wanted, so it's on as soon as you allow it.
                Alerts.turnOn(context)
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }
            }) { Text("Open settings") }
        },
        dismissButton = { TextButton(onClick = { blocked = false }) { Text("Not now") } },
    )
}
