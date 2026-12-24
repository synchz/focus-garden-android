package org.synchz.focusgarden.core.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusPreferencesTest {
    @Test
    fun hapticsAreOnAndTheNotificationIsAnOptIn() {
        val defaults = FocusPreferences()
        assertTrue(defaults.hapticsEnabled)
        assertFalse(defaults.completionNotificationEnabled)
    }
}
