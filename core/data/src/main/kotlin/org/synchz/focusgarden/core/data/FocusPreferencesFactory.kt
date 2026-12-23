package org.synchz.focusgarden.core.data

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.synchz.focusgarden.core.data.preferences.SharedPreferencesBooleanStore
import org.synchz.focusgarden.core.data.preferences.StoredFocusPreferencesRepository
import org.synchz.focusgarden.core.domain.FocusPreferencesRepository

/**
 * The only way for other modules to get the stored [FocusPreferencesRepository]. The storage (a
 * private SharedPreferences file, excluded from backup by the app's rules) stays inside this module.
 */
object FocusPreferencesFactory {

    /** File name of the preferences, in the app's private storage. */
    const val FILE_NAME = "focus_preferences"

    /**
     * Returns a repository on the preferences file [fileName]. Call once per process and file.
     *
     * @param ioDispatcher Dispatcher for the first read and every write.
     */
    fun create(
        context: Context,
        ioDispatcher: CoroutineDispatcher,
        fileName: String = FILE_NAME,
    ): FocusPreferencesRepository = StoredFocusPreferencesRepository(
        store = SharedPreferencesBooleanStore(
            context.applicationContext.getSharedPreferences(fileName, Context.MODE_PRIVATE),
        ),
        scope = CoroutineScope(SupervisorJob() + ioDispatcher),
        ioDispatcher = ioDispatcher,
    )
}
