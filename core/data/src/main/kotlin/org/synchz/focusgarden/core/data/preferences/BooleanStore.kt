package org.synchz.focusgarden.core.data.preferences

import android.content.SharedPreferences

/**
 * The few boolean values the preferences repository needs, behind a seam so the repository can be
 * tested on the JVM. Both calls block and are made on the IO dispatcher.
 */
internal interface BooleanStore {
    /** The stored value of [key], or null when nothing is stored for it. */
    fun read(key: String): Boolean?

    /** Stores [value] under [key] durably. Returns false when the write did not reach storage. */
    fun write(key: String, value: Boolean): Boolean
}

/** [BooleanStore] on a private [SharedPreferences] file, written with a synchronous commit. */
internal class SharedPreferencesBooleanStore(private val prefs: SharedPreferences) : BooleanStore {
    override fun read(key: String): Boolean? =
        if (prefs.contains(key)) prefs.getBoolean(key, false) else null

    // commit, not apply: the caller is told whether the value reached the disk.
    override fun write(key: String, value: Boolean): Boolean =
        prefs.edit().putBoolean(key, value).commit()
}
