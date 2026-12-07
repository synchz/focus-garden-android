package org.synchz.focusgarden.time

import java.time.ZoneId
import org.synchz.focusgarden.core.domain.ZoneProvider

/** [ZoneProvider] backed by the device's current default time zone. */
class SystemZoneProvider : ZoneProvider {
    override fun currentZone(): ZoneId = ZoneId.systemDefault()
}
