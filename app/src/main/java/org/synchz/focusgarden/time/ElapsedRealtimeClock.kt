package org.synchz.focusgarden.time

import android.os.SystemClock
import org.synchz.focusgarden.core.domain.Clock

/**
 * [Clock] backed by [SystemClock.elapsedRealtime]. It is monotonic and keeps counting while the
 * device is asleep, so a session that ends while the screen is off is still measured correctly.
 */
class ElapsedRealtimeClock : Clock {
    override fun elapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime()
}
