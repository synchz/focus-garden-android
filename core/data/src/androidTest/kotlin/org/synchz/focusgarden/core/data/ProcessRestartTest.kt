package org.synchz.focusgarden.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusRules
import org.synchz.focusgarden.core.domain.SessionStatus

/**
 * Process death is simulated by closing the database and opening a new database instance and a new
 * repository on the same file. Nothing is shared with the earlier instance except the file. The
 * clocks are fakes that the test moves, to stand for time passing while the process was dead.
 *
 * What this does not prove: a real process kill, and a real reboot. The CI emulator job covers a
 * real kill with `process-death-smoke.sh`. A reboot is not covered by any automated check.
 */
@RunWith(AndroidJUnit4::class)
class ProcessRestartTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val fileName = "process-restart-test.db"
    private val clock = FakeClock(start = 1_000_000L)
    private val wall = FakeWallClock()
    private val boot = FakeBootIdentity(id = 7L)
    private val opened = mutableListOf<Pair<FocusDatabase, CoroutineScope>>()

    @Before
    fun cleanFile() {
        context.deleteDatabase(fileName)
    }

    @After
    fun cleanUp() {
        closeAll()
        context.deleteDatabase(fileName)
    }

    private fun closeAll() {
        opened.forEach { (db, scope) -> scope.cancel(); db.close() }
        opened.clear()
    }

    /** Stands for the process starting: a new database instance and a new repository. */
    private suspend fun launchProcess(): RoomFocusRepository {
        val db = fileDatabase(context, fileName)
        val scope = newScope()
        opened += db to scope
        val repository = RoomFocusRepository(db, clock, wall, boot, scope)
        repository.acknowledgeCompletion(0) // waits for the first load
        return repository
    }

    /** Stands for the process dying. */
    private fun killProcess() = closeAll()

    private fun advance(minutes: Long) {
        clock.now += minutes * MINUTE
        wall.now += minutes * MINUTE
    }

    @Test
    fun runningSessionKeepsCountingWhileTheProcessIsDead() = runBlocking {
        val first = launchProcess()
        val session = first.startSession(FocusPreset.MINUTES_25)
        advance(5)
        killProcess()
        advance(10)

        val second = launchProcess()
        val restored = second.state.value.activeSession
        assertNotNull(restored)
        assertEquals(session.id, restored!!.id)
        assertEquals(SessionStatus.RUNNING, restored.status)
        assertEquals(10 * MINUTE, FocusRules.remainingMillis(restored, clock.now))
    }

    @Test
    fun restoringTwiceDoesNotCountTheSameTimeTwice() = runBlocking {
        launchProcess().startSession(FocusPreset.MINUTES_25)
        killProcess()
        advance(5)
        launchProcess()
        killProcess()
        advance(5)
        val third = launchProcess()
        val restored = third.state.value.activeSession!!
        assertEquals(15 * MINUTE, FocusRules.remainingMillis(restored, clock.now))
    }

    @Test
    fun rebootRestoreIsWrittenBackSoLaterRestartsDoNotUseTheWallClockAgain() = runBlocking {
        launchProcess().startSession(FocusPreset.MINUTES_25)
        killProcess()
        // Reboot: seven minutes pass on the wall clock.
        clock.now = 2_000L
        boot.id = 8L
        wall.now += 7 * MINUTE
        launchProcess()
        killProcess()
        // Same boot now. Three more minutes pass, and the wall clock is set back an hour.
        clock.now += 3 * MINUTE
        wall.now -= 60 * MINUTE
        val restored = launchProcess().state.value.activeSession!!
        assertEquals(15 * MINUTE, FocusRules.remainingMillis(restored, clock.now))
    }

    @Test
    fun pausedSessionAccumulatesNothingWhileDead() = runBlocking {
        val first = launchProcess()
        val session = first.startSession(FocusPreset.MINUTES_25)
        advance(5)
        first.pauseSession(session.id)
        killProcess()
        advance(120)

        val second = launchProcess()
        val restored = second.state.value.activeSession!!
        assertEquals(SessionStatus.PAUSED, restored.status)
        assertEquals(20 * MINUTE, FocusRules.remainingMillis(restored, clock.now))
        assertNull(second.completeIfExpired())
        assertEquals(session.id, second.state.value.activeSession?.id)
    }

    @Test
    fun resumeAfterRestartContinuesFromTheBankedTime() = runBlocking {
        val first = launchProcess()
        val session = first.startSession(FocusPreset.MINUTES_25)
        advance(5)
        first.pauseSession(session.id)
        killProcess()
        advance(30)
        val second = launchProcess()
        second.resumeSession(session.id)
        advance(2)
        assertEquals(
            18 * MINUTE,
            FocusRules.remainingMillis(second.state.value.activeSession!!, clock.now),
        )
    }

    @Test
    fun sessionThatExpiredWhileDeadIsCompletedExactlyOnce() = runBlocking {
        val first = launchProcess()
        val session = first.startSession(FocusPreset.MINUTES_1)
        killProcess()
        advance(30)

        val second = launchProcess()
        assertEquals(session.id, second.completeIfExpired()?.id)
        assertNull(second.completeIfExpired())
        assertNull(second.state.value.activeSession)
        killProcess()

        val third = launchProcess()
        assertNull(third.completeIfExpired())
        assertEquals(listOf(session.id), third.state.value.completedSessions.map { it.id })
        assertEquals(session.id, third.state.value.unacknowledgedCompletion?.id)
    }

    @Test
    fun expiredSessionIsNotLostWhenTheNextProcessAlsoDiesBeforeCompleting() = runBlocking {
        val session = launchProcess().startSession(FocusPreset.MINUTES_1)
        killProcess()
        advance(30)
        launchProcess() // loads and normalizes, does not complete
        killProcess()
        advance(30)
        val third = launchProcess()
        assertEquals(session.id, third.completeIfExpired()?.id)
        assertEquals(1, third.state.value.completedSessions.size)
    }

    @Test
    fun rebootFallsBackToTheWallClock() = runBlocking {
        val first = launchProcess()
        val session = first.startSession(FocusPreset.MINUTES_25)
        killProcess()
        // The device rebooted: the monotonic clock starts again from a small value and the boot
        // count grew. Seven minutes of wall clock time passed.
        clock.now = 2_000L
        boot.id = 8L
        wall.now += 7 * MINUTE

        val second = launchProcess()
        val restored = second.state.value.activeSession!!
        assertEquals(session.id, restored.id)
        assertEquals(18 * MINUTE, FocusRules.remainingMillis(restored, clock.now))
    }

    @Test
    fun rebootWithoutABootIdIsDetectedByALowerMonotonicReading() = runBlocking {
        boot.id = null
        launchProcess().startSession(FocusPreset.MINUTES_25)
        killProcess()
        clock.now = 500L
        wall.now += 3 * MINUTE
        val restored = launchProcess().state.value.activeSession!!
        assertEquals(22 * MINUTE, FocusRules.remainingMillis(restored, clock.now))
    }

    @Test
    fun rebootWithTheWallClockSetBackGivesNoExtraTimeAndNoNegativeTime() = runBlocking {
        launchProcess().startSession(FocusPreset.MINUTES_25)
        killProcess()
        clock.now = 2_000L
        boot.id = 8L
        wall.now -= 60 * MINUTE
        val restored = launchProcess().state.value.activeSession!!
        assertEquals(25 * MINUTE, FocusRules.remainingMillis(restored, clock.now))
    }

    @Test
    fun rebootThenExpiryCompletesOnce() = runBlocking {
        val session = launchProcess().startSession(FocusPreset.MINUTES_15)
        killProcess()
        clock.now = 2_000L
        boot.id = 8L
        wall.now += 45 * MINUTE
        val second = launchProcess()
        assertEquals(session.id, second.completeIfExpired()?.id)
        assertNull(second.completeIfExpired())
    }

    @Test
    fun completedHistoryAndAcknowledgementSurviveReopening() = runBlocking {
        val first = launchProcess()
        val a = first.startSession(FocusPreset.MINUTES_1)
        advance(2)
        first.completeIfExpired()
        first.acknowledgeCompletion(a.id)
        val b = first.startSession(FocusPreset.MINUTES_1)
        advance(2)
        first.completeIfExpired()
        killProcess()

        val second = launchProcess()
        val state = second.state.value
        assertEquals(listOf(a.id, b.id), state.completedSessions.map { it.id })
        assertEquals(a.id, state.lastAcknowledgedCompletionId)
        // b was never acknowledged, so it is still waiting to be shown.
        assertEquals(b.id, state.unacknowledgedCompletion?.id)
        second.acknowledgeCompletion(b.id)
        killProcess()

        val third = launchProcess()
        assertNull(third.state.value.unacknowledgedCompletion)
        assertEquals(2, third.state.value.completedSessions.size)
    }

    @Test
    fun sessionIdsAreNotReusedAfterCancelAndRestart() = runBlocking {
        val first = launchProcess()
        val a = first.startSession(FocusPreset.MINUTES_25)
        first.cancelActiveSession(a.id)
        killProcess()
        val second = launchProcess()
        val b = second.startSession(FocusPreset.MINUTES_25)
        assertEquals(a.id + 1, b.id)
        // An id request from before the restart cannot touch the new session.
        assertEquals(
            org.synchz.focusgarden.core.domain.SessionMutationResult.STALE_SESSION,
            second.pauseSession(a.id),
        )
    }
}
