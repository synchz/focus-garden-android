package org.synchz.focusgarden.core.domain

import java.time.ZoneId

/**
 * Tells which time zone the device is in right now. It is read once when a completion is written,
 * to work out the local calendar date of that record. A zone change later never rewrites a record.
 */
interface ZoneProvider {
    fun currentZone(): ZoneId
}
