package org.synchz.focusgarden.core.domain

import java.time.LocalDate

/**
 * The species label of a plant. It comes from the plant's appearance [GardenPlant.variant], which
 * comes from the session id only, so a plant keeps its species for ever.
 *
 * The drawing of each variant matches its species: the two flowering species are the variants that
 * show a shoot tip as a seed and blossoms as a tree (see `PlantArt` in `:feature:garden`).
 */
enum class PlantSpecies {
    FERN,
    WILLOW,
    POPPY,
    CHERRY;

    companion object {
        /** The species for an appearance variant in `0 until` [GardenRules.VARIANT_COUNT]. */
        fun forVariant(variant: Int): PlantSpecies = entries[Math.floorMod(variant, entries.size)]
    }
}

/**
 * Everything the plant detail shows about one plant.
 *
 * @property plantNumber The plant's place in the whole garden, counted from the oldest plant, which
 * is number 1. The newest plant is number [lifetimePlantCount].
 * @property lifetimePlantCount Every plant ever grown, shown or not.
 */
data class PlantDetail(
    val plant: GardenPlant,
    val species: PlantSpecies,
    val plantNumber: Int,
    val lifetimePlantCount: Int,
) {
    val sessionId: Long get() = plant.sessionId
    val stage: PlantStage get() = plant.stage
    val focusedMillis: Long get() = plant.focusedMillis
    val recordedLocalDate: LocalDate? get() = plant.recordedLocalDate
}

/** Pure rules for the plant detail. */
object PlantDetails {

    /**
     * The detail of the plant for [sessionId], or null when no shown plant has that id.
     *
     * [plants] must be the newest first list of a [GardenSnapshot], whose first entries are the
     * newest valid sessions: the plant at position `i` is then number `lifetimePlantCount - i`.
     */
    fun detailFor(plants: List<GardenPlant>, lifetimePlantCount: Int, sessionId: Long): PlantDetail? {
        val index = plants.indexOfFirst { it.sessionId == sessionId }
        if (index < 0) return null
        val plant = plants[index]
        val lifetime = lifetimePlantCount.coerceAtLeast(plants.size)
        return PlantDetail(
            plant = plant,
            species = PlantSpecies.forVariant(plant.variant),
            plantNumber = lifetime - index,
            lifetimePlantCount = lifetime,
        )
    }

    fun detailFor(snapshot: GardenSnapshot, sessionId: Long): PlantDetail? =
        detailFor(snapshot.plants, snapshot.lifetimePlantCount, sessionId)
}
