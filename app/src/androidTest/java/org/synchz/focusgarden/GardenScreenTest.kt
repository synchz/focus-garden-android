package org.synchz.focusgarden

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import android.view.KeyEvent
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onChildren
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
import org.synchz.focusgarden.core.domain.GardenMilestone
import org.synchz.focusgarden.core.domain.GardenRules
import org.synchz.focusgarden.core.domain.PlantDetails
import org.synchz.focusgarden.feature.garden.GardenScreen
import org.synchz.focusgarden.feature.garden.PlantDetailContent
import org.synchz.focusgarden.feature.garden.GardenTestTags
import org.synchz.focusgarden.feature.garden.GardenUiState
import org.synchz.focusgarden.ui.theme.FocusGardenTheme

/**
 * GardenScreen drawn from fake states, without a ViewModel: Loading, Error and Empty are distinct,
 * at most 28 plants are drawn while the lifetime count covers every plant, the data quality notice
 * shows, and the screen holds at 200% font scale and in light and dark themes. FG-08 adds the
 * plant detail (tap a plant, read its detail, dismiss it), milestone progress and the merged,
 * announced Loading and Error states.
 *
 * Every test but [sheetWithMotionOpensFromStateAndClosesWithItsCloseButton] passes
 * `reduceMotion = true`, so the swaying plants never keep the Compose clock busy and the detail is
 * the motionless dialog. The selection is hoisted: [show] keeps the state in a `mutableStateOf`
 * and plays the ViewModel's part, opening the detail on a plant tap and closing it on dismiss.
 */
@OptIn(ExperimentalTestApi::class)
class GardenScreenTest {

    @get:Rule
    // An activity rule, so a test can tell when the detail window has taken focus from the activity.
    val composeRule = createAndroidComposeRule<ComponentActivity>()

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
    private val clickedPlants = mutableListOf<Long>()
    private var detailDismissals = 0

    /** The state on screen. A plant tap and a dismissal change it, as the ViewModel would. */
    private var screenState by mutableStateOf<GardenUiState>(GardenUiState.Loading)

    private fun show(
        state: GardenUiState,
        fontScale: Float = 1f,
        size: HostSize = HostSize.Portrait,
        darkTheme: Boolean = false,
        reduceMotion: Boolean = true,
    ) {
        screenState = state
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                FocusGardenTheme(darkTheme = darkTheme) {
                    Box(Modifier.size(size.width, size.height)) {
                        GardenScreen(
                            state = screenState,
                            onStartFocusing = { starts++ },
                            onRetry = { retries++ },
                            onPlantClick = { id ->
                                clickedPlants += id
                                (screenState as? GardenUiState.Ready.Populated)?.let { shown ->
                                    screenState = shown.copy(
                                        selectedPlant = PlantDetails.detailFor(shown.plants, shown.lifetimePlantCount, id),
                                    )
                                }
                            },
                            onDetailDismiss = {
                                detailDismissals++
                                (screenState as? GardenUiState.Ready.Populated)?.let {
                                    screenState = it.copy(selectedPlant = null)
                                }
                            },
                            reduceMotion = reduceMotion,
                        )
                    }
                }
            }
        }
    }

    private fun scrollGridTo(tag: String) {
        composeRule.onNodeWithTag(GardenTestTags.GRID).performScrollToNode(hasTestTag(tag))
    }

    private fun awaitDetail() =
        composeRule.waitUntilExactlyOneExists(hasTestTag(GardenTestTags.DETAIL_SHEET), WAIT_MILLIS)

    private fun awaitDetailGone() =
        composeRule.waitUntilDoesNotExist(hasTestTag(GardenTestTags.DETAIL_SHEET), WAIT_MILLIS)

    private fun rootCount() = composeRule.onAllNodes(isRoot()).fetchSemanticsNodes().size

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
    fun populatedShowsPlantsAndOnlyPlantsAreTappable() {
        val state = populated(3)
        show(state)

        composeRule.onNodeWithTag(GardenTestTags.LIFETIME_COUNT).assertTextContains("3 plants grown")
        composeRule.onNodeWithTag(GardenTestTags.SUMMARY).assertIsDisplayed()
        // Three sessions of 15, 25 and 50 minutes: one sprout, one sapling and one mature tree,
        // joined by a comma and a space (the separator resource keeps its trailing space).
        val summary = composeRule.onNodeWithTag(GardenTestTags.SUMMARY).fetchSemanticsNode()
            .config[SemanticsProperties.Text].joinToString("") { it.text }
        assertEquals(
            setOf("1 sprout", "1 sapling", "1 mature tree"),
            summary.removePrefix("In view: ").split(", ").toSet(),
        )
        assertTrue("summary starts with its label: $summary", summary.startsWith("In view: "))
        assertTrue("no comma without a space: $summary", !Regex(",\\S").containsMatchIn(summary))
        (1L..3L).forEach { composeRule.onNodeWithTag(GardenTestTags.plant(it)).assertIsDisplayed() }
        listOf(
            GardenTestTags.LOADING, GardenTestTags.ERROR, GardenTestTags.EMPTY,
            GardenTestTags.OLDER_HIDDEN, GardenTestTags.UNREADABLE_NOTICE,
        ).forEach { assertEquals("$it shown with 3 plants", 0, tagCount(it)) }
        // No edit, delete or add control: the only things to tap are the plants, which open a
        // read-only detail.
        val clickable = composeRule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        assertEquals(3, clickable.size)
        val tags = clickable.map { it.config[SemanticsProperties.TestTag] }.toSet()
        assertEquals((1L..3L).map(GardenTestTags::plant).toSet(), tags)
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
                        onPlantClick = {},
                        onDetailDismiss = {},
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

    // ---- FG-08: plant detail ----

    @Test
    fun plantTileIsAButtonWithAClickLabelAndOneSpokenSentence() {
        show(populated(3))

        composeRule.onNodeWithTag(GardenTestTags.plant(3))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(
                SemanticsMatcher("click label is Show plant details") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label == "Show plant details"
                },
            )
            .assertContentDescriptionEquals("Mature tree, 50 minutes of focus, completed ${dateText(day)}")
            .assertHeightIsAtLeast(MIN_TOUCH_TARGET)
            .assertWidthIsAtLeast(MIN_TOUCH_TARGET)
            // The drawing and the two texts are not separate stops for TalkBack.
            .onChildren()
            .assertCountEquals(0)
    }

    @Test
    fun tappingAPlantOpensItsDetailAndCloseDismissesIt() {
        show(populated(3))
        assertEquals(1, rootCount())

        composeRule.onNodeWithTag(GardenTestTags.plant(2)).performClick()
        awaitDetail()

        assertEquals(listOf(2L), clickedPlants)
        // The detail is a window of its own, above the garden.
        assertEquals(2, rootCount())
        composeRule.onNodeWithTag(GardenTestTags.DETAIL_CLOSE)
            .assertHasClickAction()
            .assertHeightIsAtLeast(MIN_TOUCH_TARGET)
            .assertWidthIsAtLeast(MIN_TOUCH_TARGET)
            .assertContentDescriptionEquals("Close plant details")
            .performClick()
        awaitDetailGone()

        assertEquals(1, detailDismissals)
        assertEquals(1, rootCount())
        assertEquals(null, (screenState as GardenUiState.Ready.Populated).selectedPlant)
        composeRule.onNodeWithTag(GardenTestTags.GRID).assertIsDisplayed()
    }

    @Test
    fun detailShowsStageSpeciesDurationDateAndNumber() {
        val state = populated(3)
        show(state)

        composeRule.onNodeWithTag(GardenTestTags.plant(3)).performClick()
        awaitDetail()

        val detail = PlantDetails.detailFor(state.plants, state.lifetimePlantCount, 3L)!!
        val species = speciesName(detail.species.name)
        composeRule.onNodeWithTag(GardenTestTags.DETAIL_TITLE).assertTextEquals("$species · Mature tree")
        composeRule.onNodeWithTag(GardenTestTags.DETAIL_STAGE).assertContentDescriptionEquals("Stage: Mature tree")
        composeRule.onNodeWithTag(GardenTestTags.DETAIL_SPECIES).assertContentDescriptionEquals("Species: $species")
        composeRule.onNodeWithTag(GardenTestTags.DETAIL_DURATION)
            .assertContentDescriptionEquals("Focus time: 50 minutes")
        composeRule.onNodeWithTag(GardenTestTags.DETAIL_DATE)
            .assertContentDescriptionEquals("Completed on: ${dateText(day)}")
        // The newest of three plants is plant 3 of 3.
        composeRule.onNodeWithTag(GardenTestTags.DETAIL_NUMBER).assertContentDescriptionEquals("Plant: 3 of 3")
    }

    @Test
    fun detailNumbersCountOlderHiddenPlants() {
        val state = populated(30)
        show(state)

        // The oldest shown plant, id 3, is plant 3 of 30.
        scrollGridTo(GardenTestTags.plant(3))
        composeRule.onNodeWithTag(GardenTestTags.plant(3)).performClick()
        awaitDetail()

        composeRule.onNodeWithTag(GardenTestTags.DETAIL_NUMBER).assertContentDescriptionEquals("Plant: 3 of 30")
    }

    @Test
    fun undatedPlantDetailSaysUnknownDate() {
        val legacy = CompletedSession(id = 7, preset = FocusPreset.MINUTES_50, focusedMillis = 50 * 60_000L)
        val garden = GardenRules.derive(listOf(legacy))
        show(
            GardenUiState.Ready.Populated(
                plants = garden.plants,
                lifetimePlantCount = garden.lifetimePlantCount,
                olderHiddenCount = 0,
                selectedPlant = PlantDetails.detailFor(garden, 7L),
            ),
        )
        awaitDetail()

        composeRule.onNodeWithTag(GardenTestTags.DETAIL_DATE).assertContentDescriptionEquals("Completed on: Unknown date")
        composeRule.onNodeWithTag(GardenTestTags.DETAIL_STAGE).assertContentDescriptionEquals("Stage: Mature tree")
    }

    @Test
    fun backDismissesTheDetailAndStaysOnTheGarden() {
        show(populated(3))
        composeRule.onNodeWithTag(GardenTestTags.plant(1)).performClick()
        awaitDetail()

        // Back goes to the focused window: wait until the detail window has taken focus.
        composeRule.waitUntil(WAIT_MILLIS) { !composeRule.activity.hasWindowFocus() }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        awaitDetailGone()

        assertEquals(1, detailDismissals)
        composeRule.onNodeWithTag(GardenTestTags.GRID).assertIsDisplayed()
    }

    @Test
    fun clearingTheSelectionClosesTheDetailWithoutReportingADismissal() {
        val state = populated(3)
        // Opened from saved state, as after process restore: no tap needed.
        show(state.copy(selectedPlant = PlantDetails.detailFor(state.plants, state.lifetimePlantCount, 1L)))
        awaitDetail()

        composeRule.runOnIdle { screenState = state }
        awaitDetailGone()

        assertEquals(0, detailDismissals)
    }

    @Test
    fun sheetWithMotionOpensFromStateAndClosesWithItsCloseButton() {
        // reduceMotion = false: the Material 3 bottom sheet, with its slide.
        val state = populated(3)
        show(
            state.copy(selectedPlant = PlantDetails.detailFor(state.plants, state.lifetimePlantCount, 2L)),
            reduceMotion = false,
        )
        awaitDetail()
        composeRule.onNodeWithTag(GardenTestTags.DETAIL_NUMBER).assertContentDescriptionEquals("Plant: 2 of 3")

        composeRule.onNodeWithTag(GardenTestTags.DETAIL_CLOSE).performClick()
        composeRule.waitUntil(WAIT_MILLIS) { detailDismissals == 1 }
        awaitDetailGone()

        assertEquals(1, detailDismissals)
    }

    @Test
    fun detailContentAt200PercentFontInLandscapeKeepsCloseReachable() {
        // The detail window takes its density from the device, so the content is drawn inline here
        // at 200% in a short landscape host, where it must scroll.
        val state = populated(3)
        val detail = PlantDetails.detailFor(state.plants, state.lifetimePlantCount, 3L)!!
        var closes = 0
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, 2f)) {
                FocusGardenTheme {
                    Box(Modifier.size(HostSize.Landscape.width, HostSize.Landscape.height)) {
                        PlantDetailContent(
                            detail = detail,
                            dateFormat = java.time.format.DateTimeFormatter
                                .ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
                                .withLocale(java.util.Locale.US),
                            onClose = { closes++ },
                        )
                    }
                }
            }
        }

        listOf(
            GardenTestTags.DETAIL_TITLE, GardenTestTags.DETAIL_STAGE, GardenTestTags.DETAIL_SPECIES,
            GardenTestTags.DETAIL_DURATION, GardenTestTags.DETAIL_DATE, GardenTestTags.DETAIL_NUMBER,
        ).forEach { composeRule.onNodeWithTag(it).performScrollTo().assertIsDisplayed() }
        composeRule.onNodeWithTag(GardenTestTags.DETAIL_CLOSE)
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(MIN_TOUCH_TARGET)
            .performClick()
        assertEquals(1, closes)
    }

    @Test
    fun plantsStayTappableAt200PercentFontInLandscape() {
        show(populated(30), fontScale = 2.0f, size = HostSize.Landscape)

        scrollGridTo(GardenTestTags.plant(10))
        composeRule.onNodeWithTag(GardenTestTags.plant(10))
            .assertHeightIsAtLeast(MIN_TOUCH_TARGET)
            .performClick()
        awaitDetail()

        assertEquals(listOf(10L), clickedPlants)
    }

    // ---- FG-08: milestones ----

    @Test
    fun threePlantsReachFirstSproutAndPointAtBuddingPatch() {
        show(populated(3))
        scrollGridTo(GardenTestTags.MILESTONES)

        composeRule.onNodeWithTag(GardenTestTags.MILESTONE_LATEST).assertTextEquals("Reached: First Sprout")
        composeRule.onNodeWithTag(GardenTestTags.MILESTONE_NEXT)
            .assertTextEquals("Next: Budding Patch, 2 more plants to go")
        // From 1 to 5 plants, 2 of 4 steps are done.
        composeRule.onNodeWithTag(GardenTestTags.MILESTONE_PROGRESS)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.5f, 0f..1f)))
            .assertContentDescriptionEquals("Progress to Budding Patch")
        composeRule.onNodeWithTag(GardenTestTags.milestone(GardenMilestone.FIRST_SPROUT))
            .assertContentDescriptionEquals("First Sprout, 1 plant, Reached")
        composeRule.onNodeWithTag(GardenTestTags.milestone(GardenMilestone.BUDDING_PATCH))
            .assertContentDescriptionEquals("Budding Patch, 5 plants, Not reached yet")
    }

    @Test
    fun fivePlantsReachBuddingPatchAndOneLeftSaysPlant() {
        show(populated(9))
        scrollGridTo(GardenTestTags.MILESTONES)

        composeRule.onNodeWithTag(GardenTestTags.MILESTONE_LATEST).assertTextEquals("Reached: Budding Patch")
        composeRule.onNodeWithTag(GardenTestTags.MILESTONE_NEXT)
            .assertTextEquals("Next: Thriving Grove, 1 more plant to go")
    }

    @Test
    fun milestonesCountLifetimePlantsNotShownOnes() {
        // 30 plants, 28 shown: every milestone is reached, and the bar is gone.
        show(populated(30))
        scrollGridTo(GardenTestTags.MILESTONES)

        composeRule.onNodeWithTag(GardenTestTags.MILESTONE_LATEST).assertTextEquals("Reached: Full Bed")
        composeRule.onNodeWithTag(GardenTestTags.MILESTONE_NEXT).assertTextEquals("Every milestone reached")
        assertEquals(0, tagCount(GardenTestTags.MILESTONE_PROGRESS))
        // Each row reads as one sentence ("First Sprout, 1 plant, Reached"), so match "Reached" as a
        // substring. The match is case sensitive, so a "Not reached yet" row would still fail it.
        GardenMilestone.entries.forEach {
            composeRule.onNodeWithTag(GardenTestTags.milestone(it))
                .assertContentDescriptionContains("Reached", substring = true)
        }
    }

    @Test
    fun emptyGardenNamesTheFirstMilestoneAndHasNoMilestoneCard() {
        show(GardenUiState.Ready.Empty())

        composeRule.onNodeWithTag(GardenTestTags.EMPTY_FIRST_MILESTONE)
            .performScrollTo()
            .assertTextEquals("First milestone: First Sprout, at your first plant.")
        assertEquals(0, tagCount(GardenTestTags.MILESTONES))
    }

    @Test
    fun milestonesStayReadableAt200PercentFont() {
        show(populated(3), fontScale = 2.0f)

        scrollGridTo(GardenTestTags.MILESTONES)
        // The card can be taller than the window at 200%, so each row is scrolled into view.
        GardenMilestone.entries.forEach {
            composeRule.onNodeWithTag(GardenTestTags.milestone(it)).performScrollTo().assertIsDisplayed()
        }
    }

    // ---- FG-08: state polish ----

    @Test
    fun loadingIsOneAnnouncedItemAndDrawsNoSpinnerWithReducedMotion() {
        show(GardenUiState.Loading, reduceMotion = true)

        composeRule.onNodeWithTag(GardenTestTags.LOADING)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assertTextContains("Loading your garden")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ProgressBarRangeInfo))
    }

    @Test
    fun loadingWithMotionShowsTheSpinnerInTheSameItem() {
        show(GardenUiState.Loading, reduceMotion = false)

        composeRule.onNodeWithTag(GardenTestTags.LOADING)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate))
            .assertTextContains("Loading your garden")
    }

    @Test
    fun errorIsOneAnnouncedItemWithAHintAndALabelledRetry() {
        show(GardenUiState.Failed(canRetry = true))

        composeRule.onNodeWithTag(GardenTestTags.ERROR)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assertTextContains("Your garden could not be loaded.", substring = true)
            .assertTextContains("Your completed sessions are still saved. Try again.", substring = true)
        composeRule.onNodeWithTag(GardenTestTags.RETRY)
            .assertContentDescriptionEquals("Retry loading your garden")
            .assertWidthIsAtLeast(MIN_TOUCH_TARGET)
            .performClick()
        assertEquals(1, retries)
    }

    @Test
    fun errorWithoutRetrySaysHowToTryAgain() {
        show(GardenUiState.Failed(canRetry = false))

        composeRule.onNodeWithTag(GardenTestTags.ERROR)
            .assertTextContains("Close and reopen the app to try again.", substring = true)
    }

    @Test
    fun errorAt200PercentFontInLandscapeKeepsRetryReachable() {
        show(GardenUiState.Failed(canRetry = true), fontScale = 2.0f, size = HostSize.Landscape)

        composeRule.onNodeWithTag(GardenTestTags.RETRY)
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(MIN_TOUCH_TARGET)
            .performClick()
        assertEquals(1, retries)
    }

    /** A date as the screen writes it: medium style in the device locale. */
    private fun dateText(date: LocalDate): String =
        java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
            .withLocale(java.util.Locale.getDefault())
            .format(date)

    private fun speciesName(name: String): String = name.lowercase().replaceFirstChar { it.uppercase() }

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

        /** Upper bound for a detail window to appear or go. */
        const val WAIT_MILLIS = 5_000L
    }
}
