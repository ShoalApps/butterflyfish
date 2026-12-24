package io.github.shoalapps.blobfish

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Cuttle Apps (Shoal until its rename) installs and updates every app in the family (silently with Shizuku or root). When
 * it's installed it takes over updates; "Check for updates" opens it on this app.
 */
object ShoalManager {
    const val PACKAGE = "io.github.shoalapps.shoal"
    private const val ACTION = "io.github.shoalapps.shoal.CHECK_UPDATES"

    /** Debug builds pair with Shoal's debug build. */
    private fun pkg(context: Context) = if (context.packageName.endsWith(".debug")) "$PACKAGE.debug" else PACKAGE

    fun installed(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(pkg(context), 0) }.isSuccess

    /** Opens the Manager on this app, or offers to get it. */
    fun checkForUpdates(context: Context) {
        if (installed(context)) {
            runCatching {
                context.startActivity(
                    Intent(ACTION).setPackage(pkg(context)).putExtra("package", context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.onSuccess { return }
        }
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(io.github.shoalapps.blobfish.AppLanguage.translate("Get Cuttle Apps"))
            .setMessage(io.github.shoalapps.blobfish.AppLanguage.translate("Cuttle Apps installs and updates the whole family, and can do it silently with Shizuku or root."))
            .setPositiveButton(io.github.shoalapps.blobfish.AppLanguage.translate("Download")) { _, _ -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Addresses.INSTALLER_APK))) } }
            .setNegativeButton(io.github.shoalapps.blobfish.AppLanguage.translate("Not now"), null)
            .show()
    }
}
