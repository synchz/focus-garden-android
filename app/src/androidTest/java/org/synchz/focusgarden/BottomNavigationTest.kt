package org.synchz.focusgarden

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.Timeout
import org.synchz.focusgarden.feature.focus.FocusTestTags
import org.synchz.focusgarden.feature.focus.FocusViewModel
import org.synchz.focusgarden.feature.garden.GardenTestTags
import org.synchz.focusgarden.feature.history.HistoryTestTags
import org.synchz.focusgarden.ui.navigation.AppTestTags

/**
 * The real app (real Hilt graph, Room repository) behind the three tab navigation bar or rail. Switching
 * tabs must never cancel, reset or duplicate the active session, and must not recreate the Focus
 * ViewModel. Every test ends in Idle, like the other tests on the app database.
 */
class BottomNavigationTest {

    private val composeRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(Timeout.seconds(120)).around(composeRule)

    @Test
    fun chromeShowsThreeDestinationsAndSwitchesBetweenThem() {
        awaitStartEnabled()
        // The chrome follows the window width: the bar on a phone in portrait, the rail on a
        // tablet, a foldable or in landscape. Exactly one of them is shown.
        val bars = composeRule.onAllNodesWithTag(AppTestTags.NAV_BAR).fetchSemanticsNodes().size
        val rails = composeRule.onAllNodesWithTag(AppTestTags.NAV_RAIL).fetchSemanticsNodes().size
        check(bars + rails == 1) { "expected one navigation bar or rail, found $bars bars and $rails rails" }
        composeRule.onNodeWithTag(AppTestTags.NAV_FOCUS).assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag(AppTestTags.NAV_GARDEN).assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithTag(AppTestTags.NAV_HISTORY).assertIsDisplayed().assertIsNotSelected()

        composeRule.onNodeWithTag(AppTestTags.NAV_GARDEN).performClick()
        awaitTag(GardenTestTags.TITLE)
        composeRule.onNodeWithTag(AppTestTags.NAV_GARDEN).assertIsSelected()
        composeRule.onNodeWithTag(FocusTestTags.TITLE).assertDoesNotExist()

        composeRule.onNodeWithTag(AppTestTags.NAV_HISTORY).performClick()
        awaitTag(HistoryTestTags.TITLE)
        composeRule.onNodeWithTag(AppTestTags.NAV_HISTORY).assertIsSelected()
        composeRule.onNodeWithTag(GardenTestTags.TITLE).assertDoesNotExist()

        composeRule.onNodeWithTag(AppTestTags.NAV_FOCUS).performClick()
        awaitTag(FocusTestTags.TITLE)
        composeRule.onNodeWithTag(AppTestTags.NAV_FOCUS).assertIsSelected()
        composeRule.onNodeWithTag(HistoryTestTags.TITLE).assertDoesNotExist()
    }

    @Test
    fun backFromGardenOrHistoryReturnsToFocus() {
        awaitStartEnabled()
        listOf(AppTestTags.NAV_GARDEN, AppTestTags.NAV_HISTORY).forEach { tab ->
            composeRule.onNodeWithTag(tab).performClick()
            composeRule.waitForIdle()
            composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            awaitTag(FocusTestTags.TITLE)
            composeRule.onNodeWithTag(AppTestTags.NAV_FOCUS).assertIsSelected()
        }
    }

    @Test
    fun activeSessionSurvivesTabSwitchesWithoutResetOrDuplicate() {
        awaitStartEnabled()
        composeRule.onNodeWithTag(FocusTestTags.START).performScrollTo().performClick()
        awaitTag(FocusTestTags.SESSION_STATUS)
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertTextEquals("Session running")
        val focusViewModel = focusViewModel()

        visitGardenAndHistory()
        assertRunning()
        assertSame("the Focus ViewModel was recreated by a tab switch", focusViewModel, focusViewModel())

        // A paused session stays paused across tab switches too.
        composeRule.onNodeWithTag(FocusTestTags.PAUSE).performScrollTo().performClick()
        awaitTag(FocusTestTags.RESUME)
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertTextEquals("Paused")
        visitGardenAndHistory()
        awaitTag(FocusTestTags.RESUME)
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertTextEquals("Paused")
        composeRule.onNodeWithTag(FocusTestTags.START).assertDoesNotExist()
        assertSame(focusViewModel, focusViewModel())

        // Clean up: end the session so the next test starts in Idle.
        composeRule.onNodeWithTag(FocusTestTags.CANCEL).performScrollTo().performClick()
        awaitTag(FocusTestTags.CONFIRM)
        composeRule.onNodeWithTag(FocusTestTags.CONFIRM).performClick()
        awaitTag(FocusTestTags.START)
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertDoesNotExist()
    }

    private fun visitGardenAndHistory() {
        composeRule.onNodeWithTag(AppTestTags.NAV_GARDEN).performClick()
        awaitTag(GardenTestTags.TITLE)
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertDoesNotExist()
        composeRule.onNodeWithTag(AppTestTags.NAV_HISTORY).performClick()
        awaitTag(HistoryTestTags.TITLE)
        composeRule.onNodeWithTag(AppTestTags.NAV_FOCUS).performClick()
        awaitTag(FocusTestTags.SESSION_STATUS)
    }

    private fun assertRunning() {
        awaitTag(FocusTestTags.PAUSE)
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertTextEquals("Session running")
        composeRule.onNodeWithTag(FocusTestTags.START).assertDoesNotExist()
        composeRule.onAllNodesWithTag(FocusTestTags.SESSION_STATUS).fetchSemanticsNodes().let {
            check(it.size == 1) { "expected one session status, found ${it.size}" }
        }
    }

    /** The activity scoped instance, the one `hiltViewModel()` returns inside the navigation host. */
    private fun focusViewModel(): FocusViewModel {
        lateinit var viewModel: FocusViewModel
        composeRule.activityRule.scenario.onActivity {
            viewModel = ViewModelProvider(it)[FocusViewModel::class.java]
        }
        return viewModel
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
