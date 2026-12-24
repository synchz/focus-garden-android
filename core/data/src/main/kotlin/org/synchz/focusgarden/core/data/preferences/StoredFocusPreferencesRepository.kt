package org.synchz.focusgarden.core.data.preferences

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.synchz.focusgarden.core.domain.FocusPreferences
import org.synchz.focusgarden.core.domain.FocusPreferencesRepository
import org.synchz.focusgarden.core.domain.RepositoryError
import org.synchz.focusgarden.core.domain.RepositoryResult

/**
 * [FocusPreferencesRepository] on a [BooleanStore]. Not Room: the preferences are two flags with no
 * relation to the session tables, so the database schema stays at its current version.
 *
 * The first read starts at construction in [scope] on [ioDispatcher]. Until it finishes
 * [preferences] is null. A value that cannot be read gives the default for that field.
 *
 * Writes run one at a time under a mutex, after the first read, on [ioDispatcher]. The new value is
 * published only after the store confirmed it, so a failed write leaves [preferences] unchanged and
 * returns [RepositoryResult.Failed]. Once a write has started, the write and the publish run to the
 * end even if the caller is cancelled, so [preferences] always matches what was stored.
 */
internal class StoredFocusPreferencesRepository(
    private val store: BooleanStore,
    scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
) : FocusPreferencesRepository {

    private val state = MutableStateFlow<FocusPreferences?>(null)
    override val preferences: StateFlow<FocusPreferences?> = state.asStateFlow()

    private val mutex = Mutex()
    private val loaded = CompletableDeferred<Unit>()

    init {
        scope.launch {
            mutex.withLock {
                state.value = withContext(ioDispatcher) { readAll() }
                loaded.complete(Unit)
            }
        }
    }

    override suspend fun setHapticsEnabled(enabled: Boolean): RepositoryResult<Unit> =
        write(KEY_HAPTICS, enabled) { it.copy(hapticsEnabled = enabled) }

    override suspend fun setCompletionNotificationEnabled(enabled: Boolean): RepositoryResult<Unit> =
        write(KEY_COMPLETION_NOTIFICATION, enabled) { it.copy(completionNotificationEnabled = enabled) }

    private suspend fun write(
        key: String,
        value: Boolean,
        change: (FocusPreferences) -> FocusPreferences,
    ): RepositoryResult<Unit> {
        loaded.await()
        return mutex.withLock {
            // Write and publish are one step that cancellation cannot split: a caller cancelled
            // after the store committed would otherwise leave the old value published in-process.
            withContext(NonCancellable) {
                val stored = try {
                    withContext(ioDispatcher) { store.write(key, value) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return@withContext RepositoryResult.Failed(RepositoryError(e.message ?: e.javaClass.simpleName))
                }
                if (!stored) return@withContext RepositoryResult.Failed(RepositoryError("preference not stored"))
                state.value = change(state.value ?: FocusPreferences())
                RepositoryResult.Success(Unit)
            }
        }
    }

    private fun readAll(): FocusPreferences {
        val defaults = FocusPreferences()
        return FocusPreferences(
            hapticsEnabled = readOrNull(KEY_HAPTICS) ?: defaults.hapticsEnabled,
            completionNotificationEnabled =
                readOrNull(KEY_COMPLETION_NOTIFICATION) ?: defaults.completionNotificationEnabled,
        )
    }

    /** A value that cannot be read (wrong type, broken file) counts as not stored. */
    private fun readOrNull(key: String): Boolean? = try {
        store.read(key)
    } catch (e: RuntimeException) {
        null
    }

    internal companion object {
        const val KEY_HAPTICS = "haptics_enabled"
        const val KEY_COMPLETION_NOTIFICATION = "completion_notification_enabled"
    }
}
