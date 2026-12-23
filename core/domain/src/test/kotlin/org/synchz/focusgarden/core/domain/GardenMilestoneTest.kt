package org.synchz.focusgarden.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GardenMilestoneTest {

    @Test
    fun thresholdsAreOneFiveTenAndTheFullBed() {
        assertEquals(listOf(1, 5, 10, 28), GardenMilestone.entries.map { it.threshold })
        assertEquals(GardenRules.MAX_VISIBLE_PLANTS, GardenMilestone.FULL_BED.threshold)
        // Strictly increasing, so "next" and "latest" are well defined.
        GardenMilestone.entries.zipWithNext().forEach { (a, b) -> assertTrue(a.threshold < b.threshold) }
    }

    @Test
    fun noPlantsReachesNothingAndPointsAtFirstSprout() {
        val progress = GardenMilestones.progress(0)

        assertEquals(emptyList<GardenMilestone>(), progress.reached)
        assertNull(progress.latest)
        assertEquals(GardenMilestone.FIRST_SPROUT, progress.next)
        assertEquals(1, progress.plantsToNext)
        assertEquals(0f, progress.fractionToNext, 0f)
        assertFalse(progress.isComplete)
    }

    @Test
    fun negativeCountCountsAsZero() {
        assertEquals(GardenMilestones.progress(0), GardenMilestones.progress(-3))
    }

    @Test
    fun eachThresholdIsReachedExactlyAtItsCount() {
        GardenMilestone.entries.forEach { milestone ->
            val before = GardenMilestones.progress(milestone.threshold - 1)
            val at = GardenMilestones.progress(milestone.threshold)

            assertFalse("$milestone reached one plant early", before.isReached(milestone))
            assertEquals(milestone, before.next)
            assertEquals(1, before.plantsToNext)
            assertTrue("$milestone not reached at its threshold", at.isReached(milestone))
            assertEquals(milestone, at.latest)
        }
    }

    @Test
    fun threePlantsAreHalfWayFromFirstSproutToBuddingPatch() {
        val progress = GardenMilestones.progress(3)

        assertEquals(listOf(GardenMilestone.FIRST_SPROUT), progress.reached)
        assertEquals(GardenMilestone.FIRST_SPROUT, progress.latest)
        assertEquals(GardenMilestone.BUDDING_PATCH, progress.next)
        assertEquals(2, progress.plantsToNext)
        // From 1 to 5 is four plants; two of them are done.
        assertEquals(0.5f, progress.fractionToNext, 1e-6f)
    }

    @Test
    fun progressRestartsAtZeroWhenAMilestoneIsReached() {
        assertEquals(0f, GardenMilestones.progress(5).fractionToNext, 0f)
        assertEquals(0f, GardenMilestones.progress(10).fractionToNext, 0f)
        assertEquals(GardenMilestone.THRIVING_GROVE, GardenMilestones.progress(5).next)
        assertEquals(GardenMilestone.FULL_BED, GardenMilestones.progress(10).next)
        assertEquals(18, GardenMilestones.progress(10).plantsToNext)
    }

    @Test
    fun fractionStaysInRangeAndNeverDecreasesBetweenMilestones() {
        var previous = -1f
        var previousLatest: GardenMilestone? = null
        for (count in 0..40) {
            val progress = GardenMilestones.progress(count)
            assertTrue(progress.fractionToNext in 0f..1f)
            if (progress.latest == previousLatest && !progress.isComplete) {
                assertTrue("fraction fell at $count", progress.fractionToNext >= previous)
            }
            previous = progress.fractionToNext
            previousLatest = progress.latest
        }
    }

    @Test
    fun fullBedAndBeyondCompletesEveryMilestone() {
        listOf(28, 29, 1_000).forEach { count ->
            val progress = GardenMilestones.progress(count)

            assertEquals(GardenMilestone.entries, progress.reached)
            assertEquals(GardenMilestone.FULL_BED, progress.latest)
            assertNull(progress.next)
            assertEquals(0, progress.plantsToNext)
            assertEquals(1f, progress.fractionToNext, 0f)
            assertTrue(progress.isComplete)
        }
    }

    @Test
    fun milestonesCountLifetimePlantsNotShownPlants() {
        val sessions = (1L..30L).map { id ->
            CompletedSession(id = id, preset = FocusPreset.MINUTES_25, focusedMillis = 25 * 60_000L, recordedAtEpochMillis = id)
        }
        val garden = GardenRules.derive(sessions)

        assertEquals(28, garden.plants.size)
        assertEquals(30, GardenMilestones.progress(garden.lifetimePlantCount).lifetimePlantCount)
    }
}
