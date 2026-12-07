package org.synchz.focusgarden.core.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusSession
import org.synchz.focusgarden.core.domain.FocusSessionRepository

/**
 * Keeps the active session in memory. Data is lost when the process ends.
 * A database-backed implementation replaces this class in a later change.
 */
class InMemoryFocusSessionRepository(
    private val clock: Clock,
) : FocusSessionRepository {

    private val lock = Any()
    private var nextId = 1L
    private val active = MutableStateFlow<FocusSession?>(null)

    override val activeSession: Flow<FocusSession?> = active.asStateFlow()

    override suspend fun startSession(preset: FocusPreset): FocusSession = synchronized(lock) {
        active.value ?: FocusSession(
            id = nextId++,
            preset = preset,
            startedAtElapsedMillis = clock.elapsedRealtimeMillis(),
        ).also { active.value = it }
    }

    override suspend fun cancelActiveSession() {
        synchronized(lock) { active.value = null }
    }
}
