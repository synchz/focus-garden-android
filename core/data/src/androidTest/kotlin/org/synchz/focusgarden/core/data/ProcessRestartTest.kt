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
import org.synchz.focusgarden.core.domain.InterruptedSession
import org.synchz.focusgarden.core.domain.SessionMutationResult
import org.synchz.focusgarden.core.domain.SessionStatus
import org.synchz.focusgarden.core.domain.testing.FakeBootIdentity
import org.synchz.focusgarden.core.domain.testing.FakeClock
import org.synchz.focusgarden.core.domain.testing.FakeWallClock
import org.synchz.focusgarden.core.domain.testing.FakeZoneProvider
import org.synchz.focusgarden.core.domain.testing.MINUTE

/**
 * Process death is simulated by closing the database and opening a new database instance and a new
 * repository on the same file. Nothing is shared with the earlier instance except the file. The
 * clocks are fakes that the test moves, to stand for time passing while the process was dead. A
 * reboot is simulated by lowering the monotonic clock and changing the boot identity.
 *
 * Policy under test: the monotonic clock is trusted only when the same boot is confirmed. After a
 * reboot, or when the boot cannot be confirmed, an active session is interrupted: no completion,
 * no reward, and a notice that the user dismisses. The wall clock never adds focus time.
 *
 * What this does not prove: a real process kill, and a real device reboot. The CI emulator job
 * covers a real kill with `process-death-smoke.sh`. A real reboot is not covered by any automated
 * check.
 */
@RunWith(AndroidJUnit4::class)
class ProcessRestartTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val fileName = "process-restart-test.db"
    private val clock = FakeClock(start = 1_000_000L)
    private val wall = FakeWallClock()
    private val boot = FakeBootIdentity(id = 7L)
    private val zone = FakeZoneProvider()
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
        val repository = RoomFocusRepository(db, clock, wall, boot, zone, scope)
        repository.retry().ok() // waits for the first load
        return repository
    }

    /** Stands for the process dying. */
    private fun killProcess() = closeAll()

    /** Stands for a device reboot: the monotonic clock starts again and the boot count grows. */
    private fun reboot(newUptimeMillis: Long = 2_000L, newBootId: Long? = 8L) {
        clock.now = newUptimeMillis
        boot.id = newBootId
    }

    private fun advance(minutes: Long) {
        clock.now += minutes * MINUTE
        wall.now += minutes * MINUTE
    }

    private fun assertInterruptedWithNoReward(repository: RoomFocusRepository, sessionId: Long) {
        val state = repository.state.value
        assertNull(state.activeSession)
        assertEquals(sessionId, state.interruptedSession?.sessionId)
        assertEquals(emptyList<Any>(), state.completedSessions)
        assertNull(state.unacknowledgedCompletion)
    }

    // Same boot

    @Test
    fun runningSessionKeepsCountingWhileTheProcessIsDead() = runBlocking<Unit> {
        val first = launchProcess()
        val session = first.startSession(FocusPreset.MINUTES_25).ok()
        advance(5)
        killProcess()
        advance(10)

        val restored = launchProcess().state.value.activeSession
        assertNotNull(restored)
        assertEquals(session.id, restored!!.id)
        assertEquals(SessionStatus.RUNNING, restored.status)
        assertEquals(10 * MINUTE, FocusRules.remainingMillis(restored, clock.now))
    }

    @Test
    fun restoringTwiceDoesNotCountTheSameTimeTwice() = runBlocking<Unit> {
        launchProcess().startSession(FocusPreset.MINUTES_25).ok()
        killProcess()
        advance(5)
        launchProcess()
        killProcess()
        advance(5)
        val restored = launchProcess().state.value.activeSession!!
        assertEquals(15 * MINUTE, FocusRules.remainingMillis(restored, clock.now))
    }

    @Test
    fun pausedSessionAccumulatesNothingWhileDead() = runBlocking<Unit> {
        val first = launchProcess()
        val session = first.startSession(FocusPreset.MINUTES_25).ok()
        advance(5)
        first.pauseSession(session.id).ok()
        killProcess()
        advance(120)

        val second = launchProcess()
        val restored = second.state.value.activeSession!!
        assertEquals(SessionStatus.PAUSED, restored.status)
        assertEquals(20 * MINUTE, FocusRules.remainingMillis(restored, clock.now))
        assertNull(second.completeIfExpired().ok())
        assertEquals(session.id, second.state.value.activeSession?.id)
    }

    @Test
    fun resumeAfterRestartContinuesFromTheBankedTime() = runBlocking<Unit> {
        val first = launchProcess()
        val session = first.startSession(FocusPreset.MINUTES_25).ok()
        advance(5)
        first.pauseSession(session.id).ok()
        killProcess()
        advance(30)
        val second = launchProcess()
        second.resumeSession(session.id).ok()
        advance(2)
        assertEquals(
            18 * MINUTE,
            FocusRules.remainingMillis(second.state.value.activeSession!!, clock.now),
        )
    }

    @Test
    fun sessionThatExpiredWhileDeadInTheSameBootIsCompletedExactlyOnce() = runBlocking<Unit> {
        val session = launchProcess().startSession(FocusPreset.MINUTES_1).ok()
        killProcess()
        advance(30)

        val second = launchProcess()
        assertEquals(session.id, second.completeIfExpired().ok()?.id)
        assertNull(second.completeIfExpired().ok())
        assertNull(second.state.value.activeSession)
        killProcess()

        val third = launchProcess()
        assertNull(third.completeIfExpired().ok())
        assertEquals(listOf(session.id), third.state.value.completedSessions.map { it.id })
        assertEquals(session.id, third.state.value.unacknowledgedCompletion?.id)
    }

    @Test
    fun expiredSessionIsNotLostWhenTheNextProcessAlsoDiesBeforeCompleting() = runBlocking<Unit> {
        val session = launchProcess().startSession(FocusPreset.MINUTES_1).ok()
        killProcess()
        advance(30)
        launchProcess() // loads and normalizes, does not complete
        killProcess()
        advance(30)
        val third = launchProcess()
        assertEquals(session.id, third.completeIfExpired().ok()?.id)
        assertEquals(1, third.state.value.completedSessions.size)
    }

    @Test
    fun wallClockJumpsWithinTheSameBootChangeNothingAboutEarnedTime() = runBlocking<Unit> {
        launchProcess().startSession(FocusPreset.MINUTES_25).ok()
        killProcess()
        clock.now += 5 * MINUTE
        wall.now += 3 * 24 * 60 * MINUTE // wall clock jumps forward three days
        launchProcess()
        killProcess()
        clock.now += 5 * MINUTE
        wall.now -= 10 * 24 * 60 * MINUTE // and back a week
        val third = launchProcess()
        val restored = third.state.value.activeSession!!
        assertEquals(15 * MINUTE, FocusRules.remainingMillis(restored, clock.now))
        assertNull(third.completeIfExpired().ok())
        assertNull(third.state.value.interruptedSession)
    }

    // Reboot and unconfirmed boot

    @Test
    fun rebootWithARunningSessionInterruptsItWithNoRewardEvenAfterEnoughWallTime() = runBlocking<Unit> {
        val session = launchProcess().startSession(FocusPreset.MINUTES_15).ok()
        killProcess()
        reboot()
        wall.now += 45 * MINUTE // more than the whole session on the wall clock

        val second = launchProcess()
        assertInterruptedWithNoReward(second, session.id)
        assertEquals(FocusPreset.MINUTES_15, second.state.value.interruptedSession?.preset)
        assertNull(second.completeIfExpired().ok())
        assertEquals(emptyList<Any>(), second.state.value.completedSessions)
    }

    @Test
    fun rebootWithAPausedSessionInterruptsItToo() = runBlocking<Unit> {
        val first = launchProcess()
        val session = first.startSession(FocusPreset.MINUTES_25).ok()
        advance(5)
        first.pauseSession(session.id).ok()
        killProcess()
        reboot(newUptimeMillis = 99_000_000L) // uptime higher than before: still a different boot

        assertInterruptedWithNoReward(launchProcess(), session.id)
    }

    @Test
    fun unknownBootIdWithHigherUptimeInterrupts() = runBlocking<Unit> {
        val session = launchProcess().startSession(FocusPreset.MINUTES_25).ok()
        killProcess()
        boot.id = null
        advance(60)

        assertInterruptedWithNoReward(launchProcess(), session.id)
    }

    @Test
    fun unknownBootIdWithLowerUptimeInterrupts() = runBlocking<Unit> {
        val session = launchProcess().startSession(FocusPreset.MINUTES_25).ok()
        killProcess()
        boot.id = null
        clock.now = 500L
        wall.now += 3 * MINUTE

        assertInterruptedWithNoReward(launchProcess(), session.id)
    }

    @Test
    fun aSessionStartedWithAnUnknownBootIdCannotBeConfirmedLater() = runBlocking<Unit> {
        boot.id = null
        val session = launchProcess().startSession(FocusPreset.MINUTES_25).ok()
        killProcess()
        boot.id = 7L
        advance(1)

        assertInterruptedWithNoReward(launchProcess(), session.id)
    }

    @Test
    fun aLowerMonotonicReadingInTheSameBootCountInterrupts() = runBlocking<Unit> {
        val session = launchProcess().startSession(FocusPreset.MINUTES_25).ok()
        killProcess()
        clock.now = 10L

        assertInterruptedWithNoReward(launchProcess(), session.id)
    }

    @Test
    fun wallClockJumpsAfterARebootStillGiveNoTimeAndNoCompletion() = runBlocking<Unit> {
        val session = launchProcess().startSession(FocusPreset.MINUTES_15).ok()
        killProcess()
        reboot()
        wall.now -= 60 * MINUTE
        val second = launchProcess()
        assertInterruptedWithNoReward(second, session.id)
        killProcess()
        wall.now += 365L * 24 * 60 * MINUTE
        val third = launchProcess()
        assertNull(third.state.value.activeSession)
        assertEquals(emptyList<Any>(), third.state.value.completedSessions)
    }

    @Test
    fun completedHistoryIsUnchangedByARebootThatInterruptsASession() = runBlocking<Unit> {
        val first = launchProcess()
        val a = first.startSession(FocusPreset.MINUTES_1).ok()
        advance(2)
        first.completeIfExpired().ok()
        first.acknowledgeCompletion(a.id).ok()
        val b = first.startSession(FocusPreset.MINUTES_1).ok()
        advance(2)
        first.completeIfExpired().ok()
        val c = first.startSession(FocusPreset.MINUTES_25).ok()
        val before = first.state.value.completedSessions
        killProcess()
        reboot()

        val second = launchProcess()
        val state = second.state.value
        assertEquals(before, state.completedSessions)
        assertEquals(listOf(a.id, b.id), state.completedSessions.map { it.id })
        // Starting c put away the earlier completion b (the contract the start test in
        // RoomFocusRepositoryTest checks), so b is acknowledged. The reboot must not change that.
        assertEquals(b.id, state.lastAcknowledgedCompletionId)
        assertEquals(first.state.value.lastAcknowledgedCompletionId, state.lastAcknowledgedCompletionId)
        assertEquals(c.id, state.interruptedSession?.sessionId)
        assertNull(state.activeSession)
        // The ids of earlier sessions are not reused.
        assertEquals(c.id + 1, second.startSession(FocusPreset.MINUTES_25).ok().id)
    }

    @Test
    fun theInterruptionNoticeSurvivesProcessDeathIsShownUntilDismissedThenStaysCleared() = runBlocking<Unit> {
        val session = launchProcess().startSession(FocusPreset.MINUTES_50).ok()
        killProcess()
        reboot()
        val notice = InterruptedSession(session.id, FocusPreset.MINUTES_50)

        val second = launchProcess()
        assertEquals(notice, second.state.value.interruptedSession)
        killProcess()
        // Another start of the process in the same new boot, before the user dismissed it.
        val third = launchProcess()
        assertEquals(notice, third.state.value.interruptedSession)

        // A dismissal for another session does nothing.
        third.dismissInterruption(session.id + 5).ok()
        assertEquals(notice, third.state.value.interruptedSession)
        third.dismissInterruption(session.id).ok()
        assertNull(third.state.value.interruptedSession)
        killProcess()

        val fourth = launchProcess()
        assertNull(fourth.state.value.interruptedSession)
        // A later reboot with no active session raises no new notice.
        killProcess()
        reboot(newBootId = 9L)
        assertNull(launchProcess().state.value.interruptedSession)
    }

    @Test
    fun startingANewSessionPutsAwayTheNotice() = runBlocking<Unit> {
        launchProcess().startSession(FocusPreset.MINUTES_25).ok()
        killProcess()
        reboot()
        val second = launchProcess()
        assertNotNull(second.state.value.interruptedSession)
        second.startSession(FocusPreset.MINUTES_25).ok()
        assertNull(second.state.value.interruptedSession)
        killProcess()
        assertNull(launchProcess().state.value.interruptedSession)
    }

    @Test
    fun aSessionStartedAfterARebootWorksNormally() = runBlocking<Unit> {
        launchProcess().startSession(FocusPreset.MINUTES_25).ok()
        killProcess()
        reboot()
        val second = launchProcess()
        val fresh = second.startSession(FocusPreset.MINUTES_1).ok()
        killProcess()
        advance(2)
        val third = launchProcess()
        assertEquals(fresh.id, third.completeIfExpired().ok()?.id)
    }

    // History

    @Test
    fun completedHistoryAndAcknowledgementSurviveReopening() = runBlocking<Unit> {
        val first = launchProcess()
        val a = first.startSession(FocusPreset.MINUTES_1).ok()
        advance(2)
        first.completeIfExpired().ok()
        first.acknowledgeCompletion(a.id).ok()
        val b = first.startSession(FocusPreset.MINUTES_1).ok()
        advance(2)
        first.completeIfExpired().ok()
        killProcess()

        val second = launchProcess()
        val state = second.state.value
        assertEquals(listOf(a.id, b.id), state.completedSessions.map { it.id })
        assertEquals(a.id, state.lastAcknowledgedCompletionId)
        assertEquals(b.id, state.unacknowledgedCompletion?.id)
        second.acknowledgeCompletion(b.id).ok()
        killProcess()

        val third = launchProcess()
        assertNull(third.state.value.unacknowledgedCompletion)
        assertEquals(2, third.state.value.completedSessions.size)
    }

    @Test
    fun sessionIdsAreNotReusedAfterCancelAndRestart() = runBlocking<Unit> {
        val first = launchProcess()
        val a = first.startSession(FocusPreset.MINUTES_25).ok()
        first.cancelActiveSession(a.id).ok()
        killProcess()
        val second = launchProcess()
        val b = second.startSession(FocusPreset.MINUTES_25).ok()
        assertEquals(a.id + 1, b.id)
        // An id request from before the restart cannot touch the new session.
        assertEquals(SessionMutationResult.STALE_SESSION, second.pauseSession(a.id).ok())
    }
}
