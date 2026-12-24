package org.synchz.focusgarden

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.synchz.focusgarden.feature.focus.FocusPreferencesSheet
import org.synchz.focusgarden.feature.focus.FocusPreferencesUiState
import org.synchz.focusgarden.feature.focus.FocusScreen
import org.synchz.focusgarden.feature.focus.FocusStatus
import org.synchz.focusgarden.feature.focus.FocusTestTags
import org.synchz.focusgarden.feature.focus.FocusUiState
import org.synchz.focusgarden.ui.theme.FocusGardenTheme

/**
 * FG-11: the preferences sheet drawn from fake states (switch semantics, touch targets, the blocked
 * hint, the save error), the top bar button, and the completion haptic rule on
 * the real FocusScreen. The haptic itself is not observable here; the test counts calls.
 */
class FocusPreferencesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val loaded = FocusPreferencesUiState(loaded = true)

    private class Calls {
        val haptics = mutableListOf<Boolean>()
        val notifications = mutableListOf<Boolean>()
        var dismisses = 0
        var settingsOpened = 0
    }

    private fun showSheet(
        state: FocusPreferencesUiState,
        notificationsAllowed: Boolean = true,
        fontScale: Float = 1f,
        calls: Calls = Calls(),
    ): Calls {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                FocusGardenTheme {
                    FocusPreferencesSheet(
                        state = state,
                        notificationsAllowed = notificationsAllowed,
                        onHapticsChanged = { calls.haptics += it },
                        onCompletionNotificationChanged = { calls.notifications += it },
                        onDismiss = { calls.dismisses++ },
                        onOpenNotificationSettings = { calls.settingsOpened++ },
                    )
                }
            }
        }
        return calls
    }

    @Test
    fun eachRowIsOneSwitchWithItsStateAndAFullTouchTarget() {
        showSheet(loaded)
        listOf(FocusTestTags.PREFERENCES_HAPTICS, FocusTestTags.PREFERENCES_NOTIFICATION).forEach { tag ->
            composeRule.onNodeWithTag(tag)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
                .assertHeightIsAtLeast(48.dp)
                .assertIsEnabled()
        }
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_HAPTICS).assertIsOn()
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_NOTIFICATION).assertIsOff()
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_CLOSE)
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun tappingARowReportsTheOppositeValue() {
        val calls = showSheet(loaded)
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_HAPTICS).performClick()
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_NOTIFICATION).performClick()
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_CLOSE).performClick()
        assertEquals(listOf(false), calls.haptics)
        assertEquals(listOf(true), calls.notifications)
        assertEquals(1, calls.dismisses)
    }

    @Test
    fun rowsAreDisabledUntilThePreferencesAreRead() {
        val calls = showSheet(FocusPreferencesUiState(loaded = false))
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_HAPTICS).assertIsNotEnabled()
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_NOTIFICATION).assertIsNotEnabled().performClick()
        assertEquals(emptyList<Boolean>(), calls.notifications)
    }

    @Test
    fun theBlockedHintShowsWhenChosenButNotAllowedWithAWayToSettings() {
        val calls = showSheet(loaded.copy(completionNotificationEnabled = true), notificationsAllowed = false)
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_BLOCKED_HINT).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_OPEN_SETTINGS)
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, calls.settingsOpened)
    }

    @Test
    fun noBlockedHintWhenNotificationsAreAllowed() {
        showSheet(loaded.copy(completionNotificationEnabled = true), notificationsAllowed = true)
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_BLOCKED_HINT).assertDoesNotExist()
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_OPEN_SETTINGS).assertDoesNotExist()
    }

    @Test
    fun aFailedSaveIsShown() {
        showSheet(loaded.copy(saveFailed = true))
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_SAVE_ERROR).performScrollTo().assertIsDisplayed()
    }

    /**
     * Both notices, a tap and Close stay reachable with the font scale set to 2 around the sheet.
     * The dialog is its own window and may provide its own density, so this does not prove that
     * the sheet itself was drawn at 200%; that is a device check (see the FG-11 record).
     */
    @Test
    fun everythingStaysReachableWithBothNoticesShown() {
        val calls = showSheet(
            loaded.copy(completionNotificationEnabled = true, saveFailed = true),
            notificationsAllowed = false,
            fontScale = 2f,
        )
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_NOTIFICATION).performScrollTo().performClick()
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_SAVE_ERROR).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_CLOSE).assertIsDisplayed().performClick()
        assertEquals(listOf(false), calls.notifications)
        assertEquals(1, calls.dismisses)
    }

    @Test
    fun theTopBarButtonOpensThePreferences() {
        var opened = 0
        composeRule.setContent {
            FocusGardenTheme {
                FocusScreen(
                    state = FocusUiState(),
                    onPresetSelected = {}, onTagSelected = {}, onStartClicked = {}, onPauseClicked = {}, onResumeClicked = {},
                    onCancelClicked = {}, onCancelConfirmed = {}, onCancelDismissed = {}, onDoneClicked = {},
                    onRetryClicked = {}, onInterruptionDismissed = {}, reduceMotion = false,
                    onPreferencesClicked = { opened++ },
                )
            }
        }
        composeRule.onNodeWithTag(FocusTestTags.PREFERENCES_BUTTON)
            .assert(hasContentDescription("Completion preferences"))
            .assert(hasClickAction())
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, opened)
    }

    private fun hapticCountFor(hapticsEnabled: Boolean, reduceMotion: Boolean): Int {
        var performed = 0
        var state by mutableStateOf(TestStates.running(id = 7L))
        composeRule.setContent {
            FocusGardenTheme {
                FocusScreen(
                    state = state,
                    onPresetSelected = {}, onTagSelected = {}, onStartClicked = {}, onPauseClicked = {}, onResumeClicked = {},
                    onCancelClicked = {}, onCancelConfirmed = {}, onCancelDismissed = {}, onDoneClicked = {},
                    onRetryClicked = {}, onInterruptionDismissed = {}, reduceMotion = reduceMotion,
                    hapticsEnabled = hapticsEnabled,
                    onHapticPerformed = { performed++ },
                )
            }
        }
        composeRule.waitForIdle()
        state = FocusUiState(status = FocusStatus.COMPLETED, remainingMillis = 0L, completionId = 7L)
        composeRule.waitForIdle()
        // The same completion again (a new snapshot) does not repeat it.
        state = state.copy(totalMillis = state.totalMillis + 1)
        composeRule.waitForIdle()
        return performed
    }

    @Test
    fun aWatchedCompletionIsConfirmedWithOneHaptic() {
        assertEquals(1, hapticCountFor(hapticsEnabled = true, reduceMotion = false))
    }

    @Test
    fun reducedMotionDoesNotStopTheHaptic() {
        assertEquals(1, hapticCountFor(hapticsEnabled = true, reduceMotion = true))
    }

    @Test
    fun noHapticWhenTurnedOff() {
        assertEquals(0, hapticCountFor(hapticsEnabled = false, reduceMotion = false))
    }

    @Test
    fun noHapticForACompletionThatWasAlreadyOnScreen() {
        var performed = 0
        composeRule.setContent {
            FocusGardenTheme {
                FocusScreen(
                    state = FocusUiState(status = FocusStatus.COMPLETED, remainingMillis = 0L, completionId = 7L),
                    onPresetSelected = {}, onTagSelected = {}, onStartClicked = {}, onPauseClicked = {}, onResumeClicked = {},
                    onCancelClicked = {}, onCancelConfirmed = {}, onCancelDismissed = {}, onDoneClicked = {},
                    onRetryClicked = {}, onInterruptionDismissed = {}, reduceMotion = false,
                    hapticsEnabled = true,
                    onHapticPerformed = { performed++ },
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(0, performed)
    }
}
