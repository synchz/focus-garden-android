package org.synchz.focusgarden

import android.content.pm.ActivityInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.synchz.focusgarden.feature.focus.FocusTestTags

/**
 * A running session survives rotation and activity recreation, and its controls stay reachable
 * in both orientations. Every test ends in Idle.
 */
class RotationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @After
    fun restoreOrientation() {
        // Leave the device free to rotate for whatever test runs next.
        requestOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
    }

    @Test
    fun sessionAndControlsSurviveRotationAndRecreation() {
        awaitStartEnabled()
        composeRule.onNodeWithTag(FocusTestTags.START).performScrollTo().performClick()
        awaitTag(FocusTestTags.SESSION_STATUS)

        requestOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
        awaitTag(FocusTestTags.CANCEL)
        assertRunning()
        assertReachable(FocusTestTags.PAUSE)
        assertReachable(FocusTestTags.CANCEL)

        composeRule.onNodeWithTag(FocusTestTags.PAUSE).performScrollTo().performClick()
        awaitTag(FocusTestTags.RESUME)
        assertPaused()
        assertReachable(FocusTestTags.RESUME)

        requestOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        awaitTag(FocusTestTags.RESUME)
        assertPaused()
        assertReachable(FocusTestTags.RESUME)
        assertReachable(FocusTestTags.CANCEL)

        composeRule.onNodeWithTag(FocusTestTags.RESUME).performScrollTo().performClick()
        awaitTag(FocusTestTags.PAUSE)
        assertRunning()

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()
        awaitTag(FocusTestTags.SESSION_STATUS)
        awaitTag(FocusTestTags.CANCEL)
        assertRunning()
        assertReachable(FocusTestTags.PAUSE)

        // Clean up: end the session so the next test starts in Idle.
        composeRule.onNodeWithTag(FocusTestTags.CANCEL).performScrollTo().performClick()
        awaitTag(FocusTestTags.CONFIRM)
        composeRule.onNodeWithTag(FocusTestTags.CONFIRM).performClick()
        awaitTag(FocusTestTags.START)
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertDoesNotExist()
    }

    private fun requestOrientation(orientation: Int) {
        composeRule.activityRule.scenario.onActivity { it.requestedOrientation = orientation }
        composeRule.waitForIdle()
    }

    private fun assertRunning() =
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertTextEquals("Session running")

    private fun assertPaused() =
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertTextEquals("Paused")

    private fun assertReachable(tag: String) {
        composeRule.onNodeWithTag(tag).performScrollTo()
        composeRule.onNodeWithTag(tag).assertIsDisplayed()
    }

    private fun awaitTag(tag: String) =
        composeRule.waitUntil(TIMEOUT_MILLIS) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }

    /** The screen shows Loading until the repository has read its data. Start is disabled until then. */
    private fun awaitStartEnabled() = composeRule.waitUntil(TIMEOUT_MILLIS) {
        composeRule.onAllNodes(hasTestTag(FocusTestTags.START) and isEnabled())
            .fetchSemanticsNodes().isNotEmpty()
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
    }
}
