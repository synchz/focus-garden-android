package org.synchz.focusgarden.core.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.synchz.focusgarden.core.domain.ActiveSession
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusRules
import org.synchz.focusgarden.core.domain.FocusSessionRepository

/**
 * Keeps the active session and the completion records in memory. Data is lost when the process
 * ends. A database-backed implementation replaces this class in a later change.
 *
 * Every operation runs under one lock and reads the clock once inside it, so concurrent or
 * repeated events cannot start a second session or record a second completion.
 */
class InMemoryFocusSessionRepository(
    private val clock: Clock,
) : FocusSessionRepository {

    private val lock = Any()
    private var nextId = 1L
    private val active = MutableStateFlow<ActiveSession?>(null)
    private val completed = MutableStateFlow<List<CompletedSession>>(emptyList())

    override val activeSession: Flow<ActiveSession?> = active.asStateFlow()
    override val completedSessions: Flow<List<CompletedSession>> = completed.asStateFlow()

    override suspend fun startSession(preset: FocusPreset): ActiveSession = synchronized(lock) {
        val now = clock.elapsedRealtimeMillis()
        completeIfExpiredLocked(now)
        active.value ?: FocusRules.start(nextId++, preset, now).also { active.value = it }
    }

    override suspend fun pauseSession() {
        synchronized(lock) {
            val now = clock.elapsedRealtimeMillis()
            if (completeIfExpiredLocked(now) != null) return
            val session = active.value ?: return
            FocusRules.pause(session, now)?.let { active.value = it }
        }
    }

    override suspend fun resumeSession() {
        synchronized(lock) {
            val now = clock.elapsedRealtimeMillis()
            if (completeIfExpiredLocked(now) != null) return
            val session = active.value ?: return
            FocusRules.resume(session, now)?.let { active.value = it }
        }
    }

    override suspend fun cancelActiveSession() {
        synchronized(lock) {
            // A session whose time is already up is complete, so cancelling it must not discard it.
            if (completeIfExpiredLocked(clock.elapsedRealtimeMillis()) != null) return
            active.value = null
        }
    }

    override suspend fun completeIfExpired(): CompletedSession? = synchronized(lock) {
        completeIfExpiredLocked(clock.elapsedRealtimeMillis())
    }

    /** Must be called while holding [lock]. Clears the session and records it in one step. */
    private fun completeIfExpiredLocked(now: Long): CompletedSession? {
        val session = active.value ?: return null
        val record = FocusRules.complete(session, now) ?: return null
        active.value = null
        if (completed.value.none { it.id == record.id }) {
            completed.value = completed.value + record
        }
        return record
    }
}
