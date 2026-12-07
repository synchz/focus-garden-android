package org.synchz.focusgarden.feature.focus

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CelebrationRulesTest {
    @Test
    fun playsForANewCompletionThatWasWatched() {
        assertTrue(CelebrationRules.shouldPlay(10L, celebratedId = null, watchedSessionRun = true, reduceMotion = false))
        assertTrue(CelebrationRules.shouldPlay(11L, celebratedId = 10L, watchedSessionRun = true, reduceMotion = false))
    }

    @Test
    fun doesNotPlayTwiceForTheSameCompletion() {
        assertFalse(CelebrationRules.shouldPlay(10L, celebratedId = 10L, watchedSessionRun = true, reduceMotion = false))
    }

    @Test
    fun doesNotPlayForACompletionThatWasAlreadyThere() {
        assertFalse(CelebrationRules.shouldPlay(10L, celebratedId = null, watchedSessionRun = false, reduceMotion = false))
    }

    @Test
    fun doesNotPlayWithReducedMotionOrWithoutCompletion() {
        assertFalse(CelebrationRules.shouldPlay(10L, celebratedId = null, watchedSessionRun = true, reduceMotion = true))
        assertFalse(CelebrationRules.shouldPlay(null, celebratedId = null, watchedSessionRun = true, reduceMotion = false))
    }
}
