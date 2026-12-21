package org.synchz.focusgarden.core.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PlantStageTest {

    private val minute = 60_000L

    @Test
    fun eachPresetMapsToItsOwnStage() {
        val stages = FocusPreset.entries.map {
            PlantStage.forFocusedMillis(it.duration.inWholeMilliseconds)
        }

        assertEquals(
            listOf(PlantStage.SEED, PlantStage.SPROUT, PlantStage.SAPLING, PlantStage.MATURE_TREE),
            stages,
        )
    }

    @Test
    fun boundariesBelongToTheHigherStage() {
        assertEquals(PlantStage.SEED, PlantStage.forFocusedMillis(15 * minute - 1))
        assertEquals(PlantStage.SPROUT, PlantStage.forFocusedMillis(15 * minute))
        assertEquals(PlantStage.SPROUT, PlantStage.forFocusedMillis(25 * minute - 1))
        assertEquals(PlantStage.SAPLING, PlantStage.forFocusedMillis(25 * minute))
        assertEquals(PlantStage.SAPLING, PlantStage.forFocusedMillis(50 * minute - 1))
        assertEquals(PlantStage.MATURE_TREE, PlantStage.forFocusedMillis(50 * minute))
    }

    @Test
    fun valuesOutsideThePresetsStillMapToAStage() {
        assertEquals(PlantStage.SEED, PlantStage.forFocusedMillis(1L))
        assertEquals(PlantStage.SEED, PlantStage.forFocusedMillis(0L))
        assertEquals(PlantStage.MATURE_TREE, PlantStage.forFocusedMillis(600 * minute))
    }

    @Test
    fun minimumsMatchTheDocumentedThresholds() {
        assertEquals(listOf(1, 15, 25, 50), PlantStage.entries.map { it.minimumMinutes })
    }
}
