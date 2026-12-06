package org.synchz.focusgarden.core.data

import org.synchz.focusgarden.core.domain.Clock

/** [Clock] backed by [System.nanoTime], which is monotonic on the JVM and on Android. */
class NanoTimeClock : Clock {
    override fun elapsedRealtimeMillis(): Long = System.nanoTime() / NANOS_PER_MILLI

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
