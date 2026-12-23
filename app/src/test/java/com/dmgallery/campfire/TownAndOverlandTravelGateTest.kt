package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.DndTownMapGenerator
import com.dmgallery.campfire.dnd.TownLayoutType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TownAndOverlandTravelGateTest {

    @Test
    fun openWorldTownsWithTavernOrHarborInDescriptionStillGenerateTownLayouts() {
        val riverTown = LocationEntity(
            id = "loc_1",
            campaignId = "c1",
            rosterId = "L1",
            name = "Brindleford",
            region = "A bustling harbor town with a noisy tavern, a stone smithy, narrow alleys, and a guild hall.",
            layoutType = "TAVERN_COMMON"
        )
        assertTrue(
            "Settlement whose description mentions tavern/smithy/hall/harbor must still resolve as a town",
            DndTownMapGenerator.isSettlementOrTownLocation(riverTown)
        )

        val explicitTavern = LocationEntity(
            id = "loc_2",
            campaignId = "c1",
            rosterId = "L2",
            name = "The Rusty Anchor Tavern",
            parentId = "loc_1",
            region = "Smoky taproom with oak tables."
        )
        assertFalse(
            "Explicit interior room should NOT resolve as a town",
            DndTownMapGenerator.isSettlementOrTownLocation(explicitTavern)
        )

        val operaRoom = LocationEntity(
            id = "loc_3",
            campaignId = "c2",
            rosterId = "L1",
            name = "Grand Foyer",
            parentId = "loc_0",
            region = "Marble lobby with coat check."
        )
        assertFalse(
            "Opera House interior room should NOT resolve as a town",
            DndTownMapGenerator.isSettlementOrTownLocation(operaRoom)
        )
    }

    @Test
    fun allTownTemplatesIncludeBuildingsAndWalkableLayouts() {
        for (townType in TownLayoutType.entries) {
            val bundle = DndTownMapGenerator.generateTownBundle(
                campaignId = "c_${townType.name}",
                settlementLocationId = "loc_${townType.name}",
                townName = "Test ${townType.label}",
                townType = townType,
                seed = 99L
            )
            assertTrue("${townType.name} must have >= 4 buildings", bundle.buildings.size >= 4)
            assertTrue("${townType.name} must generate interior floors for all buildings", bundle.buildingFloors.size >= bundle.buildings.size)
            assertTrue("${townType.name} must be tagged TOWN_*", DndTownMapGenerator.isTownMapType(bundle.townMap.roomType))
        }
    }
}
