package org.synchz.focusgarden

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import org.synchz.focusgarden.di.ApplicationScope
import org.synchz.focusgarden.notification.ActivityVisibilityTracker
import org.synchz.focusgarden.notification.CompletionAlarmCoordinator
import org.synchz.focusgarden.notification.CompletionNotificationChannel

@HiltAndroidApp
class FocusGardenApplication : Application() {

    @Inject lateinit var visibilityTracker: ActivityVisibilityTracker

    @Inject lateinit var alarmCoordinator: CompletionAlarmCoordinator

    @Inject @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(visibilityTracker)
        CompletionNotificationChannel.ensure(this)
        alarmCoordinator.start(applicationScope)
    }
}
