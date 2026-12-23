package org.synchz.focusgarden.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.synchz.focusgarden.di.ApplicationScope

/**
 * Receives the deadline wake-up. Not exported: only this app's own PendingIntent can reach it.
 * The work runs in the application scope under `goAsync`, bounded well inside the 10 seconds a
 * receiver is given, and `finish` is always called.
 *
 * Its dependencies come from an entry point rather than `@AndroidEntryPoint`, which keeps the
 * receiver a plain class.
 */
class CompletionAlarmReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun handler(): CompletionAlarmHandler

        @ApplicationScope
        fun scope(): CoroutineScope

        fun log(): DiagnosticsLog
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val deps = EntryPointAccessors.fromApplication(context.applicationContext, Dependencies::class.java)
        val log = deps.log()
        val pending = goAsync()
        deps.scope().launch {
            try {
                if (withTimeoutOrNull(HANDLER_TIMEOUT_MILLIS) { deps.handler().onAlarm() } == null) {
                    log.event("event=completion_alarm outcome=timeout")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never crash the process from a wake-up; the screen reconciles on return.
                log.event("event=completion_alarm outcome=error type=${e.javaClass.simpleName}")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION = "org.synchz.focusgarden.action.COMPLETION_ALARM"
        private const val HANDLER_TIMEOUT_MILLIS = 8_000L
    }
}
