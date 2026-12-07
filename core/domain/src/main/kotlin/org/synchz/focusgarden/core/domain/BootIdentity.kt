package org.synchz.focusgarden.core.domain

/**
 * Tells which boot of the device the process is running in. A stored monotonic reading is trusted
 * only when the boot is confirmed to be the same one, see [RestoreTiming].
 */
interface BootIdentity {
    /**
     * A number that changes on every device boot and stays the same until the next one, or null
     * when the device cannot say.
     */
    fun currentBootId(): Long?
}
