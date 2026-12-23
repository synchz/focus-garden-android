package org.synchz.focusgarden

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.feature.focus.FocusSemanticsKeys
import org.synchz.focusgarden.feature.focus.FocusTestTags
import org.synchz.focusgarden.feature.focus.FocusUiState

/** Reduced motion and the play-once rule of the completion animation. */
class FocusScreenMotionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun ringProgress(): Float =
        composeRule.onNodeWithTag(FocusTestTags.RING).fetchSemanticsNode().config[FocusSemanticsKeys.RingProgress]

    private fun celebrationGrowth(): Float = growthOf(composeRule.onNodeWithTag(FocusTestTags.CELEBRATION))

    private fun growthOf(node: SemanticsNodeInteraction): Float =
        node.fetchSemanticsNode().config[FocusSemanticsKeys.CelebrationGrowth]

    @Test
    fun withReducedMotionTheRingIsFinalAtOnce() {
        composeRule.mainClock.autoAdvance = false
        val total = 60_000L
        val state = mutableStateOf(TestStates.running(remainingMillis = total, totalMillis = total))
        composeRule.setContent { FocusScreenTestHost(state = state.value, reduceMotion = true) }
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(0f, ringProgress(), 0.0001f)

        state.value = TestStates.running(remainingMillis = 30_000L, totalMillis = total)
        composeRule.mainClock.advanceTimeByFrame()
        // One frame is enough: no tween has to run.
        assertEquals(0.5f, ringProgress(), 0.0001f)

        state.value = TestStates.running(remainingMillis = 29_000L, totalMillis = total)
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(31f / 60f, ringProgress(), 0.0001f)
    }

    @Test
    fun theRingSnapsWhenTheSessionChanges() {
        val total = 60_000L
        val state = mutableStateOf(TestStates.running(remainingMillis = 10_000L, totalMillis = total, id = 1L))
        composeRule.setContent { FocusScreenTestHost(state = state.value) }
        composeRule.waitForIdle()
        state.value = TestStates.running(remainingMillis = total, totalMillis = total, id = 2L)
        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeByFrame()
        // A new session starts at zero at once, with no sweep back.
        assertEquals(0f, ringProgress(), 0.0001f)
    }

    @Test
    fun withReducedMotionACompletionShowsAStaticFinishedState() {
        composeRule.mainClock.autoAdvance = false
        val events = ScreenEvents()
        val state = mutableStateOf(TestStates.running())
        composeRule.setContent { FocusScreenTestHost(state = state.value, events = events, reduceMotion = true) }
        composeRule.mainClock.advanceTimeByFrame()
        state.value = TestStates.completed(10L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(0, events.celebrationStarts)
        assertEquals(1f, celebrationGrowth(), 0f)
        assertEquals(1f, ringProgress(), 0f)
    }

    @Test
    fun aCompletionThatIsAlreadyThereOnFirstCompositionDoesNotPlay() {
        val events = ScreenEvents()
        composeRule.setContent { FocusScreenTestHost(state = TestStates.completed(7L), events = events) }
        composeRule.waitForIdle()
        // The tag row sits above the ring, so in the portrait host the sprout is below the fold
        // of the scrolling column. Scrolling changes no state; the sprout must still be finished.
        composeRule.onNodeWithTag(FocusTestTags.CELEBRATION).performScrollTo().assertIsDisplayed()
        assertEquals(0, events.celebrationStarts)
        assertEquals(1f, celebrationGrowth(), 0f)
    }

    @Test
    fun aWatchedCompletionPlaysOnceAndAnotherOneStartsItAgain() {
        val events = ScreenEvents()
        val state = mutableStateOf(TestStates.running(id = 1L))
        composeRule.setContent { FocusScreenTestHost(state = state.value, events = events) }
        composeRule.waitForIdle()

        state.value = TestStates.completed(10L)
        composeRule.waitForIdle()
        assertEquals(1, events.celebrationStarts)
        assertEquals(1f, celebrationGrowth(), 0f)

        // Recomposition with the same completion id does not play it again.
        state.value = state.value.copy(selectedPreset = FocusPreset.MINUTES_50)
        composeRule.waitForIdle()
        state.value = state.value.copy(selectedPreset = FocusPreset.MINUTES_25)
        composeRule.waitForIdle()
        assertEquals(1, events.celebrationStarts)

        state.value = FocusUiState()
        composeRule.waitForIdle()
        state.value = TestStates.running(id = 2L)
        composeRule.waitForIdle()
        state.value = TestStates.completed(11L)
        composeRule.waitForIdle()
        assertEquals(2, events.celebrationStarts)
    }

    @Test
    fun recreatingTheScreenDoesNotReplayTheCompletion() {
        val events = ScreenEvents()
        val state: MutableState<FocusUiState> = mutableStateOf(TestStates.running(id = 1L))
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent { FocusScreenTestHost(state = state.value, events = events) }
        composeRule.waitForIdle()

        state.value = TestStates.completed(10L)
        composeRule.waitForIdle()
        assertEquals(1, events.celebrationStarts)

        restoration.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
        assertEquals(1, events.celebrationStarts)
        assertEquals(1f, celebrationGrowth(), 0f)

        // After recreation a new completion that this screen watches still plays.
        state.value = FocusUiState()
        composeRule.waitForIdle()
        state.value = TestStates.running(id = 2L)
        composeRule.waitForIdle()
        state.value = TestStates.completed(11L)
        composeRule.waitForIdle()
        assertEquals(2, events.celebrationStarts)
    }
}
