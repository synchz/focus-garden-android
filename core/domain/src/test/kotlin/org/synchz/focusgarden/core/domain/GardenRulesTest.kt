package org.synchz.focusgarden.core.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GardenRulesTest {

    private val minute = 60_000L
    private val baseTime = 1_700_000_000_000L

    /** A dated completion. Later ids are recorded later unless a test says otherwise. */
    private fun completed(
        id: Long,
        preset: FocusPreset = FocusPreset.MINUTES_25,
        focusedMillis: Long = preset.duration.inWholeMilliseconds,
        recordedAt: Long? = baseTime + id * minute,
        date: LocalDate? = recordedAt?.let { LocalDate.of(2026, 12, 1) },
    ) = CompletedSession(
        id = id,
        preset = preset,
        focusedMillis = focusedMillis,
        startedAtEpochMillis = recordedAt?.minus(focusedMillis),
        recordedAtEpochMillis = recordedAt,
        recordedLocalDate = date,
        recordedZoneId = date?.let { "UTC" },
    )

    @Test
    fun noCompletionsMeansAnEmptyGarden() {
        val garden = GardenRules.derive(FocusRepositoryState())

        assertTrue(garden.isEmpty)
        assertEquals(emptyList<GardenPlant>(), garden.plants)
        assertEquals(0, garden.lifetimePlantCount)
        assertEquals(0, garden.olderHiddenCount)
    }

    // GAR-01
    @Test
    fun onePlantPerCompletedSession() {
        val garden = GardenRules.derive((1L..5L).map { completed(it) })

        assertEquals(listOf(5L, 4L, 3L, 2L, 1L), garden.plants.map { it.sessionId })
        assertEquals(5, garden.lifetimePlantCount)
    }

    @Test
    fun aDuplicatedSessionIdGrowsOnePlant() {
        val record = completed(7)
        val garden = GardenRules.derive(listOf(record, completed(8), record.copy()))

        assertEquals(listOf(8L, 7L), garden.plants.map { it.sessionId })
        assertEquals(2, garden.lifetimePlantCount)
    }

    @Test
    fun aRecordWithoutFocusedTimeGrowsNothing() {
        val garden = GardenRules.derive(
            listOf(completed(1, focusedMillis = 0L), completed(2, focusedMillis = -5L), completed(3)),
        )

        assertEquals(listOf(3L), garden.plants.map { it.sessionId })
        assertEquals(1, garden.lifetimePlantCount)
    }

    // GAR-02
    @Test
    fun stageComesFromTheFocusedTimeOnly() {
        val garden = GardenRules.derive(
            listOf(
                completed(1, FocusPreset.MINUTES_1),
                completed(2, FocusPreset.MINUTES_15),
                completed(3, FocusPreset.MINUTES_25),
                completed(4, FocusPreset.MINUTES_50),
                // A preset label that disagrees with the focused time: the time wins.
                completed(5, FocusPreset.MINUTES_50, focusedMillis = 20 * minute),
            ),
        )

        assertEquals(
            mapOf(
                1L to PlantStage.SEED,
                2L to PlantStage.SPROUT,
                3L to PlantStage.SAPLING,
                4L to PlantStage.MATURE_TREE,
                5L to PlantStage.SPROUT,
            ),
            garden.plants.associate { it.sessionId to it.stage },
        )
    }

    // GAR-03
    @Test
    fun appearanceDependsOnTheSessionIdOnly() {
        val sessions = (1L..40L).map { completed(it) }
        val first = GardenRules.derive(sessions)
        val shuffled = GardenRules.derive(sessions.shuffled(java.util.Random(42)))
        val again = GardenRules.derive(sessions.reversed())

        assertEquals(first, shuffled)
        assertEquals(first, again)
        // The same id recorded at another time keeps its look.
        val moved = GardenRules.plantFor(completed(9, recordedAt = 5L, date = LocalDate.of(2020, 1, 1)))
        val original = GardenRules.plantFor(completed(9))
        assertEquals(original.variant, moved.variant)
        assertEquals(original.offsetPercent, moved.offsetPercent)
        assertEquals("plant-9", original.key)
    }

    @Test
    fun appearanceValuesStayInRangeAndVary() {
        val plants = (1L..500L).map { GardenRules.plantFor(completed(it)) }

        assertTrue(plants.all { it.variant in 0 until GardenRules.VARIANT_COUNT })
        assertTrue(
            plants.all {
                it.offsetPercent in -GardenRules.MAX_OFFSET_PERCENT..GardenRules.MAX_OFFSET_PERCENT
            },
        )
        assertEquals(GardenRules.VARIANT_COUNT, plants.map { it.variant }.toSet().size)
        assertTrue(plants.map { it.offsetPercent }.toSet().size > 10)
        // Neighbouring ids do not all look alike.
        assertTrue(plants.take(8).map { it.variant }.toSet().size > 1)
    }

    @Test
    fun appearanceIsPinnedForKnownIds() {
        // Pinned values: a change here changes how every existing garden looks after an update.
        val pinned = (1L..6L).map { GardenRules.plantFor(completed(it)) }
            .map { it.variant to it.offsetPercent }

        assertEquals(PINNED_APPEARANCE, pinned)
    }

    // GAR-04
    @Test
    fun activePausedCancelledAndInterruptedSessionsGrowNothing() {
        val running = FocusRules.start(id = 10, preset = FocusPreset.MINUTES_50, nowMillis = 0L)
        val paused = FocusRules.pause(running, nowMillis = minute)!!
        val state = FocusRepositoryState(
            activeSession = paused,
            completedSessions = listOf(completed(1)),
            interruptedSession = InterruptedSession(sessionId = 9, preset = FocusPreset.MINUTES_25),
        )

        val garden = GardenRules.derive(state)
        assertEquals(listOf(1L), garden.plants.map { it.sessionId })
        assertEquals(1, garden.lifetimePlantCount)

        val withRunning = GardenRules.derive(state.copy(activeSession = running))
        assertEquals(garden, withRunning)
    }

    // GAR-05
    @Test
    fun atMost28NewestPlantsAreShown() {
        val garden = GardenRules.derive((1L..35L).map { completed(it) })

        assertEquals(GardenRules.MAX_VISIBLE_PLANTS, garden.plants.size)
        assertEquals((35L downTo 8L).toList(), garden.plants.map { it.sessionId })
        assertEquals(35, garden.lifetimePlantCount)
        assertEquals(7, garden.olderHiddenCount)
    }

    @Test
    fun exactly28PlantsHideNothing() {
        val garden = GardenRules.derive((1L..28L).map { completed(it) })

        assertEquals(28, garden.plants.size)
        assertEquals(0, garden.olderHiddenCount)
    }

    @Test
    fun orderFollowsTheRecordTimeNotTheId() {
        val garden = GardenRules.derive(
            listOf(
                completed(1, recordedAt = baseTime + 30 * minute),
                completed(2, recordedAt = baseTime + 10 * minute),
                completed(3, recordedAt = baseTime + 20 * minute),
            ),
        )

        assertEquals(listOf(1L, 3L, 2L), garden.plants.map { it.sessionId })
    }

    @Test
    fun equalRecordTimesAreOrderedByIdDescending() {
        val garden = GardenRules.derive(
            listOf(completed(4, recordedAt = baseTime), completed(6, recordedAt = baseTime), completed(5, recordedAt = baseTime)),
        )

        assertEquals(listOf(6L, 5L, 4L), garden.plants.map { it.sessionId })
    }

    @Test
    fun legacyRecordsWithoutTimesComeLastOrderedById() {
        val legacy = (1L..3L).map { completed(it, recordedAt = null) }
        val dated = (4L..5L).map { completed(it) }

        val garden = GardenRules.derive(legacy + dated)

        assertEquals(listOf(5L, 4L, 3L, 2L, 1L), garden.plants.map { it.sessionId })
        assertEquals(null, garden.plants.last().recordedLocalDate)
    }

    @Test
    fun legacyRecordsAreTheFirstToBeHidden() {
        val legacy = (1L..5L).map { completed(it, recordedAt = null) }
        val dated = (100L..127L).map { completed(it) }

        val garden = GardenRules.derive(legacy + dated)

        assertEquals((127L downTo 100L).toList(), garden.plants.map { it.sessionId })
        assertEquals(33, garden.lifetimePlantCount)
        assertEquals(5, garden.olderHiddenCount)
    }

    @Test
    fun unreadableRecordsAreCountedButGrowNoPlant() {
        val garden = GardenRules.derive(
            FocusRepositoryState(completedSessions = listOf(completed(1)), unreadableCompletedCount = 3),
        )

        assertEquals(1, garden.plants.size)
        assertEquals(1, garden.lifetimePlantCount)
        assertEquals(3, garden.unreadableCompletedCount)

        val onlyUnreadable = GardenRules.derive(FocusRepositoryState(unreadableCompletedCount = 2))
        assertTrue(onlyUnreadable.isEmpty)
        assertEquals(2, onlyUnreadable.unreadableCompletedCount)
    }

    private companion object {
        /** (variant, offsetPercent) for session ids 1 to 6. */
        val PINNED_APPEARANCE = listOf(1 to -1, 2 to 12, 1 to -4, 2 to -11, 2 to -4, 0 to -6)
    }
}
