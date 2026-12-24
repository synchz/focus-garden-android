package org.synchz.focusgarden.core.domain.testing

import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.synchz.focusgarden.core.domain.BootIdentity
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.FocusPreferences
import org.synchz.focusgarden.core.domain.FocusPreferencesRepository
import org.synchz.focusgarden.core.domain.RepositoryError
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.WallClock
import org.synchz.focusgarden.core.domain.ZoneProvider

/** One minute in milliseconds. */
const val MINUTE = 60_000L

/** A monotonic clock that only moves when a test moves it. */
class FakeClock(start: Long = 1_000_000L) : Clock {
    private val value = AtomicLong(start)
    var now: Long
        get() = value.get()
        set(v) = value.set(v)

    override fun elapsedRealtimeMillis(): Long = value.get()
}

/** A wall clock that a test can move forwards and backwards. */
class FakeWallClock(start: Long = 1_700_000_000_000L) : WallClock {
    private val value = AtomicLong(start)
    var now: Long
        get() = value.get()
        set(v) = value.set(v)

    override fun currentTimeMillis(): Long = value.get()
}

/** A boot identity that a test can change to stand for a reboot, or set to null for unknown. */
class FakeBootIdentity(@Volatile var id: Long? = 1L) : BootIdentity {
    override fun currentBootId(): Long? = id
}

/** A zone that a test can change. */
class FakeZoneProvider(@Volatile var zone: ZoneId = ZoneId.of("UTC")) : ZoneProvider {
    override fun currentZone(): ZoneId = zone
}

/**
 * Preferences held in memory. [failWrites] makes every write fail without changing the value, and
 * [loaded] false keeps [preferences] null, as a store that has not been read yet.
 */
class FakeFocusPreferencesRepository(
    initial: FocusPreferences = FocusPreferences(),
    loaded: Boolean = true,
) : FocusPreferencesRepository {
    private val state = MutableStateFlow(if (loaded) initial else null)
    override val preferences: StateFlow<FocusPreferences?> = state

    @Volatile var failWrites: Boolean = false
    @Volatile var writeCount: Int = 0
        private set

    /** Publishes [value] as the stored preferences, as a finished first read would. */
    fun emit(value: FocusPreferences) {
        state.value = value
    }

    override suspend fun setHapticsEnabled(enabled: Boolean) =
        write { it.copy(hapticsEnabled = enabled) }

    override suspend fun setCompletionNotificationEnabled(enabled: Boolean) =
        write { it.copy(completionNotificationEnabled = enabled) }

    private fun write(change: (FocusPreferences) -> FocusPreferences): RepositoryResult<Unit> {
        writeCount++
        if (failWrites) {
            return RepositoryResult.Failed(RepositoryError("planned failure"))
        }
        val current = state.value ?: FocusPreferences()
        state.value = change(current)
        return RepositoryResult.Success(Unit)
    }
}
