package org.synchz.focusgarden

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.feature.focus.FocusTestTags

/**
 * Launches the real application (real Hilt graph, Room repository) and walks the
 * Focus screen: idle, preset selected, session running, cancel confirmed, idle again.
 */
class LaunchSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun focusScreenStartsAndCancelsASession() {
        awaitStartEnabled()
        composeRule.onNodeWithTag(FocusTestTags.TITLE).assertIsDisplayed()
        composeRule.onNodeWithTag(FocusTestTags.START).assertIsDisplayed()

        composeRule.onNodeWithTag(FocusTestTags.preset(FocusPreset.MINUTES_15)).performScrollTo().performClick()
        composeRule.onNodeWithTag(FocusTestTags.preset(FocusPreset.MINUTES_15)).assertIsSelected()

        composeRule.onNodeWithTag(FocusTestTags.START).performScrollTo().performClick()
        composeRule.waitUntil(TIMEOUT_MILLIS) {
            tagIsPresent(FocusTestTags.SESSION_STATUS)
        }
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertIsDisplayed()
        composeRule.onNodeWithTag(FocusTestTags.CANCEL).assertIsDisplayed()

        composeRule.onNodeWithTag(FocusTestTags.CANCEL).performScrollTo().performClick()
        composeRule.waitUntil(TIMEOUT_MILLIS) {
            tagIsPresent(FocusTestTags.CONFIRM)
        }
        composeRule.onNodeWithTag(FocusTestTags.CONFIRM).performClick()
        composeRule.waitUntil(TIMEOUT_MILLIS) {
            tagIsPresent(FocusTestTags.START)
        }
        composeRule.onNodeWithTag(FocusTestTags.START).assertIsDisplayed()
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertDoesNotExist()
    }

    private fun tagIsPresent(tag: String): Boolean =
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    /** The screen shows Loading until the repository has read its data. Start is disabled until then. */
    private fun awaitStartEnabled() = composeRule.waitUntil(TIMEOUT_MILLIS) {
        composeRule.onAllNodes(hasTestTag(FocusTestTags.START) and isEnabled())
            .fetchSemanticsNodes().isNotEmpty()
    }

    private companion object {
        const val TIMEOUT_MILLIS = 5_000L
    }
}
