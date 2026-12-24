package org.synchz.focusgarden

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.synchz.focusgarden.core.domain.DailyFocusBucket
import org.synchz.focusgarden.core.domain.HistoryRules
import org.synchz.focusgarden.feature.history.HistoryScreen
import org.synchz.focusgarden.feature.history.HistorySessionRow
import org.synchz.focusgarden.feature.history.HistoryTestTags
import org.synchz.focusgarden.feature.history.HistoryUiState
import org.synchz.focusgarden.ui.theme.FocusGardenTheme

/**
 * HistoryScreen drawn from fake states, without a ViewModel: Loading, Error and Empty are distinct,
 * the screen is read only, data quality notices show, and everything stays reachable at 200% font
 * scale in portrait and landscape sized windows, in light and dark themes.
 */
class HistoryScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val minute = 60_000L
    private val today = LocalDate.of(2026, 12, 21)
    private val zeroDays = HistoryRules.windowEndingAt(today).map { DailyFocusBucket(it, 0, 0L) }

    private val populated = HistoryUiState.Ready.Populated(
        today = today,
        days = HistoryRules.windowEndingAt(today).mapIndexed { i, date ->
            DailyFocusBucket(date, completedCount = i % 2, focusedMillis = (i % 2) * 25 * minute)
        },
        sessions = listOf(
            HistorySessionRow(3, 25 * minute, today, LocalTime.of(9, 30)),
            HistorySessionRow(2, 50 * minute, today.minusDays(1), null),
            HistorySessionRow(1, 15 * minute, null, null),
        ),
        lifetimeCompletedCount = 3,
        lifetimeFocusedMillis = 90 * minute,
        unknownDateCount = 1,
        unreadableCompletedCount = 2,
    )

    private var retries = 0
    private var starts = 0

    private fun show(
        state: HistoryUiState,
        fontScale: Float = 1f,
        size: HostSize = HostSize.Portrait,
        darkTheme: Boolean = false,
    ) {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                FocusGardenTheme(darkTheme = darkTheme) {
                    Box(Modifier.size(size.width, size.height)) {
                        HistoryScreen(
                            state = state,
                            onStartFocusing = { starts++ },
                            onRetry = { retries++ },
                            reduceMotion = true,
                        )
                    }
                }
            }
        }
    }

    private fun tagCount(tag: String) = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    @Test
    fun loadingIsNeitherEmptyNorError() {
        show(HistoryUiState.Loading)

        composeRule.onNodeWithTag(HistoryTestTags.LOADING).assertIsDisplayed()
        listOf(HistoryTestTags.EMPTY, HistoryTestTags.ERROR, HistoryTestTags.CHART, HistoryTestTags.LIFETIME_COUNT)
            .forEach { assertEquals("$it shown while loading", 0, tagCount(it)) }
    }

    @Test
    fun errorOffersRetryAndIsNotEmpty() {
        show(HistoryUiState.Failed(canRetry = true))

        composeRule.onNodeWithTag(HistoryTestTags.ERROR).assertIsDisplayed()
        listOf(HistoryTestTags.EMPTY, HistoryTestTags.LOADING, HistoryTestTags.CHART, HistoryTestTags.START_FOCUSING)
            .forEach { assertEquals("$it shown on error", 0, tagCount(it)) }
        composeRule.onNodeWithTag(HistoryTestTags.RETRY).performClick()
        assertEquals(1, retries)
    }

    @Test
    fun emptyShowsZeroTotalsSevenBarsAndAUsableStartButtonAtLargeFont() {
        show(HistoryUiState.Ready.Empty(today, zeroDays), fontScale = 2f)

        composeRule.onNodeWithTag(HistoryTestTags.LIFETIME_COUNT).assertTextContains("0")
        zeroDays.forEach { composeRule.onNodeWithTag(HistoryTestTags.bar(it.date)).assertIsDisplayed() }
        composeRule.onNodeWithTag(HistoryTestTags.LIST)
            .performScrollToNode(hasTestTag(HistoryTestTags.START_FOCUSING))
        composeRule.onNodeWithTag(HistoryTestTags.START_FOCUSING)
            .assertIsDisplayed()
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, starts)
        assertEquals(0, tagCount(HistoryTestTags.LOADING))
        assertEquals(0, tagCount(HistoryTestTags.ERROR))
    }

    @Test
    fun populatedIsReadOnly() {
        show(populated)

        // No edit, delete or add control anywhere: nothing on the screen can be tapped.
        composeRule.onAllNodes(hasClickAction()).assertCountEquals(0)
        assertEquals(0, tagCount(HistoryTestTags.START_FOCUSING))
    }

    @Test
    fun noticesAndUnknownDatesAreShown() {
        show(populated)

        composeRule.onNodeWithTag(HistoryTestTags.UNREADABLE_NOTICE)
            .assertIsDisplayed()
            .assertTextContains("2 saved sessions could not be read", substring = true)
        composeRule.onNodeWithTag(HistoryTestTags.UNKNOWN_DATE_NOTICE)
            .performScrollTo()
            .assertTextContains("1 older session has no recorded date", substring = true)
        val list = composeRule.onNodeWithTag(HistoryTestTags.LIST)
        list.performScrollToNode(hasTestTag(HistoryTestTags.session(1)))
        composeRule.onNodeWithTag(HistoryTestTags.session(1)).assertTextContains("Unknown date", substring = true)
        list.performScrollToNode(hasTestTag(HistoryTestTags.session(3)))
        composeRule.onNodeWithTag(HistoryTestTags.session(3)).assertTextContains("25 min of focus", substring = true)
    }

    @Test
    fun abbreviatedDurationsAreSpokenInWholeWords() {
        show(populated)

        // Shown as "1 h 15 min" (three days of 25 minutes), spoken as words.
        composeRule.onNodeWithTag(HistoryTestTags.CHART_SUMMARY)
            .assertTextContains("1 h 15 min of focus", substring = true)
            .assert(hasContentDescription("1 hour 15 minutes of focus in the last 7 days, 3 sessions."))
        // Dates and times in the locale of the device, as the screen formats them.
        val locale = Locale.getDefault()
        val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
        val list = composeRule.onNodeWithTag(HistoryTestTags.LIST)
        // The card merges its children: the date is read first, then the duration in words.
        list.performScrollToNode(hasTestTag(HistoryTestTags.session(2)))
        composeRule.onNodeWithTag(HistoryTestTags.session(2)).assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.ContentDescription,
                listOf(date.format(today.minusDays(1)), "50 minutes of focus"),
            ),
        )
        list.performScrollToNode(hasTestTag(HistoryTestTags.session(3)))
        composeRule.onNodeWithTag(HistoryTestTags.session(3)).assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.ContentDescription,
                listOf("${date.format(today)} at ${time.format(LocalTime.of(9, 30))}", "25 minutes of focus"),
            ),
        )
    }

    @Test
    fun portraitAt200PercentFontKeepsEveryBarAndRowReachable() {
        show(populated, fontScale = 2f, size = HostSize.Portrait)
        val list = composeRule.onNodeWithTag(HistoryTestTags.LIST)
        list.performScrollToNode(hasTestTag(HistoryTestTags.CHART))
        populated.days.forEach { composeRule.onNodeWithTag(HistoryTestTags.bar(it.date)).assertIsDisplayed() }
        populated.sessions.forEach { row ->
            list.performScrollToNode(hasTestTag(HistoryTestTags.session(row.sessionId)))
            composeRule.onNodeWithTag(HistoryTestTags.session(row.sessionId)).assertIsDisplayed()
        }
    }

    @Test
    fun landscapeAt200PercentFontKeepsTheChartAndRowsReachable() {
        show(populated, fontScale = 2f, size = HostSize.Landscape)
        val list = composeRule.onNodeWithTag(HistoryTestTags.LIST)
        list.performScrollToNode(hasTestTag(HistoryTestTags.CHART))
        // The chart card can be taller than this short window at 200%: every bar is still composed.
        populated.days.forEach { composeRule.onNodeWithTag(HistoryTestTags.bar(it.date)).assertExists() }
        populated.sessions.forEach { row ->
            list.performScrollToNode(hasTestTag(HistoryTestTags.session(row.sessionId)))
            composeRule.onNodeWithTag(HistoryTestTags.session(row.sessionId)).assertIsDisplayed()
        }
    }

    @Test
    fun darkThemeDrawsTheLoadedHistory() {
        show(populated, darkTheme = true)

        composeRule.onNodeWithTag(HistoryTestTags.TITLE).assertIsDisplayed()
        composeRule.onNodeWithTag(HistoryTestTags.CHART).assertIsDisplayed()
    }

    /**
     * Two chart states that differ only in today's bar: empty (the 2 dp zero bar) before, as tall
     * as the tallest bar (the 120 dp chart height) after. Yesterday holds the tallest bar in both.
     */
    private fun barStates(): Pair<HistoryUiState, HistoryUiState> {
        fun days(todayMinutes: Long) = HistoryRules.windowEndingAt(today).map { date ->
            when (date) {
                today.minusDays(1) -> DailyFocusBucket(date, 1, 25 * minute)
                today -> DailyFocusBucket(date, if (todayMinutes > 0) 1 else 0, todayMinutes * minute)
                else -> DailyFocusBucket(date, 0, 0L)
            }
        }
        val before = populated.copy(days = days(0), sessions = emptyList(), unknownDateCount = 0, unreadableCompletedCount = 0)
        return before to before.copy(days = days(25))
    }

    private fun showChanging(initial: HistoryUiState, reduceMotion: Boolean): (HistoryUiState) -> Unit {
        var state by mutableStateOf(initial)
        composeRule.setContent {
            FocusGardenTheme(darkTheme = false) {
                Box(Modifier.size(HostSize.Portrait.width, HostSize.Portrait.height)) {
                    HistoryScreen(state = state, onStartFocusing = {}, onRetry = {}, reduceMotion = reduceMotion)
                }
            }
        }
        composeRule.onNodeWithTag(HistoryTestTags.LIST).performScrollToNode(hasTestTag(HistoryTestTags.CHART))
        composeRule.waitForIdle()
        return { next -> composeRule.runOnUiThread { state = next } }
    }

    /** Laid out height of today's bar fill (found in the unmerged tree, see HistoryTestTags.barFill). */
    private fun todayBarHeight(): Dp = composeRule
        .onNodeWithTag(HistoryTestTags.barFill(today), useUnmergedTree = true)
        .getUnclippedBoundsInRoot()
        .height

    private fun assertHeight(expected: Dp, actual: Dp, what: String) {
        assertTrue("$what: expected about $expected, was $actual", (actual - expected).value in -1f..1f)
    }

    @Test
    fun barHeightAnimatesWithMotionOn() {
        val (before, after) = barStates()
        val update = showChanging(before, reduceMotion = false)
        assertHeight(2.dp, todayBarHeight(), "before the change")

        composeRule.mainClock.autoAdvance = false
        update(after)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(150)
        val midway = todayBarHeight()
        // 150 ms into the 400 ms tween the bar is on its way: taller than before, not yet full.
        assertTrue("midway height $midway is not between the start and the target", midway > 7.dp && midway < 115.dp)

        composeRule.mainClock.advanceTimeBy(500)
        assertHeight(120.dp, todayBarHeight(), "after the animation")
        composeRule.mainClock.autoAdvance = true
    }

    @Test
    fun barHeightJumpsToItsTargetWithReducedMotion() {
        val (before, after) = barStates()
        val update = showChanging(before, reduceMotion = true)
        assertHeight(2.dp, todayBarHeight(), "before the change")

        composeRule.mainClock.autoAdvance = false
        update(after)
        // One or two frames for the recomposition and the snap, far less than the 400 ms tween.
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        assertHeight(120.dp, todayBarHeight(), "one frame after the change with reduced motion")

        update(before)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        assertHeight(2.dp, todayBarHeight(), "back to the zero bar with reduced motion")
        composeRule.mainClock.autoAdvance = true
    }
}
