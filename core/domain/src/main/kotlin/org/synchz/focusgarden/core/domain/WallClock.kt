package org.synchz.focusgarden.core.domain

/**
 * A source of calendar time in milliseconds since the Unix epoch. It can jump when the user or the
 * network changes the time, so it is used only to label history records (when a session was
 * started and when its completion was recorded). It never contributes to focus duration: use
 * [Clock] to measure elapsed time.
 */
interface WallClock {
    fun currentTimeMillis(): Long
}
