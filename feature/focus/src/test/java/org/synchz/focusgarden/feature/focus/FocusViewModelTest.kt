package org.synchz.focusgarden.feature.focus

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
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
        var createdCount = 0
            private set

        override val activeSession: Flow<FocusSession?> = active

        override suspend fun startSession(preset: FocusPreset): FocusSession {
            // Mirrors the repository contract: a second start returns the active session.
            active.value?.let { return it }
            createdCount++
            return FocusSession(id = createdCount.toLong(), preset = preset, startedAtElapsedMillis = 0)
                .also { active.value = it }
        }

        override suspend fun cancelActiveSession() {
            active.value = null
        }
    }

    private val repository = FakeFocusSessionRepository()
    private val viewModelStore = ViewModelStore()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        // Clearing the store cancels viewModelScope, so no coroutine outlives its test.
        viewModelStore.clear()
        Dispatchers.resetMain()
    }

    /**
     * Creates the ViewModel through a [ViewModelStore], which [tearDown] clears, and keeps its
     * state flow subscribed for the duration of the test.
     * The state uses WhileSubscribed, so without a collector its value stays at the initial state.
     * The collector runs on an unconfined dispatcher so it is active before the first assertion.
     */
    private fun TestScope.createViewModel(): FocusViewModel {
        val factory = viewModelFactory { initializer { FocusViewModel(repository) } }
        val viewModel = ViewModelProvider(viewModelStore, factory)[FocusViewModel::class.java]
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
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

        assertEquals(1, repository.createdCount)
        assertEquals(1L, viewModel.uiState.value.activeSession?.id)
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
