package org.synchz.focusgarden.feature.focus

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.synchz.focusgarden.core.domain.FocusPreferences
import org.synchz.focusgarden.core.domain.testing.FakeFocusPreferencesRepository

@OptIn(ExperimentalCoroutinesApi::class)
class FocusPreferencesViewModelTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Collects the state in the background, as the screen does, and returns the ViewModel. */
    private fun TestScope.collected(repository: FakeFocusPreferencesRepository): FocusPreferencesViewModel {
        val viewModel = FocusPreferencesViewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        return viewModel
    }

    @Test
    fun notLoadedUntilTheRepositoryHasRead() = runTest {
        val repository = FakeFocusPreferencesRepository(loaded = false)
        val viewModel = collected(repository)
        assertFalse(viewModel.uiState.value.loaded)
        repository.emit(FocusPreferences(hapticsEnabled = false, completionNotificationEnabled = true))
        assertEquals(
            FocusPreferencesUiState(loaded = true, hapticsEnabled = false, completionNotificationEnabled = true),
            viewModel.uiState.value,
        )
    }

    @Test
    fun aHapticsChangeIsStoredAndShown() = runTest {
        val repository = FakeFocusPreferencesRepository()
        val viewModel = collected(repository)
        viewModel.onHapticsChanged(false)
        assertEquals(1, repository.writeCount)
        assertFalse(viewModel.uiState.value.hapticsEnabled)
        assertFalse(viewModel.uiState.value.saveFailed)
    }

    @Test
    fun aNotificationChangeIsStoredAndShown() = runTest {
        val repository = FakeFocusPreferencesRepository()
        val viewModel = collected(repository)
        viewModel.onCompletionNotificationChanged(true)
        assertTrue(viewModel.uiState.value.completionNotificationEnabled)
        assertTrue(repository.preferences.value!!.completionNotificationEnabled)
    }

    @Test
    fun aFailedWriteSaysSoAndKeepsTheStoredValue() = runTest {
        val repository = FakeFocusPreferencesRepository().apply { failWrites = true }
        val viewModel = collected(repository)
        viewModel.onHapticsChanged(false)
        assertTrue(viewModel.uiState.value.saveFailed)
        assertTrue(viewModel.uiState.value.hapticsEnabled)
    }

    @Test
    fun theNextStoredWriteClearsTheFailure() = runTest {
        val repository = FakeFocusPreferencesRepository().apply { failWrites = true }
        val viewModel = collected(repository)
        viewModel.onHapticsChanged(false)
        repository.failWrites = false
        viewModel.onCompletionNotificationChanged(true)
        assertFalse(viewModel.uiState.value.saveFailed)
        assertTrue(viewModel.uiState.value.completionNotificationEnabled)
    }

    @Test
    fun aChangeMadeElsewhereIsShown() = runTest {
        val repository = FakeFocusPreferencesRepository()
        val viewModel = collected(repository)
        repository.emit(FocusPreferences(completionNotificationEnabled = true))
        assertTrue(viewModel.uiState.value.completionNotificationEnabled)
    }
}
