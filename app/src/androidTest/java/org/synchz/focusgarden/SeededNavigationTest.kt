package org.synchz.focusgarden

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.Timeout
import org.synchz.focusgarden.core.data.FocusRepositoryFactory
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.RepositoryStatus
import org.synchz.focusgarden.core.domain.testing.FakeBootIdentity
import org.synchz.focusgarden.core.domain.testing.FakeClock
import org.synchz.focusgarden.core.domain.testing.FakeWallClock
import org.synchz.focusgarden.core.domain.testing.FakeZoneProvider
import org.synchz.focusgarden.core.domain.testing.MINUTE
import org.synchz.focusgarden.core.domain.testing.FakeFocusPreferencesRepository
import org.synchz.focusgarden.feature.focus.FocusPreferencesViewModel
import org.synchz.focusgarden.feature.focus.FocusRoute
import org.synchz.focusgarden.feature.focus.FocusSessionTicker
import org.synchz.focusgarden.feature.focus.FocusTestTags
import org.synchz.focusgarden.feature.focus.FocusViewModel
import org.synchz.focusgarden.feature.garden.GardenRoute
import org.synchz.focusgarden.feature.garden.GardenTestTags
import org.synchz.focusgarden.feature.garden.GardenViewModel
import org.synchz.focusgarden.feature.history.HistoryRoute
import org.synchz.focusgarden.feature.history.HistorySemanticsKeys
import org.synchz.focusgarden.feature.history.HistoryTestTags
import org.synchz.focusgarden.feature.history.HistoryViewModel
import org.synchz.focusgarden.ui.navigation.AppTestTags
import org.synchz.focusgarden.ui.navigation.FocusGardenNavHost
import org.synchz.focusgarden.ui.theme.FocusGardenTheme

/**
 * The navigation host with the real routes and ViewModels on an in-memory Room repository that the
 * test seeds through the repository contract with fake clocks. Dates and durations are therefore
 * known exactly, and the installed app's database is never touched.
 */
class SeededNavigationTest {

    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(Timeout.seconds(120)).around(composeRule)

    private val zone: ZoneId = ZoneOffset.UTC
    private val today: LocalDate = LocalDate.of(2026, 12, 21)
    private val clock = FakeClock()
    private val wallClock = FakeWallClock(at(today, 12))
    private val zones = FakeZoneProvider(zone)
    private val repository: FocusSessionRepository = FocusRepositoryFactory.createInMemory(
        context = InstrumentationRegistry.getInstrumentation().targetContext,
        clock = clock,
        wallClock = wallClock,
        bootIdentity = FakeBootIdentity(),
        zoneProvider = zones,
        ioDispatcher = Dispatchers.IO,
    )
    private val store = ViewModelStore()

    @After
    fun tearDown() {
        store.clear()
    }

    private fun at(date: LocalDate, hour: Int, minute: Int = 0): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun awaitReady() = runBlocking {
        withTimeout(TIMEOUT_MILLIS) { repository.state.first { it.status == RepositoryStatus.Ready } }
    }

    /** Runs one full session through the repository and records its completion on [date]. */
    private fun complete(preset: FocusPreset, date: LocalDate, hour: Int) = runBlocking {
        wallClock.now = at(date, hour)
        val started = (repository.startSession(preset) as RepositoryResult.Success).value
        clock.now += preset.minutes * MINUTE
        wallClock.now = at(date, hour, preset.minutes)
        val record = (repository.completeIfExpired() as RepositoryResult.Success).value
        checkNotNull(record) { "session ${started.id} did not complete" }
        repository.acknowledgeCompletion(record.id)
        record.id
    }

    private fun showApp() {
        awaitReady()
        wallClock.now = at(today, 12)
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
                FocusViewModel::class.java -> FocusViewModel(repository, clock)
                // FG-11: FocusRoute also needs the preferences ViewModel. Notifications stay off.
                FocusPreferencesViewModel::class.java -> FocusPreferencesViewModel(FakeFocusPreferencesRepository())
                GardenViewModel::class.java -> GardenViewModel(repository, SavedStateHandle())
                HistoryViewModel::class.java -> HistoryViewModel(repository, wallClock, zones, SavedStateHandle())
                else -> error("unexpected $modelClass")
            } as T
        }
        val provider = ViewModelProvider(store, factory)
        val focus = provider[FocusViewModel::class.java]
        val preferences = provider[FocusPreferencesViewModel::class.java]
        val garden = provider[GardenViewModel::class.java]
        val history = provider[HistoryViewModel::class.java]
        composeRule.setContent {
            FocusGardenTheme {
                FocusGardenNavHost(
                    focus = { FocusRoute(viewModel = focus, preferencesViewModel = preferences) },
                    garden = { GardenRoute(onStartFocusing = it, viewModel = garden) },
                    history = { HistoryRoute(onStartFocusing = it, viewModel = history) },
                    sessionTicker = { FocusSessionTicker(viewModel = focus) },
                )
            }
        }
    }

    @Test
    fun gardenEmptyStateStartFocusingOpensFocus() {
        showApp()
        composeRule.onNodeWithTag(AppTestTags.NAV_GARDEN).performClick()
        awaitTag(GardenTestTags.EMPTY)
        composeRule.onNodeWithTag(GardenTestTags.LOADING).assertDoesNotExist()
        composeRule.onNodeWithTag(GardenTestTags.ERROR).assertDoesNotExist()

        composeRule.onNodeWithTag(GardenTestTags.START_FOCUSING).performScrollTo().performClick()

        awaitTag(FocusTestTags.TITLE)
        composeRule.onNodeWithTag(AppTestTags.NAV_FOCUS).assertIsSelected()
        composeRule.onNodeWithTag(GardenTestTags.EMPTY).assertDoesNotExist()
    }

    @Test
    fun historyEmptyStateShowsZerosAndStartFocusingOpensFocus() {
        showApp()
        composeRule.onNodeWithTag(AppTestTags.NAV_HISTORY).performClick()
        awaitTag(HistoryTestTags.EMPTY)
        composeRule.onNodeWithTag(HistoryTestTags.LOADING).assertDoesNotExist()
        composeRule.onNodeWithTag(HistoryTestTags.ERROR).assertDoesNotExist()
        composeRule.onNodeWithTag(HistoryTestTags.LIFETIME_COUNT).assertTextEquals("0")
        composeRule.onNodeWithTag(HistoryTestTags.LIFETIME_DURATION).assertTextEquals("0 min")
        (6L downTo 0L).map { today.minusDays(it) }.forEach { date ->
            composeRule.onNodeWithTag(HistoryTestTags.bar(date)).assert(barFraction(0f))
        }
        composeRule.onNodeWithTag(HistoryTestTags.bar(today.minusDays(7))).assertDoesNotExist()

        composeRule.onNodeWithTag(HistoryTestTags.LIST)
            .performScrollToNode(hasTestTag(HistoryTestTags.START_FOCUSING))
        composeRule.onNodeWithTag(HistoryTestTags.START_FOCUSING).performClick()

        awaitTag(FocusTestTags.TITLE)
        composeRule.onNodeWithTag(AppTestTags.NAV_FOCUS).assertIsSelected()
    }

    @Test
    fun gardenAndHistoryShowPersistedSessions() {
        awaitReady()
        val first = complete(FocusPreset.MINUTES_15, today.minusDays(6), hour = 8)
        val second = complete(FocusPreset.MINUTES_50, today.minusDays(2), hour = 9)
        val third = complete(FocusPreset.MINUTES_25, today, hour = 10)
        showApp()

        composeRule.onNodeWithTag(AppTestTags.NAV_GARDEN).performClick()
        awaitTag(GardenTestTags.GRID)
        composeRule.onNodeWithTag(GardenTestTags.LIFETIME_COUNT).assertTextEquals("3 plants grown")
        listOf(first, second, third).forEach { id ->
            composeRule.onNodeWithTag(GardenTestTags.GRID).performScrollToNode(hasTestTag(GardenTestTags.plant(id)))
            composeRule.onNodeWithTag(GardenTestTags.plant(id)).assertIsDisplayed()
        }

        composeRule.onNodeWithTag(AppTestTags.NAV_HISTORY).performClick()
        awaitTag(HistoryTestTags.CHART)
        composeRule.onNodeWithTag(HistoryTestTags.EMPTY).assertDoesNotExist()
        composeRule.onNodeWithTag(HistoryTestTags.LIFETIME_COUNT).assertTextEquals("3")
        composeRule.onNodeWithTag(HistoryTestTags.LIFETIME_DURATION).assertTextEquals("1 h 30 min")
        composeRule.onNodeWithTag(HistoryTestTags.CHART_SUMMARY)
            .assertTextEquals("1 h 30 min of focus in the last 7 days, 3 sessions.")
        val expected = listOf(15f / 50f, 0f, 0f, 0f, 1f, 0f, 0.5f)
        (6L downTo 0L).map { today.minusDays(it) }.forEachIndexed { index, date ->
            composeRule.onNodeWithTag(HistoryTestTags.bar(date)).assert(barFraction(expected[index]))
        }
        composeRule.onNodeWithTag(HistoryTestTags.bar(today))
            .assert(descriptionContains("25 minutes, 1 session"))

        // Every persisted session is listed (the newest first order is covered by HistoryViewModelTest),
        // with its stored date, time and duration.
        val list = composeRule.onNodeWithTag(HistoryTestTags.LIST)
        listOf(third, second, first).forEach { id ->
            list.performScrollToNode(hasTestTag(HistoryTestTags.session(id)))
            composeRule.onNodeWithTag(HistoryTestTags.session(id)).assertIsDisplayed()
        }
        list.performScrollToNode(hasTestTag(HistoryTestTags.session(third)))
        composeRule.onNodeWithTag(HistoryTestTags.session(third))
            .assert(textContains("Dec 21, 2026 at 10:25"))
            .assert(textContains("25 min of focus"))
    }

    @Test
    fun aTagChosenOnFocusIsStoredAndFiltersHistory() {
        awaitReady()
        complete(FocusPreset.MINUTES_15, today.minusDays(1), hour = 8)
        showApp()
        awaitStartEnabled()
        composeRule.onNodeWithTag(FocusTestTags.tag(FocusTag.STUDY)).performScrollTo().performClick()
        composeRule.onNodeWithTag(FocusTestTags.START).performScrollTo().performClick()
        awaitTag(FocusTestTags.PAUSE)
        val sessionId = repository.state.value.activeSession!!.id
        assertEquals(FocusTag.STUDY, repository.state.value.activeSession?.tag)

        wallClock.now = at(today, 12, 25)
        clock.now += FocusPreset.MINUTES_25.minutes * MINUTE
        awaitTag(FocusTestTags.COMPLETED_MESSAGE)
        assertEquals(FocusTag.STUDY, repository.state.value.completedSessions.single { it.id == sessionId }.tag)

        composeRule.onNodeWithTag(AppTestTags.NAV_HISTORY).performClick()
        awaitText(HistoryTestTags.LIFETIME_COUNT, "2")
        val list = composeRule.onNodeWithTag(HistoryTestTags.LIST)
        list.performScrollToNode(hasTestTag(HistoryTestTags.STREAKS))
        composeRule.onNodeWithTag(HistoryTestTags.STREAK_CURRENT).assertTextEquals("2 days")
        list.performScrollToNode(hasTestTag(HistoryTestTags.tagFilter(FocusTag.STUDY)))
        composeRule.onNodeWithTag(HistoryTestTags.tagFilter(FocusTag.STUDY)).performClick()
        composeRule.waitForIdle()
        list.performScrollToNode(hasTestTag(HistoryTestTags.FILTER_SUMMARY))
        composeRule.onNodeWithTag(HistoryTestTags.FILTER_SUMMARY).assertTextContains("1 session,", substring = true)
        list.performScrollToNode(hasTestTag(HistoryTestTags.session(sessionId)))
        composeRule.onNodeWithTag(HistoryTestTags.session(sessionId)).assertTextContains("Tag: Study", substring = true)
        // The General session from yesterday is filtered out.
        val otherId = repository.state.value.completedSessions.single { it.id != sessionId }.id
        composeRule.onNodeWithTag(HistoryTestTags.session(otherId)).assertDoesNotExist()
    }

    @Test
    fun aRunningSessionKeepsItsProgressAcrossTabs() {
        showApp()
        awaitStartEnabled()
        composeRule.onNodeWithTag(FocusTestTags.START).performScrollTo().performClick()
        awaitTag(FocusTestTags.PAUSE)
        val sessionId = repository.state.value.activeSession!!.id

        clock.now += 5 * MINUTE
        awaitText(FocusTestTags.REMAINING, "20:00")

        listOf(AppTestTags.NAV_GARDEN, AppTestTags.NAV_HISTORY, AppTestTags.NAV_FOCUS).forEach { tab ->
            composeRule.onNodeWithTag(tab).performClick()
            composeRule.waitForIdle()
        }
        awaitTag(FocusTestTags.PAUSE)
        awaitText(FocusTestTags.REMAINING, "20:00")
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertTextEquals("Session running")

        val state = repository.state.value
        assertEquals("the active session changed", sessionId, state.activeSession?.id)
        assertEquals("a tab switch recorded a completion", 0, state.completedSessions.size)
    }

    @Test
    fun aSessionThatRunsOutOnAnotherTabAppearsThereWithoutSwitching() {
        showApp()
        awaitStartEnabled()
        composeRule.onNodeWithTag(FocusTestTags.START).performScrollTo().performClick()
        awaitTag(FocusTestTags.PAUSE)
        val sessionId = repository.state.value.activeSession!!.id

        composeRule.onNodeWithTag(AppTestTags.NAV_HISTORY).performClick()
        awaitTag(HistoryTestTags.EMPTY)
        // The session runs out while History is shown. Nobody switches tabs.
        wallClock.now = at(today, 12, 25)
        clock.now += FocusPreset.MINUTES_25.minutes * MINUTE
        awaitText(HistoryTestTags.LIFETIME_COUNT, "1")
        composeRule.onNodeWithTag(HistoryTestTags.EMPTY).assertDoesNotExist()
        composeRule.onNodeWithTag(HistoryTestTags.LIST)
            .performScrollToNode(hasTestTag(HistoryTestTags.session(sessionId)))
        composeRule.onNodeWithTag(HistoryTestTags.session(sessionId)).assertIsDisplayed()

        composeRule.onNodeWithTag(AppTestTags.NAV_GARDEN).performClick()
        awaitTag(GardenTestTags.plant(sessionId))
        assertEquals(1, repository.state.value.completedSessions.size)
    }

    private fun barFraction(expected: Float) = SemanticsMatcher("bar fraction $expected") { node ->
        val actual = node.config.getOrNull(HistorySemanticsKeys.BarFraction) ?: return@SemanticsMatcher false
        kotlin.math.abs(actual - expected) < 0.001f
    }

    private fun descriptionContains(part: String) = SemanticsMatcher("description contains '$part'") { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.contains(part) }
    }

    private fun textContains(part: String) = SemanticsMatcher("text contains '$part'") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains(part) }
    }

    private fun awaitText(tag: String, text: String) = composeRule.waitUntil(TIMEOUT_MILLIS) {
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().any { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
        }
    }

    private fun awaitTag(tag: String) = composeRule.waitUntil(TIMEOUT_MILLIS) {
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }

    private fun awaitStartEnabled() = composeRule.waitUntil(TIMEOUT_MILLIS) {
        composeRule.onAllNodes(hasTestTag(FocusTestTags.START) and isEnabled())
            .fetchSemanticsNodes().isNotEmpty()
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
    }
}
