package org.synchz.focusgarden.core.domain

/** A source of monotonic time, so that code that measures elapsed time can be tested. */
interface Clock {
    /**
     * Milliseconds from an arbitrary fixed starting point. The value never goes backwards and
     * is not related to the wall clock, so use it only to measure elapsed time.
     */
    fun elapsedRealtimeMillis(): Long
}
