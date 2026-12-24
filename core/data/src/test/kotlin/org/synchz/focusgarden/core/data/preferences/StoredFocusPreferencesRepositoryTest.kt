package org.synchz.focusgarden.core.data.preferences

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.synchz.focusgarden.core.data.preferences.StoredFocusPreferencesRepository.Companion.KEY_COMPLETION_NOTIFICATION
import org.synchz.focusgarden.core.data.preferences.StoredFocusPreferencesRepository.Companion.KEY_HAPTICS
import org.synchz.focusgarden.core.domain.FocusPreferences
import org.synchz.focusgarden.core.domain.RepositoryResult

@OptIn(ExperimentalCoroutinesApi::class)
class StoredFocusPreferencesRepositoryTest {

    /** A store in memory that records every call and can be told to fail. */
    private class FakeBooleanStore : BooleanStore {
        val values = mutableMapOf<String, Boolean>()
        val log = mutableListOf<String>()
        var failWrites = false
        var throwOnWrite: Throwable? = null
        var throwOnRead: RuntimeException? = null
        var onWrite: () -> Unit = {}

        override fun read(key: String): Boolean? {
            log += "read:$key"
            throwOnRead?.let { throw it }
            return values[key]
        }

        override fun write(key: String, value: Boolean): Boolean {
            log += "write:$key=$value"
            throwOnWrite?.let { throw it }
            if (failWrites) return false
            values[key] = value
            onWrite()
            return true
        }
    }

    private val store = FakeBooleanStore()

    private fun TestScope.repository(on: FakeBooleanStore = store) = StoredFocusPreferencesRepository(
        store = on,
        scope = backgroundScope,
        ioDispatcher = StandardTestDispatcher(testScheduler),
    )

    @Test
    fun preferencesAreNullUntilTheFirstReadRuns() = runTest {
        val repo = repository()
        assertNull(repo.preferences.value)
        assertTrue(store.log.isEmpty())
        runCurrent()
        assertEquals(FocusPreferences(), repo.preferences.value)
    }

    @Test
    fun emptyStoreLoadsTheDefaults() = runTest {
        val repo = repository()
        runCurrent()
        assertEquals(FocusPreferences(hapticsEnabled = true, completionNotificationEnabled = false), repo.preferences.value)
    }

    @Test
    fun storedValuesAreLoaded() = runTest {
        store.values[KEY_HAPTICS] = false
        store.values[KEY_COMPLETION_NOTIFICATION] = true
        val repo = repository()
        runCurrent()
        assertEquals(FocusPreferences(hapticsEnabled = false, completionNotificationEnabled = true), repo.preferences.value)
    }

    @Test
    fun aReadThatFailsGivesTheDefaultsInsteadOfStayingNull() = runTest {
        store.throwOnRead = ClassCastException("not a boolean")
        val repo = repository()
        runCurrent()
        assertEquals(FocusPreferences(), repo.preferences.value)
    }

    @Test
    fun aStoredWriteIsPublishedAndPersisted() = runTest {
        val repo = repository()
        runCurrent()
        assertEquals(RepositoryResult.Success(Unit), repo.setHapticsEnabled(false))
        assertEquals(false, repo.preferences.value?.hapticsEnabled)
        assertEquals(false, store.values[KEY_HAPTICS])
        assertEquals(RepositoryResult.Success(Unit), repo.setCompletionNotificationEnabled(true))
        assertEquals(FocusPreferences(hapticsEnabled = false, completionNotificationEnabled = true), repo.preferences.value)
    }

    @Test
    fun aWriteThatIsNotStoredFailsAndKeepsTheValue() = runTest {
        val repo = repository()
        runCurrent()
        store.failWrites = true
        val result = repo.setCompletionNotificationEnabled(true)
        assertTrue(result is RepositoryResult.Failed)
        assertEquals(FocusPreferences(), repo.preferences.value)
        assertNull(store.values[KEY_COMPLETION_NOTIFICATION])
    }

    @Test
    fun aWriteThatThrowsFailsAndKeepsTheValue() = runTest {
        val repo = repository()
        runCurrent()
        store.throwOnWrite = SecurityException("disk")
        assertTrue(repo.setHapticsEnabled(false) is RepositoryResult.Failed)
        assertEquals(FocusPreferences(), repo.preferences.value)
    }

    @Test
    fun cancellationFromTheStoreIsNotReportedAsAFailure() = runTest {
        val repo = repository()
        runCurrent()
        store.throwOnWrite = CancellationException("cancelled")
        try {
            repo.setHapticsEnabled(false)
            fail("cancellation was swallowed")
        } catch (e: CancellationException) {
            // expected
        }
        assertEquals(FocusPreferences(), repo.preferences.value)
    }

    @Test
    fun aWriteBeforeTheFirstReadWaitsForItAndKeepsTheOtherStoredValue() = runTest {
        store.values[KEY_COMPLETION_NOTIFICATION] = true
        val repo = repository()
        val write = launch { repo.setHapticsEnabled(false) }
        // runCurrent, not advanceUntilIdle: the first read runs in the background scope, which
        // advanceUntilIdle does not wait for.
        runCurrent()
        assertTrue(write.isCompleted)
        assertEquals(FocusPreferences(hapticsEnabled = false, completionNotificationEnabled = true), repo.preferences.value)
        val lastRead = store.log.indexOfLast { it.startsWith("read:") }
        val firstWrite = store.log.indexOfFirst { it.startsWith("write:") }
        assertTrue("read after write: ${store.log}", lastRead < firstWrite)
    }

    @Test
    fun concurrentWritesToDifferentKeysBothSurvive() = runTest {
        val repo = repository()
        runCurrent()
        launch { repo.setHapticsEnabled(false) }
        launch { repo.setCompletionNotificationEnabled(true) }
        advanceUntilIdle()
        assertEquals(FocusPreferences(hapticsEnabled = false, completionNotificationEnabled = true), repo.preferences.value)
    }

    @Test
    fun aSecondRepositoryOnTheSameStoreReadsWhatTheFirstWrote() = runTest {
        val first = repository()
        runCurrent()
        first.setHapticsEnabled(false)
        first.setCompletionNotificationEnabled(true)
        // Stands for the next process: a new repository on the same file.
        val second = repository()
        runCurrent()
        assertEquals(FocusPreferences(hapticsEnabled = false, completionNotificationEnabled = true), second.preferences.value)
    }

    @Test
    fun aFailedWriteIsNotSeenByTheNextProcess() = runTest {
        val first = repository()
        runCurrent()
        store.failWrites = true
        first.setCompletionNotificationEnabled(true)
        val second = repository()
        runCurrent()
        assertEquals(FocusPreferences(), second.preferences.value)
    }

    @Test
    fun cancellationDuringAStoredWriteStillPublishesTheStoredValue() = runTest {
        // B02: the caller is cancelled after the store committed. The in-process value must still
        // match the store, or turned off notifications would stay on until the next process.
        store.values[KEY_COMPLETION_NOTIFICATION] = true
        val repo = repository()
        runCurrent()
        assertEquals(true, repo.preferences.value?.completionNotificationEnabled)
        lateinit var caller: Job
        store.onWrite = { caller.cancel() }
        caller = launch { repo.setCompletionNotificationEnabled(false) }
        advanceUntilIdle()
        assertTrue(caller.isCancelled)
        assertEquals(false, store.values[KEY_COMPLETION_NOTIFICATION])
        assertEquals(false, repo.preferences.value?.completionNotificationEnabled)
        // The lock was released: the next write goes through.
        store.onWrite = {}
        assertEquals(RepositoryResult.Success(Unit), repo.setHapticsEnabled(false))
        assertEquals(FocusPreferences(hapticsEnabled = false, completionNotificationEnabled = false), repo.preferences.value)
    }
}
