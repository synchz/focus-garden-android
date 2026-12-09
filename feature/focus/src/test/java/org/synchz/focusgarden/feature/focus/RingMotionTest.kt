package org.synchz.focusgarden.feature.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RingMotionTest {
    private val total = 60_000L

    @Test
    fun progressGoesFromZeroToOne() {
        assertEquals(0f, RingMotion.progressAt(total, total), 0f)
        assertEquals(0.5f, RingMotion.progressAt(30_000L, total), 0.0001f)
        assertEquals(1f, RingMotion.progressAt(0L, total), 0f)
    }

    @Test
    fun stepMatchesTheViewModelTickInterval() {
        assertEquals(FocusViewModel.DEFAULT_TICK_INTERVAL_MILLIS, RingMotion.STEP_MILLIS)
    }

    @Test
    fun progressIsClampedAndSafeForEmptySession() {
        assertEquals(0f, RingMotion.progressAt(10L, 0L), 0f)
        assertEquals(1f, RingMotion.progressAt(-5L, total), 0f)
        assertEquals(0f, RingMotion.progressAt(total * 2, total), 0f)
    }

    @Test
    fun nextProgressIsOneStepAhead() {
        val now = RingMotion.progressAt(30_000L, total)
        val next = RingMotion.progressAfter(30_000L, total)
        assertEquals(now + 1_000f / total, next, 0.0001f)
    }

    @Test
    fun nextProgressNeverLowerThanNowAndNeverAboveOne() {
        for (remaining in listOf(total, 30_000L, 500L, 0L)) {
            val now = RingMotion.progressAt(remaining, total)
            val next = RingMotion.progressAfter(remaining, total)
            assertTrue(next >= now)
            assertTrue(next <= 1f)
        }
        assertEquals(1f, RingMotion.progressAfter(0L, total), 0f)
    }

    @Test
    fun settleNeverMovesBackwards() {
        assertEquals(0.6f, RingMotion.settle(displayed = 0.6f, target = 0.5f), 0f)
        assertEquals(0.7f, RingMotion.settle(displayed = 0.6f, target = 0.7f), 0f)
        assertEquals(1f, RingMotion.settle(displayed = 1.2f, target = 0.7f), 0f)
    }

    @Test
    fun interpolationOverATickIsMonotonic() {
        // The ring moves from the progress now toward the next one in equal linear steps.
        val start = RingMotion.progressAt(30_000L, total)
        val end = RingMotion.progressAfter(30_000L, total)
        var last = start
        for (i in 1..10) {
            val value = start + (end - start) * i / 10f
            assertTrue(value >= last)
            last = value
        }
        assertEquals(end, last, 0.0001f)
    }
}
