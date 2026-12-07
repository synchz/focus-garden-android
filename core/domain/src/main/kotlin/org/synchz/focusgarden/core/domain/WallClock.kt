package org.synchz.focusgarden.core.domain

/**
 * A source of calendar time in milliseconds since the Unix epoch. It can jump when the user or the
 * network changes the time, so it is used only as a fallback to estimate time spent while the
 * device was off. Use [Clock] to measure elapsed time.
 */
interface WallClock {
    fun currentTimeMillis(): Long
}
