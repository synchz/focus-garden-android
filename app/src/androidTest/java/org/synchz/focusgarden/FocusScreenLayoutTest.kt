package org.synchz.focusgarden

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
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

    /** The node's full layout bounds in the root, not cut by any clip, so overflow cannot hide. */
    private fun SemanticsNode.unclippedBoundsInRoot(): Rect = Rect(positionInRoot, size.toSize())

    private fun Rect.isInside(outer: Rect): Boolean =
        left >= outer.left - EPSILON && right <= outer.right + EPSILON &&
            top >= outer.top - EPSILON && bottom <= outer.bottom + EPSILON

    /**
     * The node's unclipped bounds lie entirely inside the window and nothing clips it (its clipped
     * bounds equal its unclipped ones), on both axes. A node cut off by a scroll viewport, or pushed
     * past an edge, fails, so it is visible without any scroll gesture.
     */
    private fun isFullyVisibleWithoutScrolling(node: SemanticsNode): Boolean {
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val full = node.unclippedBoundsInRoot()
        val shown = node.boundsInRoot
        return full.width > 0f && full.height > 0f && full.isInside(root) && full.isInside(shown) && shown.isInside(full)
    }

    /**
     * The node is entirely inside the window and inside the visible part of the pinned actions as
     * first drawn, so it is visible and tappable without any scroll gesture. The node's size is
     * unclipped; the actions container is taken as clipped, which is the part of it on screen.
     */
    private fun assertFullyVisibleWithoutScrolling(tag: String) {
        val node = composeRule.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode()
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val actions = composeRule.onNodeWithTag(FocusTestTags.ACTIONS).fetchSemanticsNode().boundsInRoot
        val bounds = node.unclippedBoundsInRoot()
        assertTrue("$tag $bounds is outside the window $root", bounds.isInside(root))
        assertTrue("$tag $bounds is outside the visible pinned actions $actions", bounds.isInside(actions))
    }

    private fun SemanticsNode.text(): String? =
        config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }

    /**
     * The remaining time [expected] is fully visible without scrolling: either the ring's digits or
     * the pinned copy. Returns the tag of the one that is.
     */
    private fun assertCountdownVisibleWithoutScrolling(expected: String): String {
        val candidates = listOf(FocusTestTags.REMAINING, FocusTestTags.PINNED_REMAINING).flatMap { tag ->
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().map { tag to it }
        }
        val visible = candidates.filter { (_, node) -> node.text() == expected && isFullyVisibleWithoutScrolling(node) }
        assertTrue(
            "no countdown reading $expected is fully visible without scrolling: " +
                candidates.joinToString { (tag, node) -> "$tag '${node.text()}' ${node.unclippedBoundsInRoot()} shown ${node.boundsInRoot}" },
            visible.isNotEmpty(),
        )
        return visible.first().first
    }

    /**
     * The pinned copy is there exactly when the ring's digits are not fully visible, so the time is
     * never missing and not shown twice.
     */
    private fun assertPinnedCountdownOnlyWhenDigitsAreHidden() {
        val digits = composeRule.onNodeWithTag(FocusTestTags.REMAINING).fetchSemanticsNode()
        val pinned = composeRule.onAllNodesWithTag(FocusTestTags.PINNED_REMAINING).fetchSemanticsNodes()
        if (isFullyVisibleWithoutScrolling(digits)) {
            assertTrue("pinned countdown shown although the ring's digits are visible", pinned.isEmpty())
        } else {
            assertEquals("pinned countdown missing while the ring's digits are cut off", 1, pinned.size)
        }
    }

    private fun countdownIsVisibleWithoutScrollingAt(size: HostSize, paused: Boolean) {
        val events = ScreenEvents()
        val state = if (paused) TestStates.paused() else TestStates.running()
        show(state, events, size)
        assertCountdownVisibleWithoutScrolling(if (paused) "12:34" else "25:00")
        assertPinnedCountdownOnlyWhenDigitsAreHidden()
        // The status and the main action stay pinned too.
        assertFullyVisibleWithoutScrolling(FocusTestTags.SESSION_STATUS)
        val mainAction = if (paused) FocusTestTags.RESUME else FocusTestTags.PAUSE
        assertFullyVisibleWithoutScrolling(mainAction)
        // The pinned copy, when shown, sits in the pinned area, is not live and speaks minute words.
        composeRule.onAllNodesWithTag(FocusTestTags.PINNED_REMAINING).fetchSemanticsNodes().forEach { _ ->
            assertFullyVisibleWithoutScrolling(FocusTestTags.PINNED_REMAINING)
            val ringWords = composeRule.onNodeWithTag(FocusTestTags.RING).fetchSemanticsNode()
                .config[SemanticsProperties.ContentDescription]
            composeRule.onNodeWithTag(FocusTestTags.PINNED_REMAINING)
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, ringWords))
        }
        // Presets, tags and Cancel stay reachable (disabled while a session is active).
        FocusPreset.entries.forEach { composeRule.onNodeWithTag(FocusTestTags.preset(it)).performScrollTo().assertIsDisplayed() }
        FocusTag.entries.forEach { composeRule.onNodeWithTag(FocusTestTags.tag(it)).performScrollTo().assertIsDisplayed() }
        assertUsable(FocusTestTags.CANCEL)
        composeRule.onNodeWithTag(mainAction).performScrollTo().performClick()
        if (paused) assertEquals(1, events.resumes) else assertEquals(1, events.pauses)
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

    // The ring scrolled out of view at 200%, leaving only "Session running" or "Paused" (PR #18 B01).
    @Test fun runningCountdownIsVisibleWithoutScrollingAt200PercentPortrait() = countdownIsVisibleWithoutScrollingAt(HostSize.Portrait, paused = false)
    @Test fun runningCountdownIsVisibleWithoutScrollingAt200PercentLandscape() = countdownIsVisibleWithoutScrollingAt(HostSize.Landscape, paused = false)
    @Test fun runningCountdownIsVisibleWithoutScrollingAt200PercentPhonePortrait() = countdownIsVisibleWithoutScrollingAt(HostSize.PhonePortrait, paused = false)
    @Test fun runningCountdownIsVisibleWithoutScrollingAt200PercentPhoneLandscape() = countdownIsVisibleWithoutScrollingAt(HostSize.PhoneLandscape, paused = false)
    @Test fun pausedCountdownIsVisibleWithoutScrollingAt200PercentPortrait() = countdownIsVisibleWithoutScrollingAt(HostSize.Portrait, paused = true)
    @Test fun pausedCountdownIsVisibleWithoutScrollingAt200PercentLandscape() = countdownIsVisibleWithoutScrollingAt(HostSize.Landscape, paused = true)
    @Test fun pausedCountdownIsVisibleWithoutScrollingAt200PercentPhonePortrait() = countdownIsVisibleWithoutScrollingAt(HostSize.PhonePortrait, paused = true)
    @Test fun pausedCountdownIsVisibleWithoutScrollingAt200PercentPhoneLandscape() = countdownIsVisibleWithoutScrollingAt(HostSize.PhoneLandscape, paused = true)

    @Test
    fun pinnedCountdownGoesOnceTheRingIsScrolledIntoViewAt200PercentPhonePortrait() {
        show(TestStates.running(), size = HostSize.PhonePortrait)
        assertPinnedCountdownOnlyWhenDigitsAreHidden()
        composeRule.onNodeWithTag(FocusTestTags.REMAINING).performScrollTo()
        composeRule.waitForIdle()
        assertPinnedCountdownOnlyWhenDigitsAreHidden()
        assertCountdownVisibleWithoutScrolling("25:00")
    }

    @Test
    fun noPinnedCountdownWhenIdleOrCompleted() {
        val state = mutableStateOf(TestStates.idle)
        composeRule.setContent { FocusScreenTestHost(state = state.value, size = HostSize.PhonePortrait, fontScale = 2f) }
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag(FocusTestTags.PINNED_REMAINING).fetchSemanticsNodes().isEmpty())
        state.value = TestStates.completed(10L)
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag(FocusTestTags.PINNED_REMAINING).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun countdownIsVisibleAndNotDuplicatedAtNormalFontScale() {
        show(TestStates.running(), size = HostSize.PhonePortrait, fontScale = 1f)
        assertCountdownVisibleWithoutScrolling("25:00")
        assertPinnedCountdownOnlyWhenDigitsAreHidden()
    }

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
