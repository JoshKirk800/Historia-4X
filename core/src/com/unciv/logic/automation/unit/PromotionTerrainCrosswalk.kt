package com.unciv.logic.automation.unit

/** One VP terrain ID and its corresponding Historia terrain names. */
data class PromotionTerrainIdentity(val vpType: String, val historiaNames: List<String>)

/**
 * VP 5.4.8 Terrains.ID order, not Historia's ruleset order. Coast includes Lakes because
 * the terrain generator represents VP lake plots separately (tools/rulegen/terrains.py).
 * Hill and Mountain are VP graphical terrain rows, while Historia represents their plot types.
 * Identity alone does not establish equivalent movement or promotion effects.
 * CvUnit::AI_promotionValue iterates terrain IDs (V:CvUnit.cpp:33117-33208).
 */
object PromotionTerrainCrosswalk {
    val slots = listOf(
        PromotionTerrainIdentity("TERRAIN_GRASS", listOf("Grassland")),
        PromotionTerrainIdentity("TERRAIN_PLAINS", listOf("Plains")),
        PromotionTerrainIdentity("TERRAIN_DESERT", listOf("Desert")),
        PromotionTerrainIdentity("TERRAIN_TUNDRA", listOf("Tundra")),
        PromotionTerrainIdentity("TERRAIN_SNOW", listOf("Snow")),
        PromotionTerrainIdentity("TERRAIN_COAST", listOf("Coast", "Lakes")),
        PromotionTerrainIdentity("TERRAIN_OCEAN", listOf("Ocean")),
        PromotionTerrainIdentity("TERRAIN_MOUNTAIN", listOf("Mountain")),
        PromotionTerrainIdentity("TERRAIN_HILL", listOf("Hill")),
    )

    /** Validate target presence without replacing an unresolved name with an empty value. */
    fun resolve(liveNames: Collection<String>): PromotionProjection<List<PromotionTerrainIdentity>> {
        for (slot in slots) for (name in slot.historiaNames) {
            if (name !in liveNames)
                return PromotionProjection.Unprojectable("No Historia terrain $name for ${slot.vpType}")
        }
        return PromotionProjection.Value(slots)
    }
}
