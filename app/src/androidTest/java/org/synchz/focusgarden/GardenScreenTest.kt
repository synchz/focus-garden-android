package org.synchz.focusgarden

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.GardenRules
import org.synchz.focusgarden.feature.garden.GardenScreen
import org.synchz.focusgarden.feature.garden.GardenTestTags
import org.synchz.focusgarden.feature.garden.GardenUiState
import org.synchz.focusgarden.ui.theme.FocusGardenTheme

/**
 * GardenScreen drawn from fake states, without a ViewModel: Loading, Error and Empty are distinct,
 * at most 28 plants are drawn while the lifetime count covers every plant, the data quality notice
 * shows, and the screen holds at 200% font scale and in light and dark themes.
 *
 * Every test passes `reduceMotion = true`, so the swaying plants never keep the
 * Compose clock busy: the tests stay fast and deterministic with or without system animations.
 */
class GardenScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val day = LocalDate.of(2026, 12, 21)

    /** [count] completed sessions with ids 1..count; a higher id is recorded later, so it is newer. */
    private fun sessions(count: Int): List<CompletedSession> = (1L..count.toLong()).map { id ->
        val preset = FocusPreset.entries[(id % FocusPreset.entries.size).toInt()]
        CompletedSession(
            id = id,
            preset = preset,
            focusedMillis = preset.duration.inWholeMilliseconds,
            recordedAtEpochMillis = id * 60_000L,
            recordedLocalDate = day.minusDays(count - id),
        )
    }

    private fun populated(count: Int, unreadable: Int = 0): GardenUiState.Ready.Populated {
        val garden = GardenRules.derive(sessions(count), unreadable)
        return GardenUiState.Ready.Populated(
            plants = garden.plants,
            lifetimePlantCount = garden.lifetimePlantCount,
            olderHiddenCount = garden.olderHiddenCount,
            unreadableCompletedCount = garden.unreadableCompletedCount,
        )
    }

    private var retries = 0
    private var starts = 0

    private fun show(
        state: GardenUiState,
        fontScale: Float = 1f,
        size: HostSize = HostSize.Portrait,
        darkTheme: Boolean = false,
        reduceMotion: Boolean = true,
    ) {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                FocusGardenTheme(darkTheme = darkTheme) {
                    Box(Modifier.size(size.width, size.height)) {
                        GardenScreen(
                            state = state,
                            onStartFocusing = { starts++ },
                            onRetry = { retries++ },
                            reduceMotion = reduceMotion,
                        )
                    }
                }
            }
        }
    }

    private fun tagCount(tag: String) = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    @Test
    fun loadingIsNeitherEmptyNorError() {
        show(GardenUiState.Loading)

        composeRule.onNodeWithTag(GardenTestTags.LOADING).assertIsDisplayed()
        listOf(GardenTestTags.EMPTY, GardenTestTags.ERROR, GardenTestTags.GRID, GardenTestTags.START_FOCUSING)
            .forEach { assertEquals("$it shown while loading", 0, tagCount(it)) }
    }

    @Test
    fun errorOffersRetryAndIsNotEmpty() {
        show(GardenUiState.Failed(canRetry = true))

        composeRule.onNodeWithTag(GardenTestTags.ERROR).assertIsDisplayed()
        listOf(GardenTestTags.EMPTY, GardenTestTags.LOADING, GardenTestTags.GRID, GardenTestTags.START_FOCUSING)
            .forEach { assertEquals("$it shown on error", 0, tagCount(it)) }
        composeRule.onNodeWithTag(GardenTestTags.RETRY)
            .assertHasClickAction()
            .assertHeightIsAtLeast(MIN_TOUCH_TARGET)
            .performClick()
        assertEquals(1, retries)
    }

    @Test
    fun errorWithoutRetryHasNoRetryButton() {
        show(GardenUiState.Failed(canRetry = false))

        composeRule.onNodeWithTag(GardenTestTags.ERROR).assertIsDisplayed()
        assertEquals(0, tagCount(GardenTestTags.RETRY))
    }

    @Test
    fun emptySeedBedOffersStartFocusing() {
        show(GardenUiState.Ready.Empty())

        composeRule.onNodeWithTag(GardenTestTags.EMPTY).assertIsDisplayed()
        composeRule.onNodeWithTag(GardenTestTags.EMPTY_ILLUSTRATION).assertIsDisplayed()
        composeRule.onNodeWithTag(GardenTestTags.START_FOCUSING)
            .assertIsDisplayed()
            .assertHasClickAction()
            .assertTextContains("Start focusing")
            .assertHeightIsAtLeast(MIN_TOUCH_TARGET)
            .assertWidthIsAtLeast(MIN_TOUCH_TARGET)
            .performClick()
        assertEquals(1, starts)
        listOf(
            GardenTestTags.LOADING, GardenTestTags.ERROR, GardenTestTags.GRID, GardenTestTags.UNREADABLE_NOTICE,
        ).forEach { assertEquals("$it shown when empty", 0, tagCount(it)) }
    }

    @Test
    fun populatedShowsPlantsAndIsReadOnly() {
        val state = populated(3)
        show(state)

        composeRule.onNodeWithTag(GardenTestTags.LIFETIME_COUNT).assertTextContains("3 plants grown")
        composeRule.onNodeWithTag(GardenTestTags.SUMMARY).assertIsDisplayed()
        (1L..3L).forEach { composeRule.onNodeWithTag(GardenTestTags.plant(it)).assertIsDisplayed() }
        listOf(
            GardenTestTags.LOADING, GardenTestTags.ERROR, GardenTestTags.EMPTY,
            GardenTestTags.OLDER_HIDDEN, GardenTestTags.UNREADABLE_NOTICE,
        ).forEach { assertEquals("$it shown with 3 plants", 0, tagCount(it)) }
        // No edit, delete or add control: nothing on the populated garden can be tapped.
        composeRule.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun thirtySessionsDrawTwentyEightPlantsAndCountThirty() {
        val state = populated(30)
        assertEquals(GardenRules.MAX_VISIBLE_PLANTS, state.plants.size)
        show(state)

        composeRule.onNodeWithTag(GardenTestTags.LIFETIME_COUNT).assertTextContains("30 plants grown")
        composeRule.onNodeWithTag(GardenTestTags.OLDER_HIDDEN)
            .assertTextContains("Showing the 28 most recent of 30 plants")
        // The 28 newest sessions (ids 3..30) each have a plant; scroll the lazy grid to each one.
        val grid = composeRule.onNodeWithTag(GardenTestTags.GRID)
        val shown = (3L..30L).toList()
        shown.forEach { id ->
            grid.performScrollToNode(hasTestTag(GardenTestTags.plant(id)))
            composeRule.onNodeWithTag(GardenTestTags.plant(id)).assertIsDisplayed()
        }
        assertEquals(shown.toSet(), state.plants.map { it.sessionId }.toSet())
        // Scrolled to the very end: the two oldest sessions have no plant anywhere in the grid.
        listOf(1L, 2L).forEach { assertEquals("plant $it drawn", 0, tagCount(GardenTestTags.plant(it))) }
    }

    @Test
    fun unreadableRecordsShowANoticeWhenPopulated() {
        show(populated(2, unreadable = 3))

        composeRule.onNodeWithTag(GardenTestTags.UNREADABLE_NOTICE)
            .assertIsDisplayed()
            .assertTextContains("3 saved sessions could not be read", substring = true)
        composeRule.onNodeWithTag(GardenTestTags.LIFETIME_COUNT).assertTextContains("2 plants grown")
    }

    @Test
    fun unreadableRecordsShowANoticeWhenEmpty() {
        show(GardenUiState.Ready.Empty(unreadableCompletedCount = 1))

        composeRule.onNodeWithTag(GardenTestTags.UNREADABLE_NOTICE)
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("1 saved session could not be read", substring = true)
        composeRule.onNodeWithTag(GardenTestTags.START_FOCUSING).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun emptyAt200PercentFontKeepsStartFocusingReachable() {
        show(GardenUiState.Ready.Empty(unreadableCompletedCount = 1), fontScale = 2.0f)

        composeRule.onNodeWithTag(GardenTestTags.UNREADABLE_NOTICE).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(GardenTestTags.START_FOCUSING)
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(MIN_TOUCH_TARGET)
            .assertWidthIsAtLeast(MIN_TOUCH_TARGET)
            .performClick()
        assertEquals(1, starts)
    }

    @Test
    fun populatedAt200PercentFontKeepsEveryPlantReachable() {
        val state = populated(30, unreadable = 1)
        show(state, fontScale = 2.0f)

        val grid = composeRule.onNodeWithTag(GardenTestTags.GRID)
        listOf(
            GardenTestTags.LIFETIME_COUNT, GardenTestTags.OLDER_HIDDEN,
            GardenTestTags.UNREADABLE_NOTICE, GardenTestTags.SUMMARY,
        ).forEach { tag ->
            grid.performScrollToNode(hasTestTag(tag))
            composeRule.onNodeWithTag(tag).assertIsDisplayed()
        }
        state.plants.forEach { plant ->
            grid.performScrollToNode(hasTestTag(GardenTestTags.plant(plant.sessionId)))
            composeRule.onNodeWithTag(GardenTestTags.plant(plant.sessionId)).assertIsDisplayed()
        }
    }

    @Test
    fun landscapeAt200PercentFontKeepsPlantsReachable() {
        val state = populated(30)
        show(state, fontScale = 2.0f, size = HostSize.Landscape)

        val grid = composeRule.onNodeWithTag(GardenTestTags.GRID)
        grid.performScrollToNode(hasTestTag(GardenTestTags.LIFETIME_COUNT))
        composeRule.onNodeWithTag(GardenTestTags.LIFETIME_COUNT).assertIsDisplayed()
        listOf(state.plants.first(), state.plants.last()).forEach { plant ->
            grid.performScrollToNode(hasTestTag(GardenTestTags.plant(plant.sessionId)))
            composeRule.onNodeWithTag(GardenTestTags.plant(plant.sessionId)).assertIsDisplayed()
        }
    }

    @Test
    fun reducedMotionGardenSettlesAndStaysStill() {
        // With reduceMotion no animation runs, so the Compose clock goes idle and a later frame
        // draws the same pixels as an earlier one.
        composeRule.mainClock.autoAdvance = false
        show(populated(4), reduceMotion = true)
        composeRule.mainClock.advanceTimeByFrame()
        val plant = composeRule.onNodeWithTag(GardenTestTags.plant(4))
        plant.assertIsDisplayed()
        val before = plant.captureToImage().asAndroidBitmap()

        composeRule.mainClock.advanceTimeBy(SWAY_WINDOW_MILLIS)
        val after = plant.captureToImage().asAndroidBitmap()

        assertTrue("a reduced motion plant moved", before.sameAs(after))
    }

    @Test
    fun lightAndDarkThemesBothDrawTheGarden() {
        val dark = mutableStateOf(false)
        var expectedSurface = 0
        composeRule.setContent {
            FocusGardenTheme(darkTheme = dark.value) {
                expectedSurface = MaterialTheme.colorScheme.surface.toArgb()
                Box(Modifier.size(HostSize.Portrait.width, HostSize.Portrait.height).testTag(HOST)) {
                    GardenScreen(
                        state = populated(3),
                        onStartFocusing = {},
                        onRetry = {},
                        reduceMotion = true,
                    )
                }
            }
        }
        assertGardenDrawn()
        val lightExpected = expectedSurface
        val lightPixel = cornerPixel()

        dark.value = true
        composeRule.waitForIdle()
        assertGardenDrawn()
        val darkExpected = expectedSurface
        val darkPixel = cornerPixel()

        assertEquals("light surface", lightExpected, lightPixel)
        assertEquals("dark surface", darkExpected, darkPixel)
        assertNotEquals("light and dark surfaces are the same", lightPixel, darkPixel)
    }

    private fun assertGardenDrawn() {
        composeRule.onNodeWithTag(GardenTestTags.TITLE).assertIsDisplayed()
        composeRule.onNodeWithTag(GardenTestTags.LIFETIME_COUNT).assertIsDisplayed()
        (1L..3L).forEach { composeRule.onNodeWithTag(GardenTestTags.plant(it)).assertIsDisplayed() }
    }

    @Test
    fun darkThemeDrawsTheEmptySeedBed() {
        show(GardenUiState.Ready.Empty(), darkTheme = true)

        composeRule.onNodeWithTag(GardenTestTags.EMPTY_ILLUSTRATION).assertIsDisplayed()
        composeRule.onNodeWithTag(GardenTestTags.START_FOCUSING).assertIsDisplayed()
    }

    /** A pixel in the top left corner of the host: plain screen surface, away from any content. */
    private fun cornerPixel(): Int {
        val bitmap = composeRule.onNodeWithTag(HOST).captureToImage().asAndroidBitmap()
        return bitmap.getPixel(1, 1)
    }

    private companion object {
        const val HOST = "garden_host"

        /** The Material minimum touch target. */
        val MIN_TOUCH_TARGET = 48.dp

        /** Longer than one full sway of the slowest plant, so a swaying plant would have moved. */
        const val SWAY_WINDOW_MILLIS = 6_000L
    }
}
