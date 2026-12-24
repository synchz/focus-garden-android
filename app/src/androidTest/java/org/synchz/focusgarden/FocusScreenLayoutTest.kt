package org.synchz.focusgarden

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    private companion object {
        /** Rounding slack for bounds in pixels. */
        const val EPSILON = 0.5f
    }

    @get:Rule
    val composeRule = createComposeRule()

    private fun show(
        state: FocusUiState,
        events: ScreenEvents = ScreenEvents(),
        size: HostSize,
        fontScale: Float = 2f,
    ) {
        var measured: DpSize? = null
        composeRule.setContent {
            FocusScreenTestHost(
                state = state,
                events = events,
                fontScale = fontScale,
                size = size,
                onHostMeasured = { measured = it },
            )
        }
        composeRule.waitForIdle()
        // A host wider or taller than the test window must not be shrunk silently: PhoneLandscape
        // (914 dp) was laid out 411 dp wide in the CI emulator's portrait window before ForcedSize.
        val host = checkNotNull(measured) { "the host was not measured" }
        assertTrue(
            "host laid out at $host, not ${size.width} x ${size.height}",
            abs(host.width.value - size.width.value) <= 1f && abs(host.height.value - size.height.value) <= 1f,
        )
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

    /**
     * The node is entirely inside the window and inside its own scroll container (if any) as first
     * drawn, so it is visible and tappable without any scroll gesture.
     */
    private fun assertFullyVisibleWithoutScrolling(tag: String) {
        val node = composeRule.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode()
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val actions = composeRule.onNodeWithTag(FocusTestTags.ACTIONS).fetchSemanticsNode().boundsInRoot
        val bounds = node.boundsInRoot
        assertTrue("$tag $bounds is outside the window $root", bounds.top >= root.top - EPSILON && bounds.bottom <= root.bottom + EPSILON)
        assertTrue("$tag $bounds is outside the pinned actions $actions", bounds.top >= actions.top - EPSILON && bounds.bottom <= actions.bottom + EPSILON)
    }

    private fun mainActionIsVisibleWithoutScrollingAt(size: HostSize) {
        val events = ScreenEvents()
        show(TestStates.idle, events, size)
        assertFullyVisibleWithoutScrolling(FocusTestTags.START)
        composeRule.onNodeWithTag(FocusTestTags.START).performClick()
        assertEquals(1, events.starts)
    }

    private fun statusAndPauseAreVisibleWithoutScrollingAt(size: HostSize) {
        val events = ScreenEvents()
        show(TestStates.running(), events, size)
        assertFullyVisibleWithoutScrolling(FocusTestTags.SESSION_STATUS)
        assertFullyVisibleWithoutScrolling(FocusTestTags.PAUSE)
        composeRule.onNodeWithTag(FocusTestTags.PAUSE).performClick()
        assertEquals(1, events.pauses)
    }

    private fun completionLineAndDoneAreVisibleWithoutScrollingAt(size: HostSize) {
        val events = ScreenEvents()
        show(TestStates.completed(10L), events, size)
        assertFullyVisibleWithoutScrolling(FocusTestTags.COMPLETED_MESSAGE)
        assertFullyVisibleWithoutScrolling(FocusTestTags.START)
        assertFullyVisibleWithoutScrolling(FocusTestTags.DONE)
    }

    // The tags pushed Start below the window at 200% (visual evidence of PR #18); it is pinned now.
    @Test fun startIsVisibleWithoutScrollingAt200PercentPortrait() = mainActionIsVisibleWithoutScrollingAt(HostSize.Portrait)
    @Test fun startIsVisibleWithoutScrollingAt200PercentLandscape() = mainActionIsVisibleWithoutScrollingAt(HostSize.Landscape)
    @Test fun startIsVisibleWithoutScrollingAt200PercentPhonePortrait() = mainActionIsVisibleWithoutScrollingAt(HostSize.PhonePortrait)
    @Test fun startIsVisibleWithoutScrollingAt200PercentPhoneLandscape() = mainActionIsVisibleWithoutScrollingAt(HostSize.PhoneLandscape)
    @Test fun runningStatusIsVisibleWithoutScrollingAt200PercentPhonePortrait() = statusAndPauseAreVisibleWithoutScrollingAt(HostSize.PhonePortrait)
    @Test fun runningStatusIsVisibleWithoutScrollingAt200PercentPhoneLandscape() = statusAndPauseAreVisibleWithoutScrollingAt(HostSize.PhoneLandscape)
    @Test fun completionIsVisibleWithoutScrollingAt200PercentPhonePortrait() = completionLineAndDoneAreVisibleWithoutScrollingAt(HostSize.PhonePortrait)
    @Test fun completionIsVisibleWithoutScrollingAt200PercentPhoneLandscape() = completionLineAndDoneAreVisibleWithoutScrollingAt(HostSize.PhoneLandscape)

    @Test
    fun tagsScrollIntoViewWhileStartStaysPinnedAt200PercentPhoneLandscape() {
        val events = ScreenEvents()
        show(TestStates.idle, events, HostSize.PhoneLandscape)
        composeRule.onNodeWithTag(FocusTestTags.tag(FocusTag.CREATIVE)).performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf(FocusTag.CREATIVE), events.tags)
        assertFullyVisibleWithoutScrolling(FocusTestTags.START)
    }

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
