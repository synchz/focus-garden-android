package org.synchz.focusgarden.feature.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompletionFeedbackRulesTest {

    @Test
    fun turningOnFromApi33WithoutThePermissionAsksFirst() {
        listOf(33, 34, 36).forEach { sdk ->
            assertEquals(
                OptInAction.REQUEST_PERMISSION_THEN_SAVE,
                NotificationOptIn.actionFor(enable = true, sdkInt = sdk, permissionGranted = false),
            )
        }
    }

    @Test
    fun turningOnWithThePermissionAlreadyGrantedSaves() {
        assertEquals(OptInAction.SAVE, NotificationOptIn.actionFor(enable = true, sdkInt = 33, permissionGranted = true))
    }

    @Test
    fun turningOnBeforeApi33NeverAsks() {
        listOf(26, 30, 32).forEach { sdk ->
            assertEquals(OptInAction.SAVE, NotificationOptIn.actionFor(enable = true, sdkInt = sdk, permissionGranted = false))
        }
    }

    @Test
    fun turningOffNeverAsks() {
        assertEquals(OptInAction.SAVE, NotificationOptIn.actionFor(enable = false, sdkInt = 33, permissionGranted = false))
        assertEquals(OptInAction.SAVE, NotificationOptIn.actionFor(enable = false, sdkInt = 36, permissionGranted = true))
    }

    @Test
    fun theBlockedHintShowsOnlyWhenChosenButNotAllowed() {
        assertTrue(NotificationOptIn.showsBlockedHint(notificationEnabled = true, notificationsAllowed = false))
        assertFalse(NotificationOptIn.showsBlockedHint(notificationEnabled = true, notificationsAllowed = true))
        assertFalse(NotificationOptIn.showsBlockedHint(notificationEnabled = false, notificationsAllowed = false))
        assertFalse(NotificationOptIn.showsBlockedHint(notificationEnabled = false, notificationsAllowed = true))
    }

    @Test
    fun hapticPlaysForANewWatchedCompletionWhenEnabled() {
        assertTrue(CompletionHapticRules.shouldPerform(10L, null, watchedSessionRun = true, hapticsEnabled = true))
        assertTrue(CompletionHapticRules.shouldPerform(11L, 10L, watchedSessionRun = true, hapticsEnabled = true))
    }

    @Test
    fun hapticDoesNotRepeatForTheSameCompletion() {
        assertFalse(CompletionHapticRules.shouldPerform(10L, 10L, watchedSessionRun = true, hapticsEnabled = true))
    }

    @Test
    fun hapticDoesNotPlayForACompletionTheScreenDidNotWatch() {
        assertFalse(CompletionHapticRules.shouldPerform(10L, null, watchedSessionRun = false, hapticsEnabled = true))
    }

    @Test
    fun hapticDoesNotPlayWhenTurnedOff() {
        assertFalse(CompletionHapticRules.shouldPerform(10L, null, watchedSessionRun = true, hapticsEnabled = false))
    }

    @Test
    fun hapticDoesNotPlayWithoutACompletion() {
        assertFalse(CompletionHapticRules.shouldPerform(null, null, watchedSessionRun = true, hapticsEnabled = true))
    }
}
