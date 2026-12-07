package org.synchz.focusgarden.time

import org.synchz.focusgarden.core.domain.WallClock

/** [WallClock] backed by [System.currentTimeMillis]. */
class SystemWallClock : WallClock {
    override fun currentTimeMillis(): Long = System.currentTimeMillis()
}
