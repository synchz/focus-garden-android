package org.synchz.focusgarden.core.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlantDetailTest {

    private fun sessions(count: Int): List<CompletedSession> = (1L..count.toLong()).map { id ->
        CompletedSession(
            id = id,
            preset = FocusPreset.MINUTES_15,
            focusedMillis = FocusPreset.MINUTES_15.duration.inWholeMilliseconds,
            recordedAtEpochMillis = 1_000L * id,
            recordedLocalDate = LocalDate.of(2026, 12, 1).plusDays(id),
        )
    }

    @Test
    fun speciesFollowsTheVariantAndCoversEveryVariant() {
        assertEquals(GardenRules.VARIANT_COUNT, PlantSpecies.entries.size)
        val species = (0 until GardenRules.VARIANT_COUNT).map(PlantSpecies::forVariant)
        assertEquals(PlantSpecies.entries, species)
        // Out of range values wrap instead of crashing.
        assertEquals(PlantSpecies.forVariant(0), PlantSpecies.forVariant(GardenRules.VARIANT_COUNT))
        assertEquals(PlantSpecies.forVariant(GardenRules.VARIANT_COUNT - 1), PlantSpecies.forVariant(-1))
    }

    @Test
    fun theSameSessionAlwaysHasTheSameSpecies() {
        val first = GardenRules.derive(sessions(5))
        val again = GardenRules.derive(sessions(5).reversed())

        (1L..5L).forEach { id ->
            assertEquals(PlantDetails.detailFor(first, id)!!.species, PlantDetails.detailFor(again, id)!!.species)
        }
    }

    @Test
    fun theOldestPlantIsNumberOneAndTheNewestIsTheLifetimeCount() {
        val garden = GardenRules.derive(sessions(3))

        assertEquals(1, PlantDetails.detailFor(garden, 1L)!!.plantNumber)
        assertEquals(2, PlantDetails.detailFor(garden, 2L)!!.plantNumber)
        val newest = PlantDetails.detailFor(garden, 3L)!!
        assertEquals(3, newest.plantNumber)
        assertEquals(3, newest.lifetimePlantCount)
    }

    @Test
    fun numbersCountHiddenOlderPlants() {
        // 30 sessions, 28 shown: the oldest shown plant (id 3) is number 3 of 30.
        val garden = GardenRules.derive(sessions(30))

        assertEquals(28, garden.plants.size)
        val oldestShown = PlantDetails.detailFor(garden, 3L)!!
        assertEquals(3, oldestShown.plantNumber)
        assertEquals(30, oldestShown.lifetimePlantCount)
        assertEquals(30, PlantDetails.detailFor(garden, 30L)!!.plantNumber)
        assertNull("a hidden plant has no detail", PlantDetails.detailFor(garden, 1L))
    }

    @Test
    fun detailCarriesStageDurationAndDateOfThePlant() {
        val garden = GardenRules.derive(sessions(2))
        val detail = PlantDetails.detailFor(garden, 2L)!!

        assertEquals(2L, detail.sessionId)
        assertEquals(PlantStage.SPROUT, detail.stage)
        assertEquals(15 * 60_000L, detail.focusedMillis)
        assertEquals(LocalDate.of(2026, 12, 3), detail.recordedLocalDate)
    }

    @Test
    fun legacyRecordKeepsAnUnknownDate() {
        val legacy = CompletedSession(id = 9, preset = FocusPreset.MINUTES_50, focusedMillis = 50 * 60_000L)
        val detail = PlantDetails.detailFor(GardenRules.derive(listOf(legacy)), 9L)!!

        assertNull(detail.recordedLocalDate)
        assertEquals(PlantStage.MATURE_TREE, detail.stage)
        assertEquals(1, detail.plantNumber)
    }

    @Test
    fun unknownIdHasNoDetail() {
        assertNull(PlantDetails.detailFor(GardenRules.derive(sessions(2)), 99L))
        assertNull(PlantDetails.detailFor(GardenRules.derive(emptyList()), 1L))
    }

    @Test
    fun aLifetimeCountBelowTheShownCountIsRaisedSoNumbersStayPositive() {
        val garden = GardenRules.derive(sessions(3))
        val detail = PlantDetails.detailFor(garden.plants, lifetimePlantCount = 0, sessionId = 1L)!!

        assertEquals(1, detail.plantNumber)
        assertEquals(3, detail.lifetimePlantCount)
    }
}
