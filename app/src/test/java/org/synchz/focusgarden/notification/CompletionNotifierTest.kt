package org.synchz.focusgarden.notification

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
    private val visibility = FakeVisibility(visible = false)
    private val notifier = CompletionNotifier(preferences, gate, poster, ledger, visibility, log)

    @Test
    fun noCompletionTouchesNothing() = runTest {
        assertEquals(DispatchOutcome.NO_COMPLETION, notifier.dispatch(null))
        assertTrue(poster.posted.isEmpty())
        assertTrue(ledger.marked.isEmpty())
    }

    @Test
    fun anAllowedCompletionIsPostedAndMarked() = runTest {
        val c = completion(4)
        assertEquals(DispatchOutcome.POSTED, notifier.dispatch(c))
        assertEquals(listOf(c), poster.posted)
        assertEquals(4L, ledger.last)
    }

    @Test
    fun aSecondDispatchOfTheSameCompletionPostsNothing() = runTest {
        val c = completion(4)
        notifier.dispatch(c)
        assertEquals(DispatchOutcome.ALREADY_HANDLED, notifier.dispatch(c))
        assertEquals(1, poster.posted.size)
    }

    @Test
    fun aCompletionAtOrBelowTheLedgerIsAlreadyHandled() = runTest {
        ledger.last = 5
        assertEquals(DispatchOutcome.ALREADY_HANDLED, notifier.dispatch(completion(5)))
        assertEquals(DispatchOutcome.ALREADY_HANDLED, notifier.dispatch(completion(3)))
        assertTrue(poster.posted.isEmpty())
        assertTrue(ledger.marked.isEmpty())
    }

    @Test
    fun aLaterCompletionIsPostedAfterAnEarlierOne() = runTest {
        notifier.dispatch(completion(1))
        assertEquals(DispatchOutcome.POSTED, notifier.dispatch(completion(2)))
        assertEquals(listOf(1L, 2L), poster.posted.map { it.id })
    }

    @Test
    fun aVisibleAppShowsTheCompletionOnScreenOnly() = runTest {
        visibility.visible.value = true
        assertEquals(DispatchOutcome.SHOWN_IN_APP, notifier.dispatch(completion(4)))
        assertTrue(poster.posted.isEmpty())
        assertEquals(listOf(4L), ledger.marked)
        // Leaving the app afterwards does not notify a completion the screen already showed.
        visibility.visible.value = false
        assertEquals(DispatchOutcome.ALREADY_HANDLED, notifier.dispatch(completion(4)))
    }

    @Test
    fun visibilityIsCheckedBeforeTheChoiceAndThePermission() = runTest {
        preferences.emit(FocusPreferences(completionNotificationEnabled = false))
        gate.allowed = false
        visibility.visible.value = true
        assertEquals(DispatchOutcome.SHOWN_IN_APP, notifier.dispatch(completion(4)))
        assertEquals(0, gate.queries)
    }

    @Test
    fun turnedOffMeansNoNotificationAndNoPermissionQuery() = runTest {
        preferences.emit(FocusPreferences(completionNotificationEnabled = false))
        gate.allowed = false
        assertEquals(DispatchOutcome.DISABLED, notifier.dispatch(completion(4)))
        assertTrue(poster.posted.isEmpty())
        assertEquals(0, gate.queries)
        assertEquals(listOf(4L), ledger.marked)
    }

    @Test
    fun aDeniedOrUngrantedPermissionFallsBackSilently() = runTest {
        gate.allowed = false
        assertEquals(DispatchOutcome.NOT_PERMITTED, notifier.dispatch(completion(4)))
        assertTrue(poster.posted.isEmpty())
        assertEquals(listOf(4L), ledger.marked)
    }

    @Test
    fun aGrantLaterDoesNotPostAnOldCompletion() = runTest {
        gate.allowed = false
        notifier.dispatch(completion(4))
        gate.allowed = true
        assertEquals(DispatchOutcome.ALREADY_HANDLED, notifier.dispatch(completion(4)))
        assertTrue(poster.posted.isEmpty())
    }

    @Test
    fun aGateThatThrowsCountsAsNotPermitted() = runTest {
        gate.throwing = IllegalStateException("no service")
        assertEquals(DispatchOutcome.NOT_PERMITTED, notifier.dispatch(completion(4)))
    }

    @Test
    fun aSecurityExceptionWhenPostingIsAFailedOutcomeNotACrash() = runTest {
        poster.throwOnPost = SecurityException("permission revoked")
        assertEquals(DispatchOutcome.FAILED, notifier.dispatch(completion(4)))
        assertEquals(listOf(4L), ledger.marked)
        // Not retried: the completion is on screen when the user comes back.
        poster.throwOnPost = null
        assertEquals(DispatchOutcome.ALREADY_HANDLED, notifier.dispatch(completion(4)))
        assertTrue(poster.posted.isEmpty())
    }

    @Test
    fun dispatchWaitsForThePreferencesToBeRead() = runTest {
        val unread = FakeFocusPreferencesRepository(loaded = false)
        val notifier = CompletionNotifier(unread, gate, poster, ledger, visibility, log)
        val outcome = async { notifier.dispatch(completion(4)) }
        runCurrent()
        assertFalse(outcome.isCompleted)
        unread.emit(FocusPreferences(completionNotificationEnabled = true))
        advanceUntilIdle()
        assertEquals(DispatchOutcome.POSTED, outcome.await())
    }

    @Test
    fun preferencesThatAreNeverReadCountAsOff() = runTest {
        val unread = FakeFocusPreferencesRepository(loaded = false)
        val notifier = CompletionNotifier(unread, gate, poster, ledger, visibility, log)
        val outcome = async { notifier.dispatch(completion(4)) }
        advanceTimeBy(CompletionNotifier.PREFERENCES_TIMEOUT_MILLIS + 1)
        assertEquals(DispatchOutcome.DISABLED, outcome.await())
        assertTrue(poster.posted.isEmpty())
    }

    @Test
    fun twoDispatchesAtOnceForTheSameCompletionPostOnce() = runTest {
        val unread = FakeFocusPreferencesRepository(loaded = false)
        val notifier = CompletionNotifier(unread, gate, poster, ledger, visibility, log)
        val first = async { notifier.dispatch(completion(4)) }
        val second = async { notifier.dispatch(completion(4)) }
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
        notifier.dispatch(completion(424242))
        notifier.dispatch(null)
        assertEquals(
            listOf(
                "event=completion_notification outcome=posted",
                "event=completion_notification outcome=no_completion",
            ),
            log.events,
        )
        assertFalse(log.events.any { it.contains("424242") })
    }

    // B01: the app comes to the front while a dispatch is in progress.

    @Test
    fun aCancelThatArrivesWhileThePostWaitsLeavesNoNotificationOverAVisibleApp() = runTest {
        val unread = FakeFocusPreferencesRepository(loaded = false)
        val notifier = CompletionNotifier(unread, gate, poster, ledger, visibility, log)
        // Hidden when the dispatch starts; it then waits for the preferences under the lock.
        val outcome = async { notifier.dispatch(completion(4)) }
        runCurrent()
        // The app comes to the front and asks for the notification to be removed.
        visibility.visible.value = true
        val cancel = launch { notifier.cancelShown() }
        runCurrent()
        assertFalse("the cancel must wait for the dispatch in progress", cancel.isCompleted)
        unread.emit(FocusPreferences(completionNotificationEnabled = true))
        advanceUntilIdle()
        assertEquals(DispatchOutcome.SHOWN_IN_APP, outcome.await())
        assertTrue(cancel.isCompleted)
        assertTrue(poster.posted.isEmpty())
        assertFalse(poster.showing)
        assertEquals(listOf(4L), ledger.marked)
    }

    @Test
    fun visibilityIsCheckedAgainAfterThePermissionCheck() = runTest {
        gate.onQuery = { visibility.visible.value = true }
        assertEquals(DispatchOutcome.SHOWN_IN_APP, notifier.dispatch(completion(4)))
        assertTrue(poster.posted.isEmpty())
        assertEquals(listOf(4L), ledger.marked)
    }

    @Test
    fun anAppThatBecomesVisibleDuringThePostHasTheNotificationRemoved() = runTest {
        poster.onPost = { visibility.visible.value = true }
        assertEquals(DispatchOutcome.POSTED, notifier.dispatch(completion(4)))
        assertEquals(1, poster.posted.size)
        assertFalse(poster.showing)
    }

    // B03: the mark is stored before the post, and no mark means no post.

    @Test
    fun theMarkIsStoredBeforeThePost() = runTest {
        var markSeenByPost = -1L
        poster.onPost = { markSeenByPost = ledger.last }
        assertEquals(DispatchOutcome.POSTED, notifier.dispatch(completion(4)))
        assertEquals(4L, markSeenByPost)
    }

    @Test
    fun aRestartAfterTheMarkWasStoredDoesNotPostAgain() = runTest {
        // The process dies while posting, after the mark was stored.
        poster.throwOnPost = ProcessDeath()
        try {
            notifier.dispatch(completion(4))
            fail("the process death was swallowed")
        } catch (e: ProcessDeath) {
            // expected
        }
        assertEquals(4L, ledger.last)
        // The next process: a new notifier and poster on the same stored ledger.
        val nextPoster = FakePoster()
        val next = CompletionNotifier(preferences, gate, nextPoster, ledger, FakeVisibility(), log)
        assertEquals(DispatchOutcome.ALREADY_HANDLED, next.dispatch(completion(4)))
        assertTrue(nextPoster.posted.isEmpty())
    }

    @Test
    fun aMarkThatIsNotStoredPostsNothing() = runTest {
        ledger.failMarks = true
        assertEquals(DispatchOutcome.NOT_RECORDED, notifier.dispatch(completion(4)))
        assertTrue(poster.posted.isEmpty())
        assertFalse(poster.showing)
        assertTrue(log.events.contains("event=completion_notification outcome=not_recorded"))
    }

    @Test
    fun aMarkThatThrowsPostsNothing() = runTest {
        ledger.throwOnMark = IllegalStateException("disk")
        assertEquals(DispatchOutcome.NOT_RECORDED, notifier.dispatch(completion(4)))
        assertTrue(poster.posted.isEmpty())
    }

    @Test
    fun aMarkThatIsNotStoredDoesNotChangeANonPostingOutcome() = runTest {
        ledger.failMarks = true
        gate.allowed = false
        assertEquals(DispatchOutcome.NOT_PERMITTED, notifier.dispatch(completion(4)))
        assertTrue(poster.posted.isEmpty())
    }

    /** Stands for the process being killed: not an exception the notifier may catch. */
    private class ProcessDeath : Error("process killed")
}
