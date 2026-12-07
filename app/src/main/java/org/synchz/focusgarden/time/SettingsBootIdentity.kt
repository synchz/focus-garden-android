package org.synchz.focusgarden.time

import android.content.ContentResolver
import android.provider.Settings
import org.synchz.focusgarden.core.domain.BootIdentity

/**
 * [BootIdentity] backed by [Settings.Global.BOOT_COUNT], which grows by one on every boot. It is
 * available from API 24. When the setting is missing the boot id is unknown (null), and a session
 * that was active when the process died is then interrupted rather than continued, because the
 * same boot cannot be confirmed.
 */
class SettingsBootIdentity(private val resolver: ContentResolver) : BootIdentity {
    override fun currentBootId(): Long? {
        val count = Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, UNKNOWN)
        return if (count == UNKNOWN) null else count.toLong()
    }

    private companion object {
        const val UNKNOWN = -1
    }
}
