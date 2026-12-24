package org.synchz.focusgarden.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.synchz.focusgarden.MainActivity
import org.synchz.focusgarden.R
import org.synchz.focusgarden.core.domain.CompletedSession

/** The completion notification channel. Its id is stable: users' channel settings are kept by it. */
object CompletionNotificationChannel {
    const val ID = "focus_completion"

    /** Creates the channel, or updates its name and description. Safe to call on every start. */
    fun ensure(context: Context) {
        val channel = NotificationChannel(
            ID,
            context.getString(R.string.notification_channel_completion_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notification_channel_completion_description)
        }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }
}

/** [NotificationGate] on the system settings. Reads only; the permission is requested by the screen. */
@Singleton
class SystemNotificationGate @Inject constructor(
    @ApplicationContext private val context: Context,
) : NotificationGate {
    override fun canPost(): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannel(CompletionNotificationChannel.ID) ?: return false
        return channel.importance != NotificationManager.IMPORTANCE_NONE
    }
}

/** Posts the completion notification. A tap opens the app on its current screen. */
@Singleton
class SystemCompletionNotificationPoster @Inject constructor(
    @ApplicationContext private val context: Context,
) : CompletionNotificationPoster {

    override fun post(completion: CompletedSession) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        // The launcher intent brings the existing task to the front instead of stacking a second
        // activity on it.
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(context, MainActivity::class.java)
        val open = PendingIntent.getActivity(
            context,
            REQUEST_OPEN,
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val minutes = (completion.focusedMillis / MILLIS_PER_MINUTE).toInt()
        val notification = Notification.Builder(context, CompletionNotificationChannel.ID)
            .setSmallIcon(R.drawable.ic_nav_garden)
            .setContentTitle(context.getString(R.string.notification_completion_title))
            .setContentText(
                context.resources.getQuantityString(R.plurals.notification_completion_text, minutes, minutes),
            )
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        // The gate checked the permission; a revocation in between throws SecurityException, which
        // the notifier turns into a FAILED outcome.
        manager.notify(NOTIFICATION_ID, notification)
    }

    override fun cancel() {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private companion object {
        const val NOTIFICATION_ID = 1001
        const val REQUEST_OPEN = 0
        const val MILLIS_PER_MINUTE = 60_000L
    }
}

/** [NotificationLedger] in a private SharedPreferences file, excluded from backup by the app's rules. */
@Singleton
class SharedPreferencesNotificationLedger @Inject constructor(
    @ApplicationContext context: Context,
    private val log: DiagnosticsLog,
) : NotificationLedger {
    private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    override fun lastHandledId(): Long = prefs.getLong(KEY_LAST_HANDLED, 0L)

    // commit, not apply: the next receiver may run in a new process right after this one ends.
    // Called on the application scope (an IO thread), never on the main thread.
    @SuppressLint("ApplySharedPref", "UseKtx")
    // The notifier calls this before posting and does not post when it returns false.
    override fun markHandled(id: Long): Boolean {
        val stored = prefs.edit().putLong(KEY_LAST_HANDLED, maxOf(id, lastHandledId())).commit()
        if (!stored) log.event("event=notification_ledger outcome=not_stored")
        return stored
    }

    private companion object {
        const val FILE_NAME = "completion_notifications"
        const val KEY_LAST_HANDLED = "last_handled_completion_id"
    }
}

/**
 * [CompletionAlarmScheduler] on an inexact `setAndAllowWhileIdle` alarm on the elapsed realtime
 * clock. Inexact needs no exact alarm permission: in Doze the system may deliver it some minutes
 * late, which is fine for a notification, and the session's credit never depends on it. The alarm
 * survives process death, not a reboot (a reboot interrupts the session anyway).
 */
@Singleton
class SystemCompletionAlarmScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : CompletionAlarmScheduler {

    override fun schedule(triggerAtElapsedMillis: Long) {
        context.getSystemService(AlarmManager::class.java)
            ?.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAtElapsedMillis, pendingIntent()!!)
    }

    override fun cancel() {
        // FLAG_NO_CREATE: nothing to cancel when no alarm was set, the common case at start-up.
        val existing = pendingIntent(PendingIntent.FLAG_NO_CREATE) ?: return
        context.getSystemService(AlarmManager::class.java)?.cancel(existing)
        existing.cancel()
    }

    private fun pendingIntent(extraFlags: Int = PendingIntent.FLAG_UPDATE_CURRENT): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            REQUEST_ALARM,
            Intent(context, CompletionAlarmReceiver::class.java).setAction(CompletionAlarmReceiver.ACTION),
            PendingIntent.FLAG_IMMUTABLE or extraFlags,
        )

    private companion object {
        const val REQUEST_ALARM = 0
    }
}

/** [AppVisibility] from the started activities of the process. Register in `Application.onCreate`. */
@Singleton
class ActivityVisibilityTracker @Inject constructor() : AppVisibility, Application.ActivityLifecycleCallbacks {
    private var started = 0
    private val state = MutableStateFlow(false)
    override val visible: StateFlow<Boolean> = state.asStateFlow()

    // Lifecycle callbacks arrive on the main thread, one at a time.
    override fun onActivityStarted(activity: Activity) {
        started++
        state.value = true
    }

    override fun onActivityStopped(activity: Activity) {
        started = (started - 1).coerceAtLeast(0)
        state.value = started > 0
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}

/** [DiagnosticsLog] on logcat, info level, one stable tag. */
class LogcatDiagnosticsLog : DiagnosticsLog {
    override fun event(message: String) {
        Log.i(TAG, message)
    }

    private companion object {
        const val TAG = "FocusGardenNotify"
    }
}
