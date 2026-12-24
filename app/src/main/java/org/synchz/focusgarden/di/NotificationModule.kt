package org.synchz.focusgarden.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.synchz.focusgarden.notification.ActivityVisibilityTracker
import org.synchz.focusgarden.notification.AppVisibility
import org.synchz.focusgarden.notification.CompletionAlarmScheduler
import org.synchz.focusgarden.notification.CompletionNotificationPoster
import org.synchz.focusgarden.notification.DiagnosticsLog
import org.synchz.focusgarden.notification.LogcatDiagnosticsLog
import org.synchz.focusgarden.notification.NotificationGate
import org.synchz.focusgarden.notification.NotificationLedger
import org.synchz.focusgarden.notification.SharedPreferencesNotificationLedger
import org.synchz.focusgarden.notification.SystemCompletionAlarmScheduler
import org.synchz.focusgarden.notification.SystemCompletionNotificationPoster
import org.synchz.focusgarden.notification.SystemNotificationGate

/** A scope that lives as long as the process, for work that must outlast a screen or a receiver. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

/** Binds the completion notification contracts to their Android implementations. */
@Module
@InstallIn(SingletonComponent::class)
abstract class NotificationModule {

    @Binds abstract fun gate(impl: SystemNotificationGate): NotificationGate

    @Binds abstract fun poster(impl: SystemCompletionNotificationPoster): CompletionNotificationPoster

    @Binds abstract fun ledger(impl: SharedPreferencesNotificationLedger): NotificationLedger

    @Binds abstract fun scheduler(impl: SystemCompletionAlarmScheduler): CompletionAlarmScheduler

    @Binds abstract fun visibility(impl: ActivityVisibilityTracker): AppVisibility

    companion object {
        @Provides
        @Singleton
        fun diagnosticsLog(): DiagnosticsLog = LogcatDiagnosticsLog()

        /**
         * Supervised, so one failed job does not stop the others; failures are logged, not thrown.
         * On IO: its work is short system and SharedPreferences calls, which block.
         */
        @Provides
        @Singleton
        @ApplicationScope
        fun applicationScope(log: DiagnosticsLog): CoroutineScope = CoroutineScope(
            SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
                log.event("event=app_scope_failure type=${e.javaClass.simpleName}")
            },
        )
    }
}
