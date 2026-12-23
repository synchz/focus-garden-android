package org.synchz.focusgarden

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.feature.focus.FocusTestTags
import org.synchz.focusgarden.feature.focus.FocusUiState

/**
 * Controls stay reachable and big enough at 200% font scale, in a portrait and a landscape sized
 * window. FocusScreen is drawn from a fake state, without a ViewModel.
 */
class FocusScreenLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun show(
        state: FocusUiState,
        events: ScreenEvents = ScreenEvents(),
        size: HostSize,
        fontScale: Float = 2f,
    ) {
        composeRule.setContent {
            FocusScreenTestHost(state = state, events = events, fontScale = fontScale, size = size)
        }
    }

    private fun assertUsable(tag: String) {
        composeRule.onNodeWithTag(tag).performScrollTo()
            .assertIsDisplayed()
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }

    private fun allPresetsAreUsable() = FocusPreset.entries.forEach { assertUsable(FocusTestTags.preset(it)) }

    private fun allTagsAreUsable() = FocusTag.entries.forEach { assertUsable(FocusTestTags.tag(it)) }

    private fun idleControlsAreUsableAt(size: HostSize) {
        val events = ScreenEvents()
        show(TestStates.idle, events, size)
        allPresetsAreUsable()
        allTagsAreUsable()
        assertUsable(FocusTestTags.START)
        composeRule.onNodeWithTag(FocusTestTags.tag(FocusTag.READING)).performScrollTo().performClick()
        assertEquals(listOf(FocusTag.READING), events.tags)
        composeRule.onNodeWithTag(FocusTestTags.START).performScrollTo().performClick()
        assertEquals(1, events.starts)
        composeRule.onNodeWithTag(FocusTestTags.preset(FocusPreset.MINUTES_50)).performScrollTo().performClick()
        assertEquals(listOf(FocusPreset.MINUTES_50), events.presets)
    }

    private fun runningControlsAreUsableAt(size: HostSize) {
        val events = ScreenEvents()
        show(TestStates.running(), events, size)
        assertUsable(FocusTestTags.PAUSE)
        assertUsable(FocusTestTags.CANCEL)
        composeRule.onNodeWithTag(FocusTestTags.PAUSE).performScrollTo().performClick()
        composeRule.onNodeWithTag(FocusTestTags.CANCEL).performScrollTo().performClick()
        assertEquals(1, events.pauses)
        assertEquals(1, events.cancels)
    }

    private fun pausedControlsAreUsableAt(size: HostSize) {
        val events = ScreenEvents()
        show(TestStates.paused(), events, size)
        assertUsable(FocusTestTags.RESUME)
        assertUsable(FocusTestTags.CANCEL)
        composeRule.onNodeWithTag(FocusTestTags.RESUME).performScrollTo().performClick()
        assertEquals(1, events.resumes)
    }

    private fun completedControlsAreUsableAt(size: HostSize) {
        val events = ScreenEvents()
        show(TestStates.completed(10L), events, size)
        assertUsable(FocusTestTags.START)
        assertUsable(FocusTestTags.DONE)
        allPresetsAreUsable()
        composeRule.onNodeWithTag(FocusTestTags.DONE).performScrollTo().performClick()
        assertEquals(1, events.dones)
    }

    private fun dialogButtonsAreUsableAt(size: HostSize) {
        val events = ScreenEvents()
        show(TestStates.confirmingCancel(), events, size)
        composeRule.onNodeWithTag(FocusTestTags.CONFIRM).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp).assertHasClickAction()
        composeRule.onNodeWithTag(FocusTestTags.DISMISS).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp).assertHasClickAction()
        composeRule.onNodeWithText("Discard session").assertIsDisplayed()
        composeRule.onNodeWithText("Keep going").assertIsDisplayed()
        composeRule.onNodeWithTag(FocusTestTags.DISMISS).performClick()
        assertEquals(1, events.dismisses)
    }

    @Test fun idleAt200PercentPortrait() = idleControlsAreUsableAt(HostSize.Portrait)
    @Test fun idleAt200PercentLandscape() = idleControlsAreUsableAt(HostSize.Landscape)
    @Test fun runningAt200PercentPortrait() = runningControlsAreUsableAt(HostSize.Portrait)
    @Test fun runningAt200PercentLandscape() = runningControlsAreUsableAt(HostSize.Landscape)
    @Test fun pausedAt200PercentPortrait() = pausedControlsAreUsableAt(HostSize.Portrait)
    @Test fun pausedAt200PercentLandscape() = pausedControlsAreUsableAt(HostSize.Landscape)
    @Test fun completedAt200PercentPortrait() = completedControlsAreUsableAt(HostSize.Portrait)
    @Test fun completedAt200PercentLandscape() = completedControlsAreUsableAt(HostSize.Landscape)
    @Test fun dialogAt200PercentPortrait() = dialogButtonsAreUsableAt(HostSize.Portrait)
    @Test fun dialogAt200PercentLandscape() = dialogButtonsAreUsableAt(HostSize.Landscape)

    @Test
    fun controlsAreAtLeast48dpAtNormalFontScale() {
        show(TestStates.idle, size = HostSize.Portrait, fontScale = 1f)
        allPresetsAreUsable()
        assertUsable(FocusTestTags.START)
    }

    @Test
    fun loadingShowsADisabledStartAndDisabledPresets() {
        show(TestStates.loading, size = HostSize.Portrait, fontScale = 1f)
        composeRule.onNodeWithTag(FocusTestTags.START).performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        composeRule.onNodeWithTag(FocusTestTags.preset(FocusPreset.MINUTES_15)).assertIsNotEnabled()
    }

    @Test
    fun presetsAreDisabledWhileASessionRuns() {
        show(TestStates.running(), size = HostSize.Portrait, fontScale = 1f)
        composeRule.onNodeWithTag(FocusTestTags.preset(FocusPreset.MINUTES_15)).assertIsNotEnabled()
    }

    @Test
    fun tagsAreDisabledWhileASessionIsActiveAndShowItsTag() {
        show(TestStates.paused().copy(selectedTag = FocusTag.STUDY), size = HostSize.Portrait, fontScale = 1f)
        FocusTag.entries.forEach {
            composeRule.onNodeWithTag(FocusTestTags.tag(it)).performScrollTo().assertIsNotEnabled()
        }
        composeRule.onNodeWithTag(FocusTestTags.tag(FocusTag.STUDY)).assertIsSelected()
    }

    @Test
    fun layoutSwitchesWithTheStateWithoutLosingControls() {
        val state = mutableStateOf(TestStates.idle)
        composeRule.setContent { FocusScreenTestHost(state = state.value, size = HostSize.Portrait, fontScale = 2f) }
        assertUsable(FocusTestTags.START)
        state.value = TestStates.running()
        composeRule.waitForIdle()
        assertUsable(FocusTestTags.PAUSE)
    }
}
