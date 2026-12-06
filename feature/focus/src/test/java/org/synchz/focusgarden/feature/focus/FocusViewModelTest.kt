package org.synchz.focusgarden.feature.focus

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusSession
import org.synchz.focusgarden.core.domain.FocusSessionRepository

@OptIn(ExperimentalCoroutinesApi::class)
class FocusViewModelTest {

    private class FakeFocusSessionRepository : FocusSessionRepository {
        private val active = MutableStateFlow<FocusSession?>(null)
        var startCalls = 0
            private set

        override val activeSession: Flow<FocusSession?> = active

        override suspend fun startSession(preset: FocusPreset): FocusSession {
            startCalls++
            return FocusSession(id = startCalls.toLong(), preset = preset, startedAtElapsedMillis = 0)
                .also { active.value = it }
        }

        override suspend fun cancelActiveSession() {
            active.value = null
        }
    }

    private val repository = FakeFocusSessionRepository()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Creates the ViewModel and keeps its state flow subscribed for the duration of the test. */
    private fun TestScope.createViewModel(): FocusViewModel {
        val viewModel = FocusViewModel(repository)
        backgroundScope.launch { viewModel.uiState.collect {} }
        return viewModel
    }

    @Test
    fun initialStateShowsAllPresetsWithTwentyFiveMinutesSelectedAndNoSession() = runTest {
        val viewModel = createViewModel()

        val state = viewModel.uiState.value
        assertEquals(FocusPreset.entries, state.presets)
        assertEquals(FocusPreset.MINUTES_25, state.selectedPreset)
        assertNull(state.activeSession)
        assertTrue(state.canStart)
    }

    @Test
    fun selectingAPresetUpdatesTheState() = runTest {
        val viewModel = createViewModel()

        viewModel.onPresetSelected(FocusPreset.MINUTES_50)

        assertEquals(FocusPreset.MINUTES_50, viewModel.uiState.value.selectedPreset)
    }

    @Test
    fun startingUsesTheSelectedPresetAndPublishesTheActiveSession() = runTest {
        val viewModel = createViewModel()
        viewModel.onPresetSelected(FocusPreset.MINUTES_15)

        viewModel.onStartClicked()

        val state = viewModel.uiState.value
        assertEquals(FocusPreset.MINUTES_15, state.activeSession?.preset)
        assertFalse(state.canStart)
    }

    @Test
    fun startingWhileASessionIsActiveDoesNotStartAnother() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()

        viewModel.onStartClicked()

        assertEquals(1, repository.startCalls)
    }

    @Test
    fun cancellingClearsTheActiveSession() = runTest {
        val viewModel = createViewModel()
        viewModel.onStartClicked()

        viewModel.onCancelClicked()

        val state = viewModel.uiState.value
        assertNull(state.activeSession)
        assertTrue(state.canStart)
    }
}
