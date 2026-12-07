package org.synchz.focusgarden.time

import org.synchz.focusgarden.core.domain.WallClock

/** [WallClock] backed by [System.currentTimeMillis]. Labels history only, never measures focus time. */
class SystemWallClock : WallClock {
    override fun currentTimeMillis(): Long = System.currentTimeMillis()
}
