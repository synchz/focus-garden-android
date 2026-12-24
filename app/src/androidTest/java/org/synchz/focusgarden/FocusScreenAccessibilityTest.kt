package org.synchz.focusgarden

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.feature.focus.FocusTestTags

/** Semantics that screen readers use: descriptions, headings, selection and live regions. */
class FocusScreenAccessibilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun show(state: org.synchz.focusgarden.feature.focus.FocusUiState) {
        composeRule.setContent { FocusScreenTestHost(state = state) }
    }

    @Test
    fun idleRingReadsTheLengthInWords() {
        show(TestStates.idle)
        composeRule.onNodeWithTag(FocusTestTags.RING).assert(hasContentDescription("25 minutes remaining"))
    }

    @Test
    fun pausedRingReadsMinutesAndSeconds() {
        show(TestStates.paused())
        composeRule.onNodeWithTag(FocusTestTags.RING)
            .assert(hasContentDescription("12 minutes 34 seconds remaining"))
    }

    @Test
    fun runningRingReadsWholeMinutesSoItDoesNotChangeEverySecond() {
        show(TestStates.running(remainingMillis = 12 * 60_000L + 34_000L))
        composeRule.onNodeWithTag(FocusTestTags.RING).assert(hasContentDescription("12 minutes remaining"))
    }

    @Test
    fun runningRingDescriptionStaysTheSameWithinAMinute() {
        val state = mutableStateOf(TestStates.running(remainingMillis = 12 * 60_000L + 59_000L))
        composeRule.setContent { FocusScreenTestHost(state = state.value) }
        composeRule.onNodeWithTag(FocusTestTags.RING).assert(hasContentDescription("12 minutes remaining"))
        for (seconds in listOf(30L, 1L, 0L)) {
            state.value = TestStates.running(remainingMillis = 12 * 60_000L + seconds * 1_000L)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(FocusTestTags.RING).assert(hasContentDescription("12 minutes remaining"))
        }
        state.value = TestStates.running(remainingMillis = 11 * 60_000L + 59_000L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(FocusTestTags.RING).assert(hasContentDescription("11 minutes remaining"))
    }

    @Test
    fun completedRingSaysTheSessionIsComplete() {
        show(TestStates.completed(10L))
        composeRule.onNodeWithTag(FocusTestTags.RING).assert(hasContentDescription("Session complete"))
    }

    @Test
    fun titleIsAHeading() {
        show(TestStates.idle)
        composeRule.onNodeWithTag(FocusTestTags.TITLE)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun presetsAreRadioButtonsWithASelectedState() {
        show(TestStates.idle)
        val selected = composeRule.onNodeWithTag(FocusTestTags.preset(FocusPreset.MINUTES_25))
        selected.assertIsSelected()
        selected.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        selected.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Selected"))
        // The chip shows "25 min"; TalkBack reads the whole word.
        selected.assert(hasContentDescription("25 minutes"))
        val other = composeRule.onNodeWithTag(FocusTestTags.preset(FocusPreset.MINUTES_15))
        other.assertIsNotSelected()
        other.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Not selected"))
    }

    @Test
    fun tagsAreALabelledGroupOfRadioButtonsWithGeneralSelected() {
        show(TestStates.idle)
        composeRule.onNodeWithTag(FocusTestTags.TAGS)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Tag (optional)")))
        val general = composeRule.onNodeWithTag(FocusTestTags.tag(FocusTag.GENERAL))
        general.assertIsSelected()
        general.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        general.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Selected"))
        composeRule.onNodeWithTag(FocusTestTags.tag(FocusTag.DEEP_WORK))
            .assertIsNotSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Not selected"))
        composeRule.onNodeWithText("Deep work").assertExists()
    }

    @Test
    fun theSessionStatusIsTheOneLiveRegionAndTheTimeTextIsNotLive() {
        val state = TestStates.running().copy(interruptedSessionId = 3L)
        show(state)
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        composeRule.onNodeWithTag(FocusTestTags.REMAINING)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).assertCountEquals(1)
    }

    @Test
    fun anOperationErrorTakesOverTheLiveRegion() {
        show(TestStates.withOperationError(TestStates.running()))
        composeRule.onNodeWithTag(FocusTestTags.OPERATION_ERROR)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).assertCountEquals(1)
    }

    @Test
    fun completionMessageIsAnnounced() {
        show(TestStates.completed(10L))
        composeRule.onNodeWithTag(FocusTestTags.COMPLETED_MESSAGE)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test
    fun theTimeTextKeepsItsMinutesAndSecondsFormat() {
        show(TestStates.running(remainingMillis = 12 * 60_000L + 34_000L))
        composeRule.onNodeWithTag(FocusTestTags.REMAINING).assert(SemanticsMatcher("text is 12:34") { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text } == "12:34"
        })
    }

    @Test
    fun dialogHasATitleHeadingAndLabelledButtons() {
        show(TestStates.confirmingCancel())
        composeRule.onNodeWithText("Discard this session?")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeRule.onNodeWithText("Discard session").assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
        composeRule.onNodeWithText("Keep going").assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
    }
}
