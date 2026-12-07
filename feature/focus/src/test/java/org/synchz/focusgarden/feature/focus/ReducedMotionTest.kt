package org.synchz.focusgarden.feature.focus

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReducedMotionTest {
    @Test
    fun scaleZeroMeansAnimationsAreOff() {
        assertTrue(isReducedMotion(0f))
    }

    @Test
    fun anyOtherScaleKeepsAnimations() {
        assertFalse(isReducedMotion(1f))
        assertFalse(isReducedMotion(0.5f))
        assertFalse(isReducedMotion(10f))
    }
}
