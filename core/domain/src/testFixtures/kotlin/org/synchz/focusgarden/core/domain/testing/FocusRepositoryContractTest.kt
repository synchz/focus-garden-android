package org.synchz.focusgarden.core.domain.testing

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusRules
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.RepositoryStatus
import org.synchz.focusgarden.core.domain.SessionMutationResult
import org.synchz.focusgarden.core.domain.SessionStatus

/**
 * What a repository implementation hands to [FocusRepositoryContractTest].
 *
 * @property restartSameBoot Stands for the process dying and starting again in the same boot: it
 * returns a new repository on the same storage. An implementation without storage returns the same
 * repository, so the checks that use it still hold.
 */
class RepositoryHarness(
    val repository: FocusSessionRepository,
    val clock: FakeClock,
    val wallClock: FakeWallClock,
    val bootIdentity: FakeBootIdentity,
    val zoneProvider: FakeZoneProvider,
    val restartSameBoot: suspend () -> FocusSessionRepository,
    val close: () -> Unit,
)

/**
 * The behavior every [FocusSessionRepository] must have: transitions, expected session ids,
 * completion once, cancellation, acknowledgement, history fields and same-boot restarts. The
 * in-memory repository runs it as a JVM test and the Room repository as an instrumented test.
 * Checks that are specific to one implementation (database rollback, schema, migration, reboot
 * handling) live in that implementation's own tests.
 */
abstract class FocusRepositoryContractTest {

    abstract fun createHarness(): RepositoryHarness

    private lateinit var harness: RepositoryHarness
    protected val clock get() = harness.clock
    protected val wall get() = harness.wallClock
    protected val zone get() = harness.zoneProvider
    protected lateinit var repository: FocusSessionRepository

    @Before
    fun openHarness() {
        harness = createHarness()
        repository = harness.repository
    }

    @After
    fun closeHarness() = harness.close()

    private fun active() = repository.state.value.activeSession
    private fun completed() = repository.state.value.completedSessions

    private fun <T> RepositoryResult<T>.ok(): T = when (this) {
        is RepositoryResult.Success -> value
        is RepositoryResult.Failed -> throw AssertionError("Expected success but got $error")
    }

    private suspend fun restart() {
        repository = harness.restartSameBoot()
    }

    private fun advance(minutes: Long) {
        clock.now += minutes * MINUTE
        wall.now += minutes * MINUTE
    }

    // Transitions and expected ids

    @Test
    fun startsReadyWithNothingStored() = runBlocking<Unit> {
        val state = repository.state.value
        assertEquals(RepositoryStatus.Ready, state.status)
        assertNull(state.activeSession)
        assertTrue(state.completedSessions.isEmpty())
        assertNull(state.interruptedSession)
        assertEquals(0, state.unreadableCompletedCount)
    }

    @Test
    fun startCreatesARunningSessionStampedWithTheWallClock() = runBlocking<Unit> {
        val session = repository.startSession(FocusPreset.MINUTES_25).ok()
        assertEquals(SessionStatus.RUNNING, session.status)
        assertEquals(FocusPreset.MINUTES_25, session.preset)
        assertEquals(wall.now, session.startedAtEpochMillis)
        assertEquals(session, active())
    }

    @Test
    fun startWhileActiveReturnsTheExistingSession() = runBlocking<Unit> {
        val first = repository.startSession(FocusPreset.MINUTES_25).ok()
        val second = repository.startSession(FocusPreset.MINUTES_50).ok()
        assertEquals(first, second)
        repository.pauseSession(first.id).ok()
        assertEquals(first.id, repository.startSession(FocusPreset.MINUTES_15).ok().id)
    }

    @Test
    fun pauseAndResumeFollowTheStateMachine() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_25).ok()
        assertEquals(SessionMutationResult.REJECTED, repository.resumeSession(s.id).ok())
        advance(5)
        assertEquals(SessionMutationResult.APPLIED, repository.pauseSession(s.id).ok())
        assertEquals(SessionStatus.PAUSED, active()?.status)
        assertEquals(SessionMutationResult.REJECTED, repository.pauseSession(s.id).ok())
        advance(60)
        assertEquals(SessionMutationResult.APPLIED, repository.resumeSession(s.id).ok())
        advance(2)
        assertEquals(18 * MINUTE, FocusRules.remainingMillis(active()!!, clock.now))
    }

    @Test
    fun pauseAfterTheDeadlineCompletesInstead() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_1).ok()
        advance(2)
        assertEquals(SessionMutationResult.COMPLETED, repository.pauseSession(s.id).ok())
        assertEquals(listOf(s.id), completed().map { it.id })
        assertNull(active())
    }

    @Test
    fun staleIdsChangeNothingForEveryMutation() = runBlocking<Unit> {
        assertEquals(SessionMutationResult.STALE_SESSION, repository.pauseSession(1).ok())
        assertEquals(SessionMutationResult.STALE_SESSION, repository.cancelActiveSession(1).ok())
        val s = repository.startSession(FocusPreset.MINUTES_25).ok()
        val stale = s.id + 100
        assertEquals(SessionMutationResult.STALE_SESSION, repository.pauseSession(stale).ok())
        assertEquals(SessionMutationResult.STALE_SESSION, repository.resumeSession(stale).ok())
        assertEquals(SessionMutationResult.STALE_SESSION, repository.cancelActiveSession(stale).ok())
        assertEquals(s, active())
    }

    @Test
    fun anIdFromAnEarlierSessionCannotChangeALaterOne() = runBlocking<Unit> {
        val first = repository.startSession(FocusPreset.MINUTES_25).ok()
        repository.cancelActiveSession(first.id).ok()
        val second = repository.startSession(FocusPreset.MINUTES_25).ok()
        assertNotEquals(first.id, second.id)
        assertEquals(SessionMutationResult.STALE_SESSION, repository.pauseSession(first.id).ok())
        assertEquals(SessionStatus.RUNNING, active()?.status)
    }

    @Test
    fun idsAreNotReusedAfterCancelOrRestart() = runBlocking<Unit> {
        val a = repository.startSession(FocusPreset.MINUTES_25).ok()
        repository.cancelActiveSession(a.id).ok()
        restart()
        val b = repository.startSession(FocusPreset.MINUTES_25).ok()
        assertEquals(a.id + 1, b.id)
    }

    // Completion once

    @Test
    fun completionIsRecordedOnceForRepeatedCalls() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_1).ok()
        assertNull(repository.completeIfExpired().ok())
        advance(2)
        assertEquals(s.id, repository.completeIfExpired().ok()?.id)
        repeat(5) { assertNull(repository.completeIfExpired().ok()) }
        assertEquals(1, completed().size)
        assertNull(active())
    }

    @Test
    fun startAfterTheDeadlineRecordsTheOldSessionAndStartsANewOne() = runBlocking<Unit> {
        val old = repository.startSession(FocusPreset.MINUTES_1).ok()
        advance(5)
        val new = repository.startSession(FocusPreset.MINUTES_15).ok()
        assertNotEquals(old.id, new.id)
        assertEquals(listOf(old.id), completed().map { it.id })
        assertNull(repository.state.value.unacknowledgedCompletion)
    }

    // Cancellation

    @Test
    fun cancelBeforeTheDeadlineLeavesNoRecord() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_25).ok()
        advance(1)
        assertEquals(SessionMutationResult.APPLIED, repository.cancelActiveSession(s.id).ok())
        assertNull(active())
        assertTrue(completed().isEmpty())
        assertNull(repository.completeIfExpired().ok())
    }

    @Test
    fun cancelAfterTheDeadlineCompletesInstead() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_1).ok()
        advance(2)
        assertEquals(SessionMutationResult.COMPLETED, repository.cancelActiveSession(s.id).ok())
        assertEquals(listOf(s.id), completed().map { it.id })
    }

    // Acknowledgement

    @Test
    fun acknowledgementIsStoredAndIgnoredForUnknownIds() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_1).ok()
        advance(2)
        repository.completeIfExpired().ok()
        assertEquals(s.id, repository.state.value.unacknowledgedCompletion?.id)
        repository.acknowledgeCompletion(s.id + 50).ok()
        assertNotNull(repository.state.value.unacknowledgedCompletion)
        repository.acknowledgeCompletion(s.id).ok()
        repository.acknowledgeCompletion(s.id).ok()
        assertNull(repository.state.value.unacknowledgedCompletion)
        restart()
        assertNull(repository.state.value.unacknowledgedCompletion)
        assertEquals(1, completed().size)
    }

    @Test
    fun startingAcknowledgesTheEarlierCompletion() = runBlocking<Unit> {
        repository.startSession(FocusPreset.MINUTES_1).ok()
        advance(2)
        repository.completeIfExpired().ok()
        repository.startSession(FocusPreset.MINUTES_1).ok()
        assertNull(repository.state.value.unacknowledgedCompletion)
    }

    @Test
    fun dismissingAnInterruptionWhenThereIsNoneChangesNothing() = runBlocking<Unit> {
        val before = repository.state.value
        repository.dismissInterruption(1).ok()
        assertEquals(before, repository.state.value)
    }

    // Same boot restarts

    @Test
    fun aSameBootRestartContinuesTheSessionWithoutInterruption() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_25).ok()
        advance(5)
        restart()
        advance(10)
        restart()
        val restored = active()!!
        assertEquals(s.id, restored.id)
        assertEquals(SessionStatus.RUNNING, restored.status)
        assertEquals(10 * MINUTE, FocusRules.remainingMillis(restored, clock.now))
        assertNull(repository.state.value.interruptedSession)
    }

    @Test
    fun aPausedSessionGainsNothingAcrossASameBootRestart() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_25).ok()
        advance(5)
        repository.pauseSession(s.id).ok()
        advance(120)
        restart()
        val restored = active()!!
        assertEquals(SessionStatus.PAUSED, restored.status)
        assertEquals(20 * MINUTE, FocusRules.remainingMillis(restored, clock.now))
        assertNull(repository.completeIfExpired().ok())
        assertNull(repository.state.value.interruptedSession)
    }

    @Test
    fun wallClockJumpsInTheSameBootDoNotChangeEarnedTime() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_25).ok()
        clock.now += 5 * MINUTE
        wall.now += 10 * 24 * 60 * MINUTE // forwards by ten days
        assertEquals(20 * MINUTE, FocusRules.remainingMillis(active()!!, clock.now))
        assertNull(repository.completeIfExpired().ok())
        clock.now += 5 * MINUTE
        wall.now -= 30 * 24 * 60 * MINUTE // backwards by a month
        restart()
        assertEquals(15 * MINUTE, FocusRules.remainingMillis(active()!!, clock.now))
        assertEquals(s.startedAtEpochMillis, active()?.startedAtEpochMillis)
        assertNull(repository.completeIfExpired().ok())
        assertNull(repository.state.value.interruptedSession)
    }

    // Tags

    @Test
    fun aSessionStartedWithoutATagIsGeneral() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_1).ok()
        assertEquals(FocusTag.GENERAL, s.tag)
        advance(1)
        assertEquals(FocusTag.GENERAL, repository.completeIfExpired().ok()?.tag)
    }

    @Test
    fun theTagIsKeptThroughPauseResumeRestartAndCompletion() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_25, FocusTag.READING).ok()
        assertEquals(FocusTag.READING, s.tag)
        advance(3)
        repository.pauseSession(s.id).ok()
        restart()
        assertEquals(FocusTag.READING, active()?.tag)
        repository.resumeSession(s.id).ok()
        advance(30)
        val record = repository.completeIfExpired().ok()!!
        assertEquals(FocusTag.READING, record.tag)
        restart()
        assertEquals(FocusTag.READING, completed().single().tag)
    }

    @Test
    fun startWhileActiveKeepsTheOriginalTag() = runBlocking<Unit> {
        val first = repository.startSession(FocusPreset.MINUTES_25, FocusTag.STUDY).ok()
        val second = repository.startSession(FocusPreset.MINUTES_25, FocusTag.CREATIVE).ok()
        assertEquals(first, second)
        assertEquals(FocusTag.STUDY, active()?.tag)
    }

    @Test
    fun everyTagIsStoredAndReadBack() = runBlocking<Unit> {
        for (tag in FocusTag.entries) {
            repository.startSession(FocusPreset.MINUTES_1, tag).ok()
            advance(1)
            repository.completeIfExpired().ok()
        }
        restart()
        assertEquals(FocusTag.entries, completed().map { it.tag })
    }

    // History fields

    @Test
    fun aCompletionStoresAllHistoryFields() = runBlocking<Unit> {
        zone.zone = ZoneId.of("UTC")
        wall.now = Instant.parse("2026-03-10T10:00:00Z").toEpochMilli()
        val s = repository.startSession(FocusPreset.MINUTES_25).ok()
        advance(25)
        val record = repository.completeIfExpired().ok()!!
        assertEquals(s.id, record.id)
        assertEquals(FocusPreset.MINUTES_25, record.preset)
        assertEquals(25 * MINUTE, record.plannedMillis)
        assertEquals(25 * MINUTE, record.focusedMillis)
        assertEquals(Instant.parse("2026-03-10T10:00:00Z").toEpochMilli(), record.startedAtEpochMillis)
        assertEquals(Instant.parse("2026-03-10T10:25:00Z").toEpochMilli(), record.recordedAtEpochMillis)
        assertEquals(LocalDate.of(2026, 3, 10), record.recordedLocalDate)
        assertEquals("UTC", record.recordedZoneId)
        assertEquals(record, completed().single())
    }

    @Test
    fun theStartTimestampSurvivesPauseResumeAndRestart() = runBlocking<Unit> {
        val s = repository.startSession(FocusPreset.MINUTES_25).ok()
        val startedAt = s.startedAtEpochMillis
        advance(3)
        repository.pauseSession(s.id).ok()
        assertEquals(startedAt, active()?.startedAtEpochMillis)
        advance(30)
        restart()
        assertEquals(startedAt, active()?.startedAtEpochMillis)
        repository.resumeSession(s.id).ok()
        assertEquals(startedAt, active()?.startedAtEpochMillis)
        restart()
        assertEquals(startedAt, active()?.startedAtEpochMillis)
        advance(30)
        assertEquals(startedAt, repository.completeIfExpired().ok()?.startedAtEpochMillis)
    }

    @Test
    fun aCompletionAcrossMidnightIsRecordedOnTheLaterDate() = runBlocking<Unit> {
        zone.zone = ZoneId.of("UTC")
        val beforeMidnight = Instant.parse("2026-03-10T23:50:00Z").toEpochMilli()
        wall.now = beforeMidnight
        repository.startSession(FocusPreset.MINUTES_25).ok()
        advance(25)
        val record = repository.completeIfExpired().ok()!!
        assertEquals(LocalDate.of(2026, 3, 11), record.recordedLocalDate)
        assertEquals(beforeMidnight, record.startedAtEpochMillis)
        assertTrue(record.startedAtEpochMillis!! < Instant.parse("2026-03-11T00:00:00Z").toEpochMilli())
        assertEquals(Instant.parse("2026-03-11T00:15:00Z").toEpochMilli(), record.recordedAtEpochMillis)
    }

    @Test
    fun aSessionReconciledOnALaterDayIsRecordedAtTheReconciliationTime() = runBlocking<Unit> {
        zone.zone = ZoneId.of("UTC")
        wall.now = Instant.parse("2026-03-10T23:50:00Z").toEpochMilli()
        repository.startSession(FocusPreset.MINUTES_25).ok()
        // The process is dead for two days, in the same boot. The session ran out long ago.
        advance(2 * 24 * 60)
        restart()
        val record = repository.completeIfExpired().ok()!!
        assertEquals(wall.now, record.recordedAtEpochMillis)
        assertEquals(LocalDate.of(2026, 3, 12), record.recordedLocalDate)
        assertEquals(Instant.parse("2026-03-10T23:50:00Z").toEpochMilli(), record.startedAtEpochMillis)
    }

    @Test
    fun aZoneChangeAfterCompletionDoesNotMoveTheRecord() = runBlocking<Unit> {
        zone.zone = ZoneId.of("UTC")
        wall.now = Instant.parse("2026-03-10T23:50:00Z").toEpochMilli()
        repository.startSession(FocusPreset.MINUTES_1).ok()
        advance(2)
        val record = repository.completeIfExpired().ok()!!
        assertEquals(LocalDate.of(2026, 3, 10), record.recordedLocalDate)

        zone.zone = ZoneId.of("Pacific/Auckland") // already the next day there
        assertEquals(LocalDate.of(2026, 3, 10), completed().single().recordedLocalDate)
        restart()
        val stored = completed().single()
        assertEquals(LocalDate.of(2026, 3, 10), stored.recordedLocalDate)
        assertEquals("UTC", stored.recordedZoneId)
        assertEquals(record, stored)
    }
}
