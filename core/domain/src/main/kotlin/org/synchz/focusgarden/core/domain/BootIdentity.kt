package org.synchz.focusgarden.core.domain

/** Tells which boot of the device the process is running in. */
interface BootIdentity {
    /**
     * A number that changes on every device boot and stays the same until the next one, or null
     * when the device cannot say.
     */
    fun currentBootId(): Long?
}
