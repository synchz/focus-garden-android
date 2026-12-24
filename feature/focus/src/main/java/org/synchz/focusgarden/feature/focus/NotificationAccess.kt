package org.synchz.focusgarden.feature.focus

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

/**
 * Reads whether this app may show notifications. Read only: it never asks. The rules that decide
 * when to ask are in [NotificationOptIn].
 */
internal object NotificationAccess {
    /**
     * Whether the system allows this app's notifications now. On Android 13 and later this is false
     * until the permission is granted; before that it is false only when the user blocked them. A
     * blocked channel counts as not allowed too, as it does when the app posts.
     */
    fun allowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        return manager.notificationChannels.none { it.importance == NotificationManager.IMPORTANCE_NONE }
    }

    /** Opens this app's notification settings. Returns false when no settings screen handles it. */
    fun openSettings(context: Context): Boolean = try {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    /** The Android 13 runtime permission, granted. Always true before Android 13. */
    fun permissionGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    /** The permission to request, or null before Android 13, where there is none. */
    fun permissionName(): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.POST_NOTIFICATIONS
        } else {
            null
        }
}
