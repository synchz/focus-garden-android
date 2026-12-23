package org.synchz.focusgarden.notification

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.synchz.focusgarden.core.domain.FocusPreferences
import org.synchz.focusgarden.core.domain.testing.FakeFocusPreferencesRepository

@OptIn(ExperimentalCoroutinesApi::class)
class CompletionNotifierTest {

    private val preferences = FakeFocusPreferencesRepository(FocusPreferences(completionNotificationEnabled = true))
    private val gate = FakeGate()
    private val poster = FakePoster()
    private val ledger = FakeLedger()
    private val log = RecordingLog()
    private val notifier = CompletionNotifier(preferences, gate, poster, ledger, log)

    @Test
    fun noCompletionTouchesNothing() = runTest {
        assertEquals(DispatchOutcome.NO_COMPLETION, notifier.dispatch(null, appVisible = false))
        assertTrue(poster.posted.isEmpty())
        assertTrue(ledger.marked.isEmpty())
    }

    @Test
    fun anAllowedCompletionIsPostedAndMarked() = runTest {
        val c = completion(4)
        assertEquals(DispatchOutcome.POSTED, notifier.dispatch(c, appVisible = false))
        assertEquals(listOf(c), poster.posted)
        assertEquals(4L, ledger.last)
    }

    @Test
    fun aSecondDispatchOfTheSameCompletionPostsNothing() = runTest {
        val c = completion(4)
        notifier.dispatch(c, appVisible = false)
        assertEquals(DispatchOutcome.ALREADY_HANDLED, notifier.dispatch(c, appVisible = false))
        assertEquals(1, poster.posted.size)
    }

    @Test
    fun aCompletionAtOrBelowTheLedgerIsAlreadyHandled() = runTest {
        ledger.last = 5
        assertEquals(DispatchOutcome.ALREADY_HANDLED, notifier.dispatch(completion(5), appVisible = false))
        assertEquals(DispatchOutcome.ALREADY_HANDLED, notifier.dispatch(completion(3), appVisible = false))
        assertTrue(poster.posted.isEmpty())
        assertTrue(ledger.marked.isEmpty())
    }

    @Test
    fun aLaterCompletionIsPostedAfterAnEarlierOne() = runTest {
        notifier.dispatch(completion(1), appVisible = false)
        assertEquals(DispatchOutcome.POSTED, notifier.dispatch(completion(2), appVisible = false))
        assertEquals(listOf(1L, 2L), poster.posted.map { it.id })
    }

    @Test
    fun aVisibleAppShowsTheCompletionOnScreenOnly() = runTest {
        assertEquals(DispatchOutcome.SHOWN_IN_APP, notifier.dispatch(completion(4), appVisible = true))
        assertTrue(poster.posted.isEmpty())
        assertEquals(listOf(4L), ledger.marked)
        // Leaving the app afterwards does not notify a completion the screen already showed.
        assertEquals(DispatchOutcome.ALREADY_HANDLED, notifier.dispatch(completion(4), appVisible = false))
    }

    @Test
    fun visibilityIsCheckedBeforeTheChoiceAndThePermission() = runTest {
        preferences.emit(FocusPreferences(completionNotificationEnabled = false))
        gate.allowed = false
        assertEquals(DispatchOutcome.SHOWN_IN_APP, notifier.dispatch(completion(4), appVisible = true))
        assertEquals(0, gate.queries)
    }

    @Test
    fun turnedOffMeansNoNotificationAndNoPermissionQuery() = runTest {
        preferences.emit(FocusPreferences(completionNotificationEnabled = false))
        gate.allowed = false
        assertEquals(DispatchOutcome.DISABLED, notifier.dispatch(completion(4), appVisible = false))
        assertTrue(poster.posted.isEmpty())
        assertEquals(0, gate.queries)
        assertEquals(listOf(4L), ledger.marked)
    }

    @Test
    fun aDeniedOrUngrantedPermissionFallsBackSilently() = runTest {
        gate.allowed = false
        assertEquals(DispatchOutcome.NOT_PERMITTED, notifier.dispatch(completion(4), appVisible = false))
        assertTrue(poster.posted.isEmpty())
        assertEquals(listOf(4L), ledger.marked)
    }

    @Test
    fun aGrantLaterDoesNotPostAnOldCompletion() = runTest {
        gate.allowed = false
        notifier.dispatch(completion(4), appVisible = false)
        gate.allowed = true
        assertEquals(DispatchOutcome.ALREADY_HANDLED, notifier.dispatch(completion(4), appVisible = false))
        assertTrue(poster.posted.isEmpty())
    }

    @Test
    fun aGateThatThrowsCountsAsNotPermitted() = runTest {
        gate.throwing = IllegalStateException("no service")
        assertEquals(DispatchOutcome.NOT_PERMITTED, notifier.dispatch(completion(4), appVisible = false))
    }

    @Test
    fun aSecurityExceptionWhenPostingIsAFailedOutcomeNotACrash() = runTest {
        poster.throwOnPost = SecurityException("permission revoked")
        assertEquals(DispatchOutcome.FAILED, notifier.dispatch(completion(4), appVisible = false))
        assertEquals(listOf(4L), ledger.marked)
        // Not retried: the completion is on screen when the user comes back.
        poster.throwOnPost = null
        assertEquals(DispatchOutcome.ALREADY_HANDLED, notifier.dispatch(completion(4), appVisible = false))
        assertTrue(poster.posted.isEmpty())
    }

    @Test
    fun dispatchWaitsForThePreferencesToBeRead() = runTest {
        val unread = FakeFocusPreferencesRepository(loaded = false)
        val notifier = CompletionNotifier(unread, gate, poster, ledger, log)
        val outcome = async { notifier.dispatch(completion(4), appVisible = false) }
        runCurrent()
        assertFalse(outcome.isCompleted)
        unread.emit(FocusPreferences(completionNotificationEnabled = true))
        advanceUntilIdle()
        assertEquals(DispatchOutcome.POSTED, outcome.await())
    }

    @Test
    fun preferencesThatAreNeverReadCountAsOff() = runTest {
        val unread = FakeFocusPreferencesRepository(loaded = false)
        val notifier = CompletionNotifier(unread, gate, poster, ledger, log)
        val outcome = async { notifier.dispatch(completion(4), appVisible = false) }
        advanceTimeBy(CompletionNotifier.PREFERENCES_TIMEOUT_MILLIS + 1)
        assertEquals(DispatchOutcome.DISABLED, outcome.await())
        assertTrue(poster.posted.isEmpty())
    }

    @Test
    fun twoDispatchesAtOnceForTheSameCompletionPostOnce() = runTest {
        val unread = FakeFocusPreferencesRepository(loaded = false)
        val notifier = CompletionNotifier(unread, gate, poster, ledger, log)
        val first = async { notifier.dispatch(completion(4), appVisible = false) }
        val second = async { notifier.dispatch(completion(4), appVisible = false) }
        runCurrent()
        unread.emit(FocusPreferences(completionNotificationEnabled = true))
        advanceUntilIdle()
        assertEquals(
            setOf(DispatchOutcome.POSTED, DispatchOutcome.ALREADY_HANDLED),
            setOf(first.await(), second.await()),
        )
        assertEquals(1, poster.posted.size)
    }

    @Test
    fun everyOutcomeIsLoggedWithoutTheSessionId() = runTest {
        notifier.dispatch(completion(424242), appVisible = false)
        notifier.dispatch(null, appVisible = false)
        assertEquals(
            listOf(
                "event=completion_notification outcome=posted",
                "event=completion_notification outcome=no_completion",
            ),
            log.events,
        )
        assertFalse(log.events.any { it.contains("424242") })
    }
}
