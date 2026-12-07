package org.synchz.focusgarden.core.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.FocusPreset

class InMemoryFocusSessionRepositoryTest {

    private class FakeClock(var now: Long = 0L) : Clock {
        override fun elapsedRealtimeMillis(): Long = now
    }

    private val clock = FakeClock()
    private val repository = InMemoryFocusSessionRepository(clock)

    @Test
    fun startsWithNoActiveSession() = runTest {
        assertNull(repository.activeSession.first())
    }

    @Test
    fun startSessionPublishesTheSessionWithPresetAndClockReading() = runTest {
        clock.now = 1_234L

        val started = repository.startSession(FocusPreset.MINUTES_50)

        assertEquals(FocusPreset.MINUTES_50, started.preset)
        assertEquals(1_234L, started.startedAtElapsedMillis)
        assertEquals(started, repository.activeSession.first())
    }

    @Test
    fun startSessionWhileActiveReturnsTheExistingSession() = runTest {
        val first = repository.startSession(FocusPreset.MINUTES_15)

        val second = repository.startSession(FocusPreset.MINUTES_50)

        assertEquals(first, second)
        assertEquals(first, repository.activeSession.first())
    }

    @Test
    fun startSessionWhileActiveDoesNotCreateAnotherSession() = runTest {
        val first = repository.startSession(FocusPreset.MINUTES_15)
        repository.startSession(FocusPreset.MINUTES_50)
        repository.startSession(FocusPreset.MINUTES_25)
        repository.cancelActiveSession()

        val next = repository.startSession(FocusPreset.MINUTES_25)

        // Refused starts do not consume ids, so the next session follows the first directly.
        assertEquals(first.id + 1, next.id)
    }

    @Test
    fun cancelClearsTheActiveSession() = runTest {
        repository.startSession(FocusPreset.MINUTES_25)

        repository.cancelActiveSession()

        assertNull(repository.activeSession.first())
    }

    @Test
    fun cancelWithNoActiveSessionDoesNothing() = runTest {
        repository.cancelActiveSession()

        assertNull(repository.activeSession.first())
    }

    @Test
    fun aSessionStartedAfterCancelGetsANewId() = runTest {
        val first = repository.startSession(FocusPreset.MINUTES_25)
        repository.cancelActiveSession()

        val second = repository.startSession(FocusPreset.MINUTES_25)

        assertNotEquals(first.id, second.id)
    }
}
