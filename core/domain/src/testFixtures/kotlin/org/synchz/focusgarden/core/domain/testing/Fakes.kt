package org.synchz.focusgarden.core.domain.testing

import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong
import org.synchz.focusgarden.core.domain.BootIdentity
import org.synchz.focusgarden.core.domain.Clock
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
