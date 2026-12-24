package org.synchz.focusgarden.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.synchz.focusgarden.core.domain.FocusPreferences
import org.synchz.focusgarden.core.domain.RepositoryResult

/**
 * FG-11: the real SharedPreferences store behind [FocusPreferencesFactory]. A second repository on
 * the same file stands for the next process. Uses its own file, never the app's.
 */
@RunWith(AndroidJUnit4::class)
class FocusPreferencesStorageTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val fileName = "focus_preferences_test"

    @Before
    @After
    fun clear() {
        context.deleteSharedPreferences(fileName)
    }

    @Test
    fun aFreshFileGivesTheDefaults() = runTest {
        val repository = FocusPreferencesFactory.create(context, Dispatchers.IO, fileName)
        assertEquals(FocusPreferences(), repository.preferences.filterNotNull().first())
    }

    @Test
    fun storedChoicesAreReadByTheNextRepository() = runTest {
        val first = FocusPreferencesFactory.create(context, Dispatchers.IO, fileName)
        first.preferences.filterNotNull().first()
        assertEquals(RepositoryResult.Success(Unit), first.setHapticsEnabled(false))
        assertEquals(RepositoryResult.Success(Unit), first.setCompletionNotificationEnabled(true))

        val second = FocusPreferencesFactory.create(context, Dispatchers.IO, fileName)
        assertEquals(
            FocusPreferences(hapticsEnabled = false, completionNotificationEnabled = true),
            second.preferences.filterNotNull().first(),
        )
    }
}
