package org.synchz.focusgarden

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.synchz.focusgarden.feature.focus.FocusTestTags

/**
 * Cancelling asks first: keeping the session leaves it running, confirming ends it.
 * The test ends by discarding the session, so it finishes in Idle.
 */
class CancelConfirmationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun dismissingKeepsTheSessionAndConfirmingEndsIt() {
        awaitStartEnabled()
        composeRule.onNodeWithTag(FocusTestTags.START).performScrollTo().performClick()
        awaitTag(FocusTestTags.CANCEL)

        composeRule.onNodeWithTag(FocusTestTags.CANCEL).performScrollTo().performClick()
        awaitTag(FocusTestTags.DISMISS)
        composeRule.onNodeWithTag(FocusTestTags.DISMISS).performClick()
        awaitTagGone(FocusTestTags.DISMISS)
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertIsDisplayed()
        composeRule.onNodeWithTag(FocusTestTags.CANCEL).assertIsDisplayed()
        composeRule.onNodeWithTag(FocusTestTags.START).assertDoesNotExist()

        composeRule.onNodeWithTag(FocusTestTags.CANCEL).performScrollTo().performClick()
        awaitTag(FocusTestTags.CONFIRM)
        composeRule.onNodeWithTag(FocusTestTags.CONFIRM).performClick()
        awaitTag(FocusTestTags.START)
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertDoesNotExist()
        composeRule.onNodeWithTag(FocusTestTags.CONFIRM).assertDoesNotExist()
    }

    private fun awaitTag(tag: String) =
        composeRule.waitUntil(TIMEOUT_MILLIS) { tagCount(tag) > 0 }

    private fun awaitTagGone(tag: String) =
        composeRule.waitUntil(TIMEOUT_MILLIS) { tagCount(tag) == 0 }

    private fun tagCount(tag: String): Int =
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    /** The screen shows Loading until the repository has read its data. Start is disabled until then. */
    private fun awaitStartEnabled() = composeRule.waitUntil(TIMEOUT_MILLIS) {
        composeRule.onAllNodes(hasTestTag(FocusTestTags.START) and isEnabled())
            .fetchSemanticsNodes().isNotEmpty()
    }

    private companion object {
        const val TIMEOUT_MILLIS = 5_000L
    }
}
